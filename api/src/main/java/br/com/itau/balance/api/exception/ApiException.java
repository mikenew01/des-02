package br.com.itau.balance.api.exception;

import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

public abstract class ApiException extends ErrorResponseException {
    private final ProblemType problemType;
    private final Object[] detailArguments;

    protected ApiException(ProblemType problemType, Throwable cause, Object... detailArguments) {
        super(problemType.status(), problemDetailFor(problemType), cause);
        this.problemType = problemType;
        this.detailArguments = detailArguments.clone();
    }

    private static ProblemDetail problemDetailFor(ProblemType problemType) {
        var body = ProblemDetail.forStatus(problemType.status());

        body.setType(problemType.uri());
        return body;
    }

    public ProblemType problemType() {
        return problemType;
    }

    @Override
    public String getTitleMessageCode() {
        return problemType.titleMessageCode();
    }

    @Override
    public String getDetailMessageCode() {
        return problemType.detailMessageCode();
    }

    @Override
    public Object[] getDetailMessageArguments() {
        return detailArguments.clone();
    }
}
