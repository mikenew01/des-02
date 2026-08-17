package br.com.itau.balance.api.exception;

import org.springframework.http.HttpStatus;

import java.net.URI;

public enum ProblemType {
    ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "account-not-found"),
    INVALID_ACCOUNT_ID(HttpStatus.BAD_REQUEST, "invalid-account-id"),
    INVALID_QUERY(HttpStatus.BAD_REQUEST, "invalid-query"),
    DEPENDENCY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "dependency-unavailable"),
    INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "internal");

    private static final String TYPE_PREFIX = "https://itau.com.br/problems/";
    private static final String MESSAGE_PREFIX = "error.";

    private final HttpStatus status;
    private final String slug;

    ProblemType(HttpStatus status, String slug) {
        this.status = status;
        this.slug = slug;
    }

    public HttpStatus status() {
        return status;
    }

    public URI uri() {
        return URI.create(TYPE_PREFIX + slug);
    }

    public String titleMessageCode() {
        return MESSAGE_PREFIX + slug + ".title";
    }

    public String detailMessageCode() {
        return MESSAGE_PREFIX + slug + ".detail";
    }
}
