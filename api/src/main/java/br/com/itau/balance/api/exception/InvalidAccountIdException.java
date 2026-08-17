package br.com.itau.balance.api.exception;

public final class InvalidAccountIdException extends ApiException {
    public InvalidAccountIdException(String parameterName, Throwable cause) {
        super(ProblemType.INVALID_ACCOUNT_ID, cause, parameterName);
    }
}
