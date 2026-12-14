# DEPLOY-0.7.0-beta.1 — CFG-06 · Beta

| | |
|---|---|
| **Version** | `0.7.0-beta.1` |
| **Configuration** | CFG-06 (`scm-plan.md` §3.1.4) |
| **Tags** | `v0.7.0-beta.1` and `cfg-iter06` on the merge commit of `release/0.7.0-beta.1` into `main` (D-40) |
| **Label** | 🅱 Beta · functional baseline (pre-release, D-16): from here on, no new functionality, only `0.7.x` fixes |
| **Quality gate** | Beta (`sqa-plan.md` §5.2.1): coverage of `domain` + `application` ≥ 70 % lines and ≥ 55 % branches (`coverage.line.minimum` = `0.70`, `coverage.branch.minimum` = `0.55`, checked per package), 0 failing tests, 0 ArchUnit violations, enforcer passes, contract tests 100 %, every use-case flow with an acceptance test, adapters tested with their simulator failing (SSO, HCE, PACS), 1 database restore rehearsal, walkthrough with the 4 roles. **Gate: PASS on 14 December 2026**, candidate `7bbef31` ([review in #267](https://github.com/celianunez/2026-ISO2-A1.04/issues/267#issuecomment-7685883652)) |
| **Release manager** | David Villanueva (configuration manager) |
| **Environment** | `beta` (`scm-plan.md` §4.5): profile `demo`, H2 file `./data/radio.mv.db`, backup and restore rehearsed ([#266](https://github.com/celianunez/2026-ISO2-A1.04/issues/266)) |

## Contents of the configuration

| Item | Version | Notes |
|---|---|---|
| `sescam-parent` (parent POM) | 0.7.0-beta.1 | Java 17, Spring Boot 3.5.16, JUnit 5, JaCoCo 0.8.12, enforcer, ArchUnit 1.3.0 |
| `radio-common` | 0.7.0-beta.1 | Shared types (`CurrentUser`, `Role`, `UserRef`, exceptions) |
| `radio-audit` | 0.7.0-beta.1 | CU-19 audit log, append-only (D-10) |
| `radio-sso-adapter` | 0.7.0-beta.1 | Simulated corporate SSO (modes `up`, `unavailable`, `timeout`, `error`) |
| `radio-auth` | 0.7.0-beta.1 | CU-20 login, CU-18 roles and permissions |
| `radio-configuration` | 0.7.0-beta.1 | CU-17 system parameters: room schedules, appointment policy, priority levels, reminder lead time |
| `radio-catalogue` | 0.7.0-beta.1 | CU-23 test catalogue; demo clinical guides of CU-05 |
| `radio-hce-adapter` | 0.7.0-beta.1 | CU-21 simulated HCE / admission, status page for administrators |
| `radio-patient` | 0.7.0-beta.1 | CU-12 patient demographic data |
| `radio-request` | 0.7.0-beta.1 | CU-06 prescription, CU-07 follow-up series, CU-08 my requests, CU-05 follow-up calendar; the ownership lookup of D-67 |
| `radio-scheduling` | 0.7.0-beta.1 | CU-13 booking, CU-01 patient appointments, CU-26 reschedule and change requests, CU-14 worklists, CU-15 waiting list; the ownership lookup and the complete list of appointments of D-69 |
| `radio-notification` | 0.7.0-beta.1 | CU-02 inbox, reminders and the email channel stub |
| `radio-jobs` | 0.7.0-beta.1 | Timer: `ReminderJob` (CU-02) and `FollowUpJob` (CU-07) |
| `radio-execution` | 0.7.0-beta.1 | CU-10 exam execution and its incidents |
| `radio-report` | 0.7.0-beta.1 | CU-09 diagnostic reports (signed = new version), CU-03 patient test history |
| `radio-image` | 0.7.0-beta.1 | CU-25 DICOM viewer access with the image policy |
| `radio-pacs-adapter` | 0.7.0-beta.1 | CU-24 simulated RIS/PACS (modes `up`, `unavailable`, `timeout`, `error`), status page |
| `radio-feedback` | 0.7.0-beta.1 | **New.** CU-04 patient incidents and satisfaction surveys (D-64, D-69) |
| `radio-metrics` | 0.7.0-beta.1 | **New.** One metrics engine (D-11, D-63): CU-11 physician metrics, CU-16 operational reports, CU-22 global statistics, CSV export |
| `radio-app` | 0.7.0-beta.1 | Composition root and the client pages of every use case of the menu, **CU-04, CU-05, CU-11, CU-16 and CU-22** new in this configuration |
| CI | `.github/workflows/ci.yml` | `mvn -B verify` and `node --test` on every PR and push to `develop` |

External systems are simulated (D-08): SSO, HCE / admission and RIS/PACS with fictitious data only;
the email channel only logs.

## Dependencies of `radio-app` (`mvn dependency:list -DincludeScope=runtime`)

The 18 modules of this configuration (`es.uclm.sescam:*:0.7.0-beta.1:compile`) and the same 70
external libraries as `0.4.0-alpha.2` (no library was added since Alpha 2):

```
ch.qos.logback:logback-classic:jar:1.5.34:compile
ch.qos.logback:logback-core:jar:1.5.34:compile
com.fasterxml:classmate:jar:1.7.3:compile
com.fasterxml.jackson.core:jackson-annotations:jar:2.21:compile
com.fasterxml.jackson.core:jackson-core:jar:2.21.4:compile
com.fasterxml.jackson.core:jackson-databind:jar:2.21.4:compile
com.fasterxml.jackson.datatype:jackson-datatype-jdk8:jar:2.21.4:compile
com.fasterxml.jackson.datatype:jackson-datatype-jsr310:jar:2.21.4:compile
com.fasterxml.jackson.module:jackson-module-parameter-names:jar:2.21.4:compile
com.h2database:h2:jar:2.3.232:runtime
com.sun.istack:istack-commons-runtime:jar:4.1.2:runtime
com.zaxxer:HikariCP:jar:6.3.3:compile
io.micrometer:micrometer-commons:jar:1.15.12:compile
io.micrometer:micrometer-observation:jar:1.15.12:compile
io.smallrye:jandex:jar:3.2.0:runtime
jakarta.activation:jakarta.activation-api:jar:2.1.4:runtime
jakarta.annotation:jakarta.annotation-api:jar:2.1.1:compile
jakarta.inject:jakarta.inject-api:jar:2.0.1:runtime
jakarta.persistence:jakarta.persistence-api:jar:3.1.0:compile
jakarta.transaction:jakarta.transaction-api:jar:2.0.1:compile
jakarta.validation:jakarta.validation-api:jar:3.0.2:compile
jakarta.xml.bind:jakarta.xml.bind-api:jar:4.0.5:runtime
net.bytebuddy:byte-buddy:jar:1.17.8:runtime
org.antlr:antlr4-runtime:jar:4.13.2:compile
org.apache.logging.log4j:log4j-api:jar:2.24.3:compile
org.apache.logging.log4j:log4j-to-slf4j:jar:2.24.3:compile
org.apache.tomcat.embed:tomcat-embed-core:jar:10.1.55:compile
org.apache.tomcat.embed:tomcat-embed-el:jar:10.1.55:compile
org.apache.tomcat.embed:tomcat-embed-websocket:jar:10.1.55:compile
org.aspectj:aspectjweaver:jar:1.9.25.1:compile
org.eclipse.angus:angus-activation:jar:2.0.3:runtime
org.glassfish.jaxb:jaxb-core:jar:4.0.9:runtime
org.glassfish.jaxb:jaxb-runtime:jar:4.0.9:runtime
org.glassfish.jaxb:txw2:jar:4.0.9:runtime
org.hibernate.common:hibernate-commons-annotations:jar:7.0.3.Final:runtime
org.hibernate.orm:hibernate-core:jar:6.6.53.Final:compile
org.hibernate.validator:hibernate-validator:jar:8.0.3.Final:compile
org.jboss.logging:jboss-logging:jar:3.6.3.Final:compile
org.slf4j:jul-to-slf4j:jar:2.0.18:compile
org.slf4j:slf4j-api:jar:2.0.18:compile
org.springframework.boot:spring-boot-autoconfigure:jar:3.5.16:compile
org.springframework.boot:spring-boot:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-data-jpa:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-jdbc:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-json:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-logging:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-security:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-tomcat:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-validation:jar:3.5.16:compile
org.springframework.boot:spring-boot-starter-web:jar:3.5.16:compile
org.springframework.data:spring-data-commons:jar:3.5.13:compile
org.springframework.data:spring-data-jpa:jar:3.5.13:compile
org.springframework.security:spring-security-config:jar:6.5.11:compile
org.springframework.security:spring-security-core:jar:6.5.11:compile
org.springframework.security:spring-security-crypto:jar:6.5.11:compile
org.springframework.security:spring-security-web:jar:6.5.11:compile
org.springframework:spring-aop:jar:6.2.19:compile
org.springframework:spring-aspects:jar:6.2.19:compile
org.springframework:spring-beans:jar:6.2.19:compile
org.springframework:spring-context:jar:6.2.19:compile
org.springframework:spring-core:jar:6.2.19:compile
org.springframework:spring-expression:jar:6.2.19:compile
org.springframework:spring-jcl:jar:6.2.19:compile
org.springframework:spring-jdbc:jar:6.2.19:compile
org.springframework:spring-orm:jar:6.2.19:compile
org.springframework:spring-tx:jar:6.2.19:compile
org.springframework:spring-web:jar:6.2.19:compile
org.springframework:spring-webmvc:jar:6.2.19:compile
org.yaml:snakeyaml:jar:2.4:compile
```

## How to deploy this configuration

```bash
git clone https://github.com/celianunez/2026-ISO2-A1.04.git && cd 2026-ISO2-A1.04
git checkout v0.7.0-beta.1
mvn -B clean verify
java -jar radio-app/target/radio-app-0.7.0-beta.1.jar --spring.profiles.active=demo
```

Verified on 14/12/2026 on a clean worktree of `release/0.7.0-beta.1` at `14b94e4`
(`14b94e487c7cc9427ad0e85fe19b8652031233e1`), with Apache Maven 3.8.7 and OpenJDK 21 (target Java
17): BUILD SUCCESS, 20 reactor modules, **983 tests, 0 failures, 0 errors, 0 skipped**;
`ArchitectureTest` 2 rules, 0 violations; enforcer passes; JaCoCo `check` passes with the thresholds
`0.70` / `0.55` in every module with `domain` or `application` code, with no rule violated (lowest
packages: `feedback.domain`, lines 0.74; `configuration.application`, branches 0.64). Client tests
(`node --test radio-app/src/test/js/*.test.mjs`): **351 / 351** in [the release PR's CI](https://github.com/celianunez/2026-ISO2-A1.04/actions/runs/49200846790) (Node 22). The client code is unchanged from the audited candidate `7bbef31`.
Produces `radio-app/target/radio-app-0.7.0-beta.1.jar`. Carlos built the same candidate with
Java 17 (983 tests) in #266.

The `demo` profile keeps the data in `./data/radio.mv.db`, so it survives a restart. After the
first start, stop the application and back up the database as `cfg-iter06` with the runbook
[`docs/testing/restore-rehearsal.md`](../testing/restore-rehearsal.md) (*Back up and restore*: copy,
SHA-256 checksum and manifest in `sescam-configuration-backups/cfg-iter06/<run>/`). That is the copy a
rollback to CFG-06 restores. The restore passed on `fdd2541` and in both documented runs on the
final candidate `7bbef31`: the [rerun](https://github.com/celianunez/2026-ISO2-A1.04/issues/266#issuecomment-7684697828)
and the [second requested run](https://github.com/celianunez/2026-ISO2-A1.04/issues/266#issuecomment-7685618191).

**Smoke test and walkthrough with the 4 roles** (simulated SSO tokens `token-<user>`), the
use cases new in CFG-06:

- **Patient** `DEMO-PATIENT-001`: *Guides and follow-ups* shows the active follow-up series and the
  guides of a test (CU-05); *Incidents and surveys* sends an incident about one of their appointments
  and answers the survey of a performed test (CU-04).
- **Physician** `physician01`: *My metrics* shows the waits, the resource use and the follow-up
  compliance of their own requests for a period (CU-11).
- **Admissions** `admissions01`: *Operational report* shows occupancy by room, average wait and
  cancellation rate, with the filters, and downloads the CSV (CU-16).
- **Administrator** `admin01`: *Global statistics* shows and exports the totals of the period
  (CU-22); the *Audit log* has every read and write of the steps above (CU-19).

The functional and physical audits, the adapters with the simulators failing and the walkthrough
of all 26 use cases are recorded in the gate, #267.

## Rollback

To CFG-05: `git checkout cfg-iter05` + `mvn -B clean verify` + restore the `cfg-iter05` backup as
`data/` (runbook, *Back up and restore*) +
`java -jar radio-app/target/radio-app-0.6.0.jar --spring.profiles.active=demo`. CFG-05 is an
internal configuration, so it has no DEPLOY file; its build is in its GitHub Release. The incidents,
surveys and any other data written with CFG-06 are not kept by a rollback.
