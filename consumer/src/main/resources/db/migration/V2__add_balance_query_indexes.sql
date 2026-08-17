CREATE INDEX IF NOT EXISTS idx_account_balance_recent
    ON account_balance (last_transaction_timestamp DESC, account_id ASC);

CREATE INDEX IF NOT EXISTS idx_account_balance_owner
    ON account_balance (owner_id);
