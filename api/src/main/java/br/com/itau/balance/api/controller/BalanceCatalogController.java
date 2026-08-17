package br.com.itau.balance.api.controller;

import br.com.itau.balance.api.dto.BalancePageResponse;
import br.com.itau.balance.api.mapper.BalancePageResponseMapper;
import br.com.itau.balance.api.service.BalanceCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/balances")
@Tag(name = "Saldos", description = "Consulta do saldo vigente de uma conta")
public final class BalanceCatalogController {
    private final BalanceCatalogService balanceCatalogService;
    private final BalancePageResponseMapper responseMapper;

    public BalanceCatalogController(BalanceCatalogService balanceCatalogService,
                                    BalancePageResponseMapper responseMapper) {
        this.balanceCatalogService = balanceCatalogService;
        this.responseMapper = responseMapper;
    }

    @GetMapping
    @Operation(
            summary = "Lista os saldos processados com paginacao",
            description = """
                    Retorna ao menos 15 registros por pagina e executa a paginacao no PostgreSQL.
                    Os filtros sao opcionais e combinados por AND. A ordenacao e estavel: transacao
                    mais recente primeiro e accountId como desempate.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina retornada"),
            @ApiResponse(responseCode = "400", description = "Parametro de consulta invalido",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Banco temporariamente indisponivel",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public BalancePageResponse listBalances(
            @Parameter(description = "Pagina baseada em zero")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Itens por pagina, entre 15 e 100")
            @RequestParam(defaultValue = "15") int size,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) UUID ownerId,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount) {
        var result = balanceCatalogService.search(
                accountId, ownerId, currency, minAmount, maxAmount, page, size);
        return responseMapper.toResponse(result);
    }
}
