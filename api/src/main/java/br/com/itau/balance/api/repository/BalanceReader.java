package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.model.AccountBalance;

import java.util.Optional;
import java.util.UUID;

public interface BalanceReader {
    Optional<AccountBalance> findByAccountId(UUID accountId);
}
