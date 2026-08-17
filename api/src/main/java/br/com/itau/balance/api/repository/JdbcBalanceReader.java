package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.exception.DependencyUnavailableException;
import br.com.itau.balance.api.model.AccountBalance;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.Optional;
import java.util.UUID;

@Component
public final class JdbcBalanceReader implements BalanceReader {
    private static final String SELECT_BY_ACCOUNT_ID = """
            SELECT account_id, owner_id, amount, currency, account_created_at,
                   last_transaction_id, last_transaction_timestamp
              FROM account_balance
             WHERE account_id = ?
            """;

    private static final String DEPENDENCY = "postgres-read";

    private final JdbcTemplate jdbcTemplate;
    private final AccountBalanceRowMapper rowMapper;

    public JdbcBalanceReader(JdbcTemplate jdbcTemplate, AccountBalanceRowMapper rowMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.rowMapper = rowMapper;
    }

    @Override
    public Optional<AccountBalance> findByAccountId(UUID accountId) {
        try {
            var rows = jdbcTemplate.query(SELECT_BY_ACCOUNT_ID, rowMapper, accountId);
            return rows.stream().findFirst();
        } catch (RuntimeException failure) {
            if (isTransient(failure)) {
                throw new DependencyUnavailableException(DEPENDENCY, failure);
            }
            throw failure;
        }
    }

    private static boolean isTransient(Throwable error) {
        for (var current = error; current != null; current = current.getCause()) {
            if (current instanceof TransientDataAccessException
                    || current instanceof RecoverableDataAccessException
                    || current instanceof CannotGetJdbcConnectionException
                    || current instanceof QueryTimeoutException
                    || current instanceof ConcurrencyFailureException
                    || current instanceof SQLTransientException
                    || current instanceof SQLRecoverableException
                    || current instanceof IOException) {
                return true;
            }

            if (current.getCause() == current) {
                break;
            }
        }
        return false;
    }
}
