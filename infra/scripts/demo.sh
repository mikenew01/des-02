#!/bin/sh
set -eu

cd "$(dirname "$0")/../.."

API="${API:-http://localhost:8080}"
CONSUMER="${CONSUMER:-http://localhost:8081}"
ENDPOINT=http://localhost:4566
QUEUE_URL="$ENDPOINT/000000000000/transacoes-financeiras-processadas"
DLQ_URL="${QUEUE_URL}-dlq"

DEMO_ACCOUNT=11111111-1111-4111-8111-111111111111
DEMO_OWNER=22222222-2222-4222-8222-222222222222
POISON_ACCOUNT=33333333-3333-4333-8333-333333333333
ANOMALY_ACCOUNT=55555555-5555-4555-8555-555555555555

titulo() { printf '\n\033[1;36m== %s\033[0m\n' "$1"; }
passo()  { printf '\033[0;33m-> %s\033[0m\n' "$1"; }
nota()   { printf '   \033[2m%s\033[0m\n' "$1"; }

sqs() {
  docker compose exec -T localstack \
    aws --endpoint-url="$ENDPOINT" --region sa-east-1 sqs "$@"
}

psql_() {
  docker compose exec -T postgres psql -U balance -d balance "$@"
}

curl_api() {
  if command -v curl > /dev/null 2>&1; then
    curl "$@"
  else
    docker compose --profile tools run --rm curl "$@"
  fi
}

enviar() {
  sqs send-message --queue-url "$QUEUE_URL" --message-body "$1" > /dev/null
}

payload() {
  cat <<JSON
{"transaction":{"id":"$1","type":"CREDIT","amount":10.00,"currency":"${7:-BRL}","status":"$2","timestamp":$3},"account":{"id":"$4","owner":"$DEMO_OWNER","created_at":"1634874339","status":"ENABLED","balance":{"amount":$5,"currency":"${6:-BRL}"}}}
JSON
}

conta_real() {
  psql_ -At -c 'SELECT account_id FROM account_balance ORDER BY ingested_at DESC LIMIT 1' | tr -d '\r'
}

agora_micros() {
  echo "$(( $(date +%s) * 1000000 ))"
}

limpar_contas_demo() {
  psql_ -q -c "DELETE FROM account_balance WHERE account_id IN (
      '$DEMO_ACCOUNT','$POISON_ACCOUNT','$ANOMALY_ACCOUNT',
      '77777777-7777-4777-8777-777777777771',
      '77777777-7777-4777-8777-777777777772',
      '77777777-7777-4777-8777-777777777773')" > /dev/null 2>&1 || true
}

esperar_ingestao() {
  sleep "${1:-5}"
}

cmd_estado() {
  titulo "Estado final persistido"
  psql_ -c "
    SELECT count(*)                              AS contas,
           count(DISTINCT owner_id)              AS titulares,
           min(amount)                           AS saldo_min,
           max(amount)                           AS saldo_max,
           count(*) FILTER (WHERE amount < 0)    AS saldos_negativos,
           count(DISTINCT currency)              AS moedas,
           max(scale(amount))                    AS escala_max
      FROM account_balance;"
  nota "saldos_negativos = 0 confere com a regra do gerador: transacao que deixaria o saldo negativo"
  nota "vira REJECTED e o saldo permanece o anterior."
}

cmd_saldo() {
  ACCOUNT="${1:-$(conta_real)}"
  titulo "GET /balances/$ACCOUNT"
  curl_api -s "$API/balances/$ACCOUNT"
  printf '\n'
  nota "amount e Number (sem aspas, sem notacao cientifica)."
  nota "updated_at e o timestamp da TRANSACAO, com 6 casas fixas de fracao — nao o horario de gravacao."
}

cmd_erros() {
  titulo "400 — accountId nao e UUID"
  passo "GET /balances/abc"
  curl_api -s -o /dev/null -w '   HTTP %{http_code}\n' "$API/balances/abc"
  curl_api -s "$API/balances/abc"; printf '\n'

  titulo "404 — UUID valido, conta inexistente"
  passo "GET /balances/00000000-0000-4000-8000-000000000000"
  curl_api -s -o /dev/null -w '   HTTP %{http_code}\n' "$API/balances/00000000-0000-4000-8000-000000000000"
  curl_api -s "$API/balances/00000000-0000-4000-8000-000000000000"; printf '\n'
  titulo "i18n — o MESMO erro em ingles (Accept-Language)"
  passo "GET /balances/abc  -H 'Accept-Language: en'"
  curl_api -s -H 'Accept-Language: en' "$API/balances/abc"; printf '\n'
  nota "Corpo em application/problem+json (RFC 7807), sem stack trace e sem detalhe interno."
  nota "detail cita o NOME do parametro, nunca o valor recebido: 400 nao ecoa entrada do cliente."
  nota "Mensagem de LOG nao traduz (Locale.ROOT sempre): log traduzido quebra grep, alerta e runbook."
}

cmd_idempotencia() {
  limpar_contas_demo
  BASE=$(agora_micros)
  T1=$BASE
  T0=$((BASE - 60000000))
  T2=$((BASE + 60000000))

  titulo "1/4 — snapshot novo: saldo 100.00"
  enviar "$(payload aaaaaaaa-0000-4000-8000-000000000001 APPROVED "$T1" "$DEMO_ACCOUNT" 100.00)"
  esperar_ingestao
  curl_api -s "$API/balances/$DEMO_ACCOUNT"; printf '\n'

  titulo "2/4 — DUPLICATA exata (at-least-once do SQS standard)"
  passo "reenviando a MESMA mensagem"
  enviar "$(payload aaaaaaaa-0000-4000-8000-000000000001 APPROVED "$T1" "$DEMO_ACCOUNT" 100.00)"
  esperar_ingestao
  curl_api -s "$API/balances/$DEMO_ACCOUNT"; printf '\n'
  nota "Nada mudou: nem o saldo, nem o updated_at. Contabilizada como not_applied."

  titulo "3/4 — FORA DE ORDEM: timestamp menor com saldo 999.99"
  passo "mensagem antiga tentando sobrescrever com um valor absurdo"
  enviar "$(payload aaaaaaaa-0000-4000-8000-000000000002 APPROVED "$T0" "$DEMO_ACCOUNT" 999.99)"
  esperar_ingestao
  curl_api -s "$API/balances/$DEMO_ACCOUNT"; printf '\n'
  nota "Saldo continua 100.00. O UPSERT condicional recusou: 999.99 NAO entrou no banco."

  titulo "4/4 — REJECTED com timestamp maior"
  passo "debito de 500.00 rejeitado; o payload traz o saldo VIGENTE (100.00)"
  enviar "$(payload aaaaaaaa-0000-4000-8000-000000000003 REJECTED "$T2" "$DEMO_ACCOUNT" 100.00)"
  esperar_ingestao
  curl_api -s "$API/balances/$DEMO_ACCOUNT"; printf '\n'
  nota "Saldo segue 100.00 e o updated_at AVANCOU: nao filtramos por status, e o snapshot mais"
  nota "recente e este. E o comportamento descrito no ADR-006."

  titulo "Contadores"
  curl_api -s "$CONSUMER/actuator/prometheus" | grep '^balance_ingestion_messages_total' || true
  nota "applied +2 (cenarios 1 e 4) e not_applied +2 (cenarios 2 e 3)."
}

cmd_poison() {
  limpar_contas_demo
  TS=$(agora_micros)

  titulo "POISON 1 — JSON malformado"
  enviar '{"transaction":{"id":'
  titulo "POISON 2 — moeda inexistente no ISO-4217 (XYZ)"
  enviar "$(payload bbbbbbbb-0000-4000-8000-000000000001 APPROVED "$TS" "$POISON_ACCOUNT" 10.00 XYZ)"
  titulo "ANOMALIA — moeda da transacao (USD) != moeda do saldo (BRL), saldo com 4 casas"
  enviar "$(payload cccccccc-0000-4000-8000-000000000001 APPROVED "$TS" "$ANOMALY_ACCOUNT" 42.4242 BRL USD)"
  esperar_ingestao 8

  titulo "Profundidade da DLQ"
  sqs get-queue-attributes --queue-url "$DLQ_URL" \
    --attribute-names ApproximateNumberOfMessages \
    --output text --query 'Attributes.ApproximateNumberOfMessages'

  titulo "Envelope na DLQ"
  sqs receive-message --queue-url "$DLQ_URL" --max-number-of-messages 2 \
    --output json --query 'Messages[].Body' || true
  nota "O envelope traz sourceMessageId, motivo, horario, contador de recebimentos e o CORPO ORIGINAL."
  nota "Receber deixa a mensagem invisivel por 60s; ela nao foi apagada."

  titulo "Conta do poison — NAO foi persistida"
  curl_api -s -o /dev/null -w '   HTTP %{http_code}\n' "$API/balances/$POISON_ACCOUNT"

  titulo "Conta da anomalia — FOI persistida, com a escala intacta"
  curl_api -s "$API/balances/$ANOMALY_ACCOUNT"; printf '\n'
  nota "42.4242 nao foi arredondado para 42.42. Descartar esse saldo congelaria a conta ate a"
  nota "proxima transacao dela — dano maior que aceitar o dado e registrar a anomalia (ADR-011)."

  titulo "Metricas (balance-consumer)"
  curl_api -s "$CONSUMER/actuator/prometheus" | grep -E '^balance_ingestion_(messages|anomalies)_total' || true
}

cmd_falha_banco() {
  ACCOUNT="${1:-$(conta_real)}"

  titulo "Antes: 200"
  curl_api -s -o /dev/null -w '   HTTP %{http_code}\n' "$API/balances/$ACCOUNT"

  titulo "Parando o PostgreSQL"
  docker compose stop postgres > /dev/null 2>&1
  sleep 3

  titulo "25 requisicoes com o banco fora (medindo o tempo)"
  INICIO=$(date +%s)
  i=0
  while [ "$i" -lt 25 ]; do
    printf '%s ' "$(curl_api -s -o /dev/null -w '%{http_code}' "$API/balances/$ACCOUNT")"
    i=$((i + 1))
  done
  printf '\n'
  DECORRIDO=$(( $(date +%s) - INICIO ))
  printf '   25 respostas em %ss\n' "$DECORRIDO"
  nota "Todas 503 — nunca 500, nunca timeout do cliente."
  nota "Sem circuit breaker (ADR-017): cada chamada TENTA e falha rapido, limitada pelo"
  nota "connection-timeout do Hikari. E o timeout que impede fila crescendo, nao o breaker."

  titulo "30 requisicoes CONCORRENTES sobre um pool de 20"
  passo "o teste que substitui \"o circuito abriu\": ninguem fica pendurado"
  INICIO=$(date +%s)
  i=0
  while [ "$i" -lt 30 ]; do
    curl_api -s -o /dev/null -w '%{http_code}\n' "$API/balances/$ACCOUNT" &
    i=$((i + 1))
  done
  wait
  printf '   30 concorrentes em %ss\n' "$(( $(date +%s) - INICIO ))"
  nota "Todas responderam 503; nenhuma pendurou e o pool nao esgotou."

  titulo "Corpo e header Retry-After"
  curl_api -si "$API/balances/$ACCOUNT" | grep -iE '^HTTP|^retry-after' || true
  curl_api -s "$API/balances/$ACCOUNT"; printf '\n'

  titulo "Liveness x Readiness"
  printf '   liveness : '; curl_api -s "$API/actuator/health/liveness"; printf '\n'
  printf '   readiness: HTTP '; curl_api -s -o /dev/null -w '%{http_code}\n' "$API/actuator/health/readiness"
  nota "Liveness NAO depende do banco: um blip do Postgres nao deve matar o processo."
  nota "Readiness inclui o banco: o pod sai do balanceador, mas continua vivo."

  titulo "Circuit breakers (somente o consumer tem)"
  circuitos

  titulo "Religando o PostgreSQL"
  docker compose start postgres > /dev/null 2>&1
  printf '   aguardando recuperacao'
  while [ "$(curl_api -s -o /dev/null -w '%{http_code}' "$API/balances/$ACCOUNT")" != "200" ]; do
    printf '.'
    sleep 2
  done
  printf ' OK\n'

  nota "Voltou a 200 na primeira conexao boa: sem breaker nao ha janela de half-open a esperar."

  titulo "Circuit breakers apos a recuperacao"
  circuitos
  printf '   readiness: HTTP '; curl_api -s -o /dev/null -w '%{http_code}\n' "$API/actuator/health/readiness"
  cmd_filas
  nota "A fila de ORIGEM ficou sem residuo: durante a queda nenhum lote foi confirmado e o"
  nota "reprocessamento e idempotente. A DLQ so tem o que o cenario 'poison' enviou de proposito."
}

cmd_kill_switch() {
  limpar_contas_demo
  titulo "Fila e contas antes"
  cmd_filas
  psql_ -At -c 'SELECT count(*) FROM account_balance' | tr -d '\r' | sed 's/^/   contas: /'

  titulo "Desligando a ingestao (INGESTION_ENABLED=false)"
  INGESTION_ENABLED=false docker compose up -d --force-recreate --no-deps balance-consumer > /dev/null 2>&1
  sleep 20
  passo "enviando 3 mensagens com a ingestao desligada"
  TS=$(agora_micros)
  enviar "$(payload dddddddd-0000-4000-8000-000000000001 APPROVED "$TS" 77777777-7777-4777-8777-777777777771 11.11)"
  enviar "$(payload dddddddd-0000-4000-8000-000000000002 APPROVED "$TS" 77777777-7777-4777-8777-777777777772 22.22)"
  enviar "$(payload dddddddd-0000-4000-8000-000000000003 APPROVED "$TS" 77777777-7777-4777-8777-777777777773 33.33)"
  sleep 8
  cmd_filas
  nota "As mensagens ficam RETIDAS na fila. A api-rest e outra aplicacao: continua no ar,"
  nota "servindo leitura, sem sequer reiniciar."
  curl_api -s -o /dev/null -w '   readiness: HTTP %{http_code}\n' "$API/actuator/health/readiness"

  titulo "Religando a ingestao"
  INGESTION_ENABLED=true docker compose up -d --force-recreate --no-deps balance-consumer > /dev/null 2>&1
  sleep 25
  cmd_filas
  passo "as 3 contas foram ingeridas sem perda:"
  curl_api -s "$API/balances/77777777-7777-4777-8777-777777777771"; printf '\n'
  curl_api -s "$API/balances/77777777-7777-4777-8777-777777777772"; printf '\n'
  curl_api -s "$API/balances/77777777-7777-4777-8777-777777777773"; printf '\n'
}

circuitos() {
  printf '   balance-consumer:\n'
  circuitos_de "$CONSUMER"
  printf '   balance-api: nao usa circuit breaker (ADR-017) — protecao por timeout em toda etapa\n'
}

circuitos_de() {
  curl_api -s "$1/actuator/health" | python3 -c "
import json, sys
try:
    detalhes = json.load(sys.stdin)['components']['circuitBreakers']['details']
except Exception:
    print('   (detalhes indisponiveis: show-details restrito fora do profile local)')
else:
    for nome, dados in detalhes.items():
        d = dados['details']
        print(f\"     {nome:14s} {d['state']:10s} falhas={d['failureRate']:>7s} recusadas={d['notPermittedCalls']}\")
" 2>/dev/null || echo "     (detalhes indisponiveis)"
}

cmd_metricas() {
  titulo "Ingestao (balance-consumer :8081)"
  curl_api -s "$CONSUMER/actuator/prometheus" | grep -E '^balance_ingestion_(messages|anomalies|clock_skew)' || true
  titulo "Latencias do consumer (janela rolante: leia durante ou logo apos a carga)"
  curl_api -s "$CONSUMER/actuator/prometheus" \
    | grep -E '^balance_(ingestion_batch|repository_upsert)_duration_seconds\{' || true
  titulo "Latencia da leitura (balance-api :8080)"
  curl_api -s "$API/actuator/prometheus" \
    | grep -E '^http_server_requests_seconds\{.*balances' || echo '   (faca uma consulta primeiro)'
  titulo "Circuitos"
  circuitos
  titulo "Pool JDBC das duas aplicacoes"
  printf '   api      : '; curl_api -s "$API/actuator/prometheus" | grep -E '^hikaricp_connections_active' || true
  printf '   consumer : '; curl_api -s "$CONSUMER/actuator/prometheus" | grep -E '^hikaricp_connections_active' || true
}

cmd_filas() {
  titulo "Filas (visiveis / em voo)"
  printf '   origem: '
  sqs get-queue-attributes --queue-url "$QUEUE_URL" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible \
    --output text --query 'Attributes.[ApproximateNumberOfMessages,ApproximateNumberOfMessagesNotVisible]' \
    | tr '\t' '/' || true
  printf '   dlq   : '
  sqs get-queue-attributes --queue-url "$DLQ_URL" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible \
    --output text --query 'Attributes.[ApproximateNumberOfMessages,ApproximateNumberOfMessagesNotVisible]' \
    | tr '\t' '/' || true
  nota "'visiveis = 0' nao basta: um lote em voo ainda esta sendo processado."
}

uso() {
  sed -n '2,${/^[^#]/q;p;}' "$0" | sed 's/^# \{0,1\}//'
}

case "${1:-}" in
  estado)        cmd_estado ;;
  saldo)         shift; cmd_saldo "$@" ;;
  erros)         cmd_erros ;;
  idempotencia)  cmd_idempotencia ;;
  poison)        cmd_poison ;;
  falha-banco)   shift; cmd_falha_banco "$@" ;;
  kill-switch)   cmd_kill_switch ;;
  metricas)      cmd_metricas ;;
  filas)         cmd_filas ;;
  *)             uso ;;
esac
