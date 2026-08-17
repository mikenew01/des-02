package br.com.itau.balance.consumer.adapter.out;

import br.com.itau.balance.consumer.testsupport.TransactionDataset;
import eu.rekawek.toxiproxy.Proxy;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import eu.rekawek.toxiproxy.model.ToxicDirection;
import io.awspring.cloud.sqs.operations.SqsTemplate;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.ToxiproxyContainer;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ResilienceFailureE2EIT {
    private static final String QUEUE = "transacoes-financeiras-falhas";
    private static final String DLQ = "transacoes-financeiras-falhas-dlq";
    private static final int PROXY_PORT = 8666;

    private static final Network NETWORK = Network.newNetwork();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("balance").withUsername("balance").withPassword("balance")
            .withNetwork(NETWORK).withNetworkAliases("postgres-target");

    @Container
    static final ToxiproxyContainer TOXIPROXY = new ToxiproxyContainer(
            DockerImageName.parse("ghcr.io/shopify/toxiproxy:2.9.0")).withNetwork(NETWORK);

    @Container
    static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.7.2"))
            .withServices(LocalStackContainer.Service.SQS);

    private static Proxy postgresProxy;

    @BeforeAll
    static void createProxy() throws IOException {
        ToxiproxyClient client = new ToxiproxyClient(TOXIPROXY.getHost(), TOXIPROXY.getControlPort());
        postgresProxy = client.createProxy("postgres", "0.0.0.0:" + PROXY_PORT, "postgres-target:5432");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:postgresql://" + TOXIPROXY.getHost() + ":"
                + TOXIPROXY.getMappedPort(PROXY_PORT) + "/balance");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        registry.add("spring.datasource.hikari.connection-timeout", () -> "500");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "5");
        registry.add("spring.jdbc.template.query-timeout", () -> "1s");
        registry.add("spring.datasource.hikari.data-source-properties.socketTimeout", () -> "2");
        registry.add("spring.datasource.hikari.data-source-properties.connectTimeout", () -> "1");

        registry.add("spring.cloud.aws.sqs.endpoint", () -> LOCALSTACK.getEndpoint().toString());
        registry.add("spring.cloud.aws.region.static", LOCALSTACK::getRegion);
        registry.add("spring.cloud.aws.credentials.access-key", LOCALSTACK::getAccessKey);
        registry.add("spring.cloud.aws.credentials.secret-key", LOCALSTACK::getSecretKey);
        registry.add("app.sqs.queue-name", () -> QUEUE);
        registry.add("app.sqs.dead-letter-queue-name", () -> DLQ);

        registry.add("app.ingestion.message-visibility", () -> "5s");
        registry.add("app.ingestion.failure-visibility-initial", () -> "2s");
        registry.add("app.ingestion.failure-visibility-max", () -> "5s");
        registry.add("app.ingestion.failure-log-interval", () -> "5s");
        registry.add("app.ingestion.poll-timeout", () -> "5s");
        registry.add("app.resilience.retry.max-attempts", () -> "2");
        registry.add("app.resilience.retry.max-delay", () -> "100ms");

        registry.add("resilience4j.circuitbreaker.instances.balanceRead.sliding-window-size", () -> "6");
        registry.add("resilience4j.circuitbreaker.instances.balanceRead.minimum-number-of-calls", () -> "5");
        registry.add("resilience4j.circuitbreaker.instances.balanceRead.wait-duration-in-open-state", () -> "2s");
        registry.add("resilience4j.circuitbreaker.instances.balanceWrite.sliding-window-size", () -> "6");
        registry.add("resilience4j.circuitbreaker.instances.balanceWrite.minimum-number-of-calls", () -> "5");
        registry.add("resilience4j.circuitbreaker.instances.balanceWrite.wait-duration-in-open-state", () -> "2s");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    private SqsAsyncClient sqsAsyncClient;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private SqsTemplate sqsTemplate;

    @BeforeEach
    void ensureDatabaseReachable() throws IOException {
        restoreDatabaseConnection();
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(1)).ignoreExceptions()
                .until(() -> jdbcTemplate.queryForObject("SELECT 1", Integer.class) == 1);
    }

    @AfterEach
    void restoreDatabase() throws IOException {
        restoreDatabaseConnection();
    }

    @Test
    @DisplayName("banco fora na ingestao: nada e confirmado, nada se perde, replay converge (C10, C14)")
    void ingestionLosesNothingWhileDatabaseIsDown() throws Exception {
        TransactionDataset dataset = TransactionDataset.build(99L, 8, 6, false);

        cutDatabaseConnection();
        dataset.messages().forEach(payload -> sqsTemplate.send(to -> to.queue(QUEUE).payload(payload)));

        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(2)).ignoreExceptions()
                .untilAsserted(() -> {
                    assertThat(messagesStillInQueue())
                            .as("mensagens retidas na fila enquanto o banco esta fora")
                            .isGreaterThan(0);
                    assertThat(failedBatches())
                            .as("lotes que falharam e nao foram confirmados")
                            .isGreaterThan(0);
                });

        assertThat(sourceRedrivePolicy())
                .as("falha transitoria nunca deve ser promovida a poison pela fila")
                .isNull();

        restoreDatabaseConnection();

        await().atMost(Duration.ofMinutes(4)).pollInterval(Duration.ofSeconds(3)).ignoreExceptions()
                .untilAsserted(() -> assertMatchesOracle(dataset));
    }

    private void cutDatabaseConnection() throws IOException {
        postgresProxy.disable();
    }

    private void restoreDatabaseConnection() throws IOException {
        postgresProxy.enable();
        for (var toxic : postgresProxy.toxics().getAll()) {
            toxic.remove();
        }
    }

    private String circuitState(String name) {
        return circuitBreakerRegistry.circuitBreaker(name).getState().name();
    }

    private int messagesStillInQueue() throws Exception {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(QUEUE)).get().queueUrl();
        Map<QueueAttributeName, String> attributes = sqsAsyncClient.getQueueAttributes(request -> request
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES,
                                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE))
                .get().attributes();
        return Integer.parseInt(attributes.getOrDefault(
                        QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES, "0"))
                + Integer.parseInt(attributes.getOrDefault(
                        QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE, "0"));
    }

    private String sourceRedrivePolicy() throws Exception {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(QUEUE)).get().queueUrl();
        return sqsAsyncClient.getQueueAttributes(request -> request
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.REDRIVE_POLICY))
                .get().attributes().get(QueueAttributeName.REDRIVE_POLICY);
    }

    private double failedBatches() {
        var counter = meterRegistry.find("balance_ingestion_messages").tag("result", "failed").counter();
        return counter == null ? 0 : counter.count();
    }

    private void assertMatchesOracle(TransactionDataset dataset) {
        for (TransactionDataset.ExpectedBalance expected : dataset.oracle().values()) {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT amount, last_transaction_id, last_transaction_timestamp "
                            + "FROM account_balance WHERE account_id = ?", expected.accountId());
            assertThat((BigDecimal) row.get("amount"))
                    .as("saldo da conta %s apos recuperacao", expected.accountId())
                    .isEqualByComparingTo(expected.amount());
            assertThat(row.get("last_transaction_id")).isEqualTo(expected.lastTransactionId());
        }
    }
}
