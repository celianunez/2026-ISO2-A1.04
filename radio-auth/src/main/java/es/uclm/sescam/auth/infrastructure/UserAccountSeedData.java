package es.uclm.sescam.auth.infrastructure;

import es.uclm.sescam.auth.domain.UserAccount;
import es.uclm.sescam.common.api.Role;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;

/** Loads fictitious users with the IDs agreed with the SSO simulator in F-2. */
@Component
@Profile({"dev", "demo"})
public class UserAccountSeedData implements SmartInitializingSingleton {

    private final UserAccountRepository accounts;
    private final TransactionTemplate transaction;

    public UserAccountSeedData(UserAccountRepository accounts, TransactionTemplate transaction) {
        this.accounts = accounts;
        this.transaction = transaction;
    }

    @Override
    public void afterSingletonsInstantiated() {
        transaction.executeWithoutResult(status -> {
            seed("DEMO-PATIENT-001", "Demo Patient One", Role.PATIENT);   // patient id = health card (D-44)
            seed("DEMO-PATIENT-002", "Demo Patient Two", Role.PATIENT);
            seed("physician01", "Demo Physician One", Role.PHYSICIAN);
            seed("physician02", "Demo Physician Two", Role.PHYSICIAN);
            seed("admissions01", "Demo Admissions One", Role.ADMISSIONS);
            seed("admin01", "Demo Administrator", Role.ADMINISTRATOR);
            seed("physicianadmin01", "Demo Physician Administrator", Role.PHYSICIAN, Role.ADMINISTRATOR);
            seed("norole01", "Demo No Role");
        });
    }

    private void seed(String id, String name, Role... roles) {
        if (!accounts.existsById(id)) {
            accounts.save(new UserAccount(id, name, true, Set.of(roles)));
        }
    }
}
