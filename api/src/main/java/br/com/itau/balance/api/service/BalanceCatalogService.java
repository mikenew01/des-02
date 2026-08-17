package br.com.itau.balance.api.service;

import br.com.itau.balance.api.exception.InvalidQueryException;
import br.com.itau.balance.api.model.AccountBalancePage;
import br.com.itau.balance.api.model.BalanceSearchCriteria;
import br.com.itau.balance.api.repository.BalanceCatalogReader;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

@Service
public final class BalanceCatalogService {
    public static final int MIN_PAGE_SIZE = 15;
    public static final int MAX_PAGE_SIZE = 100;

    private final BalanceCatalogReader balanceCatalogReader;

    public BalanceCatalogService(BalanceCatalogReader balanceCatalogReader) {
        this.balanceCatalogReader = balanceCatalogReader;
    }

    public AccountBalancePage search(UUID accountId, UUID ownerId, String currency,
                                     BigDecimal minAmount, BigDecimal maxAmount,
                                     int page, int size) {
        validate(page, size, minAmount, maxAmount);
        var normalizedCurrency = normalizeCurrency(currency);
        return balanceCatalogReader.search(new BalanceSearchCriteria(
                accountId, ownerId, normalizedCurrency, minAmount, maxAmount, page, size));
    }

    private static void validate(int page, int size, BigDecimal minAmount, BigDecimal maxAmount) {
        if (page < 0) {
            throw new InvalidQueryException("O parametro 'page' deve ser maior ou igual a zero");
        }
        if (size < MIN_PAGE_SIZE || size > MAX_PAGE_SIZE) {
            throw new InvalidQueryException("O parametro 'size' deve estar entre 15 e 100");
        }
        if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
            throw new InvalidQueryException("O saldo minimo nao pode ser maior que o saldo maximo");
        }
    }

    private static String normalizeCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return null;
        }
        var normalized = currency.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new InvalidQueryException("O parametro 'currency' deve ter tres letras");
        }
        return normalized;
    }
}
