package br.com.itau.balance.consumer.adapter.out.persistence;

import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.Money;
import br.com.itau.balance.consumer.testsupport.PostgresContainerSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.ingestion.enabled=false")
class UpsertThroughputPerfIT extends PostgresContainerSupport {
    private static final int ACCOUNTS = Integer.getInteger("perf.accounts", 10_000);
    private static final int MESSAGES = Integer.getInteger("perf.messages", 300_000);
    private static final int BATCH_SIZE = Integer.getInteger("perf.batchSize", 10);
    private static final int WRITERS = Integer.getInteger("perf.writers", 16);
    private static final double MIN_THROUGHPUT = Double.parseDouble(
            System.getProperty("perf.minThroughput", "2000"));

    @DynamicPropertySource
    static void tunePool(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(WRITERS + 4));
    }

    @Autowired
    private BalanceRepositoryPort repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("B3: throughput do UPSERT condicional em lote contra Postgres real")
    void measuresWritePathThroughput() throws Exception {
        jdbcTemplate.update("DELETE FROM account_balance");

        List<List<AccountBalance>> batches = buildBatches();
        int totalMessages = batches.stream().mapToInt(List::size).sum();

        long startedAt = System.nanoTime();
        try (ExecutorService pool = Executors.newFixedThreadPool(WRITERS)) {
            List<Future<?>> futures = new ArrayList<>(batches.size());
            for (List<AccountBalance> batch : batches) {
                futures.add(pool.submit(() -> repository.upsertNewer(batch)));
            }
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.MINUTES);
            }
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startedAt);
        double throughput = totalMessages / (elapsed.toMillis() / 1000.0);

        int storedAccounts = countRows();
        System.out.printf("""
                ==================== BENCHMARK B3 (caminho de escrita) ====================
                mensagens .............. %d
                contas distintas ....... %d (persistidas: %d)
                tamanho do lote ........ %d
                escritores concorrentes  %d
                pool JDBC .............. %d
                gate minimo ............ %.0f msg/s
                tempo total ............ %.2f s
                THROUGHPUT ............. %.0f msg/s
                cpus disponiveis ....... %d
                ==========================================================================
                """,
                totalMessages, ACCOUNTS, storedAccounts, BATCH_SIZE, WRITERS,
                WRITERS + 4, MIN_THROUGHPUT, elapsed.toMillis() / 1000.0, throughput,
                Runtime.getRuntime().availableProcessors());

        assertThat(storedAccounts).isEqualTo(ACCOUNTS);
        assertThat(throughput)
                .as("o caminho de escrita deve sustentar o pico de %.0f mensagens/s", MIN_THROUGHPUT)
                .isGreaterThanOrEqualTo(MIN_THROUGHPUT);
    }

    private List<List<AccountBalance>> buildBatches() {
        Random random = new Random(20250704L);
        List<UUID> accounts = new ArrayList<>(ACCOUNTS);
        for (int i = 0; i < ACCOUNTS; i++) {
            accounts.add(UUID.randomUUID());
        }

        List<List<AccountBalance>> batches = new ArrayList<>();
        List<AccountBalance> current = new ArrayList<>(BATCH_SIZE);
        long timestamp = 1_751_641_364_000_000L;
        UUID owner = UUID.randomUUID();

        for (int i = 0; i < MESSAGES; i++) {
            UUID accountId = accounts.get(random.nextInt(ACCOUNTS));
            if (current.stream().anyMatch(snapshot -> snapshot.accountId().equals(accountId))) {
                continue;
            }
            current.add(new AccountBalance(accountId, owner,
                    Money.of(BigDecimal.valueOf(random.nextInt(1_000_000), 2), "BRL"),
                    null, UUID.randomUUID(), ++timestamp));
            if (current.size() == BATCH_SIZE) {
                batches.add(List.copyOf(current));
                current.clear();
            }
        }
        if (!current.isEmpty()) {
            batches.add(List.copyOf(current));
        }
        return batches;
    }

    private int countRows() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM account_balance", Integer.class);
        return count == null ? 0 : count;
    }
}
