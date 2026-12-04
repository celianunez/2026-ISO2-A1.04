# DEPLOY-0.4.0-alpha.2 — CFG-03 · Alpha 2

| | |
|---|---|
| **Version** | `0.4.0-alpha.2` |
| **Configuration** | CFG-03 (`scm-plan.md` §3.1.4, v1.4) |
| **Tags** | `v0.4.0-alpha.2` and `cfg-iter03` on the merge commit of `release/0.4.0-alpha.2` into `main` (D-40) |
| **Label** | 🅰 Alpha 2 · architecture baseline (pre-release, D-16) |
| **Quality gate** | Alpha 2 (`sqa-plan.md` §5.2.1): coverage of `domain` + `application` ≥ 60 % lines and ≥ 45 % branches (`coverage.line.minimum` = `0.60`, `coverage.branch.minimum` = `0.45`, checked per package), 0 failing tests, 0 ArchUnit violations, enforcer passes, contract tests 100 %, every use-case flow with an acceptance test, walkthrough with 2 roles. Passed on 04/12/2026 ([Gate of CFG-03](https://github.com/celianunez/2026-ISO2-A1.04/wiki/08%29-Quality-Report#gate-of-cfg-03--040-alpha2--alpha-2), #144) |
| **Release manager** | David Villanueva (configuration manager) |
| **Environment** | `alpha` (`scm-plan.md` §4.5): profile `demo`, H2 file `./data/radio.mv.db` |

## Contents of the configuration

| Item | Version | Notes |
|---|---|---|
| `sescam-parent` (parent POM) | 0.4.0-alpha.2 | Java 17, Spring Boot 3.5.16, JUnit 5, JaCoCo 0.8.12, enforcer, ArchUnit 1.3.0 |
| `radio-common` | 0.4.0-alpha.2 | Shared types (`CurrentUser`, `Role`, exceptions) |
| `radio-audit` | 0.4.0-alpha.2 | CU-19 audit log |
| `radio-sso-adapter` | 0.4.0-alpha.2 | Simulated corporate SSO (modes `up`, `unavailable`, `timeout`, `error`) |
| `radio-configuration` | 0.4.0-alpha.2 | CU-17 system parameters (reminder lead time used by CU-02) |
| `radio-catalogue` | 0.4.0-alpha.2 | CU-23 test catalogue (preparation used by CU-02) |
| `radio-auth` | 0.4.0-alpha.2 | CU-20 login, CU-18 roles |
| `radio-hce-adapter` | 0.4.0-alpha.2 | CU-21 simulated HCE / admission, status page for administrators |
| `radio-patient` | 0.4.0-alpha.2 | CU-12 patient demographic data |
| `radio-request` | 0.4.0-alpha.2 | CU-06 prescription and request status (D-07) |
| `radio-scheduling` | 0.4.0-alpha.2 | **Implemented.** CU-13 booking without overlaps, CU-01 patient appointments, CU-26 reschedule, cancellation and change requests (`ISchedulingService`, `SchedulingFacade`) |
| `radio-notification` | 0.4.0-alpha.2 | **Implemented.** CU-02 inbox, reminders and delivery through the email channel stub (`INotificationService`) |
| `radio-jobs` | 0.4.0-alpha.2 | **Implemented.** Reminder timer of CU-02 (`ReminderJob`, every minute) |
| `radio-app` | 0.4.0-alpha.2 | Composition root and client pages: CU-17, CU-18, CU-19, CU-20, CU-21, CU-23, CU-12, CU-06, **CU-13, CU-01, CU-26, CU-02** |
| CI | `.github/workflows/ci.yml` | `mvn -B verify` and `node --test` on every PR and push to `develop` |

External systems are simulated (D-08): SSO and HCE / admission with fictitious data only; the email
channel of CU-02 only logs.

## Dependencies of `radio-app` (`mvn dependency:list -DincludeScope=runtime`)

The 12 modules of this configuration (`es.uclm.sescam:*:0.4.0-alpha.2:compile`) and the same 70
external libraries as `0.3.0-alpha.1`:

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
git checkout v0.4.0-alpha.2
mvn -B clean verify
java -jar radio-app/target/radio-app-0.4.0-alpha.2.jar --spring.profiles.active=demo
```

Verified on 04/12/2026 on a clean clone of `release/0.4.0-alpha.2` (`fdde3a1`), with Apache Maven 3.8.7
and OpenJDK 21 (target Java 17): BUILD SUCCESS, 14 reactor modules, **589 tests, 0 failures, 0 errors,
0 skipped**; `ArchitectureTest` 2 rules, 0 violations; enforcer passes; JaCoCo `check` passes with the
thresholds `0.60` / `0.45` in every module with `domain` or `application` code (lowest package:
`configuration.application`, branches 0.64); client tests (`node --test radio-app/src/test/js/`)
**192 / 192**. Produces `radio-app/target/radio-app-0.4.0-alpha.2.jar`.

The `demo` profile keeps the data in `./data/radio.mv.db`, so it survives a restart. After the
first start, stop the application and keep a copy of `data/` with this configuration
(`data-cfg-iter03/`): it is the copy that a rollback to CFG-03 restores (`scm-plan.md` §4.5).

**Smoke test** (simulated SSO tokens `token-<user>`), the walkthrough of the gate: `admissions01`
registers `DEMO-PATIENT-001` from HCE (CU-12); `physician01` prescribes a test (CU-06);
`admissions01` books it in *Assign appointments* (CU-13); `DEMO-PATIENT-001` sees it in *My appointments*,
asks for a change (CU-01) and reads the notice in *My notifications* (CU-02); `admissions01` accepts the
change in *Agenda and change requests* (CU-26); the patient sees the new slot and its notice. Every step
is in the audit log of `admin01` (CU-19).

## Rollback

To CFG-02: `git checkout cfg-iter02` + `mvn -B clean verify` + restore `data-cfg-iter02/` as `data/` +
`java -jar radio-app/target/radio-app-0.3.0-alpha.1.jar --spring.profiles.active=demo`
([DEPLOY-0.3.0-alpha.1](DEPLOY-0.3.0-alpha.1.md)). Appointments, change requests, notifications and
reminders of CFG-03 are not kept by a rollback.
