package br.com.itau.balance.api.repository;

import br.com.itau.balance.api.model.AccountBalancePage;
import br.com.itau.balance.api.model.BalanceSearchCriteria;

public interface BalanceCatalogReader {
    AccountBalancePage search(BalanceSearchCriteria criteria);
}
