package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase;
import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase.IngestionOutcome;
import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.listener.BatchVisibility;
import io.awspring.cloud.sqs.listener.SqsHeaders;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqsTransactionListenerTest {
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final IngestionMetrics metrics = new IngestionMetrics(registry, Clock.systemUTC());
    private final RecordingUseCase useCase = new RecordingUseCase();
    private final RecordingVisibility visibility = new RecordingVisibility();
    private final SqsTransactionListener listener = new SqsTransactionListener(
            new TransactionMessageMapper(new ObjectMapper(), metrics), useCase, metrics,
            Duration.ofSeconds(2), Duration.ofSeconds(8), Duration.ofSeconds(30));

    @Test
    @DisplayName("usa o header real do Spring Cloud AWS no envelope poison")
    void usesFrameworkReceiveCountHeader() {
        listener.onMessageBatch(List.of(message("corrompido", "7")), visibility);

        assertThat(useCase.received).singleElement().satisfies(candidate -> {
            assertThat(candidate).isInstanceOf(IngestionCandidate.Poison.class);
            assertThat(((IngestionCandidate.Poison) candidate).approximateReceiveCount()).isEqualTo(7);
        });
        assertThat(registry.find("balance_ingestion_messages").tag("result", "poison").counter().count())
                .isEqualTo(1);
        assertThat(visibility.changedTo).isNull();
    }

    @Test
    @DisplayName("header ausente, invalido ou nao positivo usa primeira tentativa")
    void invalidReceiveCountFallsBackToOne() {
        assertThat(SqsTransactionListener.receiveCount(MessageBuilder.withPayload("x").build())).isEqualTo(1);
        assertThat(SqsTransactionListener.receiveCount(message("x", "invalido"))).isEqualTo(1);
        assertThat(SqsTransactionListener.receiveCount(message("x", "0"))).isEqualTo(1);
    }

    @Test
    @DisplayName("falha nao confirma o lote e aumenta a visibilidade conforme o receive count")
    void extendsVisibilityBeforePropagatingFailure() {
        RuntimeException failure = new RuntimeException("postgres indisponivel");
        useCase.failure = failure;

        assertThatThrownBy(() -> listener.onMessageBatch(List.of(message("payload", "3")), visibility))
                .isSameAs(failure);

        assertThat(visibility.changedTo).isEqualTo(8);
        assertThat(registry.find("balance_ingestion_messages").tag("result", "failed").counter().count())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("erro ao estender visibilidade nao mascara a falha original")
    void visibilityFailureDoesNotMaskProcessingFailure() {
        RuntimeException processingFailure = new RuntimeException("postgres indisponivel");
        RuntimeException visibilityFailure = new RuntimeException("sqs indisponivel");
        useCase.failure = processingFailure;
        visibility.failure = visibilityFailure;

        assertThatThrownBy(() -> listener.onMessageBatch(List.of(message("payload", "1")), visibility))
                .isSameAs(processingFailure)
                .satisfies(error -> assertThat(error.getSuppressed()).containsExactly(visibilityFailure));
    }

    private static Message<String> message(String payload, String receiveCount) {
        return MessageBuilder.withPayload(payload)
                .setHeader(SqsHeaders.MessageSystemAttributes.SQS_APPROXIMATE_RECEIVE_COUNT, receiveCount)
                .build();
    }

    private static final class RecordingUseCase implements IngestTransactionUseCase {
        private List<IngestionCandidate> received = List.of();
        private RuntimeException failure;

        @Override
        public IngestionOutcome ingest(List<IngestionCandidate> candidates) {
            received = List.copyOf(candidates);
            if (failure != null) {
                throw failure;
            }
            long poison = candidates.stream().filter(IngestionCandidate.Poison.class::isInstance).count();
            return new IngestionOutcome(0, candidates.size() - Math.toIntExact(poison), Math.toIntExact(poison));
        }
    }

    private static final class RecordingVisibility implements BatchVisibility {
        private Integer changedTo;
        private RuntimeException failure;

        @Override
        public CompletableFuture<Void> changeToAsync(int seconds) {
            changedTo = seconds;
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void changeTo(int seconds) {
            changedTo = seconds;
            if (failure != null) {
                throw failure;
            }
        }
    }
}
