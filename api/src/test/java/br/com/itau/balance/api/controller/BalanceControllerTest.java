package br.com.itau.balance.api.controller;

import br.com.itau.balance.api.config.JacksonConfig;
import br.com.itau.balance.api.config.MessagesConfig;
import br.com.itau.balance.api.exception.AccountNotFoundException;
import br.com.itau.balance.api.exception.ApiExceptionHandler;
import br.com.itau.balance.api.exception.DependencyUnavailableException;
import br.com.itau.balance.api.i18n.Messages;
import br.com.itau.balance.api.mapper.BalanceResponseMapper;
import br.com.itau.balance.api.model.AccountBalance;
import br.com.itau.balance.api.service.BalanceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = BalanceController.class)
@Import({ApiExceptionHandler.class, JacksonConfig.class, MessagesConfig.class,
         Messages.class, BalanceResponseMapper.class})
class BalanceControllerTest {
    private static final String ACCOUNT_ID = "5b19c8b6-0cc4-4c72-a989-0c2ee15fa975";
    private static final String OWNER_ID = "315e3cfe-f4af-4cd2-b298-a449e614349a";
    private static final String TRANSACTION_ID = "8e8ae808-b154-48b5-9f3e-553935cc4543";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private BalanceService balanceService;

    @Test
    @DisplayName("200: JSON identico ao contrato do enunciado (JSONAssert STRICT)")
    void returnsContractShapeExactly() throws Exception {
        given(balanceService.findBalance(UUID.fromString(ACCOUNT_ID)))
                .willReturn(balance("183.12", "BRL", 1_751_641_364_589_998L));

        var body = mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();

        JSONAssert.assertEquals("""
                {
                  "id": "5b19c8b6-0cc4-4c72-a989-0c2ee15fa975",
                  "owner": "315e3cfe-f4af-4cd2-b298-a449e614349a",
                  "balance": { "amount": 183.12, "currency": "BRL" },
                  "updated_at": "2025-07-04T12:02:44.589998-03:00"
                }
                """, body, JSONCompareMode.STRICT);
        assertValidAgainstSchema(body);
    }

    @Test
    @DisplayName("amount e Number, nao string, e nao vem arredondado")
    void amountIsANumberWithoutRounding() throws Exception {
        given(balanceService.findBalance(any()))
                .willReturn(balance("183.123456", "BRL", 1_751_641_364_000_000L));

        var body = mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance.amount").isNumber())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("\"amount\":183.123456");
        assertThat(body).doesNotContain("\"amount\":\"");
        assertThat(body).doesNotContain("E+");
        assertValidAgainstSchema(body);
    }

    @Test
    @DisplayName("saldo zero serializa como 0.00, nao como 0E-2")
    void zeroBalanceIsPlain() throws Exception {
        given(balanceService.findBalance(any())).willReturn(balance("0.00", "BRL", 1_751_641_364_000_000L));

        var body = mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("\"amount\":0.00");
        assertValidAgainstSchema(body);
    }

    @Test
    @DisplayName("qualquer moeda ISO-4217 e exposta como recebida")
    void exposesAnyIsoCurrency() throws Exception {
        given(balanceService.findBalance(any())).willReturn(balance("1000", "JPY", 1_751_641_364_000_000L));

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance.currency").value("JPY"));
    }

    @Test
    @DisplayName("404: ProblemDetail com type, title e detail vindos do bundle i18n")
    void returnsNotFoundAsProblemDetail() throws Exception {
        var accountId = UUID.fromString(ACCOUNT_ID);
        willThrow(new AccountNotFoundException(accountId)).given(balanceService).findBalance(accountId);

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/account-not-found"))
                .andExpect(jsonPath("$.title").value("Conta nao encontrada"))
                .andExpect(jsonPath("$.detail").value("Nao existe saldo persistido para a conta informada"))
                .andExpect(jsonPath("$.instance").value("/balances/" + ACCOUNT_ID));
    }

    @Test
    @DisplayName("i18n: Accept-Language troca o texto do erro, sem tocar em codigo")
    void errorMessagesAreInternationalised() throws Exception {
        var accountId = UUID.fromString(ACCOUNT_ID);
        willThrow(new AccountNotFoundException(accountId)).given(balanceService).findBalance(any());

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID).header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Account not found"))
                .andExpect(jsonPath("$.detail").value("No balance is persisted for the given account"))

                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/account-not-found"));

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID).header(HttpHeaders.ACCEPT_LANGUAGE, "pt-BR"))
                .andExpect(jsonPath("$.title").value("Conta nao encontrada"));
    }

    @Test
    @DisplayName("idioma nao suportado cai no default pt-BR em vez de falhar")
    void unsupportedLanguageFallsBackToDefault() throws Exception {
        willThrow(new AccountNotFoundException(UUID.fromString(ACCOUNT_ID)))
                .given(balanceService).findBalance(any());

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID).header(HttpHeaders.ACCEPT_LANGUAGE, "ja-JP"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Conta nao encontrada"));
    }

    @Test
    @DisplayName("400: a deteccao e do Spring, mas o corpo vem do catalogo com i18n")
    void returnsBadRequestForNonUuid() throws Exception {
        var body = mockMvc.perform(get("/balances/{id}", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/invalid-account-id"))
                .andExpect(jsonPath("$.title").value("Identificador invalido"))
                .andExpect(jsonPath("$.detail").value("O parametro 'accountId' deve ser um UUID valido"))
                .andExpect(jsonPath("$.instance").value("/balances/abc"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body)
                .doesNotContain("MethodArgumentTypeMismatchException")
                .doesNotContain("java.lang")
                .doesNotContain("at br.com.itau");
    }

    @Test
    @DisplayName("400: `detail` nao ecoa o valor enviado pelo cliente")
    void badRequestDoesNotEchoUserInputInDetail() throws Exception {
        var body = mockMvc.perform(get("/balances/{id}", "abc<script>"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("O parametro 'accountId' deve ser um UUID valido"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("script"))))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("Failed to convert");
    }

    @Test
    @DisplayName("400 tambem e internacionalizado")
    void badRequestIsInternationalised() throws Exception {
        mockMvc.perform(get("/balances/{id}", "abc").header(HttpHeaders.ACCEPT_LANGUAGE, "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid identifier"))
                .andExpect(jsonPath("$.detail").value("Parameter 'accountId' must be a valid UUID"));
    }

    @Test
    @DisplayName("503 com Retry-After quando o banco esta fora")
    void returnsServiceUnavailable() throws Exception {
        willThrow(new DependencyUnavailableException("postgres-read", null))
                .given(balanceService).findBalance(any());

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.type").value("https://itau.com.br/problems/dependency-unavailable"))
                .andExpect(jsonPath("$.title").value("Servico temporariamente indisponivel"));
    }

    @Test
    @DisplayName("404 NAO leva Retry-After: so o transitorio convida a tentar de novo")
    void notFoundHasNoRetryAfter() throws Exception {
        willThrow(new AccountNotFoundException(UUID.fromString(ACCOUNT_ID)))
                .given(balanceService).findBalance(any());

        mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isNotFound())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("500 nao vaza detalhe interno")
    void returnsInternalErrorWithoutLeakingDetails() throws Exception {
        willThrow(new IllegalStateException("detalhe interno secreto"))
                .given(balanceService).findBalance(any());

        var body = mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title").value("Erro interno"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body)
                .doesNotContain("detalhe interno secreto")
                .doesNotContain("IllegalStateException");
    }

    @Test
    @DisplayName("o corpo de erro nao inventa traceId quando nao ha span ativo")
    void errorBodyOmitsTraceIdWhenThereIsNoSpan() throws Exception {
        willThrow(new AccountNotFoundException(UUID.fromString(ACCOUNT_ID)))
                .given(balanceService).findBalance(any());

        var body = mockMvc.perform(get("/balances/{id}", ACCOUNT_ID))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("traceId");
    }

    private void assertValidAgainstSchema(String body) throws Exception {
        var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(getClass().getResourceAsStream("/balance-response.schema.json"));
        var json = objectMapper.readTree(body);
        assertThat(schema.validate(json)).isEmpty();
    }

    private static AccountBalance balance(String amount, String currency, long timestampMicros) {
        return new AccountBalance(
                UUID.fromString(ACCOUNT_ID),
                UUID.fromString(OWNER_ID),
                new BigDecimal(amount),
                currency,
                null,
                UUID.fromString(TRANSACTION_ID),
                timestampMicros);
    }
}
