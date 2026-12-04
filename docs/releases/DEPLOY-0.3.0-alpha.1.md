# DEPLOY-0.3.0-alpha.1 — CFG-02 · Alpha 1

| | |
|---|---|
| **Version** | `0.3.0-alpha.1` |
| **Configuration** | CFG-02 (`scm-plan.md` §3.1.4, v1.4) |
| **Tags** | `v0.3.0-alpha.1` and `cfg-iter02` on the merge commit of `release/0.3.0-alpha.1` into `main` (D-40) |
| **Label** | 🅰 Alpha 1 (pre-release, D-16) |
| **Quality gate** | Alpha 1 (`sqa-plan.md` §5.2.1): coverage of `domain` + `application` ≥ 50 % lines and ≥ 40 % branches (`coverage.line.minimum` = `0.50`, `coverage.branch.minimum` = `0.40`, checked per package), 0 failing tests, 0 ArchUnit violations, enforcer passes, contract tests 100 %, SSO and HCE failure tests, walkthrough with 1 role. Result: [Gate of CFG-02](https://github.com/celianunez/2026-ISO2-A1.04/wiki/08%29-Quality-Report#gate-of-cfg-02--030-alpha1--alpha-1), passed on 02/12/2026 |
| **Release manager** | David Villanueva (configuration manager) |
| **Environment** | `alpha` (`scm-plan.md` §4.5): profile `demo`, H2 file `./data/radio.mv.db` |

## Contents of the configuration

| Item | Version | Notes |
|---|---|---|
| `sescam-parent` (parent POM) | 0.3.0-alpha.1 | Java 17, Spring Boot 3.5.16, JUnit 5, JaCoCo 0.8.12, enforcer, ArchUnit 1.3.0 |
| `radio-common` | 0.3.0-alpha.1 | Shared types (`CurrentUser`, `Role`, exceptions) |
| `radio-audit` | 0.3.0-alpha.1 | CU-19 audit log |
| `radio-sso-adapter` | 0.3.0-alpha.1 | Simulated corporate SSO (modes `up`, `unavailable`, `timeout`, `error`) |
| `radio-configuration` | 0.3.0-alpha.1 | CU-17 system parameters |
| `radio-catalogue` | 0.3.0-alpha.1 | CU-23 test catalogue |
| `radio-auth` | 0.3.0-alpha.1 | CU-20 login, CU-18 roles |
| `radio-hce-adapter` | 0.3.0-alpha.1 | **New.** CU-21: simulated HCE / admission (FHIR/HL7 gateway), status page for administrators |
| `radio-patient` | 0.3.0-alpha.1 | **New.** CU-12 patient demographic data |
| `radio-request` | 0.3.0-alpha.1 | **New.** CU-06 prescription and request status (D-07) |
| `radio-notification` | 0.3.0-alpha.1 | **`api` only** (iteration 3 contracts, #116); implemented in CFG-03 |
| `radio-scheduling` | 0.3.0-alpha.1 | **`api` only** (iteration 3 contracts, #116); implemented in CFG-03 |
| `radio-jobs` | 0.3.0-alpha.1 | **Packages only** (timer of CU-02); implemented in CFG-03 |
| `radio-app` | 0.3.0-alpha.1 | Composition root and client pages: CU-17, CU-18, CU-19, CU-20, CU-23, **CU-21, CU-12, CU-06** |
| CI | `.github/workflows/ci.yml` | `mvn -B verify` and `node --test` on every PR and push to `develop` |

External systems are simulated (D-08): SSO and HCE / admission with fictitious data only.

## Dependencies of `radio-app` (`mvn dependency:list -DincludeScope=runtime`)

The 12 modules of this configuration (`es.uclm.sescam:*:0.3.0-alpha.1:compile`) and:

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
The following files have been resolved:
```

## How to deploy this configuration

```bash
git clone https://github.com/celianunez/2026-ISO2-A1.04.git && cd 2026-ISO2-A1.04
git checkout v0.3.0-alpha.1
mvn -B clean verify
java -jar radio-app/target/radio-app-0.3.0-alpha.1.jar --spring.profiles.active=demo
```

Verified on 02/12/2026 on a clean clone of `release/0.3.0-alpha.1` (`cae639f`), with Apache Maven 3.8.7
and OpenJDK 21 (target Java 17): BUILD SUCCESS, 14 reactor modules, **459 tests, 0 failures, 0 errors,
0 skipped**; `ArchitectureTest` 2 rules, 0 violations; enforcer passes; JaCoCo `check` passes with the
thresholds `0.50` / `0.40` in every module with `domain` or `application` code; client tests
(`node --test radio-app/src/test/js/`) **137 / 137**. Produces `radio-app/target/radio-app-0.3.0-alpha.1.jar`.

The `demo` profile keeps the data in `./data/radio.mv.db`, so it survives a restart. After the
first start, stop the application and keep a copy of `data/` with this configuration
(`data-cfg-iter02/`): it is the copy that a rollback to CFG-02 restores (`scm-plan.md` §4.5).

**Smoke test** (simulated SSO tokens `token-<user>`): log in as `admin01` (HCE status page of CU-21),
`admissions01` (register a patient from HCE, CU-12) and `physician01` (prescribe a test, CU-06);
the request appears in `GET /api/requests/pending` for admissions.

## Rollback

To CFG-01: `git checkout cfg-iter01` + `mvn -B clean verify` + `java -jar radio-app/target/radio-app-0.2.0.jar --spring.profiles.active=demo`.
CFG-01 has no `DEPLOY` file and no database copy (internal configuration): its tables are created
empty and filled with the seed data. Data of CFG-02 (patients, requests) is not kept by a rollback.
