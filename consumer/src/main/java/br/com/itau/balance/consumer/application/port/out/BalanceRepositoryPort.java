package br.com.itau.balance.consumer.application.port.out;

import br.com.itau.balance.consumer.domain.AccountBalance;

import java.util.List;

public interface BalanceRepositoryPort {
    List<ApplyResult> upsertNewer(List<AccountBalance> snapshots);

    enum ApplyResult {
        APPLIED,
        NOT_APPLIED
    }
}
