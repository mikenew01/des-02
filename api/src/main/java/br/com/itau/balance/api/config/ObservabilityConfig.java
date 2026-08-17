package br.com.itau.balance.api.config;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class ObservabilityConfig {
    @Bean
    public MeterRegistryCustomizer<MeterRegistry> apiLatencyPercentiles(
            @Value("${spring.application.name:balance-api}") String applicationName) {
        return registry -> registry.config()
                .commonTags("application", applicationName)
                .meterFilter(MeterFilter.maxExpected("http.server.requests", Duration.ofSeconds(5)))
                .meterFilter(new MeterFilter() {
                    @Override
                    public DistributionStatisticConfig configure(Meter.Id id,
                                                                 DistributionStatisticConfig config) {
                        if (!"http.server.requests".equals(id.getName())) {
                            return config;
                        }
                        return DistributionStatisticConfig.builder()
                                .percentiles(0.5, 0.95, 0.99)
                                .percentilesHistogram(true)
                                .build()
                                .merge(config);
                    }
                });
    }
}
