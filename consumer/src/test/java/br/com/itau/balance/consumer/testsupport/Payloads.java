package br.com.itau.balance.consumer.testsupport;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

public final class Payloads {
    private static final String TEMPLATE =
            "{\"transaction\":{\"id\":\"%s\",\"type\":\"%s\",\"amount\":%s,\"currency\":\"%s\","
                    + "\"status\":\"%s\",\"timestamp\":%d},\"account\":{\"id\":\"%s\",\"owner\":\"%s\","
                    + "\"created_at\":\"%s\",\"status\":\"%s\",\"balance\":{\"amount\":%s,\"currency\":\"%s\"}}}";

    private Payloads() {
    }

    public static Builder builder() {
        return new Builder();
    }

    public static String sample() {
        return builder().build();
    }

    public static final class Builder {
        private String transactionId = "8e8ae808-b154-48b5-9f3e-553935cc4543";
        private String type = "CREDIT";
        private String transactionAmount = "97.07";
        private String transactionCurrency = "BRL";
        private String status = "APPROVED";
        private long timestamp = 1_751_641_364_589_998L;
        private String accountId = "5b19c8b6-0cc4-4c72-a989-0c2ee15fa975";
        private String owner = "315e3cfe-f4af-4cd2-b298-a449e614349a";
        private String createdAt = "1634874339";
        private String accountStatus = "ENABLED";
        private String balanceAmount = "183.12";
        private String balanceCurrency = "BRL";

        public Builder transactionId(UUID value) {
            this.transactionId = value.toString();
            return this;
        }

        public Builder rawTransactionId(String value) {
            this.transactionId = value;
            return this;
        }

        public Builder type(String value) {
            this.type = value;
            return this;
        }

        public Builder transactionAmount(String value) {
            this.transactionAmount = value;
            return this;
        }

        public Builder transactionCurrency(String value) {
            this.transactionCurrency = value;
            return this;
        }

        public Builder status(String value) {
            this.status = value;
            return this;
        }

        public Builder timestamp(long value) {
            this.timestamp = value;
            return this;
        }

        public Builder accountId(UUID value) {
            this.accountId = value.toString();
            return this;
        }

        public Builder rawAccountId(String value) {
            this.accountId = value;
            return this;
        }

        public Builder owner(UUID value) {
            this.owner = value.toString();
            return this;
        }

        public Builder rawOwner(String value) {
            this.owner = value;
            return this;
        }

        public Builder createdAt(String value) {
            this.createdAt = value;
            return this;
        }

        public Builder accountStatus(String value) {
            this.accountStatus = value;
            return this;
        }

        public Builder balanceAmount(String value) {
            this.balanceAmount = value;
            return this;
        }

        public Builder balanceAmount(BigDecimal value) {
            this.balanceAmount = value.toPlainString();
            return this;
        }

        public Builder balanceCurrency(String value) {
            this.balanceCurrency = value;
            return this;
        }

        public String build() {
            return String.format(Locale.ROOT, TEMPLATE,
                    transactionId, type, transactionAmount, transactionCurrency, status, timestamp,
                    accountId, owner, createdAt, accountStatus, balanceAmount, balanceCurrency);
        }
    }
}
