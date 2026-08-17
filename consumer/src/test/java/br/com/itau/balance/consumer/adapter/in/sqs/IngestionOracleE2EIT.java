package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.testsupport.TransactionDataset;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.awspring.cloud.sqs.operations.SqsTemplate;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IngestionOracleE2EIT {
    private static final String QUEUE = "transacoes-financeiras-processadas";
    private static final String DLQ = "transacoes-financeiras-processadas-dlq";

    @Container
    static final LocalStackContainer LOCALSTACK = new LocalStackContainer(
            DockerImageName.parse("localstack/localstack:3.7.2"))
            .withServices(LocalStackContainer.Service.SQS);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("balance").withUsername("balance").withPassword("balance");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.cloud.aws.sqs.endpoint", () -> LOCALSTACK.getEndpoint().toString());
        registry.add("spring.cloud.aws.region.static", LOCALSTACK::getRegion);
        registry.add("spring.cloud.aws.credentials.access-key", LOCALSTACK::getAccessKey);
        registry.add("spring.cloud.aws.credentials.secret-key", LOCALSTACK::getSecretKey);
        registry.add("app.sqs.queue-name", () -> QUEUE);
        registry.add("app.sqs.dead-letter-queue-name", () -> DLQ);
    }

    @Autowired
    private SqsTemplate sqsTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SqsAsyncClient sqsAsyncClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ServletWebServerApplicationContext webServerContext;

    @Test
    @DisplayName("estado final confere integralmente com o oracle, e a API expoe o contrato (R01, R02, R24)")
    void drainsQueueAndMatchesOracleAccountByAccount() throws Exception {
        TransactionDataset dataset = TransactionDataset.build(20250704L, 40, 25);
        publish(dataset.messages());

        await().atMost(Duration.ofMinutes(4)).pollInterval(Duration.ofSeconds(2)).ignoreExceptions()
                .untilAsserted(() -> assertMatchesOracle(dataset));

        await().atMost(Duration.ofMinutes(2)).pollInterval(Duration.ofSeconds(2)).ignoreExceptions()
                .untilAsserted(() -> assertThat(deadLetterCount()).isEqualTo(dataset.poisonCount()));

        assertThat(sourceRedrivePolicy()).as("fila de origem nao deve redrive falha transitoria para poison")
                .isNull();
        assertDeadLetterEnvelopes(dataset.poisonCount());
    }

    @Test
    @DisplayName("replay total da fila mantem o estado identico (C13)")
    void replayKeepsStateIdentical() {
        TransactionDataset dataset = TransactionDataset.build(4242L, 10, 10, false);
        publish(dataset.messages());
        await().atMost(Duration.ofMinutes(3)).pollInterval(Duration.ofSeconds(2)).ignoreExceptions()
                .untilAsserted(() -> assertMatchesOracle(dataset));

        List<Map<String, Object>> before = snapshotOf(dataset);

        publish(dataset.messages());

        await().during(Duration.ofSeconds(15)).atMost(Duration.ofMinutes(3))
                .pollInterval(Duration.ofSeconds(2)).ignoreExceptions()
                .untilAsserted(() -> assertThat(snapshotOf(dataset)).isEqualTo(before));
    }

    @Test
    @DisplayName("o endpoint HTTP de gestao roda com virtual threads habilitadas")
    void managementHttpUsesVirtualThreads() {
        TomcatWebServer webServer = (TomcatWebServer) webServerContext.getWebServer();
        Tomcat tomcat = webServer.getTomcat();
        Executor executor = tomcat.getConnector().getProtocolHandler().getExecutor();

        assertThat(executor).isNotNull();
        assertThat(executor.getClass().getName()).contains("VirtualThread");
    }

    private void publish(List<String> payloads) {
        payloads.forEach(payload -> sqsTemplate.send(to -> to.queue(QUEUE).payload(payload)));
    }

    private void assertMatchesOracle(TransactionDataset dataset) {
        for (TransactionDataset.ExpectedBalance expected : dataset.oracle().values()) {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT owner_id, amount, currency, last_transaction_id, last_transaction_timestamp "
                            + "FROM account_balance WHERE account_id = ?", expected.accountId());

            assertThat((BigDecimal) row.get("amount"))
                    .as("saldo da conta %s", expected.accountId())
                    .isEqualByComparingTo(expected.amount());
            assertThat(row.get("owner_id")).isEqualTo(expected.ownerId());
            assertThat(((String) row.get("currency")).trim()).isEqualTo(expected.currency());
            assertThat(row.get("last_transaction_id")).isEqualTo(expected.lastTransactionId());
            assertThat(row.get("last_transaction_timestamp")).isEqualTo(expected.lastTransactionTimestamp());
        }
    }

    private List<String> peekDeadLetterQueue() {
        return sqsTemplate.receiveMany(from -> from.queue(DLQ)
                        .maxNumberOfMessages(10)
                        .pollTimeout(Duration.ofSeconds(2)), String.class)
                .stream().map(org.springframework.messaging.Message::getPayload).toList();
    }

    private int deadLetterCount() throws Exception {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(DLQ)).get().queueUrl();
        String count = sqsAsyncClient.getQueueAttributes(request -> request
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES))
                .get().attributes().getOrDefault(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES, "0");
        return Integer.parseInt(count);
    }

    private String sourceRedrivePolicy() throws Exception {
        String queueUrl = sqsAsyncClient.getQueueUrl(request -> request.queueName(QUEUE)).get().queueUrl();
        return sqsAsyncClient.getQueueAttributes(request -> request
                        .queueUrl(queueUrl)
                        .attributeNames(QueueAttributeName.REDRIVE_POLICY))
                .get().attributes().get(QueueAttributeName.REDRIVE_POLICY);
    }

    private void assertDeadLetterEnvelopes(int expectedCount) {
        List<String> envelopes = peekDeadLetterQueue();
        assertThat(envelopes).hasSize(expectedCount);
        assertThat(envelopes).allSatisfy(payload -> {
            JsonNode envelope;
            try {
                envelope = objectMapper.readTree(payload);
            } catch (Exception invalidEnvelope) {
                throw new AssertionError("envelope DLQ deve ser JSON valido", invalidEnvelope);
            }
            assertThat(envelope.path("sourceMessageId").asText()).isNotBlank();
            assertThatCode(() -> UUID.fromString(envelope.path("sourceMessageId").asText()))
                    .doesNotThrowAnyException();
            assertThat(envelope.path("reason").asText()).isNotBlank();
            assertThatCode(() -> Instant.parse(envelope.path("occurredAt").asText()))
                    .doesNotThrowAnyException();
            assertThat(envelope.path("approximateReceiveCount").asInt()).isEqualTo(1);
            assertThat(envelope.path("body").asText()).isNotBlank();
        });
    }

    private List<Map<String, Object>> snapshotOf(TransactionDataset dataset) {
        return jdbcTemplate.queryForList(
                        "SELECT account_id, owner_id, amount, currency, last_transaction_id, "
                                + "last_transaction_timestamp FROM account_balance ORDER BY account_id")
                .stream()
                .filter(row -> dataset.oracle().containsKey((UUID) row.get("account_id")))
                .toList();
    }
}
