package br.com.itau.balance.api.mapper;

import br.com.itau.balance.api.dto.BalanceResponse;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.model.AccountBalance;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;

@Component
@Slf4j
public final class BalanceResponseMapper {
    static final DateTimeFormatter ISO_MICROS = new DateTimeFormatterBuilder()
            .appendPattern("uuuu-MM-dd'T'HH:mm:ss")
            .appendFraction(ChronoField.NANO_OF_SECOND, 6, 6, true)
            .appendOffset("+HH:MM", "Z")
            .toFormatter(Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private final ZoneId responseZone;

    public BalanceResponseMapper(@Value("${app.api.timezone:America/Sao_Paulo}") String timezone,
                                 Messages messages) {
        this.responseZone = ZoneId.of(timezone);
        log.info(messages.forLog("log.query.timezone", responseZone));
    }

    public BalanceResponse toResponse(AccountBalance balance) {
        var updatedAt = balance.lastTransactionInstant().atZone(responseZone).toOffsetDateTime();
        return new BalanceResponse(
                balance.accountId(),
                balance.ownerId(),
                new BalanceResponse.Balance(balance.amount(), balance.currency()),
                ISO_MICROS.format(updatedAt));
    }

    ZoneId responseZone() {
        return responseZone;
    }
}
