package br.com.itau.balance.consumer.adapter.in.sqs;

import io.awspring.cloud.sqs.listener.Visibility;

import java.time.Duration;

/**
 * Calcula a próxima visibilidade de uma mensagem que falhou. O backoff reduz
 * redeliveries agressivos sem manter threads bloqueadas entre tentativas.
 */
final class FailureVisibilityBackoff {
    private final int initialSeconds;
    private final int maxSeconds;

    FailureVisibilityBackoff(Duration initial, Duration max) {
        this.initialSeconds = toSqsSeconds(initial, "failureVisibilityInitial");
        this.maxSeconds = toSqsSeconds(max, "failureVisibilityMax");
        if (maxSeconds < initialSeconds) {
            throw new IllegalArgumentException(
                    "failureVisibilityMax deve ser maior ou igual a failureVisibilityInitial");
        }
    }

    int forReceiveCount(int receiveCount) {
        int normalizedReceiveCount = Math.max(1, receiveCount);
        long delay = initialSeconds;
        for (int attempt = 1; attempt < normalizedReceiveCount && delay < maxSeconds; attempt++) {
            delay = Math.min(maxSeconds, delay * 2);
        }
        return Math.toIntExact(delay);
    }

    private static int toSqsSeconds(Duration duration, String property) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(property + " deve ser positiva");
        }
        long seconds = duration.getSeconds() + (duration.getNano() == 0 ? 0 : 1);
        if (seconds > Visibility.MAX_VISIBILITY_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException(property + " excede o limite SQS de 12 horas");
        }
        return Math.toIntExact(seconds);
    }
}
