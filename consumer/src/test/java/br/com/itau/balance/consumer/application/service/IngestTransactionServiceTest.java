package br.com.itau.balance.consumer.application.service;

import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase.IngestionOutcome;
import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.Money;
import br.com.itau.balance.consumer.domain.exception.DependencyUnavailableException;
import br.com.itau.balance.consumer.testsupport.InMemoryBalanceRepository;
import br.com.itau.balance.consumer.testsupport.RecordingDeadLetterPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IngestTransactionServiceTest {
    private static final UUID ACCOUNT_A = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID ACCOUNT_B = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");

    private InMemoryBalanceRepository repository;
    private RecordingDeadLetterPort deadLetter;
    private IngestTransactionService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryBalanceRepository();
        deadLetter = new RecordingDeadLetterPort();
        service = new IngestTransactionService(repository, deadLetter);
    }

    @Test
    void loteVazioNaoTocaDependencias() {
        assertThat(service.ingest(List.of())).isEqualTo(IngestionOutcome.empty());
        assertThat(service.ingest(null)).isEqualTo(IngestionOutcome.empty());
        assertThat(repository.upsertCalls()).isZero();
    }

    @Test
    @DisplayName("duas mensagens da mesma conta no mesmo lote: so a mais nova e escrita (C03)")
    void collapsesSameAccountWithinBatch() {
        IngestionOutcome outcome = service.ingest(List.of(
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                valid("m2", ACCOUNT_A, "20.00", 2_000, "22222222-2222-4222-8222-222222222222"),
                valid("m3", ACCOUNT_A, "15.00", 1_500, "33333333-3333-4333-8333-333333333333")));

        assertThat(repository.upsertCalls()).isEqualTo(1);
        assertThat(outcome.applied()).isEqualTo(1);
        assertThat(outcome.notApplied()).isEqualTo(2);
        assertThat(repository.state().get(ACCOUNT_A).balance().amount()).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("contas diferentes no mesmo lote viram um unico UPSERT em batch")
    void batchesDistinctAccountsInASingleCall() {
        IngestionOutcome outcome = service.ingest(List.of(
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                valid("m2", ACCOUNT_B, "20.00", 1_000, "22222222-2222-4222-8222-222222222222")));

        assertThat(repository.upsertCalls()).isEqualTo(1);
        assertThat(outcome.applied()).isEqualTo(2);
        assertThat(outcome.notApplied()).isZero();
    }

    @Test
    @DisplayName("mensagem fora de ordem e ignorada; saldo preservado (C02)")
    void ignoresOutOfOrderMessage() {
        service.ingest(List.of(valid("m1", ACCOUNT_A, "50.00", 5_000, "22222222-2222-4222-8222-222222222222")));
        IngestionOutcome outcome = service.ingest(
                List.of(valid("m2", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111")));

        assertThat(outcome.applied()).isZero();
        assertThat(outcome.notApplied()).isEqualTo(1);
        assertThat(repository.state().get(ACCOUNT_A).balance().amount()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("duplicata exata e no-op contabilizado como not_applied (C01)")
    void duplicateIsNoOp() {
        IngestionCandidate message = valid("m1", ACCOUNT_A, "50.00", 5_000, "22222222-2222-4222-8222-222222222222");
        service.ingest(List.of(message));
        IngestionOutcome outcome = service.ingest(List.of(message));

        assertThat(outcome.applied()).isZero();
        assertThat(outcome.notApplied()).isEqualTo(1);
    }

    @Test
    @DisplayName("empate de timestamp: maior UUID vence, em qualquer ordem de chegada (C04)")
    void tieBreaksDeterministically() {
        IngestionCandidate lower = valid("m1", ACCOUNT_A, "10.00", 7_000, "11111111-1111-4111-8111-111111111111");
        IngestionCandidate higher = valid("m2", ACCOUNT_A, "99.00", 7_000, "99999999-9999-4999-8999-999999999999");

        service.ingest(List.of(lower, higher));
        assertThat(repository.state().get(ACCOUNT_A).balance().amount()).isEqualByComparingTo("99.00");

        setUp();
        service.ingest(List.of(higher, lower));
        assertThat(repository.state().get(ACCOUNT_A).balance().amount()).isEqualByComparingTo("99.00");
    }

    @Test
    @DisplayName("poison vai para a DLQ enquanto as validas do mesmo lote sao persistidas (C05)")
    void poisonGoesToDlqWithoutBlockingValidMessages() {
        IngestionOutcome outcome = service.ingest(List.of(
                new IngestionCandidate.Poison("p1", "{corrompido", "malformed_json", 1),
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                new IngestionCandidate.Poison("p2", "{}", "missing_required_object", 3)));

        assertThat(outcome.applied()).isEqualTo(1);
        assertThat(outcome.poison()).isEqualTo(2);
        assertThat(outcome.total()).isEqualTo(3);
        assertThat(deadLetter.published()).hasSize(2);
        assertThat(repository.state()).containsKey(ACCOUNT_A);
    }

    @Test
    @DisplayName("banco indisponivel: excecao propaga e a DLQ nao e tocada (C10)")
    void databaseFailurePropagatesBeforeDlq() {
        repository.makeUnavailable();

        assertThatThrownBy(() -> service.ingest(List.of(
                new IngestionCandidate.Poison("p1", "{corrompido", "malformed_json", 1),
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"))))
                .isInstanceOf(DependencyUnavailableException.class);

        assertThat(deadLetter.published()).isEmpty();
    }

    @Test
    @DisplayName("DLQ indisponivel: excecao propaga, lote nao e confirmado (C18)")
    void dlqFailurePropagates() {
        deadLetter.makeUnavailable();

        assertThatThrownBy(() -> service.ingest(List.of(
                new IngestionCandidate.Poison("p1", "{corrompido", "malformed_json", 1))))
                .isInstanceOf(DependencyUnavailableException.class);
    }

    @Test
    @DisplayName("replay total da fila produz estado final identico (C13)")
    void replayIsIdempotent() {
        List<IngestionCandidate> stream = List.of(
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                valid("m2", ACCOUNT_A, "35.00", 3_000, "33333333-3333-4333-8333-333333333333"),
                valid("m3", ACCOUNT_B, "80.00", 2_000, "22222222-2222-4222-8222-222222222222"));

        stream.forEach(message -> service.ingest(List.of(message)));
        var afterFirstPass = repository.state();

        stream.forEach(message -> service.ingest(List.of(message)));
        assertThat(repository.state()).isEqualTo(afterFirstPass);
    }

    @Test
    @DisplayName("qualquer permutacao de entrega converge para o mesmo estado (C20)")
    void convergesForEveryDeliveryPermutation() {
        List<IngestionCandidate> stream = new ArrayList<>(List.of(
                valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111"),
                valid("m2", ACCOUNT_A, "35.00", 3_000, "33333333-3333-4333-8333-333333333333"),
                valid("m3", ACCOUNT_A, "77.00", 3_000, "99999999-9999-4999-8999-999999999999"),
                valid("m4", ACCOUNT_B, "80.00", 2_000, "22222222-2222-4222-8222-222222222222"),
                valid("m5", ACCOUNT_B, "12.00", 1_000, "44444444-4444-4444-8444-444444444444")));

        service.ingest(stream);
        var expected = repository.state();
        assertThat(expected.get(ACCOUNT_A).balance().amount()).isEqualByComparingTo("77.00");
        assertThat(expected.get(ACCOUNT_B).balance().amount()).isEqualByComparingTo("80.00");

        Random random = new Random(42);
        for (int round = 0; round < 50; round++) {
            setUp();
            List<IngestionCandidate> shuffled = new ArrayList<>(stream);
            Collections.shuffle(shuffled, random);

            int chunk = 1 + random.nextInt(shuffled.size());
            for (int i = 0; i < shuffled.size(); i += chunk) {
                service.ingest(shuffled.subList(i, Math.min(i + chunk, shuffled.size())));
            }
            assertThat(repository.state()).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("owner e atualizado junto com o snapshot mais recente (C15)")
    void ownerFollowsLatestSnapshot() {
        UUID newOwner = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
        service.ingest(List.of(valid("m1", ACCOUNT_A, "10.00", 1_000, "11111111-1111-4111-8111-111111111111")));
        service.ingest(List.of(new IngestionCandidate.Valid("m2", new AccountBalance(
                ACCOUNT_A, newOwner, Money.of(new BigDecimal("20.00"), "BRL"), null,
                UUID.fromString("22222222-2222-4222-8222-222222222222"), 2_000))));

        assertThat(repository.state().get(ACCOUNT_A).ownerId()).isEqualTo(newOwner);
    }

    private static IngestionCandidate valid(String messageId, UUID accountId, String amount,
                                           long timestamp, String transactionId) {
        return new IngestionCandidate.Valid(messageId, new AccountBalance(
                accountId, OWNER, Money.of(new BigDecimal(amount), "BRL"), null,
                UUID.fromString(transactionId), timestamp));
    }
}
