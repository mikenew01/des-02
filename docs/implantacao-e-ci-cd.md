# Implantacao AWS e CI/CD

## Objetivo

Minha proposta publica a interface e a API em um unico endpoint HTTPS, sem expor containers ou banco
diretamente. A ingestao continua assincrona pelo SQS e cada servico escala de forma independente.
Toda a infraestrutura de ambiente esta no arquivo `infra/aws/platform.yml`.

![Diagrama C4 de implantacao na AWS](diagrams/aws-deployment.png)

A imagem segue o nível de implantação do C4 Model: região, VPC e sub-redes são deployment nodes;
API Gateway, VPC Link, ALB e SQS são infrastructure nodes; as aplicações e o banco são container
instances dentro de suas fronteiras de execução.

## Fronteiras e fluxo

- Internet: o cliente acessa somente o endpoint HTTPS do API Gateway; `/api/*` atende o frontend,
  `/balances*` preserva o contrato REST publico e as demais rotas entregam a aplicacao React.
- Entrada privada: o VPC Link encaminha para um ALB interno; o security group do ALB aceita apenas o
  security group do VPC Link.
- Aplicacao: frontend, API e consumer executam em sub-redes privadas de duas zonas, sem IP publico.
  O ALB usa target groups separados e encaminha cada caminho ao container correto.
- Dados: o RDS fica em sub-redes isoladas e aceita PostgreSQL somente dos dois servicos.
- Mensageria: o autorizador publica no SQS; o consumer recebe da origem e envia poison messages para
  a DLQ usando seu IAM Task Role.
- Operacao: logs seguem para CloudWatch, alarmes controlam rollback e o backlog controla o
  autoscaling do consumer.

## 1. Bootstrap unico da conta

Eu executo este passo com uma identidade administrativa somente uma vez. Ele cria os repositorios
ECR, o provedor OIDC e dois papeis: um papel restrito para o workflow e outro usado pelo
CloudFormation.

```bash
cd desafio

aws cloudformation deploy \
  --region sa-east-1 \
  --stack-name balance-service-bootstrap \
  --template-file infra/aws/bootstrap.yml \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
    ProjectName=balance-service \
    GitHubOrganization=MINHA_ORGANIZACAO \
    GitHubRepository=MEU_REPOSITORIO
```

Se `token.actions.githubusercontent.com` ja estiver cadastrado na conta, acrescento
`CreateGitHubOidcProvider=false`.

Consulto os valores que serao cadastrados no GitHub:

```bash
aws cloudformation describe-stacks \
  --region sa-east-1 \
  --stack-name balance-service-bootstrap \
  --query 'Stacks[0].Outputs[*].[OutputKey,OutputValue]' \
  --output table
```

## 2. Configuracao do repositorio

Eu crio os GitHub Environments `staging` e `production`. Em `production`, configuro required
reviewers e permito implantacao somente a partir de `main`.

Em ambos os environments, cadastro estas variables:

| Variable | Valor inicial |
|---|---|
| `AWS_REGION` | `sa-east-1` |
| `AWS_PROJECT_NAME` | `balance-service` |
| `AWS_DEPLOY_ROLE_ARN` | output `GitHubDeployRoleArn` |
| `AWS_CLOUDFORMATION_ROLE_ARN` | output `CloudFormationExecutionRoleArn` |
| `DB_ENGINE_VERSION` | `16.6` |
| `API_DESIRED_COUNT` | `2` |
| `CONSUMER_DESIRED_COUNT` | `2` |
| `FRONTEND_DESIRED_COUNT` | `2` |

Para `staging`, uso `NAT_GATEWAY_MODE=single`, `DB_MULTI_AZ=false`,
`DB_DELETION_PROTECTION=false` e `DB_INSTANCE_CLASS=db.t4g.small`.

Para `production`, uso `NAT_GATEWAY_MODE=per-az`, `DB_MULTI_AZ=true`,
`DB_DELETION_PROTECTION=true` e uma classe de banco dimensionada pela carga medida.

Nao preciso cadastrar access key ou secret key: o workflow troca o token OIDC por uma sessao AWS
temporaria, limitada ao repositorio e aos dois environments declarados no bootstrap.

## 3. Fluxo de entrega

![Diagrama dinâmico C4 do fluxo de CI/CD](diagrams/ci-cd.png)

O diagrama dinâmico numera as relações na ordem em que o mesmo commit passa pela validação,
publicação de imagens, staging, aprovação e produção.

### Pull request

O workflow `.github/workflows/ci.yml` executa:

1. testes, integracoes com Testcontainers, arquitetura e cobertura de `api` e `consumer`;
2. instalacao reproduzivel, auditoria e build de producao do frontend;
3. benchmark do caminho de escrita com gate minimo de 2.000 mensagens/s;
4. validacao do Compose, CloudFormation, workflows e Postman;
5. um job final `quality-gate` que pode ser exigido pela branch protection.

### Staging

Depois que o CI de `main` termina com sucesso, `.github/workflows/deploy-aws.yml`:

1. assume o papel AWS por OIDC;
2. valida o CloudFormation;
3. constroi as tres imagens e publica tags imutaveis com o SHA completo no ECR;
4. cria ou atualiza a stack `balance-service-staging`;
5. aguarda a implantacao progressiva e testa o health do frontend, o readiness da API e a listagem
   paginada usada pela interface.

### Producao

Eu abro `Actions > Deploy AWS > Run workflow`, seleciono `production` e aguardo a aprovacao do
GitHub Environment. O mesmo commit e reconstruido e identificado pelo SHA; tags ja existentes sao
reutilizadas sem sobrescrita.

Na API, o ECS envia 10% do trafego para a nova revisao por cinco minutos. Se o alarme de 5xx
disparar, a revisao anterior volta a receber o trafego. Depois da promocao, a revisao anterior fica
disponivel durante o bake time antes de ser encerrada. O frontend e o consumer usam rolling update
com minimo de 100% de tasks saudaveis e rollback por circuit breaker.

## 4. Outputs e teste na AWS

```bash
STACK=balance-service-staging

aws cloudformation describe-stacks \
  --region sa-east-1 \
  --stack-name "$STACK" \
  --query 'Stacks[0].Outputs[*].[OutputKey,OutputValue]' \
  --output table
```

Uso `FrontendUrl`, `ApiUrl` e `SourceQueueUrl` nos testes e no ambiente
`docs/postman/aws.postman_environment.json`. `FrontendUrl` e `ApiUrl` compartilham a mesma origem; o
primeiro abre a interface e o segundo continua sendo a base dos endpoints REST. Para um smoke test
sem Postman:

```bash
API_URL=$(aws cloudformation describe-stacks \
  --region sa-east-1 \
  --stack-name "$STACK" \
  --query 'Stacks[0].Outputs[?OutputKey==`ApiUrl`].OutputValue | [0]' \
  --output text)

curl --fail "$API_URL/actuator/health/readiness"
curl --fail "$API_URL/healthz"
curl --fail "$API_URL/api/balances?page=0&size=15"
```

## 5. Rollback e recuperacao

- Falha no canary da API: o alarme de 5xx reverte automaticamente o service deployment.
- Falha de inicializacao do frontend: o deployment circuit breaker restaura a task definition
  anterior.
- Falha de inicializacao do consumer: o deployment circuit breaker restaura a task definition
  anterior.
- Regressao funcional posterior: eu disparo o workflow a partir do commit ou tag estavel anterior.
- Alteracao de infraestrutura: verifico os eventos da stack e uso o rollback do CloudFormation.
- Banco: a stack cria snapshots em substituicao/exclusao e mantem o segredo; em producao, deletion
  protection impede remocao acidental.

## 6. Custos e limpeza

Os itens de maior custo fixo sao RDS, NAT Gateway, ALB e VPC Link. `staging` usa um NAT para reduzir
custo; `production` usa um NAT por zona para manter a saida disponivel durante falha zonal.

Antes de excluir producao, altero `DatabaseDeletionProtection=false` por uma implantacao controlada.
Depois:

```bash
aws cloudformation delete-stack \
  --region sa-east-1 \
  --stack-name balance-service-staging
```

Filas, segredo, logs, repositorios ECR e snapshots sao retidos deliberadamente. Eu os removo
manualmente somente depois de confirmar que nao ha dados ou imagens necessarios para recuperacao.
