package br.com.itau.balance.consumer.adapter.out.persistence;

import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort.ApplyResult;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.Money;
import br.com.itau.balance.consumer.domain.TransactionOrder;
import br.com.itau.balance.consumer.testsupport.PostgresContainerSupport;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "app.ingestion.enabled=false")
class JdbcBalanceRepositoryIT extends PostgresContainerSupport {
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");

    @Autowired
    private BalanceRepositoryPort repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate ingestionTransactionTemplate;

    @BeforeEach
    void cleanTable() {
        jdbcTemplate.update("DELETE FROM account_balance");
    }

    @Test
    @DisplayName("insert novo aplica e preserva valor, moeda e microssegundos")
    void insertsNewAccountPreservingPrecision() {
        UUID accountId = UUID.randomUUID();
        AccountBalance snapshot = snapshot(accountId, "183.12", 1_751_641_364_589_998L,
                "11111111-1111-4111-8111-111111111111");

        assertThat(repository.upsertNewer(List.of(snapshot))).containsExactly(ApplyResult.APPLIED);

        AccountBalance stored = stored(accountId);
        assertThat(stored.balance().amount()).isEqualByComparingTo("183.12");
        assertThat(stored.balance().currencyCode()).isEqualTo("BRL");

        assertThat(stored.lastTransactionTimestamp()).isEqualTo(1_751_641_364_589_998L);
        assertThat(stored.lastTransactionInstant().getNano()).isEqualTo(589_998_000);
        assertThat(stored.accountCreatedAt()).isEqualTo(Instant.ofEpochSecond(1_634_874_339L));
    }

    @Test
    @DisplayName("escala incomum e gravada exatamente, sem arredondar (C22)")
    void storesUnusualScaleExactly() {
        UUID accountId = UUID.randomUUID();
        repository.upsertNewer(List.of(snapshot(accountId, "183.123456789", 1_000,
                "11111111-1111-4111-8111-111111111111")));

        assertThat(stored(accountId).balance().amount())
                .isEqualTo(new BigDecimal("183.123456789"));
    }

    @Test
    @DisplayName("timestamp maior vence e atualiza tambem o owner (C15)")
    void newerTimestampWinsAndUpdatesOwner() {
        UUID accountId = UUID.randomUUID();
        UUID newOwner = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
        repository.upsertNewer(List.of(snapshot(accountId, "10.00", 1_000,
                "11111111-1111-4111-8111-111111111111")));

        AccountBalance newer = new AccountBalance(accountId, newOwner,
                Money.of(new BigDecimal("99.99"), "BRL"), Instant.ofEpochSecond(1_634_874_339L),
                UUID.fromString("22222222-2222-4222-8222-222222222222"), 2_000);
        assertThat(repository.upsertNewer(List.of(newer))).containsExactly(ApplyResult.APPLIED);

        AccountBalance stored = stored(accountId);
        assertThat(stored.balance().amount()).isEqualByComparingTo("99.99");
        assertThat(stored.ownerId()).isEqualTo(newOwner);
    }

    @Test
    @DisplayName("created_at invalido posterior nao apaga metadado valido ja conhecido")
    void newerSnapshotWithInvalidCreatedAtPreservesKnownValue() {
        UUID accountId = UUID.randomUUID();
        Instant knownCreatedAt = Instant.ofEpochSecond(1_634_874_339L);
        repository.upsertNewer(List.of(snapshot(accountId, "10.00", 1_000,
                "11111111-1111-4111-8111-111111111111")));

        AccountBalance newerWithoutCreatedAt = new AccountBalance(accountId, OWNER,
                Money.of(new BigDecimal("20.00"), "BRL"), null,
                UUID.fromString("22222222-2222-4222-8222-222222222222"), 2_000);
        repository.upsertNewer(List.of(newerWithoutCreatedAt));

        assertThat(stored(accountId).accountCreatedAt()).isEqualTo(knownCreatedAt);
    }

    @Test
    @DisplayName("timestamp menor e ignorado; saldo preservado (C02)")
    void olderTimestampIsIgnored() {
        UUID accountId = UUID.randomUUID();
        repository.upsertNewer(List.of(snapshot(accountId, "50.00", 5_000,
                "22222222-2222-4222-8222-222222222222")));

        assertThat(repository.upsertNewer(List.of(snapshot(accountId, "10.00", 1_000,
                "11111111-1111-4111-8111-111111111111"))))
                .containsExactly(ApplyResult.NOT_APPLIED);

        assertThat(stored(accountId).balance().amount())
                .isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("duplicata exata e no-op (C01)")
    void exactDuplicateIsNoOp() {
        UUID accountId = UUID.randomUUID();
        AccountBalance snapshot = snapshot(accountId, "50.00", 5_000,
                "22222222-2222-4222-8222-222222222222");

        assertThat(repository.upsertNewer(List.of(snapshot))).containsExactly(ApplyResult.APPLIED);
        assertThat(repository.upsertNewer(List.of(snapshot))).containsExactly(ApplyResult.NOT_APPLIED);
        assertThat(countRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("empate de timestamp: o SQL compara uuid::text igual ao dominio (C04, armadilha 11)")
    void tieBreakMatchesDomainComparator() {
        UUID accountId = UUID.randomUUID();

        AccountBalance withZeros = snapshot(accountId, "10.00", 7_000,
                "00000000-0000-0000-0000-000000000000");
        AccountBalance withHighBit = snapshot(accountId, "77.00", 7_000,
                "ffffffff-ffff-ffff-ffff-ffffffffffff");

        repository.upsertNewer(List.of(withZeros));
        assertThat(repository.upsertNewer(List.of(withHighBit))).containsExactly(ApplyResult.APPLIED);
        assertThat(stored(accountId).balance().amount())
                .isEqualByComparingTo("77.00");

        assertThat(TransactionOrder.isNewer(withHighBit, withZeros)).isTrue();
    }

    @Test
    @DisplayName("empate com UUID menor nao aplica")
    void tieBreakRejectsSmallerUuid() {
        UUID accountId = UUID.randomUUID();
        repository.upsertNewer(List.of(snapshot(accountId, "77.00", 7_000,
                "99999999-9999-4999-8999-999999999999")));

        assertThat(repository.upsertNewer(List.of(snapshot(accountId, "10.00", 7_000,
                "11111111-1111-4111-8111-111111111111"))))
                .containsExactly(ApplyResult.NOT_APPLIED);
        assertThat(stored(accountId).balance().amount())
                .isEqualByComparingTo("77.00");
    }

    @Test
    @DisplayName("mesma conta duas vezes no mesmo batch: a mais nova prevalece")
    void sameAccountTwiceInSameBatch() {
        UUID accountId = UUID.randomUUID();
        List<ApplyResult> results = repository.upsertNewer(List.of(
                snapshot(accountId, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                snapshot(accountId, "20.00", 2_000, "22222222-2222-4222-8222-222222222222")));

        assertThat(results).containsExactly(ApplyResult.APPLIED, ApplyResult.APPLIED);
        assertThat(stored(accountId).balance().amount())
                .isEqualByComparingTo("20.00");
        assertThat(countRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("batch com contas distintas resolve cada linha independentemente")
    void batchWithDistinctAccountsResolvesPerRow() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        repository.upsertNewer(List.of(snapshot(first, "99.00", 9_000,
                "99999999-9999-4999-8999-999999999999")));

        List<ApplyResult> results = repository.upsertNewer(List.of(
                snapshot(first, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                snapshot(second, "20.00", 1_000, "22222222-2222-4222-8222-222222222222")));

        assertThat(results).containsExactly(ApplyResult.NOT_APPLIED, ApplyResult.APPLIED);
    }

    @Test
    @DisplayName("qualquer permutacao de entrega converge para o mesmo estado (C13, C20)")
    void convergesForEveryPermutation() {
        UUID accountId = UUID.randomUUID();
        List<AccountBalance> snapshots = List.of(
                snapshot(accountId, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                snapshot(accountId, "35.00", 3_000, "33333333-3333-4333-8333-333333333333"),
                snapshot(accountId, "77.00", 3_000, "99999999-9999-4999-8999-999999999999"),
                snapshot(accountId, "22.00", 2_000, "22222222-2222-4222-8222-222222222222"));

        Random random = new Random(7);
        AccountBalance expected = snapshots.stream().max(TransactionOrder.COMPARATOR).orElseThrow();

        for (int round = 0; round < 20; round++) {
            jdbcTemplate.update("DELETE FROM account_balance");
            List<AccountBalance> shuffled = new ArrayList<>(snapshots);
            Collections.shuffle(shuffled, random);

            shuffled.forEach(snapshot -> repository.upsertNewer(List.of(snapshot)));
            shuffled.forEach(snapshot -> repository.upsertNewer(List.of(snapshot)));

            AccountBalance stored = stored(accountId);
            assertThat(stored.lastTransactionId()).isEqualTo(expected.lastTransactionId());
            assertThat(stored.balance().amount()).isEqualByComparingTo(expected.balance().amount());
        }
    }

    @Test
    @DisplayName("concorrencia: o row lock do ON CONFLICT resolve sem lock de aplicacao")
    void concurrentWritersConvergeWithoutApplicationLock() throws Exception {
        UUID accountId = UUID.randomUUID();
        int writers = 16;
        List<AccountBalance> snapshots = new ArrayList<>();
        for (int i = 0; i < writers; i++) {
            snapshots.add(snapshot(accountId, i + ".00", 1_000L + i,
                    String.format("%08d-0000-4000-8000-000000000000", i)));
        }

        CountDownLatch startGate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(writers)) {
            List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (AccountBalance snapshot : snapshots) {
                futures.add(pool.submit(() -> {
                    startGate.await();
                    repository.upsertNewer(List.of(snapshot));
                    return null;
                }));
            }
            startGate.countDown();
            for (var future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        AccountBalance stored = stored(accountId);
        assertThat(stored.lastTransactionTimestamp()).isEqualTo(1_000L + writers - 1);
        assertThat(countRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("falha no meio do batch faz rollback do batch inteiro")
    void batchIsAtomic() {
        jdbcTemplate.execute("ALTER TABLE account_balance ADD CONSTRAINT tmp_no_negative CHECK (amount >= 0)");
        try {
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();

            assertThatThrownBy(() -> repository.upsertNewer(List.of(
                    snapshot(first, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                    snapshot(second, "-1.00", 1_000, "22222222-2222-4222-8222-222222222222"))))
                    .isInstanceOf(DataIntegrityViolationException.class);

            assertThat(countRows()).isZero();
        } finally {
            jdbcTemplate.execute("ALTER TABLE account_balance DROP CONSTRAINT tmp_no_negative");
        }
    }

    @Test
    @DisplayName("retry apos falha transitoria abre transacao NOVA, nunca reusa rollback-only (C19)")
    void retryUsesFreshTransaction() {
        AtomicInteger attempts = new AtomicInteger();
        JdbcTemplate flakyJdbc = new JdbcTemplate(jdbcTemplate.getDataSource()) {
            @Override
            public int[] batchUpdate(String sql, BatchPreparedStatementSetter setter) {
                if (attempts.incrementAndGet() == 1) {
                    throw new TransientDataAccessResourceException("conexao caiu no meio do batch");
                }
                return super.batchUpdate(sql, setter);
            }
        };
        JdbcBalanceRepository flakyRepository = new JdbcBalanceRepository(flakyJdbc,
                ingestionTransactionTemplate, new RetryWithJitter(3, Duration.ofMillis(1), Duration.ofMillis(2)),
                CircuitBreaker.ofDefaults("write"), new SimpleMeterRegistry());

        UUID accountId = UUID.randomUUID();
        assertThat(flakyRepository.upsertNewer(List.of(snapshot(accountId, "42.00", 1_000,
                "11111111-1111-4111-8111-111111111111"))))
                .containsExactly(ApplyResult.APPLIED);

        assertThat(attempts).hasValue(2);

        assertThat(stored(accountId)).isNotNull();
    }

    @Test
    void contaInexistenteNaoTemLinha() {
        assertThat(stored(UUID.randomUUID())).isNull();
    }

    @Test
    void upsertVazioNaoVaiAoBanco() {
        assertThat(repository.upsertNewer(List.of())).isEmpty();
        assertThat(repository.upsertNewer(null)).isEmpty();
    }

    @Test
    @DisplayName("Flyway falha em schema inesperadamente nao vazio em vez de mascarar configuracao")
    void flywayRejectsUnexpectedNonEmptySchema() {
        String schema = "unexpected_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.execute("CREATE SCHEMA " + schema);
        try {
            jdbcTemplate.execute("CREATE TABLE " + schema + ".legacy_data (id integer primary key)");
            Flyway flyway = Flyway.configure()
                    .dataSource(jdbcTemplate.getDataSource())
                    .schemas(schema)
                    .defaultSchema(schema)
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(false)
                    .load();

            assertThatThrownBy(flyway::migrate)
                    .isInstanceOf(FlywayException.class)
                    .hasMessageContaining("non-empty schema");
        } finally {
            jdbcTemplate.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    @DisplayName("ingested_at e operacional e muda no replay; last_transaction_timestamp nao (ADR-006)")
    void ingestedAtIsOperationalOnly() throws Exception {
        UUID accountId = UUID.randomUUID();
        repository.upsertNewer(List.of(snapshot(accountId, "10.00", 1_000,
                "11111111-1111-4111-8111-111111111111")));
        Map<String, Object> first = jdbcTemplate.queryForMap(
                "SELECT ingested_at, last_transaction_timestamp FROM account_balance WHERE account_id = ?", accountId);

        Thread.sleep(10);
        repository.upsertNewer(List.of(snapshot(accountId, "20.00", 2_000,
                "22222222-2222-4222-8222-222222222222")));
        Map<String, Object> second = jdbcTemplate.queryForMap(
                "SELECT ingested_at, last_transaction_timestamp FROM account_balance WHERE account_id = ?", accountId);

        assertThat(second.get("ingested_at")).isNotEqualTo(first.get("ingested_at"));
        assertThat(second.get("last_transaction_timestamp")).isEqualTo(2_000L);

        assertThat(columnExists("balance_updated_at")).isFalse();
        assertThat(columnExists("last_transaction_timestamp")).isTrue();
    }

    private boolean columnExists(String column) {
        Integer found = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM information_schema.columns "
                        + "WHERE table_name = 'account_balance' AND column_name = ?", Integer.class, column);
        return found != null && found > 0;
    }

    private AccountBalance stored(UUID accountId) {
        return jdbcTemplate.query("""
                SELECT account_id, owner_id, amount, currency, account_created_at,
                       last_transaction_id, last_transaction_timestamp
                  FROM account_balance
                 WHERE account_id = ?
                """, (rs, rowNum) -> {
            java.sql.Timestamp createdAt = rs.getTimestamp("account_created_at");
            return new AccountBalance(
                    rs.getObject("account_id", UUID.class),
                    rs.getObject("owner_id", UUID.class),
                    Money.of(rs.getBigDecimal("amount"), rs.getString("currency").trim()),
                    createdAt == null ? null : createdAt.toInstant(),
                    rs.getObject("last_transaction_id", UUID.class),
                    rs.getLong("last_transaction_timestamp"));
        }, accountId).stream().findFirst().orElse(null);
    }

    private int countRows() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM account_balance", Integer.class);
        return count == null ? 0 : count;
    }

    private static AccountBalance snapshot(UUID accountId, String amount, long timestampMicros,
                                           String transactionId) {
        return new AccountBalance(accountId, OWNER, Money.of(new BigDecimal(amount), "BRL"),
                Instant.ofEpochSecond(1_634_874_339L), UUID.fromString(transactionId), timestampMicros);
    }
}
