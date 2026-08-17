package br.com.itau.balance.api.controller;

import br.com.itau.balance.api.dto.BalanceResponse;
import br.com.itau.balance.api.mapper.BalanceResponseMapper;
import br.com.itau.balance.api.service.BalanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/balances")
@Tag(name = "Saldos", description = "Consulta do saldo vigente de uma conta")
public final class BalanceController {
    private final BalanceService balanceService;
    private final BalanceResponseMapper responseMapper;

    public BalanceController(BalanceService balanceService, BalanceResponseMapper responseMapper) {
        this.balanceService = balanceService;
        this.responseMapper = responseMapper;
    }

    @GetMapping("/{accountId}")
    @Operation(
            summary = "Consulta o saldo mais atual de uma conta",
            description = """
                    Retorna o snapshot vigente do saldo.

                    `updated_at` e o timestamp da transacao que produziu o saldo (ISO-8601 com offset e 6
                    casas de fracao), nao o horario de gravacao — o que mantem a resposta estavel quando a
                    fila e reprocessada.

                    Corpos de erro seguem RFC 7807 (`application/problem+json`) e sao internacionalizados
                    pelo cabecalho `Accept-Language` (pt-BR e en).
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Saldo encontrado"),
            @ApiResponse(responseCode = "400", description = "accountId nao e um UUID valido",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Conta sem saldo persistido",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Dependencia indisponivel: banco inalcancavel ou timeout",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public BalanceResponse getBalance(
            @Parameter(description = "Identificador da conta (UUID)", required = true)
            @PathVariable UUID accountId) {
        var balance = balanceService.findBalance(accountId);
        return responseMapper.toResponse(balance);
    }
}
