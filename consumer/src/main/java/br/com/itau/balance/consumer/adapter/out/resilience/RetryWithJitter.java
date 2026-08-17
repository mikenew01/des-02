package br.com.itau.balance.consumer.adapter.out.resilience;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;
import java.util.function.Predicate;

@Slf4j
public class RetryWithJitter {
    private final int maxAttempts;
    private final long baseDelayMillis;
    private final long maxDelayMillis;
    private final LongUnaryOperator randomBelow;
    private final Sleeper sleeper;

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public RetryWithJitter(int maxAttempts, Duration baseDelay, Duration maxDelay) {
        this(maxAttempts, baseDelay, maxDelay,
                bound -> bound <= 0 ? 0 : ThreadLocalRandom.current().nextLong(bound),
                Thread::sleep);
    }

    public RetryWithJitter(int maxAttempts, Duration baseDelay, Duration maxDelay,
                           LongUnaryOperator randomBelow, Sleeper sleeper) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts deve ser >= 1");
        }
        this.maxAttempts = maxAttempts;
        this.baseDelayMillis = Math.max(1, baseDelay.toMillis());
        this.maxDelayMillis = Math.max(this.baseDelayMillis, maxDelay.toMillis());
        this.randomBelow = randomBelow;
        this.sleeper = sleeper;
    }

    public long delayMillis(int attempt) {
        int shift = Math.min(attempt, 40);
        long exponential = baseDelayMillis << shift;
        long ceiling = Math.min(maxDelayMillis, exponential > 0 ? exponential : maxDelayMillis);
        return randomBelow.applyAsLong(ceiling + 1);
    }

    public <T> T execute(String operation, Predicate<Throwable> retryable, Callable<T> action) {
        RuntimeException lastFailure = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                return action.call();
            } catch (Exception error) {
                lastFailure = asRuntime(error);
                boolean lastAttempt = attempt == maxAttempts - 1;
                if (lastAttempt || !retryable.test(error)) {
                    throw lastFailure;
                }
                long delay = delayMillis(attempt);
                log.debug("Falha transitoria em {} (tentativa {}/{}), aguardando {}ms: {}",
                        operation, attempt + 1, maxAttempts, delay, error.toString());
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw lastFailure;
                }
            }
        }
        throw lastFailure;
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    private static RuntimeException asRuntime(Exception error) {
        return error instanceof RuntimeException runtime ? runtime : new IllegalStateException(error);
    }
}
