package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.testsupport.Payloads;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class SqsBaselinePerfIT {
    private static final int MESSAGES = Integer.getInteger("perf.baseline.messages", 20_000);
    private static final int CONSUMERS = Integer.getInteger("perf.baseline.consumers", 16);
    private static final int PRODUCERS = 8;

    @Container
    static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.7.2"))
            .withServices(LocalStackContainer.Service.SQS);

    @Test
    @DisplayName("B1: quantas msg/s o LocalStack sustenta com um consumidor trivial")
    void measuresLocalStackCeiling() throws Exception {
        try (SqsAsyncClient sqs = SqsAsyncClient.builder()
                .endpointOverride(URI.create(LOCALSTACK.getEndpoint().toString()))
                .region(Region.of(LOCALSTACK.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(
                        LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
                .build()) {

            String queueUrl = sqs.createQueue(request -> request.queueName("baseline-b1")).join().queueUrl();

            long sendStartedAt = System.nanoTime();
            sendConcurrently(sqs, queueUrl);
            Duration sendElapsed = Duration.ofNanos(System.nanoTime() - sendStartedAt);

            AtomicInteger drained = new AtomicInteger();
            long drainStartedAt = System.nanoTime();
            try (ExecutorService pool = Executors.newFixedThreadPool(CONSUMERS)) {
                List<Future<?>> workers = new ArrayList<>(CONSUMERS);
                for (int i = 0; i < CONSUMERS; i++) {
                    workers.add(pool.submit(() -> drain(sqs, queueUrl, drained)));
                }
                for (Future<?> worker : workers) {
                    worker.get(10, TimeUnit.MINUTES);
                }
            }
            Duration drainElapsed = Duration.ofNanos(System.nanoTime() - drainStartedAt);

            double sendThroughput = MESSAGES / (sendElapsed.toMillis() / 1000.0);
            double drainThroughput = drained.get() / (drainElapsed.toMillis() / 1000.0);

            System.out.printf("""
                ================ BENCHMARK B1 (teto da infra local) ================
                imagem ................. localstack/localstack:3.7.2 (Testcontainers)
                mensagens enviadas ..... %d em %.2f s  ->  %.0f msg/s de escrita na fila
                mensagens drenadas ..... %d em %.2f s  ->  %.0f msg/s de LEITURA (B1)
                consumidores ........... %d (receive 10 + delete batch, sem banco)
                cpus disponiveis ....... %d
                ATENCAO: este numero e o teto do LocalStack, NAO da aplicacao.
                ===================================================================
                """,
                MESSAGES, sendElapsed.toMillis() / 1000.0, sendThroughput,
                drained.get(), drainElapsed.toMillis() / 1000.0, drainThroughput,
                CONSUMERS, Runtime.getRuntime().availableProcessors());

            assertThat(drained.get()).isEqualTo(MESSAGES);
            assertThat(drainThroughput).isPositive();
        }
    }

    private void sendConcurrently(SqsAsyncClient sqs, String queueUrl) throws Exception {
        int perProducer = MESSAGES / PRODUCERS;
        try (ExecutorService pool = Executors.newFixedThreadPool(PRODUCERS)) {
            List<Future<?>> producers = new ArrayList<>(PRODUCERS);
            for (int p = 0; p < PRODUCERS; p++) {
                producers.add(pool.submit(() -> {
                    for (int sent = 0; sent < perProducer; sent += 10) {
                        List<SendMessageBatchRequestEntry> entries = new ArrayList<>(10);
                        for (int i = 0; i < 10; i++) {
                            entries.add(SendMessageBatchRequestEntry.builder()
                                    .id("msg-" + i)
                                    .messageBody(Payloads.builder()
                                            .transactionId(UUID.randomUUID())
                                            .accountId(UUID.randomUUID())
                                            .build())
                                    .build());
                        }
                        sqs.sendMessageBatch(request -> request.queueUrl(queueUrl).entries(entries)).join();
                    }
                    return null;
                }));
            }
            for (Future<?> producer : producers) {
                producer.get(10, TimeUnit.MINUTES);
            }
        }
    }

    private void drain(SqsAsyncClient sqs, String queueUrl, AtomicInteger drained) {
        int emptyPolls = 0;
        while (emptyPolls < 2) {
            List<Message> messages = sqs.receiveMessage(request -> request
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(10)
                    .waitTimeSeconds(1)).join().messages();
            if (messages.isEmpty()) {
                emptyPolls++;
                continue;
            }
            emptyPolls = 0;
            List<DeleteMessageBatchRequestEntry> deletions = new ArrayList<>(messages.size());
            for (int i = 0; i < messages.size(); i++) {
                deletions.add(DeleteMessageBatchRequestEntry.builder()
                        .id("del-" + i)
                        .receiptHandle(messages.get(i).receiptHandle())
                        .build());
            }
            sqs.deleteMessageBatch(request -> request.queueUrl(queueUrl).entries(deletions)).join();
            drained.addAndGet(messages.size());
        }
    }
}
