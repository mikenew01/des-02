package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.exception.DependencyUnavailableException;
import br.com.itau.balance.api.model.AccountBalancePage;
import br.com.itau.balance.api.model.BalanceSearchCriteria;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.ArrayList;

@Component
public final class JdbcBalanceCatalogReader implements BalanceCatalogReader {
    private static final String SELECT_COLUMNS = """
            SELECT account_id, owner_id, amount, currency, account_created_at,
                   last_transaction_id, last_transaction_timestamp, ingested_at
              FROM account_balance
            """;
    private static final String DEPENDENCY = "postgres-read";

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final AccountBalanceDetailsRowMapper rowMapper;

    public JdbcBalanceCatalogReader(NamedParameterJdbcTemplate jdbcTemplate,
                                    AccountBalanceDetailsRowMapper rowMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.rowMapper = rowMapper;
    }

    @Override
    public AccountBalancePage search(BalanceSearchCriteria criteria) {
        var query = queryFor(criteria);
        try {
            var total = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM account_balance" + query.whereClause(),
                    query.parameters(), Long.class);

            query.parameters()
                    .addValue("limit", criteria.size())
                    .addValue("offset", criteria.offset());

            var content = jdbcTemplate.query(SELECT_COLUMNS + query.whereClause() + """
                     ORDER BY last_transaction_timestamp DESC, account_id ASC
                     LIMIT :limit OFFSET :offset
                    """, query.parameters(), rowMapper);

            return new AccountBalancePage(content, criteria.page(), criteria.size(), total == null ? 0 : total);
        } catch (RuntimeException failure) {
            if (isTransient(failure)) {
                throw new DependencyUnavailableException(DEPENDENCY, failure);
            }
            throw failure;
        }
    }

    private static Query queryFor(BalanceSearchCriteria criteria) {
        var clauses = new ArrayList<String>();
        var parameters = new MapSqlParameterSource();

        if (criteria.accountId() != null) {
            clauses.add("account_id = :accountId");
            parameters.addValue("accountId", criteria.accountId());
        }
        if (criteria.ownerId() != null) {
            clauses.add("owner_id = :ownerId");
            parameters.addValue("ownerId", criteria.ownerId());
        }
        if (criteria.currency() != null) {
            clauses.add("currency = :currency");
            parameters.addValue("currency", criteria.currency());
        }
        if (criteria.minAmount() != null) {
            clauses.add("amount >= :minAmount");
            parameters.addValue("minAmount", criteria.minAmount());
        }
        if (criteria.maxAmount() != null) {
            clauses.add("amount <= :maxAmount");
            parameters.addValue("maxAmount", criteria.maxAmount());
        }

        return new Query(clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses), parameters);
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

    private record Query(String whereClause, MapSqlParameterSource parameters) {
    }
}
