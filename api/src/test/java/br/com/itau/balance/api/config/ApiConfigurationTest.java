package br.com.itau.balance.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiConfigurationTest {
    @Test
    @DisplayName("nenhum Spring profile e ativado ou declarado")
    void noSpringProfileIsInvolved() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getActiveProfiles()).isEmpty();
        assertThat(environment.getProperty("spring.profiles.active")).isNull();
        assertThat(environment.getProperty("spring.profiles.group.local")).isNull();
    }

    @Test
    @DisplayName("os defaults documentados no README sao os que o arquivo realmente resolve")
    void documentedDefaultsResolve() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getProperty("spring.application.name")).isEqualTo("balance-api");
        assertThat(environment.getProperty("server.port")).isEqualTo("8080");
        assertThat(environment.getProperty("app.api.timezone")).isEqualTo("America/Sao_Paulo");
        assertThat(environment.getProperty("app.api.retry-after-seconds")).isEqualTo("5");
        assertThat(environment.getProperty("spring.threads.virtual.enabled")).isEqualTo("true");
        assertThat(environment.getProperty("springdoc.swagger-ui.path")).isEqualTo("/swagger-ui.html");

        assertThat(environment.getProperty("spring.datasource.hikari.read-only")).isEqualTo("true");

        assertThat(environment.getProperty("spring.datasource.hikari.data-source-properties.socketTimeout"))
                .isEqualTo("10");

        assertThat(environment.getProperty("management.endpoint.health.group.readiness.include"))
                .isEqualTo("db");
        assertThat(environment.getProperty("management.endpoint.health.group.liveness.include"))
                .isEqualTo("ping");

        assertThat(environment.getProperty("management.endpoint.health.show-details"))
                .isEqualTo("when-authorized");
    }

    @Test
    @DisplayName("a api-rest NAO tem Flyway: quem migra o banco e o consumer")
    void flywayIsAbsent() {
        assertThat(environment().getProperty("spring.flyway.enabled")).isNull();
        assertThatThrownBy(() -> Class.forName("org.flywaydb.core.Flyway"))
                .as("o dono do schema e o consumer; a api-rest nao pode alterar a tabela")
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("a api-rest NAO TEM COMO consumir a fila: o starter do SQS nao esta no classpath")
    void sqsIsStructurallyAbsent() {
        assertThatThrownBy(() -> Class.forName("io.awspring.cloud.sqs.annotation.SqsListener"))
                .as("separacao de papeis garantida pelo classpath, nao por configuracao")
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("resilience4j esta estruturalmente ausente: a decisao nao depende de configuracao")
    void circuitBreakerIsStructurallyAbsent() {
        assertThatThrownBy(() -> Class.forName("io.github.resilience4j.circuitbreaker.CircuitBreaker"))
                .as("api-rest nao usa circuit breaker; o consumer usa, e por isso ele mantem a dependencia")
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("toda etapa da leitura tem timeout: e o que substitui o circuit breaker")
    void everyReadStepIsBounded() {
        var environment = environment();

        assertThat(environment.getProperty("spring.datasource.hikari.connection-timeout")).isEqualTo("1500");
        assertThat(environment.getProperty("spring.jdbc.template.query-timeout")).isEqualTo("5s");
        assertThat(environment.getProperty("spring.datasource.hikari.data-source-properties.socketTimeout"))
                .as("timeout de SOCKET no driver: o unico que cobre conexao aberta que parou de responder")
                .isEqualTo("10");
    }

    @Test
    @DisplayName("logs saem em OTLP (OpenTelemetry) para o Loki")
    void logsAreExportedAsOtlp() {
        ConfigurableEnvironment environment = environment();

        assertThat(environment.getProperty("otel.logs.exporter")).isEqualTo("otlp");
        assertThat(environment.getProperty("otel.exporter.otlp.protocol")).isEqualTo("http/protobuf");

        assertThat(environment.getProperty("otel.metrics.exporter")).isEqualTo("none");
    }

    @Test
    @DisplayName("variavel de ambiente sobrescreve o arquivo")
    void environmentOverridesFile() {
        ConfigurableEnvironment environment = environment(
                "SWAGGER_ENABLED=false", "API_TIMEZONE=UTC", "HEALTH_SHOW_DETAILS=always");

        assertThat(environment.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("app.api.timezone")).isEqualTo("UTC");
        assertThat(environment.getProperty("management.endpoint.health.show-details")).isEqualTo("always");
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
