# DEPLOY-1.0.0-rc.1 — CFG-07 · Release candidate

| | |
|---|---|
| **Version** | `1.0.0-rc.1` |
| **Configuration** | CFG-07 (`scm-plan.md` §3.1.4), release candidate of the product baseline |
| **Tags** | `v1.0.0-rc.1` on the merge commit of `release/1.0.0-rc.1` into `main` (D-40). `cfg-iter07` goes on the final `v1.0.0` only (D-70) |
| **Label** | 🏁 Release candidate (pre-release, D-16, `scm-plan.md` §4.2): code freeze, full regression green from a clean clone, traceability HU → CU → test 26/26, `CHANGELOG.md` complete, deployment guide written |
| **Quality gate** | RC (`sqa-plan.md` §5.2.1): coverage of `domain` + `application` ≥ 75 % lines and ≥ 60 % branches (`coverage.line.minimum` = `0.75`, `coverage.branch.minimum` = `0.60`, checked per package), 0 failing tests, 0 ArchUnit violations, enforcer passes, contract tests 100 %, every use-case flow with an acceptance test, adapters tested with their simulator failing (SSO, HCE, PACS), 0 critical and 0 major open defects, 1 database restore rehearsal, walkthrough with the 4 roles. **Gate: PASS** on 14/12/2026 ([#298](https://github.com/celianunez/2026-ISO2-A1.04/issues/298#issuecomment-7704355020), verdict by Carlos; bug #311 classified as minor) |
| **Release manager** | David Villanueva (configuration manager) |
| **Environment** | `demo` (`scm-plan.md` §4.5): profile `demo`, H2 file `./data/radio.mv.db`, copy and verified restore ([#296](https://github.com/celianunez/2026-ISO2-A1.04/issues/296)) |

## Contents of the configuration

No module, library or use case was added since `0.7.0-beta.1` (code freeze, D-70). The only code
change is the CU-17 fix of `radio-app` (#294, #308); the rest are tests and documentation
([`CHANGELOG.md`](../../CHANGELOG.md)).

| Item | Version | Notes |
|---|---|---|
| `sescam-parent` (parent POM) | 1.0.0-rc.1 | Java 17, Spring Boot 3.5.16, JUnit 5, JaCoCo 0.8.12, enforcer, ArchUnit 1.3.0 |
| `radio-common` | 1.0.0-rc.1 | Shared types (`CurrentUser`, `Role`, `UserRef`, exceptions) |
| `radio-audit` | 1.0.0-rc.1 | CU-19 audit log, append-only (D-10) |
| `radio-sso-adapter` | 1.0.0-rc.1 | Simulated corporate SSO (modes `up`, `unavailable`, `timeout`, `error`) |
| `radio-auth` | 1.0.0-rc.1 | CU-20 login, CU-18 roles and permissions |
| `radio-configuration` | 1.0.0-rc.1 | CU-17 system parameters: room schedules, appointment policy, priority levels, reminder lead time |
| `radio-catalogue` | 1.0.0-rc.1 | CU-23 test catalogue; demo clinical guides of CU-05 |
| `radio-hce-adapter` | 1.0.0-rc.1 | CU-21 simulated HCE / admission, status page for administrators |
| `radio-patient` | 1.0.0-rc.1 | CU-12 patient demographic data |
| `radio-request` | 1.0.0-rc.1 | CU-06 prescription, CU-07 follow-up series, CU-08 my requests, CU-05 follow-up calendar; the ownership lookup of D-67 |
| `radio-scheduling` | 1.0.0-rc.1 | CU-13 booking, CU-01 patient appointments, CU-26 reschedule and change requests, CU-14 worklists, CU-15 waiting list; the ownership lookup and the complete list of appointments of D-69 |
| `radio-notification` | 1.0.0-rc.1 | CU-02 inbox, reminders and the email channel stub |
| `radio-jobs` | 1.0.0-rc.1 | Timer: `ReminderJob` (CU-02) and `FollowUpJob` (CU-07) |
| `radio-execution` | 1.0.0-rc.1 | CU-10 exam execution and its incidents |
| `radio-report` | 1.0.0-rc.1 | CU-09 diagnostic reports (signed = new version), CU-03 patient test history |
| `radio-image` | 1.0.0-rc.1 | CU-25 DICOM viewer access with the image policy |
| `radio-pacs-adapter` | 1.0.0-rc.1 | CU-24 simulated RIS/PACS (modes `up`, `unavailable`, `timeout`, `error`), status page |
| `radio-feedback` | 1.0.0-rc.1 | CU-04 patient incidents and satisfaction surveys (D-64, D-69) |
| `radio-metrics` | 1.0.0-rc.1 | One metrics engine (D-11, D-63): CU-11 physician metrics, CU-16 operational reports, CU-22 global statistics, CSV export |
| `radio-app` | 1.0.0-rc.1 | Composition root and the client pages of the 26 use cases; **CU-17 reminder lead time in whole hours or ISO 8601** (#308) |
| User guide | [`docs/user-guide.md`](../user-guide.md) | **New.** The four demo roles and the main workflow of every use case (#297, #306) |
| CI | `.github/workflows/ci.yml` | `mvn -B verify` and `node --test` on every PR and push to `develop` |

External systems are simulated (D-08): SSO, HCE / admission and RIS/PACS with fictitious data only;
the email channel only logs.

## Dependencies of `radio-app` (`mvn dependency:list -DincludeScope=runtime`)

The 18 modules of this configuration (`es.uclm.sescam:*:1.0.0-rc.1:compile`) and the same 70
external libraries as `0.7.0-beta.1` (no library was added since Alpha 2):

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
git checkout v1.0.0-rc.1
mvn -B clean verify
java -jar radio-app/target/radio-app-1.0.0-rc.1.jar --spring.profiles.active=demo
```

Verified on 14/12/2026 on a clean worktree of `release/1.0.0-rc.1` at `765126e`
(`765126e9b91e4f7be9b5e840c443790bce935825`), with Apache Maven 3.8.7 and OpenJDK 21 (target Java
17): BUILD SUCCESS, 20 reactor modules, **986 tests, 0 failures, 0 errors, 0 skipped**;
`ArchitectureTest` 2 rules, 0 violations; enforcer passes; JaCoCo `check` passes with the thresholds
`0.75` / `0.60` in every module with `domain` or `application` code, with no rule violated (lowest
packages: `catalogue.domain`, lines 0.79; `configuration.application`, branches 0.64). Produces
`radio-app/target/radio-app-1.0.0-rc.1.jar`. The client tests
(`node --test radio-app/src/test/js/*.test.mjs`) run in the CI of the release PR (Node 22); locally,
with Node 18, `cu-15.test.mjs` fails as in every release since `0.6.0`, and the other 346 pass.

The `demo` profile keeps the data in `./data/radio.mv.db`, so it survives a restart. After the
first start, stop the application and back up the database as `v1.0.0-rc.1` with the runbook
[`docs/testing/restore-rehearsal.md`](../testing/restore-rehearsal.md) (*Back up and restore*: copy,
SHA-256 checksum and manifest in `sescam-configuration-backups/v1.0.0-rc.1/<run>/`). The verified
restore of this candidate is recorded in [#296](https://github.com/celianunez/2026-ISO2-A1.04/issues/296).

**Smoke test and walkthrough with the 4 roles** (simulated SSO tokens `token-<user>`): the
[user guide](../user-guide.md) describes the workflow of every use case for `DEMO-PATIENT-001`,
`physician01`, `admissions01` and `admin01`. The fix of this candidate: as `admin01`, *System
parameters* (CU-17), group *Reminder lead time*, save `48` and check that it is stored as `PT48H`;
save `0` and check that the message appears next to *Save*.

The regression of the 26 use cases on this candidate is [#295](https://github.com/celianunez/2026-ISO2-A1.04/issues/295),
the architecture check [#299](https://github.com/celianunez/2026-ISO2-A1.04/issues/299), and the RC
gate with the functional and physical audits [#298](https://github.com/celianunez/2026-ISO2-A1.04/issues/298).

## Rollback

To CFG-06: `git checkout cfg-iter06` + `mvn -B clean verify` + restore the `cfg-iter06` backup as
`data/` (runbook, *Back up and restore*) +
`java -jar radio-app/target/radio-app-0.7.0-beta.1.jar --spring.profiles.active=demo`
([`DEPLOY-0.7.0-beta.1.md`](DEPLOY-0.7.0-beta.1.md)). The CFG-06 database schema is the same, so
the data written with this candidate can also be kept; a CU-17 reminder saved as whole hours is
already stored as an ISO 8601 duration, which CFG-06 reads.
