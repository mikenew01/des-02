package br.com.itau.balance.consumer.adapter.out.resilience;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessResourceException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetryWithJitterTest {
    private final List<Long> sleeps = new ArrayList<>();

    private RetryWithJitter retryReturningUpperBound(int maxAttempts) {
        return new RetryWithJitter(maxAttempts, Duration.ofMillis(50), Duration.ofSeconds(2),
                bound -> bound - 1, sleeps::add);
    }

    @Test
    @DisplayName("full jitter: delay sorteado em [0, min(cap, base*2^n)]")
    void delayFollowsFullJitterFormula() {
        RetryWithJitter retry = retryReturningUpperBound(10);

        assertThat(retry.delayMillis(0)).isEqualTo(50);
        assertThat(retry.delayMillis(1)).isEqualTo(100);
        assertThat(retry.delayMillis(2)).isEqualTo(200);
        assertThat(retry.delayMillis(3)).isEqualTo(400);
        assertThat(retry.delayMillis(4)).isEqualTo(800);
        assertThat(retry.delayMillis(5)).isEqualTo(1_600);

        assertThat(retry.delayMillis(6)).isEqualTo(2_000);
        assertThat(retry.delayMillis(30)).isEqualTo(2_000);
    }

    @Test
    @DisplayName("o sorteio comeca no zero: full jitter, nao backoff fixo")
    void jitterCanReturnZero() {
        RetryWithJitter alwaysZero = new RetryWithJitter(3, Duration.ofMillis(50), Duration.ofSeconds(2),
                bound -> 0L, sleeps::add);
        assertThat(alwaysZero.delayMillis(5)).isZero();
    }

    @Test
    @DisplayName("expoente grande nao estoura long")
    void hugeAttemptDoesNotOverflow() {
        RetryWithJitter retry = retryReturningUpperBound(3);
        assertThat(retry.delayMillis(Integer.MAX_VALUE)).isEqualTo(2_000);
    }

    @Test
    void retornaNaPrimeiraTentativaQuandoNaoHaFalha() {
        AtomicInteger calls = new AtomicInteger();
        String result = retryReturningUpperBound(4).execute("op", error -> true, () -> {
            calls.incrementAndGet();
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(1);
        assertThat(sleeps).isEmpty();
    }

    @Test
    @DisplayName("falha transitoria: tenta ate maxAttempts e dorme entre tentativas")
    void retriesTransientFailuresUpToMaxAttempts() {
        AtomicInteger calls = new AtomicInteger();
        RetryWithJitter retry = retryReturningUpperBound(4);

        assertThatThrownBy(() -> retry.execute("op", TransientFailures::isTransient, () -> {
            calls.incrementAndGet();
            throw new TransientDataAccessResourceException("banco fora");
        })).isInstanceOf(TransientDataAccessResourceException.class);

        assertThat(calls).hasValue(4);

        assertThat(sleeps).containsExactly(50L, 100L, 200L);
    }

    @Test
    void paraDeTentarQuandoSucedeNoMeio() {
        AtomicInteger calls = new AtomicInteger();
        String result = retryReturningUpperBound(4).execute("op", TransientFailures::isTransient, () -> {
            if (calls.incrementAndGet() < 3) {
                throw new TransientDataAccessResourceException("instabilidade");
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
        assertThat(sleeps).containsExactly(50L, 100L);
    }

    @Test
    @DisplayName("falha permanente nao e retentada: retry so amplificaria carga inutil")
    void doesNotRetryPermanentFailures() {
        AtomicInteger calls = new AtomicInteger();
        RetryWithJitter retry = retryReturningUpperBound(4);

        assertThatThrownBy(() -> retry.execute("op", TransientFailures::isTransient, () -> {
            calls.incrementAndGet();
            throw new DataIntegrityViolationException("constraint violada");
        })).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(calls).hasValue(1);
        assertThat(sleeps).isEmpty();
    }

    @Test
    @DisplayName("circuito aberto aborta o retry na hora (ordem Retry(CircuitBreaker))")
    void circuitOpenAbortsImmediately() {
        AtomicInteger calls = new AtomicInteger();
        RetryWithJitter retry = retryReturningUpperBound(4);

        assertThatThrownBy(() -> retry.execute("op", TransientFailures::isTransient, () -> {
            calls.incrementAndGet();
            throw CallNotPermittedException.createCallNotPermittedException(
                    io.github.resilience4j.circuitbreaker.CircuitBreaker.ofDefaults("teste"));
        })).isInstanceOf(CallNotPermittedException.class);

        assertThat(calls).hasValue(1);
    }

    @Test
    void rejeitaConfiguracaoInvalida() {
        assertThatThrownBy(() -> new RetryWithJitter(0, Duration.ofMillis(1), Duration.ofMillis(2)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("interrupcao durante a espera aborta e preserva a flag de interrupcao")
    void interruptionAbortsAndRestoresFlag() {
        RetryWithJitter retry = new RetryWithJitter(4, Duration.ofMillis(50), Duration.ofSeconds(2),
                bound -> bound - 1, millis -> {
            throw new InterruptedException("interrompido");
        });

        assertThatThrownBy(() -> retry.execute("op", TransientFailures::isTransient, () -> {
            throw new TransientDataAccessResourceException("banco fora");
        })).isInstanceOf(TransientDataAccessResourceException.class);

        assertThat(Thread.interrupted()).isTrue();
    }
}
