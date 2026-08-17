package br.com.itau.balance.consumer.config;

import br.com.itau.balance.consumer.adapter.out.persistence.JdbcBalanceRepository;
import br.com.itau.balance.consumer.adapter.out.resilience.RetryWithJitter;
import br.com.itau.balance.consumer.application.port.out.BalanceRepositoryPort;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;

@Configuration
public class BeanWiringConfig {
    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    @Bean
    public TransactionTemplate ingestionTransactionTemplate(PlatformTransactionManager transactionManager) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    @Bean
    public BalanceRepositoryPort balanceRepository(JdbcTemplate jdbcTemplate,
                                                   TransactionTemplate ingestionTransactionTemplate,
                                                   RetryWithJitter ingestionRetry,
                                                   @Qualifier("balanceWriteCircuitBreaker") CircuitBreaker writeBreaker,
                                                   MeterRegistry meterRegistry) {
        return new JdbcBalanceRepository(jdbcTemplate, ingestionTransactionTemplate, ingestionRetry,
                writeBreaker, meterRegistry);
    }
}
