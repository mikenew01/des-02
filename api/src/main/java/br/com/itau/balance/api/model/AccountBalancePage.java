package br.com.itau.balance.api.model;

import java.util.List;

public record AccountBalancePage(
        List<AccountBalanceDetails> content,
        int number,
        int size,
        long totalElements) {
    public AccountBalancePage {
        content = List.copyOf(content);
    }

    public int totalPages() {
        return totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
    }

    public boolean first() {
        return number == 0;
    }

    public boolean last() {
        return totalPages() == 0 || number >= totalPages() - 1;
    }
}
