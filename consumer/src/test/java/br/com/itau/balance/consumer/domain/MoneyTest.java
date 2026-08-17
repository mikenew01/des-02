package br.com.itau.balance.consumer.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {
    @Test
    @DisplayName("aceita qualquer codigo ISO-4217 valido, nao apenas BRL (C12)")
    void acceptsAnyValidIso4217Code() {
        assertThat(Money.of(new BigDecimal("183.12"), "BRL").currencyCode()).isEqualTo("BRL");
        assertThat(Money.of(new BigDecimal("10.00"), "USD").currencyCode()).isEqualTo("USD");
        assertThat(Money.of(new BigDecimal("1000"), "JPY").currencyCode()).isEqualTo("JPY");
    }

    @ParameterizedTest
    @DisplayName("codigo fora do ISO-4217 e rejeitado pelo dominio (vira poison na borda)")
    @ValueSource(strings = {"XYZ", "brl", "BR", "BRLL", "123", ""})
    void rejectsInvalidCurrencyCode(String invalidCode) {
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, invalidCode))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("nunca arredonda: a escala recebida e preservada exatamente (C09, C22)")
    void preservesReceivedScaleExactly() {
        assertThat(Money.of(new BigDecimal("183.12"), "BRL").amount()).hasToString("183.12");
        assertThat(Money.of(new BigDecimal("183.123456789"), "BRL").amount()).hasToString("183.123456789");
        assertThat(Money.of(new BigDecimal("0.00"), "BRL").amount()).hasToString("0.00");
        assertThat(Money.of(new BigDecimal("0"), "BRL").amount()).hasToString("0");
    }

    @Test
    @DisplayName("escala acima do padrao da moeda e anomalia observavel, nao erro")
    void flagsUnusualScaleWithoutChangingValue() {
        Money unusual = Money.of(new BigDecimal("10.123456"), "BRL");
        assertThat(unusual.hasUnusualScale()).isTrue();
        assertThat(unusual.scale()).isEqualTo(6);
        assertThat(unusual.amount()).isEqualByComparingTo("10.123456");

        assertThat(Money.of(new BigDecimal("10.12"), "BRL").hasUnusualScale()).isFalse();
        assertThat(Money.of(new BigDecimal("10.1"), "BRL").hasUnusualScale()).isFalse();

        assertThat(Money.of(new BigDecimal("10.1"), "JPY").hasUnusualScale()).isTrue();
    }

    @Test
    @DisplayName("igualdade do record e sensivel a escala; hasSameValueAs compara valor numerico")
    void equalityIsScaleSensitiveButValueComparisonIsAvailable() {
        Money twoDecimals = Money.of(new BigDecimal("10.50"), "BRL");
        Money oneDecimal = Money.of(new BigDecimal("10.5"), "BRL");

        assertThat(twoDecimals).isNotEqualTo(oneDecimal);
        assertThat(twoDecimals.hasSameValueAs(oneDecimal)).isTrue();
        assertThat(twoDecimals.hasSameValueAs(Money.of(new BigDecimal("10.50"), "USD"))).isFalse();
        assertThat(twoDecimals.hasSameValueAs(null)).isFalse();
    }

    @Test
    @DisplayName("round-trip preserva o valor numerico")
    void roundTripKeepsNumericValue() {
        BigDecimal original = new BigDecimal("99999999.999999");
        Money money = new Money(original, Currency.getInstance("BRL"));
        BigDecimal roundTripped = new BigDecimal(money.amount().toPlainString());
        assertThat(roundTripped).isEqualByComparingTo(original);
    }

    @Test
    void rejectsNulls() {
        assertThatThrownBy(() -> new Money(null, Currency.getInstance("BRL")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Money(BigDecimal.ONE, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, null))
                .isInstanceOf(NullPointerException.class);
    }
}
