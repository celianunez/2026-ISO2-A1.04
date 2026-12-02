package es.uclm.sescam.patient;

import com.fasterxml.jackson.databind.JsonNode;
import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.PatientSearchCriteria;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PatientPersistenceTest extends PatientTestSupport {

    private static final String UPDATED = "Demo Corrected Name";

    @Test
    @DisplayName("T-09 invalid update keeps the stored record and does not audit an update")
    void invalidUpdateChangesNothing() throws Exception {
        storePatient(ID, true);
        PatientDto before = patients.findById(ID).orElseThrow().toDto();

        mvc.perform(withJson(put(BASE + "/" + ID), Map.of("birthDate", BIRTH_DATE.toString()))
                        .with(admissions()).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("name"));

        assertThat(patients.findById(ID).orElseThrow().toDto()).isEqualTo(before);
        assertThat(entries(ID)).isEmpty();
    }

    @Test
    @DisplayName("T-10 duplicate registration preserves the first patient and CREATE entry")
    void rejectsDuplicateRegistration() throws Exception {
        mvc.perform(registration(registrationBody(ID, NAME))).andExpect(status().isCreated());
        PatientDto first = patients.findById(ID).orElseThrow().toDto();

        mvc.perform(registration(registrationBody(ID, UPDATED)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("identifier"));

        assertThat(patients.findById(ID).orElseThrow().toDto()).isEqualTo(first);
        assertThat(entries(ID)).extracting(AuditEntryDto::action).containsExactly("CREATE");
    }

    @Test
    @DisplayName("T-11 duplicates are detected after stripping surrounding spaces")
    void rejectsDuplicateAfterStrippingSpaces() throws Exception {
        mvc.perform(registration(registrationBody(ID, NAME))).andExpect(status().isCreated());

        mvc.perform(registration(registrationBody(" " + ID + " ", UPDATED)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("identifier"));

        assertThat(patients.count()).isEqualTo(1);
        assertThat(entries(ID)).extracting(AuditEntryDto::action).containsExactly("CREATE");
    }

    @Test
    @DisplayName("T-12 inactive patients retain their unique identifiers")
    void rejectsIdentifierOfInactivePatient() throws Exception {
        storePatient(ID, false);

        mvc.perform(registration(registrationBody(ID, UPDATED)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("identifier"));

        PatientDto existing = patients.findById(ID).orElseThrow().toDto();
        assertThat(existing.active()).isFalse();
        assertThat(existing.name()).isEqualTo(NAME);
        assertThat(entries(ID)).isEmpty();
    }

    @Test
    @DisplayName("T-17 a physician's internal read is audited but the write is forbidden")
    void verifiesInternalPhysicianAccess() {
        storePatient(ID, true);
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThat(service.findById(ID)).contains(patients.findById(ID).orElseThrow().toDto());
        assertThatThrownBy(() -> service.register("DEMO-PATIENT-020", data(NAME)))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(entries(ID)).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("READ");
            assertThat(entry.userId()).isEqualTo(PHYSICIAN);
            assertThat(entry.role()).contains(Role.PHYSICIAN);
        });
    }

    @Test
    @DisplayName("T-18 deactivation preserves demographic fields and audits the change")
    void deactivatesWithoutDeletingTheRecord() throws Exception {
        storePatient(ID, true);
        PatientDto before = patients.findById(ID).orElseThrow().toDto();

        mvc.perform(post(BASE + "/" + ID + "/deactivate").with(admissions()).with(csrf()))
                .andExpect(status().isNoContent());

        mvc.perform(get(BASE + "/" + ID).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        PatientDto inactive = patients.findById(ID).orElseThrow().toDto();
        assertThat(inactive).usingRecursiveComparison().ignoringFields("active").isEqualTo(before);
        assertThat(inactive.active()).isFalse();
        assertThat(entries(ID).stream().filter(entry -> entry.action().equals("DEACTIVATE"))).hasSize(1);
    }

    @Test
    @DisplayName("T-19 repeating a deactivation does not duplicate its audit entry")
    void repeatsDeactivationWithoutAnotherAuditEntry() throws Exception {
        storePatient(ID, true);

        mvc.perform(post(BASE + "/" + ID + "/deactivate").with(admissions()).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post(BASE + "/" + ID + "/deactivate").with(admissions()).with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(entries(ID)).extracting(AuditEntryDto::action).containsExactly("DEACTIVATE");
    }

    @Test
    @DisplayName("T-21 search includes the inactive record only when requested")
    void filtersInactivePatients() throws Exception {
        storePatient(ID, false);

        mvc.perform(get(BASE).param("text", "demo").param("includeInactive", "false").with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(BASE).param("text", "demo").param("includeInactive", "true").with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].identifier").value(ID))
                .andExpect(jsonPath("$[0].active").value(false));
    }

    @Test
    @DisplayName("T-23 updating an active patient keeps identifier and active flag and records UPDATE")
    void updatesActivePatient() throws Exception {
        checkUpdate(true);
    }

    @Test
    @DisplayName("T-24 registration is active and both findById and search audit the read")
    void auditsEveryReturnedPatient() {
        authenticate(ADMISSIONS, "ADMISSIONS");
        PatientDto registered = service.register(ID, data(NAME));

        assertThat(registered.active()).isTrue();
        assertThat(service.findById(ID)).contains(registered);
        assertThat(service.search(new PatientSearchCriteria("demo", false))).containsExactly(registered);
        assertThat(entries(ID)).extracting(AuditEntryDto::action)
                .containsExactlyInAnyOrder("CREATE", "READ", "READ");
    }

    @Test
    @DisplayName("T-25 an inactive patient can be corrected without being reactivated")
    void updatesInactivePatientWithoutReactivation() throws Exception {
        checkUpdate(false);
    }

    @Test
    @DisplayName("T-26 HCE match returns the simulator's prefill and audits the read without persisting it")
    void prefillsFromHceWithoutCreatingALocalRecord() throws Exception {
        String external = "DEMO-PATIENT-002";

        mvc.perform(get(BASE + "/lookup/" + external).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("HCE_MATCH"))
                .andExpect(jsonPath("$.prefill.name").value("Demo Patient Two"))
                .andExpect(jsonPath("$.prefill.sex").value("MALE"))
                .andExpect(jsonPath("$.prefill.address").value("2 Example Street"))
                .andExpect(jsonPath("$.prefill.phone").value("600000002"));

        assertThat(patients.existsById(external)).isFalse();
        assertThat(entries(external)).extracting(AuditEntryDto::action).containsExactly("READ");
    }

    @Test
    @DisplayName("T-27 admissions fills missing HCE fields before saving the prefill")
    void supplementsIncompleteHcePrefill() throws Exception {
        String external = "DEMO-PATIENT-003";

        byte[] response = mvc.perform(get(BASE + "/lookup/" + external).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("HCE_MATCH"))
                .andExpect(jsonPath("$.prefill.sex").value("OTHER"))
                .andExpect(jsonPath("$.prefill.address").value(""))
                .andExpect(jsonPath("$.prefill.phone").value(""))
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode prefill = json.readTree(response).get("prefill");
        PatientDataDto supplied = json.treeToValue(prefill, PatientDataDto.class);
        Map<String, Object> input = registrationBody(external, supplied.name());
        input.put("birthDate", supplied.birthDate());
        input.put("sex", supplied.sex());
        input.put("address", "3 Sample Street");
        input.put("phone", "600000003");

        mvc.perform(registration(input)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.address").value("3 Sample Street"))
                .andExpect(jsonPath("$.phone").value("600000003"));

        PatientDto saved = patients.findById(external).orElseThrow().toDto();
        assertThat(saved.name()).isEqualTo(supplied.name());
        assertThat(saved.birthDate()).isEqualTo(supplied.birthDate());
        assertThat(saved.sex()).isEqualTo(supplied.sex());
        assertThat(saved.address()).isEqualTo("3 Sample Street");
        assertThat(saved.phone()).isEqualTo("600000003");
    }

    @Test
    @DisplayName("T-28 a miss in both sources returns NOT_FOUND with no audit entry")
    void reportsUnknownPatient() throws Exception {
        mvc.perform(get(BASE + "/lookup/" + UNKNOWN).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("NOT_FOUND"));

        assertThat(entries(UNKNOWN)).isEmpty();
    }

    @Test
    @DisplayName("T-35 a successful registration commits the patient and the real CREATE audit together")
    void commitsPatientAndRealAudit() {
        String registered = "DEMO-PATIENT-020";
        authenticate(ADMISSIONS, "ADMISSIONS");

        PatientDto actual = service.register(registered, data(NAME));

        assertThat(patients.findById(registered).orElseThrow().toDto()).isEqualTo(actual);
        assertThat(entries(registered)).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("CREATE");
            assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
            assertThat(entry.userId()).isEqualTo(ADMISSIONS);
        });
    }

    private void checkUpdate(boolean active) throws Exception {
        storePatient(ID, active);

        mvc.perform(withJson(put(BASE + "/" + ID), data(UPDATED)).with(admissions()).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.identifier").value(ID))
                .andExpect(jsonPath("$.name").value(UPDATED)).andExpect(jsonPath("$.active").value(active));

        PatientDto updated = patients.findById(ID).orElseThrow().toDto();
        assertThat(updated.name()).isEqualTo(UPDATED);
        assertThat(updated.active()).isEqualTo(active);
        assertThat(entries(ID)).extracting(AuditEntryDto::action).containsExactly("UPDATE");
    }
}
