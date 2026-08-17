package br.com.itau.balance.consumer.config;

import br.com.itau.balance.consumer.adapter.in.sqs.IngestionMetrics;
import br.com.itau.balance.consumer.adapter.in.sqs.SqsTransactionListener;
import br.com.itau.balance.consumer.adapter.in.sqs.TransactionMessageMapper;
import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import br.com.itau.balance.consumer.adapter.out.sqs.SqsDeadLetterAdapter;
import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.application.port.out.DeadLetterPort;
import br.com.itau.balance.consumer.application.service.IngestTransactionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.config.SqsMessageListenerContainerFactory;
import io.awspring.cloud.sqs.listener.ListenerMode;
import io.awspring.cloud.sqs.listener.acknowledgement.handler.AcknowledgementMode;
import io.awspring.cloud.sqs.operations.SqsTemplate;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;

import java.time.Clock;
import java.time.Duration;

@Configuration
@ConditionalOnProperty(name = "app.ingestion.enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
public class SqsListenerConfig {
    @Bean
    public SqsMessageListenerContainerFactory<Object> defaultSqsListenerContainerFactory(
            SqsAsyncClient sqsAsyncClient,
            @Value("${app.ingestion.max-messages-per-poll:10}") int maxMessagesPerPoll,
            @Value("${app.ingestion.max-concurrent-messages:100}") int maxConcurrentMessages,
            @Value("${app.ingestion.poll-timeout:20s}") Duration pollTimeout,
            @Value("${app.ingestion.message-visibility:60s}") Duration messageVisibility) {
        log.info("Listener SQS: batch={} concurrent={} pollTimeout={} visibility={}",
                maxMessagesPerPoll, maxConcurrentMessages, pollTimeout, messageVisibility);
        return SqsMessageListenerContainerFactory.builder()
                .configure(options -> options
                        .listenerMode(ListenerMode.BATCH)
                        .acknowledgementMode(AcknowledgementMode.ON_SUCCESS)
                        .maxMessagesPerPoll(maxMessagesPerPoll)
                        .maxConcurrentMessages(maxConcurrentMessages)
                        .pollTimeout(pollTimeout)
                        .messageVisibility(messageVisibility))
                .sqsAsyncClient(sqsAsyncClient)
                .build();
    }

    @Bean
    public IngestionMetrics ingestionMetrics(MeterRegistry meterRegistry, Clock clock) {
        return new IngestionMetrics(meterRegistry, clock);
    }

    @Bean
    public TransactionMessageMapper transactionMessageMapper(ObjectMapper objectMapper,
                                                            IngestionMetrics metrics) {
        return new TransactionMessageMapper(objectMapper, metrics);
    }

    @Bean
    public DeadLetterPort deadLetterPort(SqsTemplate sqsTemplate,
                                        @Value("${app.sqs.dead-letter-queue-name}") String dlqName,
                                        ObjectMapper objectMapper,
                                        RetryWithJitter ingestionRetry,
                                        @Qualifier("deadLetterCircuitBreaker") CircuitBreaker breaker,
                                        Clock clock) {
        return new SqsDeadLetterAdapter(sqsTemplate, dlqName, objectMapper, ingestionRetry, breaker, clock);
    }

    @Bean
    public IngestTransactionUseCase ingestTransactionUseCase(BalanceRepositoryPort repository,
                                                             DeadLetterPort deadLetterPort) {
        return new IngestTransactionService(repository, deadLetterPort);
    }

    @Bean
    public SqsTransactionListener sqsTransactionListener(TransactionMessageMapper mapper,
                                                        IngestTransactionUseCase ingestTransaction,
                                                        IngestionMetrics metrics,
                                                        @Value("${app.ingestion.failure-visibility-initial:60s}")
                                                        Duration failureVisibilityInitial,
                                                        @Value("${app.ingestion.failure-visibility-max:15m}")
                                                        Duration failureVisibilityMax,
                                                        @Value("${app.ingestion.failure-log-interval:30s}")
                                                        Duration failureLogInterval) {
        return new SqsTransactionListener(mapper, ingestTransaction, metrics,
                failureVisibilityInitial, failureVisibilityMax, failureLogInterval);
    }
}
