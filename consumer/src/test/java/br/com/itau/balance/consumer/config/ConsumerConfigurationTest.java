package br.com.itau.balance.consumer.config;

import br.com.itau.balance.consumer.adapter.in.sqs.SqsTransactionListener;
import br.com.itau.balance.consumer.application.port.out.DeadLetterPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsumerConfigurationTest {
    @Test
    @DisplayName("nenhum Spring profile e ativado ou declarado")
    void noSpringProfileIsInvolved() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getActiveProfiles()).isEmpty();
        assertThat(environment.getProperty("spring.profiles.active")).isNull();
        assertThat(environment.getProperty("spring.profiles.group.local")).isNull();
    }

    @Test
    @DisplayName("os defaults operacionais comuns resolvem sem profile")
    void sharedConfigurationIsImported() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getProperty("spring.threads.virtual.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("spring.datasource.hikari.data-source-properties.socketTimeout"))
                .isEqualTo("10");
        assertThat(environment.getProperty("management.endpoint.health.group.readiness.include"))
                .isEqualTo("db");
        assertThat(environment.getProperty("resilience4j.circuitbreaker.instances.balanceWrite.base-config"))
                .isEqualTo("default");
        assertThat(environment.getProperty("app.resilience.retry.max-attempts")).isEqualTo("4");
        assertThat(environment.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("false");
    }

    @Test
    @DisplayName("os defaults especificos do consumidor resolvem como documentado")
    void consumerDefaultsResolve() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getProperty("spring.application.name")).isEqualTo("balance-consumer");
        assertThat(environment.getProperty("server.port")).isEqualTo("8081");
        assertThat(environment.getProperty("app.sqs.queue-name"))
                .isEqualTo("transacoes-financeiras-processadas");
        assertThat(environment.getProperty("app.sqs.dead-letter-queue-name"))
                .isEqualTo("transacoes-financeiras-processadas-dlq");
        assertThat(environment.getProperty("app.ingestion.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("app.ingestion.max-concurrent-messages")).isEqualTo("100");
        assertThat(environment.getProperty("app.ingestion.max-messages-per-poll")).isEqualTo("10");
        assertThat(environment.getProperty("app.ingestion.failure-visibility-initial")).isEqualTo("60s");
        assertThat(environment.getProperty("app.ingestion.failure-visibility-max")).isEqualTo("15m");
        assertThat(environment.getProperty("app.ingestion.failure-log-interval")).isEqualTo("30s");
    }

    @Test
    @DisplayName("kill switch: com app.ingestion.enabled=false nenhum bean de ingestao e criado")
    void killSwitchPreventsAnyIngestionBean() {
        new ApplicationContextRunner()
                .withUserConfiguration(SqsListenerConfig.class)
                .withPropertyValues("app.ingestion.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SqsTransactionListener.class);
                    assertThat(context).doesNotHaveBean(DeadLetterPort.class);
                });
    }

    @Test
    @DisplayName("com o kill switch ligado a configuracao E avaliada (contraste que prova o gating)")
    void withIngestionEnabledTheConfigurationIsEvaluated() {
        new ApplicationContextRunner()
                .withUserConfiguration(SqsListenerConfig.class)
                .withPropertyValues("app.ingestion.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("o consumidor NAO expoe endpoint de saldo: o controller nao esta no classpath")
    void balanceEndpointIsStructurallyAbsent() {
        assertThatThrownBy(() -> Class.forName("br.com.itau.balance.consumer.adapter.in.web.BalanceController"))
                .as("separacao de papeis garantida pelo classpath, nao por configuracao")
                .isInstanceOf(ClassNotFoundException.class);
    }

    private static ConfigurableEnvironment environment(String... overrides) {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(NoBeans.class)
                .web(WebApplicationType.NONE)
                .properties("spring.main.banner-mode=off")
                .properties(overrides)
                .run()) {
            return context.getEnvironment();
        }
    }

    @Configuration
    static class NoBeans {
    }
}
