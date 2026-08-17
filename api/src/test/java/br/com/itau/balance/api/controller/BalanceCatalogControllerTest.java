package br.com.itau.balance.api.controller;

import br.com.itau.balance.api.config.JacksonConfig;
import br.com.itau.balance.api.config.MessagesConfig;
import br.com.itau.balance.api.exception.ApiExceptionHandler;
import br.com.itau.balance.api.exception.InvalidQueryException;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.mapper.BalancePageResponseMapper;
import br.com.itau.balance.api.model.AccountBalanceDetails;
import br.com.itau.balance.api.model.AccountBalancePage;
import br.com.itau.balance.api.service.BalanceCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BalanceCatalogController.class)
@Import({ApiExceptionHandler.class, JacksonConfig.class, MessagesConfig.class,
        Messages.class, BalancePageResponseMapper.class})
class BalanceCatalogControllerTest {
    private static final UUID ACCOUNT_ID = UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975");
    private static final UUID OWNER_ID = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BalanceCatalogService service;

    @Test
    void retornaPaginaComQuinzeItensPorPadrao() throws Exception {
        given(service.search(isNull(), isNull(), isNull(), isNull(), isNull(), anyInt(), anyInt()))
                .willReturn(page());

        mockMvc.perform(get("/balances"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items[0].id").value(ACCOUNT_ID.toString()))
                .andExpect(jsonPath("$.items[0].last_transaction.id").exists())
                .andExpect(jsonPath("$.items[0].last_transaction.timestamp_micros").isNumber())
                .andExpect(jsonPath("$.items[0].ingested_at").exists())
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(15))
                .andExpect(jsonPath("$.page.total_elements").value(31))
                .andExpect(jsonPath("$.page.total_pages").value(3));
    }

    @Test
    void erroDeFiltroSegueProblemDetail() throws Exception {
        given(service.search(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .willThrow(new InvalidQueryException("O saldo minimo nao pode ser maior que o saldo maximo"));

        mockMvc.perform(get("/balances").param("minAmount", "20").param("maxAmount", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/invalid-query"))
                .andExpect(jsonPath("$.title").value("Consulta invalida"));
    }

    @Test
    void paginaComFormatoInvalidoRetorna400SemVazarValor() throws Exception {
        mockMvc.perform(get("/balances").param("page", "abc<script>"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/invalid-query"))
                .andExpect(jsonPath("$.detail").value("O parametro 'page' possui formato invalido"));
    }

    private static AccountBalancePage page() {
        var item = new AccountBalanceDetails(
                ACCOUNT_ID, OWNER_ID, new BigDecimal("183.12"), "BRL", null,
                UUID.fromString("8e8ae808-b154-48b5-9f3e-553935cc4543"),
                1_751_641_364_589_998L, Instant.parse("2026-08-17T20:44:55Z"));
        return new AccountBalancePage(List.of(item), 0, 15, 31);
    }
}
