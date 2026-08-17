package br.com.itau.balance.consumer.config;

import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
@Slf4j
public class ResilienceConfig {
    @Bean
    public CircuitBreaker balanceWriteCircuitBreaker(CircuitBreakerRegistry registry) {
        return monitored(registry.circuitBreaker("balanceWrite"));
    }

    @Bean
    public CircuitBreaker deadLetterCircuitBreaker(CircuitBreakerRegistry registry) {
        return monitored(registry.circuitBreaker("deadLetter"));
    }

    @Bean
    public RetryWithJitter ingestionRetry(
            @Value("${app.resilience.retry.max-attempts:4}") int maxAttempts,
            @Value("${app.resilience.retry.base-delay:50ms}") Duration baseDelay,
            @Value("${app.resilience.retry.max-delay:2s}") Duration maxDelay) {
        log.info("Retry de ingestao: maxAttempts={} baseDelay={} maxDelay={} (full jitter)",
                maxAttempts, baseDelay, maxDelay);
        return new RetryWithJitter(maxAttempts, baseDelay, maxDelay);
    }

    private static CircuitBreaker monitored(CircuitBreaker breaker) {
        breaker.getEventPublisher().onStateTransition(event ->
                log.warn("Circuit breaker '{}' mudou de estado: {}",
                        event.getCircuitBreakerName(), event.getStateTransition()));
        return breaker;
    }
}
