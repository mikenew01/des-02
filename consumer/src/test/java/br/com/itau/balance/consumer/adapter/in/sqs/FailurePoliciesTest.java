package br.com.itau.balance.consumer.adapter.in.sqs;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FailurePoliciesTest {
    @Test
    void visibilityUsesExponentialBackoffWithCap() {
        FailureVisibilityBackoff backoff = new FailureVisibilityBackoff(
                Duration.ofSeconds(60), Duration.ofMinutes(15));

        assertThat(backoff.forReceiveCount(1)).isEqualTo(60);
        assertThat(backoff.forReceiveCount(2)).isEqualTo(120);
        assertThat(backoff.forReceiveCount(3)).isEqualTo(240);
        assertThat(backoff.forReceiveCount(99)).isEqualTo(900);
    }

    @Test
    void visibilityRoundsSubsecondDurationsUpAndValidatesBounds() {
        assertThat(new FailureVisibilityBackoff(Duration.ofMillis(1), Duration.ofSeconds(1))
                .forReceiveCount(1)).isEqualTo(1);
        assertThatThrownBy(() -> new FailureVisibilityBackoff(
                Duration.ofSeconds(2), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FailureVisibilityBackoff(
                Duration.ZERO, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void loggerEmitsFirstFailureAndReportsSuppressedFailuresAtNextWindow() {
        AtomicLong ticker = new AtomicLong();
        FailureLogLimiter limiter = new FailureLogLimiter(Duration.ofSeconds(30), ticker::get);

        assertThat(limiter.onFailure()).isEqualTo(new FailureLogLimiter.Decision(true, 0));
        assertThat(limiter.onFailure()).isEqualTo(new FailureLogLimiter.Decision(false, 0));
        assertThat(limiter.onFailure()).isEqualTo(new FailureLogLimiter.Decision(false, 0));

        ticker.set(Duration.ofSeconds(30).toNanos());
        assertThat(limiter.onFailure()).isEqualTo(new FailureLogLimiter.Decision(true, 2));
    }
}
