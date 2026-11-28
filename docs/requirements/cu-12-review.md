# CU-12 requirements review proposal

[CU-12 #69](https://github.com/celianunez/2026-ISO2-A1.04/issues/69) covers patient registration, contact and demographic updates, and logical deactivation by admissions staff. This proposal records questions for the requirements review and the expected behaviour already stated in the issue. Align the accepted answers with the [iteration 2 contracts #65](https://github.com/celianunez/2026-ISO2-A1.04/issues/65) before implementing the [server #71](https://github.com/celianunez/2026-ISO2-A1.04/issues/71).

## Questions to settle

| Topic | Question for review |
| --- | --- |
| Identifier and mandatory fields | Which identifier format and normalization define a duplicate? Which demographic and contact fields are mandatory at registration and on update? |
| Source of truth | Which HCE-provided fields can admissions edit locally, which values are owned by HCE, and what should happen when the local record and HCE disagree? |
| Search and manual registration | Confirm how the client distinguishes a local match, HCE data available for prefilling, a genuine miss in both systems, and HCE unavailable. Can admissions register manually after a genuine miss as well as after an outage? |
| Inactive record | Confirm how admissions can find an inactive record by identifier and how the requesting and scheduling modules recognize that it cannot be used for new appointments. |
| Read permissions | Confirm which roles may read patient data via the admissions API and which reads are made internally by other use cases under their own authorization. |

## Acceptance examples from the current specification

| Flow | Expected behaviour |
| --- | --- |
| Local match | Show the existing patient record and audit the read. |
| Local miss, HCE match | Prefill the form with the HCE data. Save only after admissions confirms and server validation passes. Audit the access and the saved registration. |
| HCE unavailable | Show a notice and allow manual entry. CU-21 records the integration failure. Audit the local registration if it succeeds. |
| Missing required field or duplicate identifier | Reject registration without creating a patient. Identify the missing field when applicable. |
| Update or deactivation | Audit the change. A deactivated patient retains their history and cannot receive new appointments. |
| Change by a caller outside admissions | Deny the change on the server. |

Record the agreed answers and the independent review in issue #69. Then align the patient JSON examples with Orhan and the #65 contract.
