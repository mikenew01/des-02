package br.com.itau.balance.consumer.domain;

import java.util.Comparator;

public final class TransactionOrder {
    public static final Comparator<AccountBalance> COMPARATOR =
            Comparator.comparingLong(AccountBalance::lastTransactionTimestamp)
                    .thenComparing(balance -> balance.lastTransactionId().toString());

    private TransactionOrder() {
    }

    public static boolean isNewer(AccountBalance candidate, AccountBalance current) {
        return COMPARATOR.compare(candidate, current) > 0;
    }
}
