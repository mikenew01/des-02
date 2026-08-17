package br.com.itau.balance.consumer.adapter.out.sqs;

import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import br.com.itau.balance.consumer.adapter.out.resilience.TransientFailures;
import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.application.port.out.DeadLetterPort;
import br.com.itau.balance.consumer.domain.exception.DependencyUnavailableException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.operations.SqsTemplate;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;

@Slf4j
public class SqsDeadLetterAdapter implements DeadLetterPort {
    private final SqsTemplate sqsTemplate;
    private final String deadLetterQueueName;
    private final ObjectMapper objectMapper;
    private final RetryWithJitter retry;
    private final CircuitBreaker breaker;
    private final Clock clock;

    public SqsDeadLetterAdapter(SqsTemplate sqsTemplate,
                                String deadLetterQueueName,
                                ObjectMapper objectMapper,
                                RetryWithJitter retry,
                                CircuitBreaker breaker,
                                Clock clock) {
        this.sqsTemplate = sqsTemplate;
        this.deadLetterQueueName = deadLetterQueueName;
        this.objectMapper = objectMapper;
        this.retry = retry;
        this.breaker = breaker;
        this.clock = clock;
    }

    @Override
    public void publish(IngestionCandidate.Poison poison) {
        String envelope = buildEnvelope(poison);
        try {
            retry.execute("dlq.publish", TransientFailures::isTransient,
                    () -> breaker.executeCallable(() -> {
                        sqsTemplate.send(to -> to.queue(deadLetterQueueName).payload(envelope));
                        return null;
                    }));
            log.warn("Mensagem poison publicada na DLQ. messageId={} reason={}",
                    poison.sourceMessageId(), poison.reason());
        } catch (CallNotPermittedException circuitOpen) {
            throw new DependencyUnavailableException("sqs-dlq", "circuito da DLQ aberto", circuitOpen);
        } catch (RuntimeException failure) {
            throw new DependencyUnavailableException("sqs-dlq",
                    "falha ao publicar poison na DLQ", failure);
        }
    }

    private String buildEnvelope(IngestionCandidate.Poison poison) {
        Envelope envelope = new Envelope(
                poison.sourceMessageId(),
                poison.reason(),
                clock.instant().toString(),
                poison.approximateReceiveCount(),
                poison.body());
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception serializationFailure) {
            log.error("Falha ao serializar envelope da DLQ, publicando corpo cru. messageId={}",
                    poison.sourceMessageId(), serializationFailure);
            return "{\"reason\":\"envelope_serialization_failed\",\"body\":"
                    + quote(poison.body()) + "}";
        }
    }

    private static String quote(String raw) {
        if (raw == null) {
            return "null";
        }
        return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    record Envelope(String sourceMessageId,
                    String reason,
                    String occurredAt,
                    int approximateReceiveCount,
                    String body) {
    }
}
