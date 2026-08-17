package br.com.itau.balance.consumer.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AccountBalance(
        UUID accountId,
        UUID ownerId,
        Money balance,
        Instant accountCreatedAt,
        UUID lastTransactionId,
        long lastTransactionTimestamp
) {
    public AccountBalance {
        Objects.requireNonNull(accountId, "accountId nao pode ser nulo");
        Objects.requireNonNull(ownerId, "ownerId nao pode ser nulo");
        Objects.requireNonNull(balance, "balance nao pode ser nulo");
        Objects.requireNonNull(lastTransactionId, "lastTransactionId nao pode ser nulo");
        if (lastTransactionTimestamp <= 0) {
            throw new IllegalArgumentException(
                    "lastTransactionTimestamp deve ser positivo (epoch micros): " + lastTransactionTimestamp);
        }
    }

    public Instant lastTransactionInstant() {
        return microsToInstant(lastTransactionTimestamp);
    }

    public static Instant microsToInstant(long epochMicros) {
        return Instant.ofEpochSecond(
                Math.floorDiv(epochMicros, 1_000_000L),
                Math.floorMod(epochMicros, 1_000_000L) * 1_000L);
    }
}
