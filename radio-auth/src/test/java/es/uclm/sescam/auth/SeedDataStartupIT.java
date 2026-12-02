package es.uclm.sescam.auth;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.auth.infrastructure.UserAccountRepository;
import es.uclm.sescam.ssoadapter.infrastructure.SimulatedSsoGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression for #97: seed data must be available before the application accepts requests. The check runs at
 * {@link ApplicationStartedEvent}, which is published after startup and before command-line runners.
 */
@SpringBootTest(classes = AuthTestApplication.class)
@Import({SimulatedSsoGateway.class, SeedDataStartupIT.UsersAtStartup.class})
@ActiveProfiles("dev")
class SeedDataStartupIT {

    @MockitoBean
    private IAuditService audit;

    @Autowired
    private UsersAtStartup usersAtStartup;

    @Test
    void seedUsersExistAsSoonAsTheApplicationHasStarted() {
        assertThat(usersAtStartup.demoPatientPresent).isTrue();
    }

    @TestComponent
    static class UsersAtStartup {

        private final UserAccountRepository accounts;
        private volatile boolean demoPatientPresent;

        UsersAtStartup(UserAccountRepository accounts) {
            this.accounts = accounts;
        }

        @EventListener(ApplicationStartedEvent.class)
        void onStarted() {
            demoPatientPresent = accounts.findById("DEMO-PATIENT-001").isPresent();   // D-44
        }
    }
}
