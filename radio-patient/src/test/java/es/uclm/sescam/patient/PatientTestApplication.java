package es.uclm.sescam.patient;

import es.uclm.sescam.patient.application.PatientService;
import es.uclm.sescam.patient.web.PatientController;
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
import java.time.ZoneId;

/** Module test composition using real patient, audit and simulator components. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EnableMethodSecurity
@EntityScan(basePackages = {"es.uclm.sescam.patient.domain", "es.uclm.sescam.audit.domain"})
@EnableJpaRepositories(basePackages = {"es.uclm.sescam.patient.infrastructure", "es.uclm.sescam.audit.infrastructure"})
@ComponentScan(basePackages = {"es.uclm.sescam.audit", "es.uclm.sescam.hceadapter"})
@Import({PatientService.class, PatientController.class})
public class PatientTestApplication {

    @Bean
    Clock clock() {
        return Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneId.of("Europe/Madrid"));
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
