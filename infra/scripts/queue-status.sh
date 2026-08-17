#!/bin/sh
set -eu

cd "$(dirname "$0")/../.."

QUEUE="${QUEUE_NAME:-transacoes-financeiras-processadas}"
DLQ="${DLQ_NAME:-${QUEUE}-dlq}"

attrs() {
  docker compose exec -T localstack \
    aws --endpoint-url=http://localhost:4566 --region sa-east-1 sqs get-queue-attributes \
    --queue-url "http://localhost:4566/000000000000/$1" \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible \
    --output text --query 'Attributes.[ApproximateNumberOfMessages,ApproximateNumberOfMessagesNotVisible]' 2>/dev/null | tr '\t' ' '
}

echo "== filas =="
printf 'origem  %-45s visiveis/in-flight: %s\n' "$QUEUE" "$(attrs "$QUEUE")"
printf 'dlq     %-45s visiveis/in-flight: %s\n' "$DLQ" "$(attrs "$DLQ")"

echo
echo "== estado persistido =="
docker compose exec -T postgres psql -U balance -d balance -c \
  'SELECT count(*) AS contas, min(ingested_at) AS primeira, max(ingested_at) AS ultima FROM account_balance'

echo "== metricas de ingestao (balance-consumer) =="
docker compose --profile tools run --rm curl -s http://balance-consumer:8081/actuator/prometheus \
  2>/dev/null | grep -E '^balance_ingestion_(messages|anomalies)' || echo '(consumer ainda nao expos metricas)'
