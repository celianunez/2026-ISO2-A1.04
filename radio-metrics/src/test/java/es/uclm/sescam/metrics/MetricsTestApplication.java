package es.uclm.sescam.metrics;

import es.uclm.sescam.metrics.application.MetricsService;
import es.uclm.sescam.metrics.domain.PeriodBounds;
import es.uclm.sescam.metrics.infrastructure.MetricsQueries;
import es.uclm.sescam.metrics.web.MetricsController;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import java.time.Clock;
import java.time.Instant;

/**
 * Module test composition: the metrics engine and the real audit module on H2. The tables of the other modules are
 * the test copy of {@code metrics-schema.sql}.
 */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EnableMethodSecurity
@EntityScan(basePackages = "es.uclm.sescam.audit.domain")
@EnableJpaRepositories(basePackages = "es.uclm.sescam.audit.infrastructure")
@ComponentScan(basePackages = "es.uclm.sescam.audit")
@Import({MetricsService.class, MetricsQueries.class, MetricsController.class})
class MetricsTestApplication {

    /** 12/12/2026 at 12:00 in the hospital. */
    static final Instant NOW = Instant.parse("2026-12-12T11:00:00Z");

    @Bean
    Clock clock() {
        return Clock.fixed(NOW, PeriodBounds.HOSPITAL_ZONE);
    }

    @Bean
    SecurityFilterChain testSecurity(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(
                        HttpStatus.UNAUTHORIZED)))
                .build();
    }
}
