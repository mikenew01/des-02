package br.com.itau.balance.consumer.adapter.out.persistence;

import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import br.com.itau.balance.consumer.adapter.out.resilience.TransientFailures;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.exception.DependencyUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class JdbcBalanceRepository implements BalanceRepositoryPort {
    static final String UPSERT_SQL = """
            INSERT INTO account_balance (
              account_id, owner_id, amount, currency, account_created_at,
              last_transaction_id, last_transaction_timestamp, ingested_at
            ) VALUES (?,?,?,?,?,?,?, now())
            ON CONFLICT (account_id) DO UPDATE SET
              owner_id                   = EXCLUDED.owner_id,
              amount                     = EXCLUDED.amount,
              currency                   = EXCLUDED.currency,
              account_created_at         = COALESCE(EXCLUDED.account_created_at,
                                                    account_balance.account_created_at),
              last_transaction_id        = EXCLUDED.last_transaction_id,
              last_transaction_timestamp = EXCLUDED.last_transaction_timestamp,
              ingested_at                = now()
            WHERE account_balance.last_transaction_timestamp < EXCLUDED.last_transaction_timestamp
               OR (account_balance.last_transaction_timestamp = EXCLUDED.last_transaction_timestamp
                   AND account_balance.last_transaction_id::text < EXCLUDED.last_transaction_id::text)
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final RetryWithJitter retry;
    private final CircuitBreaker writeBreaker;
    private final Timer upsertTimer;

    public JdbcBalanceRepository(JdbcTemplate jdbc,
                                 TransactionTemplate transactionTemplate,
                                 RetryWithJitter retry,
                                 CircuitBreaker writeBreaker,
                                 MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.transactionTemplate = transactionTemplate;
        this.retry = retry;
        this.writeBreaker = writeBreaker;
        this.upsertTimer = Timer.builder("balance_repository_upsert_duration_seconds")
                .description("Duracao do UPSERT condicional em lote")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(meterRegistry);
    }

    @Override
    public List<ApplyResult> upsertNewer(List<AccountBalance> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            return List.of();
        }
        long startedAt = System.nanoTime();
        try {
            int[] rowsPerSnapshot = retry.execute("account_balance.upsert", TransientFailures::isTransient,
                    () -> writeBreaker.executeCallable(

                            () -> transactionTemplate.execute(status -> batchUpsert(snapshots))));
            return toResults(rowsPerSnapshot, snapshots.size());
        } catch (CallNotPermittedException circuitOpen) {
            throw new DependencyUnavailableException("postgres-write",
                    "circuito de escrita aberto", circuitOpen);
        } catch (RuntimeException failure) {
            if (TransientFailures.isTransient(failure)) {
                throw new DependencyUnavailableException("postgres-write",
                        "falha transitoria ao gravar saldo", failure);
            }
            throw failure;
        } finally {
            upsertTimer.record(System.nanoTime() - startedAt, TimeUnit.NANOSECONDS);
        }
    }

    private int[] batchUpsert(List<AccountBalance> snapshots) {
        return jdbc.batchUpdate(UPSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                AccountBalance snapshot = snapshots.get(index);
                ps.setObject(1, snapshot.accountId());
                ps.setObject(2, snapshot.ownerId());
                ps.setBigDecimal(3, snapshot.balance().amount());
                ps.setString(4, snapshot.balance().currencyCode());
                if (snapshot.accountCreatedAt() == null) {
                    ps.setNull(5, Types.TIMESTAMP_WITH_TIMEZONE);
                } else {
                    ps.setTimestamp(5, Timestamp.from(snapshot.accountCreatedAt()));
                }
                ps.setObject(6, snapshot.lastTransactionId());
                ps.setLong(7, snapshot.lastTransactionTimestamp());
            }

            @Override
            public int getBatchSize() {
                return snapshots.size();
            }
        });
    }

    private static List<ApplyResult> toResults(int[] rowsPerSnapshot, int expectedSize) {
        List<ApplyResult> results = new ArrayList<>(expectedSize);
        for (int i = 0; i < expectedSize; i++) {
            int affected = rowsPerSnapshot != null && i < rowsPerSnapshot.length ? rowsPerSnapshot[i] : 0;

            results.add(affected > 0 || affected == java.sql.Statement.SUCCESS_NO_INFO
                    ? ApplyResult.APPLIED
                    : ApplyResult.NOT_APPLIED);
        }
        return results;
    }
}
