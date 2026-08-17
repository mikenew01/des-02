package br.com.itau.balance.api.mapper;

import br.com.itau.balance.api.dto.BalancePageResponse;
import br.com.itau.balance.api.model.AccountBalanceDetails;
import br.com.itau.balance.api.model.AccountBalancePage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Component
public final class BalancePageResponseMapper {
    private static final DateTimeFormatter ISO_INSTANT = DateTimeFormatter.ISO_INSTANT;

    private final ZoneId responseZone;

    public BalancePageResponseMapper(@Value("${app.api.timezone:America/Sao_Paulo}") String timezone) {
        this.responseZone = ZoneId.of(timezone);
    }

    public BalancePageResponse toResponse(AccountBalancePage result) {
        var items = result.content().stream().map(this::toItem).toList();
        return new BalancePageResponse(items, new BalancePageResponse.Page(
                result.number(), result.size(), result.totalElements(), result.totalPages(),
                result.first(), result.last()));
    }

    private BalancePageResponse.Item toItem(AccountBalanceDetails balance) {
        var occurredAt = formatTransactionInstant(balance.lastTransactionInstant());
        return new BalancePageResponse.Item(
                balance.accountId(),
                balance.ownerId(),
                new BalancePageResponse.Balance(balance.amount(), balance.currency()),
                formatOptionalInstant(balance.accountCreatedAt()),
                new BalancePageResponse.Transaction(
                        balance.lastTransactionId(), balance.lastTransactionTimestamp(), occurredAt),
                ISO_INSTANT.format(balance.ingestedAt()),
                occurredAt);
    }

    private String formatTransactionInstant(Instant instant) {
        return BalanceResponseMapper.ISO_MICROS.format(instant.atZone(responseZone).toOffsetDateTime());
    }

    private static String formatOptionalInstant(Instant instant) {
        return instant == null ? null : ISO_INSTANT.format(instant);
    }
}
