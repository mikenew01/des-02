package br.com.itau.balance.consumer.testsupport;

import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.TransactionOrder;
import br.com.itau.balance.consumer.domain.exception.DependencyUnavailableException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public class InMemoryBalanceRepository implements BalanceRepositoryPort {
    private final Map<UUID, AccountBalance> state = new LinkedHashMap<>();
    private final AtomicInteger upsertCalls = new AtomicInteger();
    private volatile boolean unavailable;

    @Override
    public List<ApplyResult> upsertNewer(List<AccountBalance> snapshots) {
        if (unavailable) {
            throw new DependencyUnavailableException("fake-store", "indisponivel", null);
        }
        upsertCalls.incrementAndGet();
        List<ApplyResult> results = new ArrayList<>(snapshots.size());
        for (AccountBalance snapshot : snapshots) {
            AccountBalance current = state.get(snapshot.accountId());
            if (current == null || TransactionOrder.isNewer(snapshot, current)) {
                state.put(snapshot.accountId(), snapshot);
                results.add(ApplyResult.APPLIED);
            } else {
                results.add(ApplyResult.NOT_APPLIED);
            }
        }
        return results;
    }

    public void makeUnavailable() {
        this.unavailable = true;
    }

    public int upsertCalls() {
        return upsertCalls.get();
    }

    public Map<UUID, AccountBalance> state() {
        return Map.copyOf(state);
    }
}
