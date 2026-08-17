package br.com.itau.balance.consumer.testsupport;

import br.com.itau.balance.consumer.application.port.in.IngestionCandidate;
import br.com.itau.balance.consumer.application.port.out.DeadLetterPort;
import br.com.itau.balance.consumer.domain.exception.DependencyUnavailableException;

import java.util.ArrayList;
import java.util.List;

public class RecordingDeadLetterPort implements DeadLetterPort {
    private final List<IngestionCandidate.Poison> published = new ArrayList<>();
    private boolean unavailable;

    @Override
    public void publish(IngestionCandidate.Poison poison) {
        if (unavailable) {
            throw new DependencyUnavailableException("fake-dlq", "indisponivel", null);
        }
        published.add(poison);
    }

    public void makeUnavailable() {
        this.unavailable = true;
    }

    public List<IngestionCandidate.Poison> published() {
        return List.copyOf(published);
    }
}
