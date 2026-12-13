-- Test-only copy of the columns that MetricsQueries reads, with the names Hibernate gives to the entities of the
-- other modules. MetricsIT (radio-app) runs the same queries on the real schema, so a renamed column fails there.
-- audit_entry is created by Hibernate from the entity of radio-audit before this script runs (@Sql runs after the
-- context is up); its rows are removed so that every test starts with an empty log (the metrics of CU-22 count the
-- active users in it). If the test context ever stops creating the table, the DELETE fails with a clear error.
DELETE FROM audit_entry;
DROP TABLE IF EXISTS diagnostic_requests;
DROP TABLE IF EXISTS executions;
DROP TABLE IF EXISTS test_type;
DROP TABLE IF EXISTS follow_up_series;
DROP TABLE IF EXISTS follow_up_occurrences;
DROP TABLE IF EXISTS system_parameter;
DROP TABLE IF EXISTS appointments;

CREATE TABLE diagnostic_requests (
    id             BIGINT PRIMARY KEY,
    patient_id     VARCHAR(192) NOT NULL,
    test_type_code VARCHAR(64)  NOT NULL,
    priority       VARCHAR(64)  NOT NULL,
    status         VARCHAR(32)  NOT NULL,
    physician_id   VARCHAR(192) NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE TABLE executions (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    request_id        BIGINT       NOT NULL,
    appointment_id    BIGINT       NOT NULL,
    actual_start      TIMESTAMP(6) NOT NULL,
    room_or_equipment VARCHAR(128) NOT NULL
);

CREATE TABLE test_type (
    code     VARCHAR(64) PRIMARY KEY,
    modality VARCHAR(16) NOT NULL
);

CREATE TABLE follow_up_series (
    id              BIGINT PRIMARY KEY,
    physician_id    VARCHAR(192) NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    recurrence      VARCHAR(32)  NOT NULL,
    anchor_date     DATE         NOT NULL,
    anchor_index    INTEGER      NOT NULL,
    generated_count INTEGER      NOT NULL,
    repetitions     INTEGER,
    end_date        DATE
);

CREATE TABLE follow_up_occurrences (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    series_id    BIGINT NOT NULL,
    planned_date DATE   NOT NULL,
    request_id   BIGINT NOT NULL
);

CREATE TABLE system_parameter (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    parameter_group VARCHAR(32)   NOT NULL,
    parameter_key   VARCHAR(64)   NOT NULL,
    valid_from      DATE          NOT NULL,
    parameter_value VARCHAR(4000) NOT NULL
);

CREATE TABLE appointments (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    version         BIGINT       NOT NULL,
    request_id      BIGINT       NOT NULL,
    patient_id      VARCHAR(192) NOT NULL,
    test_type_code  VARCHAR(64)  NOT NULL,
    room_code       VARCHAR(64)  NOT NULL,
    starts_at       TIMESTAMP(6) NOT NULL,
    ends_at         TIMESTAMP(6) NOT NULL,
    booked_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    professional_id VARCHAR(192),
    status          VARCHAR(32)  NOT NULL
);
