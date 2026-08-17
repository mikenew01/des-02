package br.com.itau.balance.api.service;

import br.com.itau.balance.api.exception.AccountNotFoundException;
import br.com.itau.balance.api.exception.DependencyUnavailableException;
import br.com.itau.balance.api.exception.ProblemType;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.model.AccountBalance;
import br.com.itau.balance.api.repository.BalanceReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BalanceServiceTest {
    private static final UUID ACCOUNT = UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975");
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");

    @Mock
    private BalanceReader balanceReader;

    @Mock
    private Messages messages;

    private BalanceService service;

    private BalanceService service() {
        if (service == null) {
            service = new BalanceService(balanceReader, messages);
        }
        return service;
    }

    @Test
    void retornaSaldoPersistido() {
        var stored = balance("183.12");
        given(balanceReader.findByAccountId(ACCOUNT)).willReturn(Optional.of(stored));

        assertThat(service().findBalance(ACCOUNT)).isEqualTo(stored);
    }

    @Test
    @DisplayName("conta inexistente vira AccountNotFoundException, que o Spring rende como 404")
    void contaInexistenteFalha() {
        given(balanceReader.findByAccountId(ACCOUNT)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service().findBalance(ACCOUNT))
                .isInstanceOf(AccountNotFoundException.class)
                .extracting(exception -> ((AccountNotFoundException) exception).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("a excecao carrega o tipo do problema e as chaves i18n, nao texto literal")
    void excecaoCarregaCatalogoDeProblema() {
        given(balanceReader.findByAccountId(any())).willReturn(Optional.empty());

        assertThatThrownBy(() -> service().findBalance(ACCOUNT))
                .isInstanceOfSatisfying(AccountNotFoundException.class, exception -> {
                    assertThat(exception.problemType()).isEqualTo(ProblemType.ACCOUNT_NOT_FOUND);
                    assertThat(exception.getTitleMessageCode()).isEqualTo("error.account-not-found.title");
                    assertThat(exception.getDetailMessageCode()).isEqualTo("error.account-not-found.detail");
                    assertThat(exception.getBody().getType())
                            .hasToString("https://itau.com.br/problems/account-not-found");
                    assertThat(exception.accountId()).isEqualTo(ACCOUNT);
                });
    }

    @Test
    @DisplayName("indisponibilidade propaga: o servico nao a converte em 'nao encontrado'")
    void indisponibilidadePropaga() {
        willThrow(new DependencyUnavailableException("postgres-read", null))
                .given(balanceReader).findByAccountId(ACCOUNT);

        assertThatThrownBy(() -> service().findBalance(ACCOUNT))
                .isInstanceOf(DependencyUnavailableException.class)
                .extracting(exception -> ((DependencyUnavailableException) exception).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void rejeitaAccountIdNulo() {
        assertThatThrownBy(() -> service().findBalance(null)).isInstanceOf(NullPointerException.class);
    }

    private static AccountBalance balance(String amount) {
        return new AccountBalance(ACCOUNT, OWNER, new BigDecimal(amount), "BRL", null,
                UUID.fromString("8e8ae808-b154-48b5-9f3e-553935cc4543"), 1_751_641_364_589_998L);
    }
}
