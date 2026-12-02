package es.uclm.sescam.auth.api;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.audit.application.AuditService;
import es.uclm.sescam.auth.api.AuthenticationFailedException.Reason;
import es.uclm.sescam.auth.application.AuthenticationService;
import es.uclm.sescam.auth.application.AuthorizationService;
import es.uclm.sescam.auth.domain.UserAccount;
import es.uclm.sescam.auth.infrastructure.UserAccountRepository;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.ssoadapter.api.SsoUnavailableException;
import es.uclm.sescam.ssoadapter.infrastructure.SimulatedSsoGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test of {@link IAuthenticationService} (O4 of the CFG-01 gate, #101) with real collaborators: the SSO
 * simulator, the roles of CU-18 and the audit log of CU-19 on H2. It checks that the login behaves as its Javadoc says
 * and that every attempt leaves its audit entry.
 */
@DataJpaTest
@Import({AuthenticationService.class, AuthorizationService.class, AuditService.class, SimulatedSsoGateway.class,
        AuthenticationServiceContractTest.ScanAllModules.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthenticationServiceContractTest {

    @Autowired
    private IAuthenticationService authentication;

    @Autowired
    private IAuthorizationService authorization;

    @Autowired
    private IAuditService audit;

    @Autowired
    private UserAccountRepository accounts;

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The test is not transactional (each change commits on its own, like in production), so the tables are emptied
     * here. This is test cleanup only: the production code has no way to delete accounts or audit entries.
     */
    @BeforeEach
    void loadFictitiousAccounts() {
        jdbc.update("delete from user_account_role");
        jdbc.update("delete from user_account");
        jdbc.update("delete from audit_entry");
        accounts.save(new UserAccount("physician01", "Demo Physician One", true, Set.of(Role.PHYSICIAN)));
        accounts.save(new UserAccount("physician02", "Demo Physician Two", false, Set.of(Role.PHYSICIAN)));
        accounts.save(new UserAccount("physicianadmin01", "Demo Physician Administrator", true,
                Set.of(Role.PHYSICIAN, Role.ADMINISTRATOR)));
        accounts.save(new UserAccount("norole01", "Demo No Role", true, Set.of()));
    }

    @AfterEach
    void clearTheSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private List<AuditEntryDto> authEntries() {
        return audit.query(new AuditQuery(null, null, null, "auth/"));
    }

    @Test
    void aValidTokenOfAUserWithRolesLogsInWithTheirRolesAndIsAudited() {
        AuthenticatedUserDto user = authentication.loginWithSso("token-physicianadmin01");

        assertThat(user).isEqualTo(new AuthenticatedUserDto("physicianadmin01", "Demo Physician Administrator",
                Set.of(Role.PHYSICIAN, Role.ADMINISTRATOR)));
        assertThat(authEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).isEqualTo("physicianadmin01");
            assertThat(entry.action()).isEqualTo("LOGIN");
            assertThat(entry.resource()).isEqualTo("auth/login");
            assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"token-unknown", "token-expired"})
    void anInvalidTokenIsRejectedAndTheFailureIsAudited(String token) {
        assertThatThrownBy(() -> authentication.loginWithSso(token))
                .isInstanceOfSatisfying(AuthenticationFailedException.class,
                        rejected -> assertThat(rejected.reason()).isEqualTo(Reason.INVALID_TOKEN));

        assertThat(authEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).isEqualTo(IAuditService.ANONYMOUS_USER_ID);
            assertThat(entry.action()).isEqualTo("LOGIN");
            assertThat(entry.result()).isEqualTo(AuditResult.FAILURE);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"norole01", "physician02"})
    void aUserWithoutRolesOrInactiveIsDeniedAndTheFailureIsAudited(String userId) {
        assertThatThrownBy(() -> authentication.loginWithSso("token-" + userId))
                .isInstanceOfSatisfying(AuthenticationFailedException.class,
                        rejected -> assertThat(rejected.reason()).isEqualTo(Reason.NO_ROLE));

        assertThat(authEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).isEqualTo(userId);
            assertThat(entry.role()).isEmpty();
            assertThat(entry.result()).isEqualTo(AuditResult.FAILURE);
        });
    }

    @Test
    void anUnreachableSsoFailsAndTheIntegrationFailureIsAudited() {
        IAuthenticationService withSsoDown = new AuthenticationService(
                new SimulatedSsoGateway("unavailable", false), authorization, audit);

        assertThatThrownBy(() -> withSsoDown.loginWithSso("token-physician01"))
                .isInstanceOf(SsoUnavailableException.class);

        assertThat(authEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).isEqualTo(IAuditService.ANONYMOUS_USER_ID);
            assertThat(entry.resource()).isEqualTo("auth/sso");
            assertThat(entry.result()).isEqualTo(AuditResult.FAILURE);
        });
    }

    @Test
    void currentUserIsEmptyWithoutSessionAndReturnsTheUserOfTheSession() {
        assertThat(authentication.currentUser()).isEmpty();

        AuthenticatedUserDto user = authentication.loginWithSso("token-physician01");
        SecurityContextHolder.getContext().setAuthentication(AuthenticationService.authenticationFor(user));

        assertThat(authentication.currentUser()).contains(user);
    }

    @Test
    void logoutAuditsAndEndsTheSession() {
        AuthenticatedUserDto user = authentication.loginWithSso("token-physician01");
        SecurityContextHolder.getContext().setAuthentication(AuthenticationService.authenticationFor(user));

        authentication.logout();

        assertThat(authentication.currentUser()).isEmpty();
        assertThat(audit.query(new AuditQuery("physician01", null, null, "auth/logout"))).singleElement()
                .satisfies(entry -> {
                    assertThat(entry.action()).isEqualTo("LOGOUT");
                    assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
                });
    }

    @Test
    void logoutWithoutSessionDoesNothing() {
        authentication.logout();

        assertThat(authEntries()).isEmpty();
    }

    @TestConfiguration
    @EntityScan(basePackages = "es.uclm.sescam")
    @EnableJpaRepositories(basePackages = "es.uclm.sescam")
    static class ScanAllModules {
    }
}
