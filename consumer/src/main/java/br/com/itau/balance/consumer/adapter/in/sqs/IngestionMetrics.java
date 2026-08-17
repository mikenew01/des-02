package br.com.itau.balance.consumer.adapter.in.sqs;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

public class IngestionMetrics {
    public enum Anomaly {
        TRANSACTION_CURRENCY_MISMATCH("transaction_currency_mismatch"),
        INVALID_TRANSACTION_AMOUNT("invalid_transaction_amount"),
        UNKNOWN_TRANSACTION_ENUM("unknown_transaction_enum"),
        UNKNOWN_ACCOUNT_STATUS("unknown_account_status"),
        INVALID_CREATED_AT("invalid_created_at"),
        UNUSUAL_SCALE("unusual_scale");

        private final String kind;

        Anomaly(String kind) {
            this.kind = kind;
        }

        public String kind() {
            return kind;
        }
    }

    private final MeterRegistry registry;
    private final Clock clock;
    private final Timer batchDuration;
    private final DistributionSummary lagSeconds;
    private final Counter clockSkew;

    public IngestionMetrics(MeterRegistry registry, Clock clock) {
        this.registry = registry;
        this.clock = clock;
        this.batchDuration = Timer.builder("balance_ingestion_batch_duration_seconds")
                .description("Duracao do processamento de um lote da fila")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        this.lagSeconds = DistributionSummary.builder("balance_ingestion_lag_seconds")
                .description("now - transaction.timestamp no momento da ingestao")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
        this.clockSkew = Counter.builder("balance_ingestion_clock_skew")
                .description("Transacoes com timestamp no futuro em relacao ao relogio local")
                .register(registry);
    }

    public void countMessages(String result, int amount) {
        if (amount <= 0) {
            return;
        }
        Counter.builder("balance_ingestion_messages")
                .description("Mensagens processadas por resultado")
                .tag("result", result)
                .register(registry)
                .increment(amount);
    }

    public void countAnomaly(Anomaly anomaly) {
        Counter.builder("balance_ingestion_anomalies")
                .description("Snapshots aceitos com anomalia semantica (ADR-011); nao indica perda de dado")
                .tag("kind", anomaly.kind())
                .register(registry)
                .increment();
    }

    public void recordBatchDuration(long nanos) {
        batchDuration.record(nanos, TimeUnit.NANOSECONDS);
    }

    public void recordLag(Instant transactionInstant) {
        double seconds = (clock.millis() - transactionInstant.toEpochMilli()) / 1000.0;
        if (seconds < 0) {
            clockSkew.increment();
            return;
        }
        lagSeconds.record(seconds);
    }
}
