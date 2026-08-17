package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase;
import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase.IngestionOutcome;
import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import io.awspring.cloud.sqs.annotation.SqsListener;
import io.awspring.cloud.sqs.listener.BatchVisibility;
import io.awspring.cloud.sqs.listener.SqsHeaders;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.messaging.Message;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
public class SqsTransactionListener {
    private final TransactionMessageMapper mapper;
    private final IngestTransactionUseCase ingestTransaction;
    private final IngestionMetrics metrics;
    private final FailureVisibilityBackoff failureVisibilityBackoff;
    private final FailureLogLimiter failureLogLimiter;

    public SqsTransactionListener(TransactionMessageMapper mapper,
                                  IngestTransactionUseCase ingestTransaction,
                                  IngestionMetrics metrics,
                                  Duration failureVisibilityInitial,
                                  Duration failureVisibilityMax,
                                  Duration failureLogInterval) {
        this.mapper = mapper;
        this.ingestTransaction = ingestTransaction;
        this.metrics = metrics;
        this.failureVisibilityBackoff = new FailureVisibilityBackoff(
                failureVisibilityInitial, failureVisibilityMax);
        this.failureLogLimiter = new FailureLogLimiter(failureLogInterval);
    }

    @SqsListener(queueNames = "${app.sqs.queue-name}")
    public void onMessageBatch(List<Message<String>> messages, BatchVisibility visibility) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        long startedAt = System.nanoTime();
        String correlationId = UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);
        try {
            List<IngestionCandidate> candidates = new ArrayList<>(messages.size());
            for (Message<String> message : messages) {
                candidates.add(toCandidate(message));
            }

            IngestionOutcome outcome = ingestTransaction.ingest(candidates);

            metrics.countMessages("applied", outcome.applied());
            metrics.countMessages("not_applied", outcome.notApplied());
            metrics.countMessages("poison", outcome.poison());
            log.debug("Lote processado. size={} applied={} notApplied={} poison={}",
                    messages.size(), outcome.applied(), outcome.notApplied(), outcome.poison());
        } catch (RuntimeException failure) {
            metrics.countMessages("failed", messages.size());
            int retryVisibilitySeconds = extendVisibility(messages, visibility, failure);
            FailureLogLimiter.Decision logDecision = failureLogLimiter.onFailure();
            if (logDecision.shouldLog()) {
                log.error("Falha ao processar lote; mensagens nao confirmadas. size={} "
                                + "retryVisibilitySeconds={} suppressedFailureLogs={} failureType={}",
                        messages.size(), retryVisibilitySeconds, logDecision.suppressedSinceLastLog(),
                        failure.getClass().getSimpleName(), failure);
            }
            throw failure;
        } finally {
            metrics.recordBatchDuration(System.nanoTime() - startedAt);
            MDC.remove("correlationId");
        }
    }

    private int extendVisibility(List<Message<String>> messages,
                                 BatchVisibility visibility,
                                 RuntimeException processingFailure) {
        int highestReceiveCount = messages.stream()
                .mapToInt(SqsTransactionListener::receiveCount)
                .max()
                .orElse(1);
        int visibilitySeconds = failureVisibilityBackoff.forReceiveCount(highestReceiveCount);
        try {
            visibility.changeTo(visibilitySeconds);
        } catch (RuntimeException visibilityFailure) {
            processingFailure.addSuppressed(visibilityFailure);
        }
        return visibilitySeconds;
    }

    private IngestionCandidate toCandidate(Message<String> message) {
        String messageId = String.valueOf(message.getHeaders().getId());
        MDC.put("messageId", messageId);
        try {
            return mapper.toCandidate(messageId, message.getPayload(), receiveCount(message));
        } finally {
            MDC.remove("messageId");
        }
    }

    static int receiveCount(Message<String> message) {
        Object raw = message.getHeaders().get(
                SqsHeaders.MessageSystemAttributes.SQS_APPROXIMATE_RECEIVE_COUNT);
        if (raw == null) {
            return 1;
        }
        try {
            return Math.max(1, Integer.parseInt(String.valueOf(raw)));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }
}
