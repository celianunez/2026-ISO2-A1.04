package es.uclm.sescam.feedback;

import es.uclm.sescam.feedback.application.FeedbackService;
import es.uclm.sescam.feedback.domain.FeedbackIncident;
import es.uclm.sescam.feedback.infrastructure.FeedbackIncidentRepository;
import es.uclm.sescam.feedback.web.FeedbackController;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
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
import java.time.ZoneOffset;

/**
 * Module test composition: the incidents and surveys on H2, with the requests, the scheduling and the audit of the
 * other modules replaced by mocks.
 */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EnableMethodSecurity
@EntityScan(basePackageClasses = FeedbackIncident.class)
@EnableJpaRepositories(basePackageClasses = FeedbackIncidentRepository.class)
@Import({FeedbackService.class, FeedbackController.class})
class FeedbackTestApplication {

    /** 13/12/2026 at 11:00, the moment every test of this module happens. */
    static final Instant NOW = Instant.parse("2026-12-13T11:00:00Z");

    @Bean
    Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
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
