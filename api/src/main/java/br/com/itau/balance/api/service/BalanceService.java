package br.com.itau.balance.api.service;

import br.com.itau.balance.api.exception.AccountNotFoundException;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.model.AccountBalance;
import br.com.itau.balance.api.repository.BalanceReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public final class BalanceService {
    private final BalanceReader balanceReader;
    private final Messages messages;

    public BalanceService(BalanceReader balanceReader, Messages messages) {
        this.balanceReader = balanceReader;
        this.messages = messages;
    }

    public AccountBalance findBalance(UUID accountId) {
        Objects.requireNonNull(accountId, "accountId nao pode ser nulo");

        return balanceReader.findByAccountId(accountId)
                .orElseThrow(() -> {
                    log.info(messages.forLog("log.balance.not-found", accountId));
                    return new AccountNotFoundException(accountId);
                });
    }
}
