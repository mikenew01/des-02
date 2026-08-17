package br.com.itau.balance.api;

import eu.rekawek.toxiproxy.Proxy;
import eu.rekawek.toxiproxy.ToxiproxyClient;
import eu.rekawek.toxiproxy.model.ToxicDirection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.ToxiproxyContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class ApiResilienceE2EIT {
    private static final int PROXY_PORT = 8666;
    private static final Network NETWORK = Network.newNetwork();

    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS account_balance (
                account_id                  UUID           PRIMARY KEY,
                owner_id                    UUID           NOT NULL,
                amount                      NUMERIC        NOT NULL,
                currency                    CHAR(3)        NOT NULL,
                account_created_at          TIMESTAMPTZ,
                last_transaction_id         UUID           NOT NULL,
                last_transaction_timestamp  BIGINT         NOT NULL,
                ingested_at                 TIMESTAMPTZ    NOT NULL DEFAULT now()
            )
            """;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("balance").withUsername("balance").withPassword("balance")
            .withNetwork(NETWORK).withNetworkAliases("postgres-target");

    @Container
    static final ToxiproxyContainer TOXIPROXY = new ToxiproxyContainer(
            DockerImageName.parse("ghcr.io/shopify/toxiproxy:2.9.0")).withNetwork(NETWORK);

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
        registry.add("spring.datasource.hikari.read-only", () -> "false");
        registry.add("spring.jdbc.template.query-timeout", () -> "1s");
        registry.add("spring.datasource.hikari.data-source-properties.socketTimeout", () -> "2");
        registry.add("spring.datasource.hikari.data-source-properties.connectTimeout", () -> "1");

        registry.add("otel.logs.exporter", () -> "none");
        registry.add("otel.sdk.disabled", () -> "true");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestRestTemplate restTemplate;

    @LocalServerPort
    private int port;

    @BeforeEach
    void ensureDatabaseReachable() throws IOException {
        restoreDatabaseConnection();
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofSeconds(1)).ignoreExceptions()
                .until(() -> {
                    jdbcTemplate.execute(SCHEMA);
                    return jdbcTemplate.queryForObject("SELECT 1", Integer.class) == 1;
                });
    }

    @AfterEach
    void restoreDatabase() throws IOException {
        restoreDatabaseConnection();
    }

    @Test
    @DisplayName("banco fora: 503 com Retry-After, liveness UP, readiness 503, e recupera sozinho")
    void readFailsFastAndRecovers() throws IOException {
        UUID accountId = UUID.randomUUID();
        insert(accountId, "123.45");
        assertThat(get(accountId).getStatusCode()).isEqualTo(HttpStatus.OK);

        cutDatabaseConnection();

        for (int i = 0; i < 8; i++) {
            assertThat(get(accountId).getStatusCode())
                    .as("resposta %d com banco fora", i)
                    .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }

        assertThat(get(accountId).getHeaders().getFirst("Retry-After")).isEqualTo("5");

        assertThat(restTemplate.getForEntity("http://localhost:" + port + "/actuator/health/liveness",
                String.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(restTemplate.getForEntity("http://localhost:" + port + "/actuator/health/readiness",
                String.class).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        restoreDatabaseConnection();

        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).ignoreExceptions()
                .untilAsserted(() -> assertThat(get(accountId).getStatusCode()).isEqualTo(HttpStatus.OK));
    }

    @Test
    @DisplayName("indisponibilidade + concorrencia: 30 chamadas, todas 503 rapidas, pool nao esgota")
    void concurrentCallsFailFastWithoutCircuitBreaker() throws Exception {
        UUID accountId = UUID.randomUUID();
        insert(accountId, "31.41");
        assertThat(get(accountId).getStatusCode()).isEqualTo(HttpStatus.OK);

        cutDatabaseConnection();

        var chamadas = java.util.Collections.<Callable<HttpStatus>>nCopies(
                30, () -> (HttpStatus) get(accountId).getStatusCode());
        long startedAt = System.nanoTime();
        List<HttpStatus> statuses;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            statuses = pool.invokeAll(chamadas).stream().map(futuro -> {
                try {
                    return futuro.get();
                } catch (Exception falha) {
                    throw new IllegalStateException(falha);
                }
            }).toList();
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        assertThat(statuses)
                .as("sem breaker, cada chamada tenta e falha rapido; nenhuma pendura e nenhuma vira 500")
                .containsOnly(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(elapsed)
                .as("30 chamadas sobre pool de 5 com banco fora, limitadas por connection-timeout")
                .isLessThan(Duration.ofSeconds(30));

        restoreDatabaseConnection();
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).ignoreExceptions()
                .untilAsserted(() -> assertThat(get(accountId).getStatusCode()).isEqualTo(HttpStatus.OK));
    }

    @Test
    @DisplayName("banco LENTO tambem falha rapido: socketTimeout impede thread presa indefinidamente")
    void slowDatabaseDoesNotHangThreads() throws IOException {
        UUID accountId = UUID.randomUUID();
        insert(accountId, "77.00");
        assertThat(get(accountId).getStatusCode()).isEqualTo(HttpStatus.OK);

        postgresProxy.toxics().latency("lentidao", ToxicDirection.DOWNSTREAM, 6_000);

        long startedAt = System.nanoTime();
        ResponseEntity<String> response = get(accountId);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(elapsed).isLessThan(Duration.ofSeconds(20));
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

    private ResponseEntity<String> get(UUID accountId) {
        return restTemplate.getForEntity("http://localhost:" + port + "/balances/" + accountId, String.class);
    }

    private void insert(UUID accountId, String amount) {
        jdbcTemplate.update("""
                INSERT INTO account_balance (account_id, owner_id, amount, currency,
                    last_transaction_id, last_transaction_timestamp)
                VALUES (?,?,?,?,?,?)
                ON CONFLICT (account_id) DO NOTHING
                """, accountId, UUID.randomUUID(), new BigDecimal(amount), "BRL",
                UUID.randomUUID(), 1_751_641_364_589_998L);
    }
}
