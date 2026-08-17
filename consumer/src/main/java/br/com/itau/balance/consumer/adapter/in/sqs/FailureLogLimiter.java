package br.com.itau.balance.consumer.adapter.in.sqs;

import java.time.Duration;
import java.util.function.LongSupplier;

/** Limita stack traces repetidos; todas as falhas continuam contabilizadas por métrica. */
final class FailureLogLimiter {
    private final long intervalNanos;
    private final LongSupplier ticker;
    private boolean logged;
    private long lastLogAt;
    private long suppressed;

    FailureLogLimiter(Duration interval) {
        this(interval, System::nanoTime);
    }

    FailureLogLimiter(Duration interval, LongSupplier ticker) {
        if (interval == null || interval.isNegative()) {
            throw new IllegalArgumentException("failureLogInterval nao pode ser negativo");
        }
        this.intervalNanos = interval.toNanos();
        this.ticker = ticker;
    }

    synchronized Decision onFailure() {
        long now = ticker.getAsLong();
        if (!logged || now - lastLogAt >= intervalNanos) {
            long suppressedSinceLastLog = suppressed;
            logged = true;
            lastLogAt = now;
            suppressed = 0;
            return new Decision(true, suppressedSinceLastLog);
        }
        suppressed++;
        return new Decision(false, 0);
    }

    record Decision(boolean shouldLog, long suppressedSinceLastLog) {
    }
}
