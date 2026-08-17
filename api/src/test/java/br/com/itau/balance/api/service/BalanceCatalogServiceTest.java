package br.com.itau.balance.api.service;

import br.com.itau.balance.api.exception.InvalidQueryException;
import br.com.itau.balance.api.model.AccountBalancePage;
import br.com.itau.balance.api.model.BalanceSearchCriteria;
import br.com.itau.balance.api.repository.BalanceCatalogReader;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BalanceCatalogServiceTest {
    private final AtomicReference<BalanceSearchCriteria> captured = new AtomicReference<>();
    private final AccountBalancePage page = new AccountBalancePage(List.of(), 0, 15, 0);
    private final BalanceCatalogReader reader = criteria -> {
        captured.set(criteria);
        return page;
    };
    private final BalanceCatalogService service = new BalanceCatalogService(reader);

    @Test
    void normalizaFiltrosEDelegaPaginacao() {
        var accountId = UUID.randomUUID();
        var ownerId = UUID.randomUUID();

        assertThat(service.search(accountId, ownerId, " brl ",
                new BigDecimal("10.00"), new BigDecimal("20.00"), 2, 30)).isSameAs(page);

        assertThat(captured.get()).isEqualTo(new BalanceSearchCriteria(
                accountId, ownerId, "BRL", new BigDecimal("10.00"),
                new BigDecimal("20.00"), 2, 30));
        assertThat(captured.get().offset()).isEqualTo(60);
    }

    @Test
    void moedaVaziaNaoCriaFiltro() {
        service.search(null, null, "  ", null, null, 0, 15);
        assertThat(captured.get().currency()).isNull();
    }

    @Test
    void rejeitaPaginaNegativa() {
        assertThatThrownBy(() -> service.search(null, null, null, null, null, -1, 15))
                .isInstanceOf(InvalidQueryException.class)
                .hasMessageContaining("400 BAD_REQUEST");
    }

    @Test
    void rejeitaTamanhoForaDoIntervalo() {
        assertThatThrownBy(() -> service.search(null, null, null, null, null, 0, 14))
                .isInstanceOf(InvalidQueryException.class);
        assertThatThrownBy(() -> service.search(null, null, null, null, null, 0, 101))
                .isInstanceOf(InvalidQueryException.class);
    }

    @Test
    void rejeitaFaixaInvertida() {
        assertThatThrownBy(() -> service.search(null, null, null,
                new BigDecimal("20"), new BigDecimal("10"), 0, 15))
                .isInstanceOf(InvalidQueryException.class);
    }

    @Test
    void rejeitaMoedaForaDoFormatoIso() {
        assertThatThrownBy(() -> service.search(null, null, "REAL", null, null, 0, 15))
                .isInstanceOf(InvalidQueryException.class);
    }
}
