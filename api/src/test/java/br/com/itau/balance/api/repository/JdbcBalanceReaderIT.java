package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.model.AccountBalance;
import br.com.itau.balance.api.model.BalanceSearchCriteria;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class JdbcBalanceReaderIT {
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
            .withDatabaseName("balance").withUsername("balance").withPassword("balance");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        registry.add("spring.datasource.hikari.read-only", () -> "false");
    }

    @Autowired
    private BalanceReader balanceReader;

    @Autowired
    private BalanceCatalogReader balanceCatalogReader;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void prepareSchema() {
        jdbcTemplate.execute(SCHEMA);
        jdbcTemplate.update("DELETE FROM account_balance");
    }

    @Test
    @DisplayName("le a linha preservando valor exato, moeda e microssegundos")
    void readsRowPreservingPrecision() {
        var accountId = UUID.randomUUID();
        var ownerId = UUID.randomUUID();
        var transactionId = UUID.randomUUID();
        insert(accountId, ownerId, "183.12", "BRL", transactionId, 1_751_641_364_589_998L);

        var stored = balanceReader.findByAccountId(accountId).orElseThrow();

        assertThat(stored.accountId()).isEqualTo(accountId);
        assertThat(stored.ownerId()).isEqualTo(ownerId);
        assertThat(stored.amount()).isEqualByComparingTo("183.12");

        assertThat(stored.currency()).isEqualTo("BRL");
        assertThat(stored.lastTransactionId()).isEqualTo(transactionId);
        assertThat(stored.lastTransactionTimestamp()).isEqualTo(1_751_641_364_589_998L);
        assertThat(stored.lastTransactionInstant().getNano()).isEqualTo(589_998_000);
    }

    @Test
    @DisplayName("escala incomum gravada pelo consumer NAO e arredondada na leitura")
    void doesNotRoundUnusualScale() {
        var accountId = UUID.randomUUID();
        insert(accountId, UUID.randomUUID(), "183.123456789", "BRL", UUID.randomUUID(), 1_000);

        assertThat(balanceReader.findByAccountId(accountId).orElseThrow().amount())
                .isEqualTo(new BigDecimal("183.123456789"));
    }

    @Test
    @DisplayName("account_created_at nulo e valido: e metadado opcional do lado do consumer")
    void toleratesNullAccountCreatedAt() {
        var accountId = UUID.randomUUID();
        insert(accountId, UUID.randomUUID(), "10.00", "BRL", UUID.randomUUID(), 1_000);

        assertThat(balanceReader.findByAccountId(accountId).orElseThrow().accountCreatedAt()).isNull();
    }

    @Test
    @DisplayName("account_created_at preenchido volta como Instant")
    void mapsAccountCreatedAt() {
        var accountId = UUID.randomUUID();
        insert(accountId, UUID.randomUUID(), "10.00", "BRL", UUID.randomUUID(), 1_000);
        jdbcTemplate.update("UPDATE account_balance SET account_created_at = ? WHERE account_id = ?",
                java.sql.Timestamp.from(Instant.ofEpochSecond(1_634_874_339L)), accountId);

        assertThat(balanceReader.findByAccountId(accountId).orElseThrow().accountCreatedAt())
                .isEqualTo(Instant.ofEpochSecond(1_634_874_339L));
    }

    @Test
    @DisplayName("qualquer moeda ISO-4217 gravada pelo consumer e lida sem restricao")
    void readsAnyCurrency() {
        var accountId = UUID.randomUUID();
        insert(accountId, UUID.randomUUID(), "1000", "JPY", UUID.randomUUID(), 1_000);

        assertThat(balanceReader.findByAccountId(accountId).orElseThrow().currency()).isEqualTo("JPY");
    }

    @Test
    void contaInexistenteRetornaVazio() {
        assertThat(balanceReader.findByAccountId(UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("pagina no banco com limite, offset, total e ordem estavel")
    void paginaNoBanco() {
        var ownerId = UUID.randomUUID();
        for (var index = 0; index < 20; index++) {
            insert(UUID.randomUUID(), ownerId, Integer.toString(index), "BRL",
                    UUID.randomUUID(), 1_000L + index);
        }

        var first = balanceCatalogReader.search(new BalanceSearchCriteria(
                null, null, null, null, null, 0, 15));
        var second = balanceCatalogReader.search(new BalanceSearchCriteria(
                null, null, null, null, null, 1, 15));

        assertThat(first.content()).hasSize(15);
        assertThat(first.totalElements()).isEqualTo(20);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.first()).isTrue();
        assertThat(first.last()).isFalse();
        assertThat(first.content().getFirst().lastTransactionTimestamp()).isEqualTo(1_019L);
        assertThat(first.content().getFirst().ingestedAt()).isNotNull();
        assertThat(second.content()).hasSize(5);
        assertThat(second.last()).isTrue();
        assertThat(second.content().getLast().lastTransactionTimestamp()).isEqualTo(1_000L);
    }

    @Test
    @DisplayName("combina filtros por IDs, moeda e faixa de saldo")
    void combinaFiltros() {
        var selectedAccount = UUID.randomUUID();
        var selectedOwner = UUID.randomUUID();
        insert(selectedAccount, selectedOwner, "25.00", "USD", UUID.randomUUID(), 2_000L);
        insert(UUID.randomUUID(), selectedOwner, "50.00", "BRL", UUID.randomUUID(), 3_000L);
        insert(UUID.randomUUID(), UUID.randomUUID(), "25.00", "USD", UUID.randomUUID(), 4_000L);

        var result = balanceCatalogReader.search(new BalanceSearchCriteria(
                selectedAccount, selectedOwner, "USD", new BigDecimal("20"),
                new BigDecimal("30"), 0, 15));

        assertThat(result.totalElements()).isOne();
        assertThat(result.content()).singleElement()
                .extracting(details -> details.accountId())
                .isEqualTo(selectedAccount);
    }

    private void insert(UUID accountId, UUID ownerId, String amount, String currency,
                        UUID transactionId, long timestampMicros) {
        jdbcTemplate.update("""
                INSERT INTO account_balance (account_id, owner_id, amount, currency,
                    last_transaction_id, last_transaction_timestamp)
                VALUES (?,?,?,?,?,?)
                """, accountId, ownerId, new BigDecimal(amount), currency, transactionId, timestampMicros);
    }
}
