package es.uclm.sescam.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.application.AuditService;
import es.uclm.sescam.configuration.application.ConfigurationService;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Configuration(proxyBeanMethods = false)
@Import({ConfigurationService.class, AuditService.class})
@EnableMethodSecurity
@EntityScan(basePackages = "es.uclm.sescam")
@EnableJpaRepositories(basePackages = "es.uclm.sescam")
public class ConfigurationTestStore {

    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    public static final LocalDate TODAY = LocalDate.now(CLOCK);

    public static long countVersions(JdbcTemplate database) {
        return database.queryForObject("select count(*) from system_parameter", Long.class);
    }

    @Bean
    Clock clock() {
        return CLOCK;
    }

    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().findAndRegisterModules();
    }
}
