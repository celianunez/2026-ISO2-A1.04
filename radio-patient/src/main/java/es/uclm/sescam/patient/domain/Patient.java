package es.uclm.sescam.patient.domain;

import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.Sex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDate;

/** Local demographic record. Deactivation retains the record and its identifier. */
@Entity
@Table(name = "patients")
public class Patient {

    @Id
    @Column(length = 192, nullable = false, updatable = false)
    private String identifier;

    @Version
    private Long version;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Sex sex;

    @Column(nullable = false)
    private String address;

    @Column(nullable = false)
    private String phone;

    @Column(nullable = false)
    private boolean active;

    protected Patient() {
    }

    public Patient(String identifier, PatientDataDto data) {
        this.identifier = identifier;
        this.active = true;
        update(data);
    }

    public void update(PatientDataDto data) {
        name = data.name();
        birthDate = data.birthDate();
        sex = data.sex();
        address = data.address();
        phone = data.phone();
    }

    public boolean deactivate() {
        if (!active) {
            return false;
        }
        active = false;
        return true;
    }

    public PatientDto toDto() {
        return new PatientDto(identifier, name, birthDate, sex, address, phone, active);
    }
}
