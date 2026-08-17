package br.com.itau.balance.consumer.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountBalanceTest {
    private static final UUID ACCOUNT = UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975");
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");
    private static final UUID TRANSACTION = UUID.fromString("8e8ae808-b154-48b5-9f3e-553935cc4543");

    @Test
    @DisplayName("timestamp e epoch em MICROSSEGUNDOS, nao millis (armadilha 2)")
    void convertsMicrosNotMillis() {
        long micros = 1_751_641_364_589_998L;
        Instant instant = AccountBalance.microsToInstant(micros);

        assertThat(instant.getEpochSecond()).isEqualTo(1_751_641_364L);
        assertThat(instant.getNano()).isEqualTo(589_998_000);

        assertThat(instant).isBefore(Instant.parse("2100-01-01T00:00:00Z"));
    }

    @Test
    @DisplayName("microssegundos nao nulos sao preservados (C17)")
    void preservesMicrosecondPrecision() {
        assertThat(AccountBalance.microsToInstant(1_000_000_000_000_001L).getNano()).isEqualTo(1_000);
        assertThat(AccountBalance.microsToInstant(1_000_000_000_999_999L).getNano()).isEqualTo(999_999_000);

        assertThat(AccountBalance.microsToInstant(1_000_000_000_000_000L).getNano()).isZero();
    }

    @Test
    void exposesTransactionInstant() {
        AccountBalance balance = snapshot(1_751_641_364_589_998L);
        assertThat(balance.lastTransactionInstant())
                .isEqualTo(AccountBalance.microsToInstant(1_751_641_364_589_998L));
    }

    @Test
    @DisplayName("timestamp nao positivo e invariante violada (a borda ja transformou isso em poison)")
    void rejectsNonPositiveTimestamp() {
        assertThatThrownBy(() -> snapshot(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> snapshot(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsMissingIdentifiers() {
        Money money = Money.of(new BigDecimal("1.00"), "BRL");
        assertThatThrownBy(() -> new AccountBalance(null, OWNER, money, null, TRANSACTION, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AccountBalance(ACCOUNT, null, money, null, TRANSACTION, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AccountBalance(ACCOUNT, OWNER, null, null, TRANSACTION, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AccountBalance(ACCOUNT, OWNER, money, null, null, 1))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("accountCreatedAt nulo e valido: metadado opcional e tolerante (ADR-011)")
    void allowsNullAccountCreatedAt() {
        assertThat(snapshot(1).accountCreatedAt()).isNull();
    }

    private static AccountBalance snapshot(long timestampMicros) {
        return new AccountBalance(ACCOUNT, OWNER, Money.of(new BigDecimal("183.12"), "BRL"),
                null, TRANSACTION, timestampMicros);
    }
}
