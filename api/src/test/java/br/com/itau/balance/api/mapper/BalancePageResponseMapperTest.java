package br.com.itau.balance.api.mapper;

import br.com.itau.balance.api.model.AccountBalanceDetails;
import br.com.itau.balance.api.model.AccountBalancePage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BalancePageResponseMapperTest {
    @Test
    void expoeTodosOsDadosEAMetainformacaoDaPagina() {
        var accountId = UUID.randomUUID();
        var ownerId = UUID.randomUUID();
        var transactionId = UUID.randomUUID();
        var details = new AccountBalanceDetails(
                accountId, ownerId, new BigDecimal("183.1200"), "BRL",
                Instant.parse("2021-10-22T01:05:39Z"), transactionId,
                1_751_641_364_589_998L, Instant.parse("2026-08-17T20:44:55Z"));

        var response = new BalancePageResponseMapper("America/Sao_Paulo")
                .toResponse(new AccountBalancePage(List.of(details), 1, 15, 31));

        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(accountId);
            assertThat(item.owner()).isEqualTo(ownerId);
            assertThat(item.balance().amount()).isEqualByComparingTo("183.1200");
            assertThat(item.accountCreatedAt()).isEqualTo("2021-10-22T01:05:39Z");
            assertThat(item.lastTransaction().id()).isEqualTo(transactionId);
            assertThat(item.lastTransaction().timestampMicros()).isEqualTo(1_751_641_364_589_998L);
            assertThat(item.updatedAt()).isEqualTo("2025-07-04T12:02:44.589998-03:00");
            assertThat(item.ingestedAt()).isEqualTo("2026-08-17T20:44:55Z");
        });
        assertThat(response.page().number()).isEqualTo(1);
        assertThat(response.page().totalPages()).isEqualTo(3);
        assertThat(response.page().first()).isFalse();
        assertThat(response.page().last()).isFalse();
    }

    @Test
    void aceitaDataDeCriacaoAusenteEPaginaVazia() {
        var response = new BalancePageResponseMapper("UTC")
                .toResponse(new AccountBalancePage(List.of(), 0, 15, 0));

        assertThat(response.items()).isEmpty();
        assertThat(response.page().totalPages()).isZero();
        assertThat(response.page().first()).isTrue();
        assertThat(response.page().last()).isTrue();
    }
}
