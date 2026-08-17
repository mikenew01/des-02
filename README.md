# API de Consulta de Saldo

Solução para ingestão contínua de snapshots de saldo por **AWS SQS**, consulta do estado vigente
por API REST e navegação por uma interface web responsiva. O projeto é composto por três aplicações
independentes:

- `balance-consumer`: consome a fila, valida a mensagem e grava o saldo no PostgreSQL;
- `balance-api`: mantém o endpoint original por conta e expõe um novo catálogo paginado;
- `frontend`: interface React para filtros, consulta direta, paginação e detalhes do registro.

O ambiente local inclui LocalStack, PostgreSQL, Prometheus, Loki e Grafana e pode ser iniciado por
completo com Docker Compose.

## Sumário

- [Arquitetura](#arquitetura)
- [Pré-requisitos](#pré-requisitos)
- [Início rápido](#início-rápido)
- [Interface web](#interface-web)
- [Teste determinístico com AWS CLI](#teste-determinístico-com-aws-cli)
- [Cenários adicionais do fluxo](#cenários-adicionais-do-fluxo)
- [API e observabilidade](#api-e-observabilidade)
- [Coleção Postman](#coleção-postman)
- [Testes automatizados](#testes-automatizados)
- [Implantação AWS e CI/CD](#implantação-aws-e-cicd)
- [Configuração](#configuração)
- [Decisões importantes](#decisões-importantes)
- [Estrutura do projeto](#estrutura-do-projeto)
- [Solução de problemas](#solução-de-problemas)
- [Encerramento e limpeza](#encerramento-e-limpeza)

## Arquitetura

### C4 Model — nível 2: Containers

![Diagrama C4 de containers do Sistema de Saldos](docs/diagrams/c4-containers.png)

O diagrama segue a notação de containers do C4 Model: delimita o sistema, mantém pessoas e sistemas
externos fora desse limite, identifica cada unidade implantável com sua tecnologia e registra nas
relações o protocolo ou a responsabilidade principal.

### Fluxos principais

**Ingestão:** Autorizador ou gerador local → fila SQS Standard → `balance-consumer` → PostgreSQL.
Uma mensagem inválida que não permite formar um snapshot é publicada na DLQ. Uma falha transitória
de infraestrutura não confirma a mensagem de origem, permitindo que o SQS a entregue novamente.

**Consulta web:** Navegador → `frontend` → `balance-api` → PostgreSQL. O NGINX entrega o bundle
React e encaminha `/api/*` para a API. Cada troca de página executa um novo `SELECT` paginado no
backend; nenhuma paginação é simulada no navegador.

**Consulta REST:** Um cliente também pode acessar diretamente `balance-api`. A API é somente leitura
e não conhece SQS.

**Observabilidade:** Prometheus coleta métricas das duas aplicações; elas enviam logs por OTLP ao
Loki; o Grafana consulta as duas fontes.

| Componente | Responsabilidade | Tecnologia / porta local |
|---|---|---|
| `balance-consumer` | Consumir lotes, aplicar a regra de precedência e executar migrations | Java 21, Spring Boot, `8081` |
| `balance-api` | Consultar por conta e listar saldos com filtros/paginação | Java 21, Spring Boot, `8080` |
| `frontend` | Exibir catálogo, filtros e detalhes com JSON | React, TypeScript, NGINX, `8082` |
| `localstack` | Emular a fila de origem e a DLQ | AWS SQS, `4566` |
| `postgres` | Persistir `account_balance` | PostgreSQL 16, `5432` |
| `prometheus` | Coletar métricas | `9090` |
| `loki` | Armazenar logs OTLP | `3100` |
| `grafana` | Exibir métricas e logs | `3000` |
| `message-generator` | Gerar a massa local do desafio | Go, profile Compose `demo` |

### C4 Model — implantação AWS

![Diagrama de implantação do Sistema de Saldos na AWS](docs/diagrams/aws-deployment.png)

Na AWS, publico somente o API Gateway, que entrega a interface e preserva os endpoints REST. O VPC
Link encaminha para um ALB interno; ele separa o tráfego entre frontend e API, ambos no ECS Fargate
sem IP público. O consumer acessa SQS com IAM Task Role, e o RDS permanece em sub-redes isoladas. A
imagem usa a notação C4 de deployment nodes, infrastructure nodes e container instances. A definição
executável está em [`infra/aws/platform.yml`](infra/aws/platform.yml), e o roteiro completo está em
[Implantação AWS e CI/CD](docs/implantacao-e-ci-cd.md).

### C4 Model — diagrama dinâmico de CI/CD

![Fluxo de CI/CD até produção](docs/diagrams/ci-cd.png)

As relações numeradas mostram a ordem da entrega. Pull requests passam por testes, cobertura,
contratos e pelo gate de 2.000 mensagens/s. Depois do merge, `staging` recebe a revisão
automaticamente. A promoção de `production` usa aprovação do GitHub Environment, credenciais
temporárias por OIDC e canary de 10% antes da troca completa.

## Pré-requisitos

Para subir e testar o fluxo manualmente:

- Docker Engine ou Docker Desktop;
- Docker Compose v2 (`docker compose`);
- ao menos 4 GB de memória disponíveis para os containers.

Não é necessário instalar Java, Maven, PostgreSQL, `curl` ou AWS CLI para executar a aplicação. O
Compose possui um container de ferramentas com `curl`, e o container do LocalStack já contém a AWS
CLI. Para executar as suítes Maven diretamente no host, consulte [Testes automatizados](#testes-automatizados).

Todos os comandos abaixo partem da pasta que contém este README:

```bash
cd desafio
```

## Início rápido

O arquivo `.env` ativa o profile `demo`. Por isso, o comando abaixo compila as três aplicações, sobe
toda a infraestrutura e executa o gerador com 300.000 transações distribuídas em 10.000 contas:

```bash
docker compose up --build
```

Na primeira execução, o download das imagens e das dependências pode levar alguns minutos. O ambiente
está pronto para consulta quando:

- `sqs-init` terminar com código `0`;
- `message-generator` registrar que enviou todas as mensagens e terminar com código `0`;
- `balance-consumer`, `balance-api` e `frontend` aparecerem como `healthy`.

Em outro terminal:

```bash
docker compose ps
./infra/scripts/queue-status.sh
```

Quando ainda houver mensagens visíveis ou em voo, a ingestão continua. Para obter uma conta já
persistida e consultá-la sem depender de `curl` no host:

```bash
./infra/scripts/sample-account.sh --consultar
```

Também posso abrir <http://localhost:8082> enquanto o processamento continua. O catálogo passa a
mostrar as contas assim que os respectivos snapshots são persistidos.

Para uma demonstração menor e mais rápida:

```bash
TOTAL_TRANSACTIONS=20000 TOTAL_ACCOUNTS=1000 docker compose up --build
```

## Interface web

![Consulta de saldos no frontend: catálogo, filtro por saldo mínimo, paginação, detalhe da conta e consulta direta pelo UUID](docs/evidencias/demo-frontend.gif)

A gravação acima é a stack local em execução, sem edição: 21.000 contas já ingeridas, o filtro de saldo
mínimo reduzindo o catálogo para 2.307 registros, a navegação entre páginas, a abertura do detalhe de uma
conta e, no fim, a consulta direta pelo UUID. O mesmo conteúdo em vídeo, com a nitidez preservada, está em
[`docs/evidencias/demo-frontend.mp4`](docs/evidencias/demo-frontend.mp4) — o GIF existe porque é o único
formato que o GitHub reproduz embutido no README.

Abro <http://localhost:8082> depois que o serviço `frontend` estiver saudável. Na página inicial eu:

1. informo somente o `ID da conta` e aciono `Aplicar filtros` para uma consulta exata;
2. ou combino titular, moeda, saldo mínimo e saldo máximo;
3. seleciono 15, 30 ou 60 registros por página;
4. navego pelas páginas, sabendo que cada mudança consulta novamente o backend;
5. clico em um registro para abrir todos os campos formatados e a seção `JSON consultado`.

O frontend é gerado no estágio de build do container. A imagem final contém apenas NGINX sem
privilégios e os arquivos estáticos. No Compose, o filesystem é somente leitura, todas as
capabilities são removidas, `/tmp` é limitado a 16 MB e o serviço recebe limite de 0,25 CPU e 64 MB.

Para conferir somente a interface e o proxy:

```bash
curl http://localhost:8082/healthz
curl 'http://localhost:8082/api/balances?page=0&size=15'
```

### Como a demonstração é regravada

A gravação não é screencast manual: é um roteiro Playwright que sobe um Chromium, executa o fluxo de
consulta contra a stack em execução e grava o vídeo. Com o Compose no ar:

```bash
cd frontend
npx playwright install chromium   # uma vez, baixa o navegador
npm run demo:video                # gera e2e/saida/*.webm
```

O roteiro está em [`frontend/e2e/gravar-demo.mjs`](frontend/e2e/gravar-demo.mjs). Ele injeta um ponteiro
visível na página, porque o Playwright não desenha o cursor no vídeo e sem ele os campos parecem preencher
sozinhos. A conta aberta no detalhe não é fixa: o roteiro lê o `aria-label` da primeira linha do resultado
e reutiliza esse UUID na consulta direta, então a demonstração continua válida com qualquer massa de dados.

A conversão para os arquivos publicados usa `ffmpeg`:

```bash
ffmpeg -i e2e/saida/*.webm -vf "scale=1280:-2,fps=25" -c:v libx264 -preset slow -crf 26 \
       -pix_fmt yuv420p -movflags +faststart ../docs/evidencias/demo-frontend.mp4

ffmpeg -i e2e/saida/*.webm -vf "fps=8,scale=760:-1:flags=lanczos,palettegen=stats_mode=diff:max_colors=96" \
       /tmp/palette.png
ffmpeg -i e2e/saida/*.webm -i /tmp/palette.png \
       -lavfi "fps=8,scale=760:-1:flags=lanczos[x];[x][1:v]paletteuse=dither=bayer:bayer_scale=5" \
       ../docs/evidencias/demo-frontend.gif
```

O GIF fica em 4,4 MB nesses parâmetros. A 900 px e 10 fps passaria de 8 MB, o que torna o README lento de
abrir sem ganho real de leitura — os UUIDs e os valores continuam legíveis a 760 px.

## Teste determinístico com AWS CLI

Este roteiro sobe a stack **sem o gerador aleatório**, envia uma mensagem conhecida com AWS CLI,
acompanha a fila e consulta exatamente a conta enviada.

### 1. Subir o ambiente sem semear a fila

Como `.env` ativa `demo` por padrão, atribua um valor vazio a `COMPOSE_PROFILES` neste comando:

```bash
COMPOSE_PROFILES= docker compose up -d --build
docker compose ps
```

Espere `balance-consumer` e `balance-api` ficarem `healthy`. Para acompanhar a inicialização:

```bash
docker compose logs -f sqs-init balance-consumer balance-api
```

Interromper `logs -f` com `Ctrl+C` não encerra os containers.

### 2. Criar um atalho para a AWS CLI do LocalStack

Execute a função abaixo em Bash ou Zsh. Ela usa a AWS CLI que já existe dentro do container, com a
região e o endpoint locais:

```bash
aws_local() {
  docker compose exec -T localstack aws \
    --endpoint-url=http://localhost:4566 \
    --region sa-east-1 \
    sqs "$@"
}
```

Defina as URLs locais e confirme que as duas filas existem:

```bash
QUEUE_URL=http://localhost:4566/000000000000/transacoes-financeiras-processadas
DLQ_URL=http://localhost:4566/000000000000/transacoes-financeiras-processadas-dlq

aws_local list-queues
aws_local get-queue-attributes \
  --queue-url "$QUEUE_URL" \
  --attribute-names VisibilityTimeout ReceiveMessageWaitTimeSeconds MessageRetentionPeriod
```

Saída esperada: a lista contém a fila de origem e a DLQ; a origem usa visibilidade de 60 segundos,
long polling de 20 segundos e retenção de 14 dias.

Se preferir a AWS CLI instalada no host, use credenciais fictícias somente para o LocalStack:

```bash
export AWS_ACCESS_KEY_ID=test
export AWS_SECRET_ACCESS_KEY=test
export AWS_DEFAULT_REGION=sa-east-1

aws --endpoint-url=http://localhost:4566 sqs list-queues
```

Nos comandos seguintes, `aws_local` pode ser substituída por
`aws --endpoint-url=http://localhost:4566 --region sa-east-1 sqs`.

### 3. Enviar um snapshot conhecido

O campo `transaction.timestamp` é epoch em **microssegundos**. O valor de `account.balance` é o
snapshot final da conta, não um delta a ser somado.

```bash
ACCOUNT_ID=11111111-1111-4111-8111-111111111111

MESSAGE='{
  "transaction": {
    "id": "aaaaaaaa-0000-4000-8000-000000000001",
    "type": "CREDIT",
    "amount": 150.75,
    "currency": "BRL",
    "status": "APPROVED",
    "timestamp": 1786982400000000
  },
  "account": {
    "id": "11111111-1111-4111-8111-111111111111",
    "owner": "22222222-2222-4222-8222-222222222222",
    "created_at": "1634874339",
    "status": "ENABLED",
    "balance": {
      "amount": 150.75,
      "currency": "BRL"
    }
  }
}'

aws_local send-message \
  --queue-url "$QUEUE_URL" \
  --message-body "$MESSAGE"
```

O retorno deve conter `MD5OfMessageBody` e `MessageId`.

### 4. Acompanhar o consumo

```bash
aws_local get-queue-attributes \
  --queue-url "$QUEUE_URL" \
  --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible
```

Repita até os dois contadores chegarem a `0`. `ApproximateNumberOfMessagesNotVisible` representa
mensagens em voo; olhar apenas as mensagens visíveis pode indicar conclusão cedo demais.

O script equivalente agrega fila, banco e métricas:

```bash
./infra/scripts/queue-status.sh
```

### 5. Consultar o saldo pela API

Sem `curl` instalado no host:

```bash
docker compose --profile tools run --rm curl \
  "http://balance-api:8080/balances/$ACCOUNT_ID"
```

Com `curl` no host:

```bash
curl -i "http://localhost:8080/balances/$ACCOUNT_ID"
```

Resposta esperada:

```json
{
  "id": "11111111-1111-4111-8111-111111111111",
  "owner": "22222222-2222-4222-8222-222222222222",
  "balance": {
    "amount": 150.75,
    "currency": "BRL"
  },
  "updated_at": "2026-08-17T13:00:00.000000-03:00"
}
```

O offset exibido depende de `API_TIMEZONE`. O valor representa o timestamp da transação vencedora,
com seis casas decimais, e não o horário em que o registro foi gravado.

### 6. Conferir o estado no PostgreSQL

```bash
docker compose exec -T postgres psql -U balance -d balance -c "
  SELECT account_id, owner_id, amount, currency,
         last_transaction_id, last_transaction_timestamp
    FROM account_balance
   WHERE account_id = '$ACCOUNT_ID';"
```

## Cenários adicionais do fluxo

### Duplicação e entrega fora de ordem

O SQS Standard entrega mensagens pelo menos uma vez e pode reordená-las. O roteiro automatizado envia
um snapshot, repete a mesma mensagem, envia uma versão antiga com saldo diferente e termina com um
snapshot novo:

```bash
./infra/scripts/demo.sh idempotencia
```

Resultado esperado: a duplicata e o snapshot antigo incrementam `not_applied`; apenas o snapshot que
vence a ordem `(transaction.timestamp, transaction.id)` altera a tabela.

### Payload poison e DLQ

Envie um JSON malformado:

```bash
aws_local send-message \
  --queue-url "$QUEUE_URL" \
  --message-body '{"transaction":{"id":'
```

Depois de alguns segundos, confira a DLQ sem ocultar a mensagem após a leitura:

```bash
aws_local get-queue-attributes \
  --queue-url "$DLQ_URL" \
  --attribute-names ApproximateNumberOfMessages

aws_local receive-message \
  --queue-url "$DLQ_URL" \
  --max-number-of-messages 1 \
  --visibility-timeout 0 \
  --attribute-names All
```

O corpo da mensagem na DLQ é um envelope com `sourceMessageId`, `reason`, `occurredAt`,
`approximateReceiveCount` e o corpo original. A fila de origem não possui redrive automático: o
consumer publica explicitamente apenas mensagens classificadas como poison.

O cenário completo também testa moeda inválida e anomalia semântica aceita:

```bash
./infra/scripts/demo.sh poison
```

### Erros da API

```bash
./infra/scripts/demo.sh erros
```

Ou manualmente:

```bash
curl -i http://localhost:8080/balances/abc
curl -i http://localhost:8080/balances/00000000-0000-4000-8000-000000000000
curl -i -H 'Accept-Language: en' http://localhost:8080/balances/abc
```

Comportamento esperado:

- `400`: o identificador não é um UUID válido;
- `404`: o UUID é válido, mas a conta não existe;
- `503` com `Retry-After: 5`: o PostgreSQL está indisponível;
- erros usam `application/problem+json` e incluem `traceId` quando há um span válido.

### Falha e recuperação do PostgreSQL

O script abaixo escolhe uma conta persistida, interrompe o banco, prova que a API responde `503`,
verifica liveness/readiness e religa o serviço:

```bash
./infra/scripts/demo.sh falha-banco
```

Para executar manualmente:

```bash
docker compose stop postgres
curl -i "http://localhost:8080/balances/$ACCOUNT_ID"
curl -i http://localhost:8080/actuator/health/liveness
curl -i http://localhost:8080/actuator/health/readiness
docker compose start postgres
```

Durante uma falha de escrita, o consumer não confirma o lote. Após a recuperação, o SQS o entrega
novamente e o UPSERT idempotente impede corrupção por repetição.

### Pausar e retomar a ingestão

```bash
./infra/scripts/demo.sh kill-switch
```

O cenário recria apenas o consumer com `INGESTION_ENABLED=false`, envia mensagens, comprova que elas
ficam na fila enquanto a API continua disponível e então reativa a ingestão.

### Catálogo dos roteiros prontos

```bash
./infra/scripts/demo.sh
```

| Roteiro | Comando |
|---|---|
| Estado agregado no banco | `./infra/scripts/demo.sh estado` |
| Consulta de uma conta real | `./infra/scripts/demo.sh saldo` |
| Erros HTTP e idioma | `./infra/scripts/demo.sh erros` |
| Duplicata e fora de ordem | `./infra/scripts/demo.sh idempotencia` |
| Poison, DLQ e anomalias | `./infra/scripts/demo.sh poison` |
| Banco indisponível | `./infra/scripts/demo.sh falha-banco` |
| Pausa da ingestão | `./infra/scripts/demo.sh kill-switch` |
| Métricas principais | `./infra/scripts/demo.sh metricas` |
| Profundidade das filas | `./infra/scripts/demo.sh filas` |

## API e observabilidade

### Endpoint de negócio

O endpoint original permanece compatível:

```http
GET /balances/{accountId}
Accept-Language: pt-BR
```

Exemplo de sucesso:

```json
{
  "id": "5b19c8b6-0cc4-4c72-a989-0c2ee15fa975",
  "owner": "315e3cfe-f4af-4cd2-b298-a449e614349a",
  "balance": {
    "amount": 183.12,
    "currency": "BRL"
  },
  "updated_at": "2025-07-04T12:02:44.589998-03:00"
}
```

O novo endpoint lista snapshots completos e pagina no PostgreSQL:

```http
GET /balances?page=0&size=15&accountId={uuid}&ownerId={uuid}&currency=BRL&minAmount=0&maxAmount=1000
```

Todos os filtros são opcionais e combinados com `AND`. `page` começa em zero; `size` aceita de 15 a
100. A ordenação é estável por transação mais recente e, em empate, por `accountId`. Exemplo:

```bash
curl 'http://localhost:8080/balances?page=0&size=15&currency=BRL&minAmount=100'
curl 'http://localhost:8080/balances?page=1&size=15&currency=BRL&minAmount=100'
```

Cada item inclui conta, titular, saldo, criação da conta, última transação, instante de ingestão e
última atualização. A resposta também informa `number`, `size`, `total_elements`, `total_pages`,
`first` e `last` dentro de `page`.

### URLs locais

| Recurso | URL |
|---|---|
| Interface web | http://localhost:8082 |
| Health do frontend | http://localhost:8082/healthz |
| API | http://localhost:8080 |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs |
| Health da API | http://localhost:8080/actuator/health |
| Actuator do consumer | http://localhost:8081/actuator |
| Grafana, acesso anônimo | http://localhost:3000 |
| Prometheus | http://localhost:9090 |
| Loki | http://localhost:3100 |
| LocalStack | http://localhost:4566 |
| PostgreSQL | `localhost:5432`, banco/usuário/senha `balance` |

### Métricas e logs

```bash
./infra/scripts/demo.sh metricas

curl -s http://localhost:8081/actuator/prometheus \
  | grep '^balance_ingestion_'

curl -s http://localhost:8080/actuator/prometheus \
  | grep '^http_server_requests_seconds'
```

No Grafana, abra o dashboard **Saldos — visão geral (API + Consumer)**. O datasource Prometheus
mostra métricas de ingestão e leitura; o datasource Loki permite filtrar logs por aplicação,
`traceId` e `correlationId`.

## Coleção Postman

A pasta [`docs/postman/`](docs/postman/) contém uma coleção para o fluxo completo e dois ambientes:

- `local.postman_environment.json`, preparado para Docker Compose e LocalStack;
- `aws.postman_environment.json`, preparado para os outputs da stack AWS.

Depois de importar a coleção e o ambiente local, executo nesta ordem:

1. `Publicar snapshot valido`;
2. aguardo o consumer drenar a mensagem;
3. `Listar saldos paginados`;
4. `Filtrar catalogo pela conta publicada`;
5. `Consultar saldo publicado`, que cobre o endpoint original;
6. os cenários de UUID inválido e conta inexistente;
7. opcionalmente, a mensagem inválida e a conferência da DLQ.

Na AWS, preencho `baseUrl` e `queueUrl` com os outputs `ApiUrl` e `SourceQueueUrl` do
CloudFormation. Para publicar no SQS, uso somente credenciais temporárias com `sqs:SendMessage`.
Nenhuma credencial real é versionada. O passo a passo está em
[docs/postman/README.md](docs/postman/README.md).

## Testes automatizados

### Requisitos das suítes

- JDK 21;
- Maven 3.9 ou superior;
- Docker em execução para testes com Testcontainers.

Cada aplicação possui build e testes independentes:

```bash
cd consumer
mvn -B verify

cd ../api
mvn -B verify
```

O frontend exige Node.js 24 para o build local:

```bash
cd frontend
npm ci --ignore-scripts
npm audit --audit-level=high
npm run build
```

O profile padrão executa testes unitários, testes de arquitetura, integrações com PostgreSQL e a
verificação de cobertura dos pacotes centrais.

Suítes E2E, incluindo LocalStack e Toxiproxy:

```bash
cd consumer
mvn -B verify -Pe2e

cd ../api
mvn -B verify -Pe2e
```

Benchmarks do consumer:

```bash
cd consumer
mvn -B verify -Pperformance
```

O benchmark do caminho de escrita possui um gate mínimo de **2.000 mensagens/s**. O mesmo comando
usado pelo GitHub Actions pode ser executado localmente:

```bash
cd consumer
mvn -B -ntp verify -Pperformance \
  -Dit.test=UpsertThroughputPerfIT \
  -Dperf.minThroughput=2000
```

O teste usa 300.000 mensagens, 10.000 contas e PostgreSQL real por Testcontainers. Se a taxa medida
ficar abaixo do limite, o build falha. Esse gate valida o gargalo de persistência; testes de carga
contra o ambiente AWS continuam necessários para medir rede, SQS e escalabilidade da stack completa.
A execução local de referência atingiu **22.111 mensagens/s**; os parâmetros e o resultado estão em
[docs/evidencias/performance.md](docs/evidencias/performance.md).

Relatórios são gerados em `target/surefire-reports`, `target/failsafe-reports` e
`target/site/jacoco` dentro de cada aplicação.

## Implantação AWS e CI/CD

Os artefatos de publicação estão versionados:

| Arquivo | Responsabilidade |
|---|---|
| [`infra/aws/bootstrap.yml`](infra/aws/bootstrap.yml) | cria OIDC, papéis IAM e repositórios ECR |
| [`infra/aws/platform.yml`](infra/aws/platform.yml) | cria rede, API Gateway, ALB, ECS, RDS, SQS, alarmes e autoscaling |
| [`.github/workflows/ci.yml`](.github/workflows/ci.yml) | testa API/consumer, audita e compila o frontend, valida contratos e desempenho |
| [`.github/workflows/deploy-aws.yml`](.github/workflows/deploy-aws.yml) | publica imagens e aplica a stack por ambiente |

O bootstrap é executado uma única vez com uma identidade administrativa. Depois, o pipeline usa
OIDC e não depende de access keys armazenadas no GitHub. `main` publica automaticamente em
`staging`; `production` é disparado manualmente e protegido por aprovação.

O procedimento completo, as variables dos GitHub Environments, os comandos AWS CLI, o smoke test e
o rollback estão em [docs/implantacao-e-ci-cd.md](docs/implantacao-e-ci-cd.md).

## Configuração

As variáveis mais úteis no ambiente local são:

| Variável | Padrão | Uso |
|---|---:|---|
| `TOTAL_TRANSACTIONS` | `300000` | quantidade gerada no profile `demo` |
| `TOTAL_ACCOUNTS` | `10000` | contas distintas do gerador |
| `INGESTION_ENABLED` | `true` | kill switch do listener |
| `INGESTION_MAX_CONCURRENT` | `100` | mensagens concorrentes no consumer |
| `DB_POOL_SIZE` | `20` | tamanho do pool JDBC de cada aplicação |
| `DB_CONNECTION_TIMEOUT_MS` | `1500` | espera máxima da API por conexão |
| `API_TIMEZONE` | `America/Sao_Paulo` | offset de `updated_at` |
| `SWAGGER_ENABLED` | `true` | habilita Swagger e OpenAPI |
| `HEALTH_SHOW_DETAILS` | `always` | detalhes de health no ambiente local |
| `LOG_LEVEL_APP` | `INFO` | nível de log do código da solução |

Exemplo:

```bash
TOTAL_TRANSACTIONS=5000 \
TOTAL_ACCOUNTS=200 \
LOG_LEVEL_APP=DEBUG \
docker compose up -d --build
```

## Decisões importantes

### Snapshot, não delta

`account.balance` já contém o saldo resultante. O consumer não soma `transaction.amount`; ele grava o
snapshot mais recente.

### Idempotência e mensagens fora de ordem

Como a fila é SQS Standard, a mesma mensagem pode aparecer novamente e a ordem de chegada não é
garantida. O UPSERT só altera a linha quando o snapshot recebido é maior pela ordem total:

```text
(transaction.timestamp, transaction.id)
```

O timestamp decide primeiro. Em empate, a representação textual do UUID decide de forma
determinística. Assim, reprocessar mensagens não duplica saldo e snapshots antigos não sobrescrevem
o estado vigente.

### Divisão de responsabilidade

- o consumer usa arquitetura hexagonal e é o único dono das migrations Flyway;
- a API usa MVC e realiza apenas `SELECT`;
- o frontend consome somente a API REST e não acessa PostgreSQL nem SQS;
- não existe biblioteca de código compartilhada entre API, consumer e frontend;
- o contrato de integração entre eles é a tabela `account_balance`.

### Paginação no backend

O catálogo usa `LIMIT` e `OFFSET` no PostgreSQL e uma consulta separada de contagem. O frontend envia
`page` e `size` a cada navegação e nunca carrega todos os registros para paginar em memória. O mínimo
de 15 itens evita páginas pequenas e o máximo de 100 protege a API contra respostas excessivas.

Criei índices para a ordenação por transação recente e para o filtro de titular. O endpoint original
`GET /balances/{accountId}` continua isolado no controller, serviço e repositório que já existiam.

### Falhas

- JSON malformado ou campo indispensável inválido: publicação explícita na DLQ;
- anomalia que ainda permite preservar o snapshot: persistência com log e métrica;
- PostgreSQL ou DLQ indisponível: retry com jitter e circuit breaker no consumer;
- leitura indisponível: resposta `503` limitada pelos timeouts da API;
- falha no lote: nenhuma confirmação; o SQS pode entregar as mensagens novamente.

## Estrutura do projeto

```text
desafio/
├── .github/workflows/           # CI e implantação AWS
├── api/                         # aplicação REST de leitura
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
├── consumer/                    # ingestão hexagonal e migrations
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
├── frontend/                    # catálogo React servido por NGINX
│   ├── Dockerfile
│   ├── nginx.conf
│   ├── package.json
│   └── src/
├── docs/
│   ├── evidencias/              # resultados reproduzíveis dos gates
│   ├── diagrams/                # C4, implantação AWS e CI/CD
│   └── postman/                 # coleção e ambientes local/AWS
├── infra/
│   ├── aws/                     # CloudFormation de bootstrap e ambiente
│   ├── docker/                  # bootstrap do SQS e gerador
│   ├── observabilidade/         # Grafana, Loki e Prometheus
│   └── scripts/                 # roteiros reproduzíveis
├── .env                         # defaults locais e profile demo
├── docker-compose.yml
└── README.md
```

## Solução de problemas

### A API ainda retorna 404 para uma conta do gerador

A ingestão pode estar em andamento. Confira mensagens visíveis e em voo:

```bash
./infra/scripts/queue-status.sh
docker compose logs --tail=100 balance-consumer
```

Use `./infra/scripts/sample-account.sh --consultar` para escolher uma conta que já existe no banco.

### `aws` não encontra credenciais

Para o LocalStack, use a função `aws_local`, que executa dentro do container. Se usar AWS CLI no host,
exporte `AWS_ACCESS_KEY_ID=test`, `AWS_SECRET_ACCESS_KEY=test` e `AWS_DEFAULT_REGION=sa-east-1`.

### Porta ocupada

Verifique `8080`, `8081`, `8082`, `3000`, `4566`, `5432`, `9090` e `3100`. Pare a aplicação local que usa a
porta ou altere o mapeamento correspondente em `docker-compose.yml`.

### Serviço `unhealthy`

```bash
docker compose ps
docker compose logs --tail=200 balance-consumer balance-api frontend postgres localstack
```

O consumer precisa que PostgreSQL e SQS estejam prontos. A API aguarda o consumer ficar saudável,
pois é ele quem aplica a migration da tabela.

### Testcontainers não encontra o Docker

Confirme que o Docker está em execução e que `docker ps` funciona no mesmo terminal. Os POMs usam
Docker API `1.41` por padrão; em um engine com exigência diferente, sobrescreva:

```bash
mvn verify -Ddocker.api.version=1.44
```

## Encerramento e limpeza

Parar os containers preservando os volumes:

```bash
docker compose stop
```

Remover os containers e a rede, preservando os volumes:

```bash
docker compose down
```

Reiniciar do zero, removendo também banco, logs e dados do Grafana:

```bash
docker compose down -v
```

`down -v` é destrutivo para os dados locais. Use-o apenas quando quiser uma demonstração limpa.
