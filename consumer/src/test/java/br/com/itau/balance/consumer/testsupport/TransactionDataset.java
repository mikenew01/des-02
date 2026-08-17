package br.com.itau.balance.consumer.testsupport;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class TransactionDataset {
    public record ExpectedBalance(UUID accountId,
                                  UUID ownerId,
                                  BigDecimal amount,
                                  String currency,
                                  UUID lastTransactionId,
                                  long lastTransactionTimestamp) {
    }

    private final List<String> messages;
    private final Map<UUID, ExpectedBalance> oracle;
    private final int poisonCount;

    private TransactionDataset(List<String> messages, Map<UUID, ExpectedBalance> oracle, int poisonCount) {
        this.messages = messages;
        this.oracle = oracle;
        this.poisonCount = poisonCount;
    }

    public List<String> messages() {
        return messages;
    }

    public Map<UUID, ExpectedBalance> oracle() {
        return oracle;
    }

    public int poisonCount() {
        return poisonCount;
    }

    public static TransactionDataset build(long seed, int accounts, int transactionsPerAccount) {
        return build(seed, accounts, transactionsPerAccount, true);
    }

    public static TransactionDataset build(long seed, int accounts, int transactionsPerAccount,
                                           boolean includePoison) {
        Random random = new Random(seed);
        List<String> payloads = new ArrayList<>();
        Map<UUID, ExpectedBalance> oracle = new LinkedHashMap<>();
        long clock = 1_751_641_364_000_000L;

        for (int a = 0; a < accounts; a++) {
            UUID accountId = new UUID(random.nextLong(), random.nextLong());
            UUID ownerId = new UUID(random.nextLong(), random.nextLong());
            long createdAt = 1_600_000_000L + random.nextInt(50_000_000);
            BigDecimal balance = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
            ExpectedBalance winner = null;

            for (int t = 0; t < transactionsPerAccount; t++) {
                UUID transactionId = new UUID(random.nextLong(), random.nextLong());
                BigDecimal amount = BigDecimal.valueOf(random.nextInt(10_001), 2);
                boolean credit = random.nextBoolean();
                BigDecimal candidate = credit ? balance.add(amount) : balance.subtract(amount);

                String status;
                if (candidate.signum() < 0) {
                    status = "REJECTED";
                } else {
                    status = "APPROVED";
                    balance = candidate;
                }

                if (t % 7 != 0) {
                    clock += 1 + random.nextInt(50);
                }
                long timestamp = clock;

                payloads.add(Payloads.builder()
                        .transactionId(transactionId)
                        .type(credit ? "CREDIT" : "DEBIT")
                        .transactionAmount(amount.toPlainString())
                        .status(status)
                        .timestamp(timestamp)
                        .accountId(accountId)
                        .owner(ownerId)
                        .createdAt(String.valueOf(createdAt))
                        .balanceAmount(balance.toPlainString())
                        .build());

                ExpectedBalance current = new ExpectedBalance(accountId, ownerId, balance, "BRL",
                        transactionId, timestamp);
                if (winner == null || wins(current, winner)) {
                    winner = current;
                }
            }
            oracle.put(accountId, winner);
        }

        int duplicates = Math.max(1, payloads.size() * 15 / 100);
        List<String> originals = List.copyOf(payloads);
        for (int i = 0; i < duplicates; i++) {
            payloads.add(originals.get(random.nextInt(originals.size())));
        }

        int poisonCount = 0;
        if (includePoison) {
            payloads.addAll(poisonPayloads());
            poisonCount = poisonPayloads().size();
        }

        Collections.shuffle(payloads, random);
        return new TransactionDataset(List.copyOf(payloads), Map.copyOf(oracle), poisonCount);
    }

    public static List<String> poisonPayloads() {
        return List.of(
                "{\"transaction\":{\"id\":\"nao-e-json-valido\"",
                "{\"account\":{\"id\":\"5b19c8b6-0cc4-4c72-a989-0c2ee15fa975\"}}",
                Payloads.builder().rawAccountId("conta-invalida").build(),
                Payloads.builder().rawOwner("titular-invalido").build(),
                Payloads.builder().rawTransactionId("transacao-invalida").build(),
                Payloads.builder().balanceCurrency("XYZ").build(),
                Payloads.builder().balanceAmount("null").build(),
                Payloads.builder().timestamp(0).build());
    }

    private static boolean wins(ExpectedBalance candidate, ExpectedBalance current) {
        if (candidate.lastTransactionTimestamp() != current.lastTransactionTimestamp()) {
            return candidate.lastTransactionTimestamp() > current.lastTransactionTimestamp();
        }
        return candidate.lastTransactionId().toString().compareTo(current.lastTransactionId().toString()) > 0;
    }
}
