package br.com.itau.balance.api.exception;

import java.util.UUID;

public final class AccountNotFoundException extends ApiException {
    private final UUID accountId;

    public AccountNotFoundException(UUID accountId) {
        super(ProblemType.ACCOUNT_NOT_FOUND, null);
        this.accountId = accountId;
    }

    public UUID accountId() {
        return accountId;
    }
}
