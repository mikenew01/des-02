package br.com.itau.balance.consumer.adapter.in.sqs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TransactionMessage(Transaction transaction, Account account) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Transaction(
            String id,
            String type,
            BigDecimal amount,
            String currency,
            String status,
            Long timestamp) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Account(
            String id,
            String owner,
            @JsonProperty("created_at") String createdAt,
            String status,
            Balance balance) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Balance(BigDecimal amount, String currency) {
    }
}
