#!/bin/sh
set -eu

ENDPOINT="${LOCALSTACK_ENDPOINT:-http://localstack:4566}"
REGION="${AWS_DEFAULT_REGION:-sa-east-1}"
QUEUE="${QUEUE_NAME:-transacoes-financeiras-processadas}"
DLQ="${DLQ_NAME:-${QUEUE}-dlq}"

SOURCE_RETENTION="${SOURCE_RETENTION_SECONDS:-1209600}"
DLQ_RETENTION="${DLQ_RETENTION_SECONDS:-1209600}"
VISIBILITY_TIMEOUT="${VISIBILITY_TIMEOUT_SECONDS:-60}"
LONG_POLLING="${RECEIVE_WAIT_SECONDS:-20}"

aws_sqs() {
  aws --endpoint-url="$ENDPOINT" --region "$REGION" sqs "$@"
}

echo "[init-sqs] aguardando o SQS do LocalStack em $ENDPOINT"
until aws_sqs list-queues >/dev/null 2>&1; do
  sleep 1
done

echo "[init-sqs] criando DLQ $DLQ"
DLQ_URL=$(aws_sqs create-queue --queue-name "$DLQ" --output text --query 'QueueUrl')
aws_sqs set-queue-attributes --queue-url "$DLQ_URL" \
  --attributes "MessageRetentionPeriod=$DLQ_RETENTION"

echo "[init-sqs] criando fila $QUEUE sem redrive nativo"
QUEUE_URL=$(aws_sqs create-queue --queue-name "$QUEUE" --output text --query 'QueueUrl')
aws_sqs set-queue-attributes --queue-url "$QUEUE_URL" --attributes "$(cat <<JSON
{
  "MessageRetentionPeriod": "$SOURCE_RETENTION",
  "VisibilityTimeout": "$VISIBILITY_TIMEOUT",
  "ReceiveMessageWaitTimeSeconds": "$LONG_POLLING",
  "RedrivePolicy": ""
}
JSON
)"

echo "[init-sqs] atributos da fila de origem:"
aws_sqs get-queue-attributes --queue-url "$QUEUE_URL" --attribute-names All \
  --output json --query 'Attributes.{Visibility:VisibilityTimeout,LongPolling:ReceiveMessageWaitTimeSeconds,Retention:MessageRetentionPeriod,Redrive:RedrivePolicy}'
echo "[init-sqs] atributos da DLQ:"
aws_sqs get-queue-attributes --queue-url "$DLQ_URL" --attribute-names All \
  --output json --query 'Attributes.{Retention:MessageRetentionPeriod,Arn:QueueArn}'

echo "[init-sqs] concluido"
