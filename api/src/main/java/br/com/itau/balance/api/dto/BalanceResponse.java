package br.com.itau.balance.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

@Schema(name = "BalanceResponse", description = "Saldo vigente de uma conta")
public record BalanceResponse(

        @JsonProperty("id")
        @Schema(description = "Identificador da conta (UUID)",
                example = "5b19c8b6-0cc4-4c72-a989-0c2ee15fa975")
        UUID id,

        @JsonProperty("owner")
        @Schema(description = "Identificador do titular (UUID)",
                example = "315e3cfe-f4af-4cd2-b298-a449e614349a")
        UUID owner,

        @JsonProperty("balance")
        Balance balance,

        @JsonProperty("updated_at")
        @Schema(description = "Timestamp da transacao que produziu o saldo (ISO-8601 com offset, 6 casas)",
                example = "2025-07-04T12:02:44.589998-03:00")
        String updatedAt) {
    @Schema(name = "Balance", description = "Valor e moeda do saldo")
    public record Balance(

            @JsonProperty("amount")
            @Schema(description = "Number JSON, sem notacao cientifica e sem arredondamento",
                    example = "183.12")
            BigDecimal amount,

            @JsonProperty("currency")
            @Schema(description = "Codigo ISO-4217", example = "BRL")
            String currency) {
    }
}
