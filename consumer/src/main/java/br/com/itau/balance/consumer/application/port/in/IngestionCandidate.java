package br.com.itau.balance.consumer.application.port.in;

import br.com.itau.balance.consumer.domain.AccountBalance;

import java.util.Objects;

public sealed interface IngestionCandidate {
    String sourceMessageId();

    record Valid(String sourceMessageId, AccountBalance snapshot) implements IngestionCandidate {
        public Valid {
            Objects.requireNonNull(snapshot, "snapshot nao pode ser nulo");
        }
    }

    record Poison(String sourceMessageId, String body, String reason, int approximateReceiveCount)
            implements IngestionCandidate {
        public Poison {
            Objects.requireNonNull(reason, "reason nao pode ser nulo");
        }
    }
}
