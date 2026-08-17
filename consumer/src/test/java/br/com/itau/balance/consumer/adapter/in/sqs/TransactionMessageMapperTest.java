package br.com.itau.balance.consumer.adapter.in.sqs;

import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.testsupport.Payloads;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionMessageMapperTest {
    private SimpleMeterRegistry registry;
    private TransactionMessageMapper mapper;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        ObjectMapper objectMapper = new ObjectMapper()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        mapper = new TransactionMessageMapper(objectMapper, new IngestionMetrics(registry, Clock.systemUTC()));
    }

    @Test
    @DisplayName("payload do enunciado e traduzido sem perder precisao (R22)")
    void mapsTheOfficialPayload() {
        IngestionCandidate candidate = mapper.toCandidate("msg-1", Payloads.sample(), 1);

        assertThat(candidate).isInstanceOf(IngestionCandidate.Valid.class);
        var snapshot = ((IngestionCandidate.Valid) candidate).snapshot();
        assertThat(snapshot.accountId()).isEqualTo(UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975"));
        assertThat(snapshot.ownerId()).isEqualTo(UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a"));
        assertThat(snapshot.lastTransactionId()).isEqualTo(UUID.fromString("8e8ae808-b154-48b5-9f3e-553935cc4543"));
        assertThat(snapshot.balance().amount()).isEqualByComparingTo("183.12");
        assertThat(snapshot.balance().currencyCode()).isEqualTo("BRL");

        assertThat(snapshot.lastTransactionTimestamp()).isEqualTo(1_751_641_364_589_998L);
        assertThat(snapshot.lastTransactionInstant().getNano()).isEqualTo(589_998_000);

        assertThat(snapshot.accountCreatedAt()).isEqualTo(Instant.ofEpochSecond(1_634_874_339L));
        assertThat(anomalies()).isZero();
    }

    @Test
    @DisplayName("o saldo NAO e somado: usamos o snapshot recebido (armadilha 8)")
    void usesSnapshotInsteadOfSummingTransactionAmount() {
        String payload = Payloads.builder()
                .transactionAmount("97.07")
                .balanceAmount("183.12")
                .build();

        var snapshot = valid(mapper.toCandidate("msg-1", payload, 1));
        assertThat(snapshot.balance().amount()).isEqualByComparingTo("183.12");
    }

    @Test
    @DisplayName("transacao REJECTED e aplicada normalmente: o saldo do payload e o vigente (C08)")
    void appliesRejectedTransactions() {
        String payload = Payloads.builder().status("REJECTED").balanceAmount("50.00").build();

        var snapshot = valid(mapper.toCandidate("msg-1", payload, 1));
        assertThat(snapshot.balance().amount()).isEqualByComparingTo("50.00");
        assertThat(anomalies()).isZero();
    }

    @Test
    void malformedJsonBecomesPoison() {
        assertPoison(mapper.toCandidate("msg-1", "{\"transaction\":", 1), "malformed_json");
    }

    @Test
    void missingRequiredObjectBecomesPoison() {
        assertPoison(mapper.toCandidate("msg-1", "{}", 1), "missing_required_object");
        assertPoison(mapper.toCandidate("msg-1",
                "{\"transaction\":{\"id\":\"8e8ae808-b154-48b5-9f3e-553935cc4543\"}}", 1),
                "missing_required_object");
    }

    @ParameterizedTest
    @DisplayName("identificadores nao canonicos sao poison (armadilha 11)")
    @CsvSource({
            "abc,invalid_account_id",
            "1-1-1-1-1,invalid_account_id",
            "5b19c8b60cc44c72a9890c2ee15fa975,invalid_account_id"
    })
    void nonCanonicalAccountIdBecomesPoison(String rawAccountId, String expectedReason) {
        assertPoison(mapper.toCandidate("msg-1",
                Payloads.builder().rawAccountId(rawAccountId).build(), 1), expectedReason);
    }

    @Test
    void nonUuidOwnerAndTransactionBecomePoison() {
        assertPoison(mapper.toCandidate("msg-1", Payloads.builder().rawOwner("xxx").build(), 1),
                "invalid_owner_id");
        assertPoison(mapper.toCandidate("msg-1", Payloads.builder().rawTransactionId("xxx").build(), 1),
                "invalid_transaction_id");
    }

    @ParameterizedTest
    @DisplayName("timestamp ausente ou nao positivo e poison")
    @CsvSource({"0", "-1"})
    void invalidTimestampBecomesPoison(long timestamp) {
        assertPoison(mapper.toCandidate("msg-1", Payloads.builder().timestamp(timestamp).build(), 1),
                "invalid_transaction_timestamp");
    }

    @Test
    void missingBalanceAmountBecomesPoison() {
        assertPoison(mapper.toCandidate("msg-1", Payloads.builder().balanceAmount("null").build(), 1),
                "missing_balance_amount");
    }

    @Test
    @DisplayName("moeda fora do ISO-4217 e poison; qualquer codigo valido e aceito (C12)")
    void invalidCurrencyBecomesPoisonButValidNonBrlIsAccepted() {
        assertPoison(mapper.toCandidate("msg-1", Payloads.builder().balanceCurrency("XYZ").build(), 1),
                "invalid_balance_currency");

        var snapshot = valid(mapper.toCandidate("msg-2",
                Payloads.builder().balanceCurrency("USD").transactionCurrency("USD").build(), 1));
        assertThat(snapshot.balance().currencyCode()).isEqualTo("USD");
    }

    @Test
    void poisonKeepsOriginalBodyAndReceiveCount() {
        String body = Payloads.builder().rawAccountId("abc").build();
        IngestionCandidate.Poison poison = (IngestionCandidate.Poison) mapper.toCandidate("msg-9", body, 7);

        assertThat(poison.body()).isEqualTo(body);
        assertThat(poison.sourceMessageId()).isEqualTo("msg-9");
        assertThat(poison.approximateReceiveCount()).isEqualTo(7);
    }

    @Test
    @DisplayName("moeda da transacao divergente do saldo persiste com anomalia, nunca DLQ (C16)")
    void currencyMismatchIsAnomalyNotPoison() {
        String payload = Payloads.builder().transactionCurrency("USD").balanceCurrency("BRL").build();

        var snapshot = valid(mapper.toCandidate("msg-1", payload, 1));
        assertThat(snapshot.balance().currencyCode()).isEqualTo("BRL");
        assertThat(anomalies("transaction_currency_mismatch")).isEqualTo(1);
    }

    @Test
    @DisplayName("transaction.amount negativo ou ausente e anomalia (C21)")
    void invalidTransactionAmountIsAnomaly() {
        valid(mapper.toCandidate("msg-1", Payloads.builder().transactionAmount("-5.00").build(), 1));
        assertThat(anomalies("invalid_transaction_amount")).isEqualTo(1);

        valid(mapper.toCandidate("msg-2", Payloads.builder().transactionAmount("null").build(), 1));
        assertThat(anomalies("invalid_transaction_amount")).isEqualTo(2);
    }

    @Test
    @DisplayName("type/status/account.status desconhecidos sao anomalia (C21)")
    void unknownEnumsAreAnomalies() {
        valid(mapper.toCandidate("msg-1", Payloads.builder().type("PIX").build(), 1));
        assertThat(anomalies("unknown_transaction_enum")).isEqualTo(1);

        valid(mapper.toCandidate("msg-2", Payloads.builder().status("PENDING").build(), 1));
        assertThat(anomalies("unknown_transaction_enum")).isEqualTo(2);

        valid(mapper.toCandidate("msg-3", Payloads.builder().accountStatus("BLOCKED").build(), 1));
        assertThat(anomalies("unknown_account_status")).isEqualTo(1);
    }

    @Test
    @DisplayName("created_at invalido vira null tolerante + anomalia, jamais poison (armadilha 1)")
    void createdAtIsToleratedNotFatal() {
        assertThat(valid(mapper.toCandidate("m1", Payloads.builder().createdAt("").build(), 1))
                .accountCreatedAt()).isNull();
        assertThat(valid(mapper.toCandidate("m2", Payloads.builder().createdAt("ontem").build(), 1))
                .accountCreatedAt()).isNull();
        assertThat(valid(mapper.toCandidate("m3", Payloads.builder().createdAt("-10").build(), 1))
                .accountCreatedAt()).isNull();
        assertThat(valid(mapper.toCandidate("m4", Payloads.builder().createdAt("99999999999").build(), 1))
                .accountCreatedAt()).isNull();

        assertThat(valid(mapper.toCandidate("m5", Payloads.builder().createdAt("1900000000").build(), 1))
                .accountCreatedAt()).isNull();

        assertThat(anomalies("invalid_created_at")).isEqualTo(5);
    }

    @Test
    @DisplayName("escala incomum persiste EXATAMENTE + anomalia; nunca arredonda (C22)")
    void unusualScaleIsPreservedExactly() {
        var snapshot = valid(mapper.toCandidate("msg-1",
                Payloads.builder().balanceAmount("183.123456").build(), 1));

        assertThat(snapshot.balance().amount()).isEqualTo(new BigDecimal("183.123456"));
        assertThat(anomalies("unusual_scale")).isEqualTo(1);
    }

    @Test
    @DisplayName("saldo zero e aceito e preservado com a escala recebida (C09)")
    void zeroBalanceIsAccepted() {
        var snapshot = valid(mapper.toCandidate("msg-1", Payloads.builder().balanceAmount("0.00").build(), 1));
        assertThat(snapshot.balance().amount()).isEqualByComparingTo("0.00");
    }

    private static br.com.itau.balance.consumer.domain.AccountBalance valid(IngestionCandidate candidate) {
        assertThat(candidate).isInstanceOf(IngestionCandidate.Valid.class);
        return ((IngestionCandidate.Valid) candidate).snapshot();
    }

    private static void assertPoison(IngestionCandidate candidate, String expectedReason) {
        assertThat(candidate).isInstanceOf(IngestionCandidate.Poison.class);
        assertThat(((IngestionCandidate.Poison) candidate).reason()).isEqualTo(expectedReason);
    }

    private double anomalies() {
        return registry.find("balance_ingestion_anomalies").counters().stream()
                .mapToDouble(counter -> counter.count()).sum();
    }

    private double anomalies(String kind) {
        var counter = registry.find("balance_ingestion_anomalies").tag("kind", kind).counter();
        return counter == null ? 0 : counter.count();
    }
}
