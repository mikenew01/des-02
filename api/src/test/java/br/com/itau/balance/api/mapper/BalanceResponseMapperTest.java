package br.com.itau.balance.api.mapper;

import br.com.itau.balance.api.config.MessagesConfig;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.model.AccountBalance;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BalanceResponseMapperTest {
    private static final UUID ACCOUNT = UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975");
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");
    private static final UUID TRANSACTION = UUID.fromString("8e8ae808-b154-48b5-9f3e-553935cc4543");

    private static final Messages MESSAGES = new Messages(new MessagesConfig().messageSource());

    private final BalanceResponseMapper mapper = mapperFor("America/Sao_Paulo");

    private static BalanceResponseMapper mapperFor(String timezone) {
        return new BalanceResponseMapper(timezone, MESSAGES);
    }

    @Test
    @DisplayName("updated_at preserva microssegundos com 6 casas fixas")
    void formatsMicrosecondsWithFixedWidth() {
        assertThat(mapper.toResponse(balance(1_751_641_364_589_998L, "183.12")).updatedAt())
                .isEqualTo("2025-07-04T12:02:44.589998-03:00");
    }

    @Test
    @DisplayName("fracao zero sai como .000000, nunca sem fracao (o motivo de nao usar ISO_OFFSET_DATE_TIME)")
    void alwaysEmitsSixFractionDigits() {
        assertThat(mapper.toResponse(balance(1_751_641_364_000_000L, "183.12")).updatedAt())
                .isEqualTo("2025-07-04T12:02:44.000000-03:00");
    }

    @Test
    @DisplayName("um unico microssegundo continua visivel na resposta")
    void keepsSingleMicrosecond() {
        assertThat(mapper.toResponse(balance(1_751_641_364_000_001L, "1.00")).updatedAt())
                .isEqualTo("2025-07-04T12:02:44.000001-03:00");
        assertThat(mapper.toResponse(balance(1_751_641_364_999_999L, "1.00")).updatedAt())
                .isEqualTo("2025-07-04T12:02:44.999999-03:00");
    }

    @Test
    @DisplayName("a zona vem de configuracao, nao de offset fixo; UTC sai com Z")
    void honoursConfiguredZone() {
        var utc = mapperFor("UTC");
        var lisbon = mapperFor("Europe/Lisbon");

        assertThat(utc.toResponse(balance(1_751_641_364_589_998L, "183.12")).updatedAt())
                .isEqualTo("2025-07-04T15:02:44.589998Z");
        assertThat(lisbon.toResponse(balance(1_751_641_364_589_998L, "183.12")).updatedAt())
                .isEqualTo("2025-07-04T16:02:44.589998+01:00");
        assertThat(utc.responseZone()).hasToString("UTC");
    }

    @Test
    @DisplayName("amount e Number JSON, sem notacao cientifica e sem arredondamento")
    void serializesAmountAsPlainNumber() throws Exception {
        var objectMapper = new ObjectMapper().enable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);

        assertThat(objectMapper.writeValueAsString(mapper.toResponse(balance(1_751_641_364_589_998L, "183.12"))))
                .contains("\"amount\":183.12");

        assertThat(objectMapper.writeValueAsString(mapper.toResponse(balance(1_751_641_364_589_998L, "1E+2"))))
                .contains("\"amount\":100");
        assertThat(objectMapper.writeValueAsString(mapper.toResponse(balance(1_751_641_364_589_998L, "0.00"))))
                .contains("\"amount\":0.00");

        assertThat(objectMapper.writeValueAsString(mapper.toResponse(balance(1_751_641_364_589_998L, "183.123456"))))
                .contains("\"amount\":183.123456");
    }

    @Test
    @DisplayName("nomes de campo do contrato: id, owner, balance{amount,currency}, updated_at")
    void usesContractFieldNames() throws Exception {
        var json = new ObjectMapper().writeValueAsString(mapper.toResponse(balance(1_751_641_364_589_998L, "183.12")));

        assertThat(json).contains("\"id\":\"5b19c8b6-0cc4-4c72-a989-0c2ee15fa975\"");
        assertThat(json).contains("\"owner\":\"315e3cfe-f4af-4cd2-b298-a449e614349a\"");
        assertThat(json).contains("\"currency\":\"BRL\"");
        assertThat(json).contains("\"updated_at\":");
        assertThat(json).doesNotContain("updatedAt");
    }

    @Test
    @DisplayName("timestamp em MICROSSEGUNDOS, nao millis: tratar como millis jogaria a data para o ano 57.000")
    void convertsMicrosNotMillis() {
        var balance = balance(1_751_641_364_589_998L, "1.00");

        assertThat(balance.lastTransactionInstant().getEpochSecond()).isEqualTo(1_751_641_364L);
        assertThat(balance.lastTransactionInstant().getNano()).isEqualTo(589_998_000);
    }

    private static AccountBalance balance(long timestampMicros, String amount) {
        return new AccountBalance(ACCOUNT, OWNER, new BigDecimal(amount), "BRL", null,
                TRANSACTION, timestampMicros);
    }
}
