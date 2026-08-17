package br.com.itau.balance.consumer.domain;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;

public record Money(BigDecimal amount, Currency currency) {
    public Money {
        Objects.requireNonNull(amount, "amount nao pode ser nulo");
        Objects.requireNonNull(currency, "currency nao pode ser nula");
    }

    public static Money of(BigDecimal amount, String currencyCode) {
        Objects.requireNonNull(currencyCode, "currencyCode nao pode ser nulo");
        return new Money(amount, Currency.getInstance(currencyCode));
    }

    public String currencyCode() {
        return currency.getCurrencyCode();
    }

    public int scale() {
        return amount.scale();
    }

    public boolean hasUnusualScale() {
        int expected = currency.getDefaultFractionDigits();
        return expected >= 0 && amount.scale() > expected;
    }

    public boolean hasSameValueAs(Money other) {
        return other != null
                && currency.equals(other.currency)
                && amount.compareTo(other.amount) == 0;
    }
}
