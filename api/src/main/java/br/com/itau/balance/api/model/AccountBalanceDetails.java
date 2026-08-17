package br.com.itau.balance.api.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountBalanceDetails(
        UUID accountId,
        UUID ownerId,
        BigDecimal amount,
        String currency,
        Instant accountCreatedAt,
        UUID lastTransactionId,
        long lastTransactionTimestamp,
        Instant ingestedAt) {
    public Instant lastTransactionInstant() {
        return Instant.ofEpochSecond(
                Math.floorDiv(lastTransactionTimestamp, 1_000_000L),
                Math.floorMod(lastTransactionTimestamp, 1_000_000L) * 1_000L);
    }
}
