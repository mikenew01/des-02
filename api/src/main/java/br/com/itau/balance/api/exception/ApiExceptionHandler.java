package br.com.itau.balance.api.exception;

import br.com.itau.balance.api.i18n.Messages;
import io.opentelemetry.api.trace.Span;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

@RestControllerAdvice
@Slf4j
public final class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    private static final String TRACE_ID_PROPERTY = "traceId";

    private final Messages messages;
    private final String retryAfterSeconds;

    public ApiExceptionHandler(Messages messages,
                               @Value("${app.api.retry-after-seconds:5}") String retryAfterSeconds) {
        this.messages = messages;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    @Override
    protected ResponseEntity<Object> handleErrorResponseException(ErrorResponseException exception,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        if (status.is5xxServerError()) {
            log.error(messages.forLog("log.dependency.unavailable",
                    request.getDescription(false), rootCauseOf(exception)), exception);
        }
        return super.handleErrorResponseException(exception, headers, status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception exception, WebRequest request) throws Exception {
        log.error(messages.forLog("log.unexpected.error", request.getDescription(false)), exception);
        return handleException(new InternalApiException(exception), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleInvalidPathVariable(MethodArgumentTypeMismatchException exception,
                                                           WebRequest request) throws Exception {
        if (UUID.class.equals(exception.getRequiredType())) {
            return handleException(new InvalidAccountIdException(exception.getName(), exception), request);
        }
        return handleException(new InvalidQueryException(
                "O parametro '%s' possui formato invalido".formatted(exception.getName())), request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers,
                                                          HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problemDetail) {
            enrich(problemDetail, statusCode, headers, request);
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private void enrich(ProblemDetail problemDetail, HttpStatusCode statusCode,
                        HttpHeaders headers, WebRequest request) {
        currentTraceId().ifPresent(traceId -> problemDetail.setProperty(TRACE_ID_PROPERTY, traceId));

        if (statusCode.value() == ProblemType.DEPENDENCY_UNAVAILABLE.status().value()) {
            headers.set(HttpHeaders.RETRY_AFTER, retryAfterSeconds);
        }

        if (problemDetail.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
            problemDetail.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
        }
    }

    private static Optional<String> currentTraceId() {
        var spanContext = Span.current().getSpanContext();
        return spanContext.isValid() ? Optional.of(spanContext.getTraceId()) : Optional.empty();
    }

    private static String rootCauseOf(Throwable error) {
        var current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.toString();
    }

    private static final class InternalApiException extends ApiException {
        private InternalApiException(Throwable cause) {
            super(ProblemType.INTERNAL, cause);
        }
    }
}
