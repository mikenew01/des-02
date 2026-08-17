package br.com.itau.balance.consumer.application.service;

import br.com.itau.balance.consumer.application.port.in.IngestTransactionUseCase;
import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort.ApplyResult;
import br.com.itau.balance.consumer.application.port.out.DeadLetterPort;
import br.com.itau.balance.consumer.domain.AccountBalance;
import br.com.itau.balance.consumer.domain.TransactionOrder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class IngestTransactionService implements IngestTransactionUseCase {
    private final BalanceRepositoryPort repository;
    private final DeadLetterPort deadLetter;

    public IngestTransactionService(BalanceRepositoryPort repository, DeadLetterPort deadLetter) {
        this.repository = Objects.requireNonNull(repository);
        this.deadLetter = Objects.requireNonNull(deadLetter);
    }

    @Override
    public IngestionOutcome ingest(List<IngestionCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return IngestionOutcome.empty();
        }

        List<IngestionCandidate.Poison> poisons = new ArrayList<>();
        Map<UUID, AccountBalance> winners = new LinkedHashMap<>();
        int collapsed = 0;

        for (IngestionCandidate candidate : candidates) {
            switch (candidate) {
                case IngestionCandidate.Poison poison -> poisons.add(poison);
                case IngestionCandidate.Valid valid -> {
                    AccountBalance snapshot = valid.snapshot();
                    AccountBalance current = winners.get(snapshot.accountId());
                    if (current == null) {
                        winners.put(snapshot.accountId(), snapshot);
                    } else {
                        collapsed++;
                        if (TransactionOrder.isNewer(snapshot, current)) {
                            winners.put(snapshot.accountId(), snapshot);
                        }
                    }
                }
            }
        }

        int applied = 0;
        int notApplied = collapsed;

        if (!winners.isEmpty()) {
            List<AccountBalance> batch = List.copyOf(winners.values());
            List<ApplyResult> results = repository.upsertNewer(batch);
            for (ApplyResult result : results) {
                if (result == ApplyResult.APPLIED) {
                    applied++;
                } else {
                    notApplied++;
                }
            }
        }

        for (IngestionCandidate.Poison poison : poisons) {
            deadLetter.publish(poison);
        }

        return new IngestionOutcome(applied, notApplied, poisons.size());
    }
}
