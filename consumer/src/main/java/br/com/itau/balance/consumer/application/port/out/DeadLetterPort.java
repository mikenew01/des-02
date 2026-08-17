package br.com.itau.balance.consumer.application.port.out;

import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;

public interface DeadLetterPort {
    void publish(IngestionCandidate.Poison poison);
}
