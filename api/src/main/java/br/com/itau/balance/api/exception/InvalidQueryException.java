package br.com.itau.balance.api.exception;

public final class InvalidQueryException extends ApiException {
    public InvalidQueryException(String reason) {
        super(ProblemType.INVALID_QUERY, null, reason);
    }
}
