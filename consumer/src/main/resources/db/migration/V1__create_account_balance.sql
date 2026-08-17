CREATE TABLE account_balance (
    account_id                  UUID           PRIMARY KEY,
    owner_id                    UUID           NOT NULL,
    amount                      NUMERIC        NOT NULL,
    currency                    CHAR(3)        NOT NULL,
    account_created_at          TIMESTAMPTZ,
    last_transaction_id         UUID           NOT NULL,
    last_transaction_timestamp  BIGINT         NOT NULL,
    ingested_at                 TIMESTAMPTZ    NOT NULL DEFAULT now()
);

COMMENT ON COLUMN account_balance.last_transaction_timestamp IS
  'Epoch em microssegundos da transacao; relogio logico do last-write-wins e unica fonte do updated_at exposto na API';
COMMENT ON COLUMN account_balance.ingested_at IS
  'Momento da gravacao; uso operacional (lag, auditoria), nunca exposto como updated_at';
COMMENT ON COLUMN account_balance.amount IS
  'NUMERIC sem escala fixa: preserva exatamente o snapshot recebido, sem arredondar (ADR-011)';
COMMENT ON COLUMN account_balance.account_created_at IS
  'Metadado opcional; NULL quando a origem enviou created_at ausente ou implausivel (ADR-011)';
