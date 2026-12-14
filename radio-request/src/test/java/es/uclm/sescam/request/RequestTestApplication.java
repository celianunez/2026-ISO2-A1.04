package es.uclm.sescam.request;

import es.uclm.sescam.request.application.FollowUpService;
import es.uclm.sescam.request.application.RequestService;
import es.uclm.sescam.request.web.FollowUpCalendarController;
import es.uclm.sescam.request.web.FollowUpSeriesController;
import es.uclm.sescam.request.web.RequestController;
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

import java.time.Instant;

/**
 * Module test composition: the real request and audit modules on H2. The patient, catalogue and configuration
 * modules are replaced by mocks in {@link RequestTestSupport}.
 */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EnableMethodSecurity
@EntityScan(basePackages = {"es.uclm.sescam.request.domain", "es.uclm.sescam.audit.domain"})
@EnableJpaRepositories(basePackages = {"es.uclm.sescam.request.infrastructure", "es.uclm.sescam.audit.infrastructure"})
@ComponentScan(basePackages = "es.uclm.sescam.audit")
@Import({RequestService.class, FollowUpService.class, RequestController.class, FollowUpSeriesController.class, FollowUpCalendarController.class})
class RequestTestApplication {

    static final Instant NOW = Instant.parse("2026-12-02T09:00:00Z");

    @Bean
    TestClock clock() {
        return new TestClock(NOW);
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
