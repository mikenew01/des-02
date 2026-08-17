# Postman

Eu uso uma unica colecao para exercitar o mesmo fluxo no Docker Compose e na AWS:

1. importo `consulta-saldo.postman_collection.json`;
2. importo `local.postman_environment.json` ou `aws.postman_environment.json`;
3. seleciono o ambiente;
4. executo `Publicar snapshot valido`;
5. aguardo a fila ser drenada;
6. executo `Listar saldos paginados` para validar os metadados da pagina;
7. executo `Filtrar catalogo pela conta publicada` para validar o registro completo;
8. executo `Consultar saldo publicado` para garantir que o endpoint original continua compativel.

No ambiente AWS, eu preencho `baseUrl` e `queueUrl` com os outputs do CloudFormation. Para publicar
diretamente no SQS, uso credenciais temporarias de uma identidade que tenha apenas `sqs:SendMessage`
na fila de origem. Eu nunca salvo credenciais reais nos arquivos versionados.

A requisicao `Publicar mensagem invalida para testar a DLQ` confirma somente a aceitacao pelo SQS.
Depois verifico a DLQ pelo console ou pela AWS CLI, pois ela nao e exposta pela API publica.

As requisicoes de catalogo usam `GET /balances` com pagina baseada em zero. Eu mantenho `size=15`
como valor minimo e posso combinar `accountId`, `ownerId`, `currency`, `minAmount` e `maxAmount`.
Para verificar a paginacao no servidor, duplico `Listar saldos paginados` e altero somente `page=0`
para `page=1`.
