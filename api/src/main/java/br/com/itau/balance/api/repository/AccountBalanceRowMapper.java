package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.model.AccountBalance;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

@Component
public final class AccountBalanceRowMapper implements RowMapper<AccountBalance> {
    @Override
    public AccountBalance mapRow(ResultSet rs, int rowNum) throws SQLException {
        var createdAt = rs.getTimestamp("account_created_at");
        return new AccountBalance(
                rs.getObject("account_id", UUID.class),
                rs.getObject("owner_id", UUID.class),
                rs.getBigDecimal("amount"),
                rs.getString("currency").trim(),
                createdAt == null ? null : createdAt.toInstant(),
                rs.getObject("last_transaction_id", UUID.class),
                rs.getLong("last_transaction_timestamp"));
    }
}
