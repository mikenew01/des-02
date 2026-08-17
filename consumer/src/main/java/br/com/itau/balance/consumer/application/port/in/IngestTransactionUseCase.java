package br.com.itau.balance.consumer.application.port.in;

import java.util.List;

public interface IngestTransactionUseCase {
    IngestionOutcome ingest(List<IngestionCandidate> candidates);

    record IngestionOutcome(int applied, int notApplied, int poison) {
        public static IngestionOutcome empty() {
            return new IngestionOutcome(0, 0, 0);
        }

        public int total() {
            return applied + notApplied + poison;
        }
    }
}
