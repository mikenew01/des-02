package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.Money;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Slf4j
public class TransactionMessageMapper {
    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private static final Set<String> KNOWN_TRANSACTION_TYPES = Set.of("CREDIT", "DEBIT");
    private static final Set<String> KNOWN_TRANSACTION_STATUSES = Set.of("APPROVED", "REJECTED");
    private static final Set<String> KNOWN_ACCOUNT_STATUSES = Set.of("ENABLED");

    private static final long CREATED_AT_MIN_EPOCH_SECONDS = 86_400L;
    private static final long CREATED_AT_MAX_EPOCH_SECONDS = 4_102_444_800L;

    private final ObjectMapper objectMapper;
    private final IngestionMetrics metrics;

    public TransactionMessageMapper(ObjectMapper objectMapper, IngestionMetrics metrics) {
        this.objectMapper = objectMapper;
        this.metrics = metrics;
    }

    public IngestionCandidate toCandidate(String sourceMessageId, String body, int receiveCount) {
        TransactionMessage message;
        try {
            message = objectMapper.readValue(body, TransactionMessage.class);
        } catch (Exception parseFailure) {
            return poison(sourceMessageId, body, receiveCount, "malformed_json", parseFailure.getMessage());
        }

        if (message == null || message.transaction() == null || message.account() == null
                || message.account().balance() == null) {
            return poison(sourceMessageId, body, receiveCount, "missing_required_object",
                    "transaction, account ou account.balance ausente");
        }

        TransactionMessage.Transaction transaction = message.transaction();
        TransactionMessage.Account account = message.account();
        TransactionMessage.Balance balance = account.balance();

        UUID accountId = canonicalUuid(account.id());
        if (accountId == null) {
            return poison(sourceMessageId, body, receiveCount, "invalid_account_id", String.valueOf(account.id()));
        }
        UUID ownerId = canonicalUuid(account.owner());
        if (ownerId == null) {
            return poison(sourceMessageId, body, receiveCount, "invalid_owner_id", String.valueOf(account.owner()));
        }
        UUID transactionId = canonicalUuid(transaction.id());
        if (transactionId == null) {
            return poison(sourceMessageId, body, receiveCount, "invalid_transaction_id", String.valueOf(transaction.id()));
        }
        if (transaction.timestamp() == null || transaction.timestamp() <= 0) {
            return poison(sourceMessageId, body, receiveCount, "invalid_transaction_timestamp",
                    String.valueOf(transaction.timestamp()));
        }
        if (balance.amount() == null) {
            return poison(sourceMessageId, body, receiveCount, "missing_balance_amount", "account.balance.amount");
        }

        Money money;
        try {
            money = Money.of(balance.amount(), balance.currency());
        } catch (RuntimeException invalidCurrency) {
            return poison(sourceMessageId, body, receiveCount, "invalid_balance_currency",
                    String.valueOf(balance.currency()));
        }

        Instant transactionInstant = AccountBalance.microsToInstant(transaction.timestamp());
        Instant accountCreatedAt = parseCreatedAtTolerantly(account.createdAt(), transactionInstant, accountId);

        recordAnomalies(transaction, account, money, accountId);
        metrics.recordLag(transactionInstant);

        AccountBalance snapshot = new AccountBalance(
                accountId, ownerId, money, accountCreatedAt, transactionId, transaction.timestamp());
        return new IngestionCandidate.Valid(sourceMessageId, snapshot);
    }

    private Instant parseCreatedAtTolerantly(String rawCreatedAt, Instant transactionInstant, UUID accountId) {
        if (rawCreatedAt == null || rawCreatedAt.isBlank()) {
            anomaly(IngestionMetrics.Anomaly.INVALID_CREATED_AT, accountId, "created_at ausente");
            return null;
        }
        try {
            long epochSeconds = Long.parseLong(rawCreatedAt.trim());
            if (epochSeconds < CREATED_AT_MIN_EPOCH_SECONDS || epochSeconds > CREATED_AT_MAX_EPOCH_SECONDS) {
                anomaly(IngestionMetrics.Anomaly.INVALID_CREATED_AT, accountId,
                        "created_at fora do intervalo plausivel");
                return null;
            }
            Instant createdAt = Instant.ofEpochSecond(epochSeconds);
            if (createdAt.isAfter(transactionInstant)) {
                anomaly(IngestionMetrics.Anomaly.INVALID_CREATED_AT, accountId,
                        "created_at posterior a transacao");
                return null;
            }
            return createdAt;
        } catch (RuntimeException notNumeric) {
            anomaly(IngestionMetrics.Anomaly.INVALID_CREATED_AT, accountId, "created_at nao numerico");
            return null;
        }
    }

    private void recordAnomalies(TransactionMessage.Transaction transaction,
                                 TransactionMessage.Account account,
                                 Money money,
                                 UUID accountId) {
        if (transaction.currency() != null && !transaction.currency().equals(money.currencyCode())) {
            anomaly(IngestionMetrics.Anomaly.TRANSACTION_CURRENCY_MISMATCH, accountId,
                    "moeda da transacao diferente da moeda do saldo");
        }
        BigDecimal transactionAmount = transaction.amount();
        if (transactionAmount == null || transactionAmount.signum() < 0) {
            anomaly(IngestionMetrics.Anomaly.INVALID_TRANSACTION_AMOUNT, accountId,
                    "transaction.amount ausente ou negativo");
        }
        if (!KNOWN_TRANSACTION_TYPES.contains(String.valueOf(transaction.type()))
                || !KNOWN_TRANSACTION_STATUSES.contains(String.valueOf(transaction.status()))) {
            anomaly(IngestionMetrics.Anomaly.UNKNOWN_TRANSACTION_ENUM, accountId,
                    "transaction.type/status fora do enum conhecido");
        }
        if (!KNOWN_ACCOUNT_STATUSES.contains(String.valueOf(account.status()))) {
            anomaly(IngestionMetrics.Anomaly.UNKNOWN_ACCOUNT_STATUS, accountId,
                    "account.status ausente ou desconhecido");
        }
        if (money.hasUnusualScale()) {
            anomaly(IngestionMetrics.Anomaly.UNUSUAL_SCALE, accountId,
                    "escala do saldo acima do padrao da moeda: " + money.scale());
        }
    }

    private void anomaly(IngestionMetrics.Anomaly kind, UUID accountId, String detail) {
        metrics.countAnomaly(kind);
        log.warn("Anomalia semantica aceita. kind={} accountId={} detail={}", kind.kind(), accountId, detail);
    }

    private IngestionCandidate poison(String sourceMessageId, String body, int receiveCount,
                                      String reason, String detail) {
        log.warn("Mensagem poison. messageId={} reason={} detail={}", sourceMessageId, reason, detail);
        return new IngestionCandidate.Poison(sourceMessageId, body, reason, receiveCount);
    }

    private static UUID canonicalUuid(String raw) {
        if (raw == null || !CANONICAL_UUID.matcher(raw).matches()) {
            return null;
        }
        return UUID.fromString(raw);
    }
}
