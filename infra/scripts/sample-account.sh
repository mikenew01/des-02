#!/bin/sh
set -eu

cd "$(dirname "$0")/../.."

ACCOUNT_ID=$(docker compose exec -T postgres \
  psql -U balance -d balance -At -c \
  'SELECT account_id FROM account_balance ORDER BY ingested_at DESC LIMIT 1' | tr -d '\r')

if [ -z "$ACCOUNT_ID" ]; then
  echo "Nenhuma conta ingerida ainda." >&2
  echo "Suba a stack com 'docker compose up --build' e aguarde 'message-generator ... exited with code 0'." >&2
  echo "Quem grava e o balance-consumer; a api-rest apenas le." >&2
  exit 1
fi

echo "$ACCOUNT_ID"

if [ "${1:-}" = "--consultar" ]; then
  echo "--- GET /balances/$ACCOUNT_ID"
  docker compose --profile tools run --rm curl "http://balance-api:8080/balances/$ACCOUNT_ID"
fi
