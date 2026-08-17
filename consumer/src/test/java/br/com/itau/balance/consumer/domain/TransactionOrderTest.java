package br.com.itau.balance.consumer.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionOrderTest {
    private static final UUID ACCOUNT = UUID.fromString("5b19c8b6-0cc4-4c72-a989-0c2ee15fa975");
    private static final UUID OWNER = UUID.fromString("315e3cfe-f4af-4cd2-b298-a449e614349a");

    @Test
    @DisplayName("timestamp maior vence")
    void higherTimestampWins() {
        AccountBalance older = snapshot("aaaaaaaa-0000-0000-0000-000000000000", 1_000);
        AccountBalance newer = snapshot("00000000-0000-0000-0000-000000000000", 2_000);

        assertThat(TransactionOrder.isNewer(newer, older)).isTrue();
        assertThat(TransactionOrder.isNewer(older, newer)).isFalse();
    }

    @Test
    @DisplayName("empate de timestamp: maior UUID lexicografico vence (C04)")
    void tieBreaksByLexicographicUuid() {
        AccountBalance lower = snapshot("11111111-1111-1111-1111-111111111111", 5_000);
        AccountBalance higher = snapshot("22222222-2222-2222-2222-222222222222", 5_000);

        assertThat(TransactionOrder.isNewer(higher, lower)).isTrue();
        assertThat(TransactionOrder.isNewer(lower, higher)).isFalse();
    }

    @Test
    @DisplayName("duplicata exata nao e mais nova (C01)")
    void exactDuplicateIsNotNewer() {
        AccountBalance snapshot = snapshot("11111111-1111-1111-1111-111111111111", 5_000);
        assertThat(TransactionOrder.isNewer(snapshot, snapshot)).isFalse();
    }

    @Test
    @DisplayName("o desempate usa toString(), NAO UUID.compareTo (armadilha 11)")
    void tieBreakUsesTextualFormNotSignedBits() {
        UUID highBitSet = UUID.fromString("ffffffff-0000-0000-0000-000000000000");
        UUID allZeros = UUID.fromString("00000000-0000-0000-0000-000000000000");

        assertThat(highBitSet.compareTo(allZeros)).isNegative();
        assertThat(highBitSet.toString().compareTo(allZeros.toString())).isPositive();

        AccountBalance withHighBit = snapshot(highBitSet.toString(), 5_000);
        AccountBalance withZeros = snapshot(allZeros.toString(), 5_000);
        assertThat(TransactionOrder.isNewer(withHighBit, withZeros)).isTrue();
    }

    @Test
    @DisplayName("convergencia: todas as permutacoes elegem o mesmo vencedor (C20)")
    void convergesToSameWinnerInEveryPermutation() {
        List<AccountBalance> snapshots = List.of(
                snapshot("11111111-1111-1111-1111-111111111111", 1_000),
                snapshot("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", 3_000),
                snapshot("ffffffff-ffff-ffff-ffff-ffffffffffff", 3_000),
                snapshot("22222222-2222-2222-2222-222222222222", 2_000),
                snapshot("00000000-0000-0000-0000-000000000001", 3_000));

        AccountBalance expected = snapshots.stream().max(TransactionOrder.COMPARATOR).orElseThrow();
        assertThat(expected.lastTransactionId())
                .isEqualTo(UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"));

        for (List<AccountBalance> permutation : permutations(snapshots)) {
            AccountBalance winner = permutation.stream()
                    .reduce((current, candidate) -> TransactionOrder.isNewer(candidate, current) ? candidate : current)
                    .orElseThrow();
            assertThat(winner).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("comparador e uma ordem total: antissimetrico e transitivo na amostra")
    void comparatorIsATotalOrder() {
        List<AccountBalance> snapshots = new ArrayList<>(List.of(
                snapshot("11111111-1111-1111-1111-111111111111", 1_000),
                snapshot("22222222-2222-2222-2222-222222222222", 1_000),
                snapshot("33333333-3333-3333-3333-333333333333", 2_000)));
        Comparator<AccountBalance> comparator = TransactionOrder.COMPARATOR;

        for (AccountBalance left : snapshots) {
            for (AccountBalance right : snapshots) {
                assertThat(Integer.signum(comparator.compare(left, right)))
                        .isEqualTo(-Integer.signum(comparator.compare(right, left)));
            }
        }
        snapshots.sort(comparator);
        assertThat(snapshots.get(2).lastTransactionTimestamp()).isEqualTo(2_000);
    }

    private static AccountBalance snapshot(String transactionId, long timestampMicros) {
        return new AccountBalance(ACCOUNT, OWNER, Money.of(new BigDecimal("1.00"), "BRL"),
                null, UUID.fromString(transactionId), timestampMicros);
    }

    private static <T> List<List<T>> permutations(List<T> items) {
        if (items.isEmpty()) {
            List<List<T>> single = new ArrayList<>();
            single.add(new ArrayList<>());
            return single;
        }
        List<List<T>> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            List<T> remaining = new ArrayList<>(items);
            T head = remaining.remove(i);
            for (List<T> tail : permutations(remaining)) {
                List<T> permutation = new ArrayList<>();
                permutation.add(head);
                permutation.addAll(tail);
                result.add(permutation);
            }
        }
        return result;
    }
}
