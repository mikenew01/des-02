package br.com.itau.balance.api.model;

import java.math.BigDecimal;
import java.util.UUID;

public record BalanceSearchCriteria(
        UUID accountId,
        UUID ownerId,
        String currency,
        BigDecimal minAmount,
        BigDecimal maxAmount,
        int page,
        int size) {
    public long offset() {
        return (long) page * size;
    }
}
