## Summary

<!-- What does this PR change and why? Title in Conventional Commits format, e.g. feat(scheduling): add booking interface -->

Closes #

## Type of change

- [ ] feat
- [ ] fix
- [ ] docs
- [ ] test
- [ ] refactor
- [ ] build / ci
- [ ] chore

## Use of AI

- [ ] No AI agent was used.
- [ ] An AI agent was used. Tool and purpose:

## How it was tested

<!-- Commands run (e.g. mvn -B verify), tests added, Surefire/JaCoCo results. -->

## Review checklist (quality-testing-strategy.md, section 4)

**Author**

- [ ] CI is green: `mvn -B verify` compiles and all tests pass, and the JavaScript client tests (`node --test`) pass.
- [ ] Each use case flow in scope (main, alternative, exception) has acceptance tests.
- [ ] Surefire and JaCoCo results are attached or linked.
- [ ] Documentation, `CHANGELOG.md` and `DECISIONS.md` are updated when the change affects them.
- [ ] If the PR closes a use case part (`CU-nn-C` / `CU-nn-S`), its row in the wiki *Requirements Traceability Matrix* is updated.

**Reviewer** (never the author)

- [ ] The PR matches its issue and stays within its scope.
- [ ] Interfaces are unchanged, or the change has a recorded decision in `DECISIONS.md`.
- [ ] Role checks exist where needed.
- [ ] No real data, credentials or secrets.
- [ ] No unjustified new dependency.
- [ ] Commits and branch name follow `CONTRIBUTING.md`.
