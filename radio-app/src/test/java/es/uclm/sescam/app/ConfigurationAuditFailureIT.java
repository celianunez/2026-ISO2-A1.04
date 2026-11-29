package es.uclm.sescam.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:cu17-audit-failure-it")
@ActiveProfiles("dev")
class ConfigurationAuditFailureIT {

    private static final String REMINDER = "/api/config/reminder-lead-time";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void reportsAuditWriteFailureAndRollsBackTheConfigurationChange() throws Exception {
        CookieManager cookies = new CookieManager();
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
        var json = HttpResponse.BodyHandlers.ofString();
        var login = client.send(HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"token":"token-admin01"}
                        """)).build(), json);
        assertEquals(200, login.statusCode());
        String csrf = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .map(HttpCookie::getValue).findFirst().orElseThrow();
        var previous = client.send(HttpRequest.newBuilder(uri(REMINDER)).build(), json);
        assertEquals(200, previous.statusCode());
        assertEquals("PT24H", mapper.readTree(previous.body()).path("value").asText());

        jdbc.execute("""
                ALTER TABLE audit_entry ADD CONSTRAINT reject_test_reminder_audit
                CHECK (resource NOT LIKE 'config/reminder-lead-time/PT13H@%')
                """);
        try {
            LocalDate today = LocalDate.now(ZoneId.of("Europe/Madrid"));
            var update = client.send(HttpRequest.newBuilder(uri(REMINDER))
                    .header("Content-Type", "application/json")
                    .header("X-XSRF-TOKEN", csrf)
                    .PUT(HttpRequest.BodyPublishers.ofString("""
                            {"value":"PT13H","validFrom":"%s"}
                            """.formatted(today))).build(), json);
            assertEquals(500, update.statusCode());

            var persisted = client.send(HttpRequest.newBuilder(uri(REMINDER)).build(), json);
            assertEquals(200, persisted.statusCode());
            assertEquals(mapper.readTree(previous.body()), mapper.readTree(persisted.body()));
            var audit = client.send(HttpRequest.newBuilder(
                    uri("/api/audit?resource=config%2Freminder-lead-time%2FPT13H")).build(), json);
            assertEquals(200, audit.statusCode());
            assertEquals(mapper.createArrayNode(), mapper.readTree(audit.body()));
        } finally {
            jdbc.execute("ALTER TABLE audit_entry DROP CONSTRAINT reject_test_reminder_audit");
        }
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
