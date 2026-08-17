package br.com.itau.balance.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Schema(name = "BalancePageResponse", description = "Pagina de snapshots de saldo processados")
public record BalancePageResponse(
        List<Item> items,
        Page page) {

    public record Item(
            UUID id,
            UUID owner,
            Balance balance,
            @JsonProperty("account_created_at") String accountCreatedAt,
            @JsonProperty("last_transaction") Transaction lastTransaction,
            @JsonProperty("ingested_at") String ingestedAt,
            @JsonProperty("updated_at") String updatedAt) {
    }

    public record Balance(
            BigDecimal amount,
            String currency) {
    }

    public record Transaction(
            UUID id,
            @JsonProperty("timestamp_micros") long timestampMicros,
            @JsonProperty("occurred_at") String occurredAt) {
    }

    public record Page(
            int number,
            int size,
            @JsonProperty("total_elements") long totalElements,
            @JsonProperty("total_pages") int totalPages,
            boolean first,
            boolean last) {
    }
}
