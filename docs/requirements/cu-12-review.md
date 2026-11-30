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


## Provisional JSON examples for the client

These fictitious examples illustrate the CU-12 flows for review with Orhan and Alejandro. The field names and outcome labels are proposals. Confirm the response shape, status codes and required fields in #65 before wiring the client to the server.

| Lookup outcome | What the client needs to do |
| --- | --- |
| `LOCAL_MATCH` with `active: true` | Show the stored record and allow the actions permitted to admissions. |
| `HCE_MATCH` | Prefill registration and wait for explicit confirmation before saving. |
| `NOT_FOUND` | Show that neither source has a match. Confirm in #69 whether to offer manual registration here. |
| `HCE_UNAVAILABLE` | Show the integration warning and allow manual entry. |
| `LOCAL_MATCH` with `active: false` | Show the inactive record and preserve its history. It cannot receive new appointments. |

Each line below is a possible lookup response.

```jsonl
{"outcome":"LOCAL_MATCH","patient":{"identifier":"DEMO-PATIENT-001","name":"Demo Patient","birthDate":"1980-01-01","active":true}}
{"outcome":"HCE_MATCH","prefill":{"identifier":"DEMO-PATIENT-001","name":"Demo Patient","birthDate":"1980-01-01"}}
{"outcome":"NOT_FOUND"}
{"outcome":"HCE_UNAVAILABLE"}
{"outcome":"LOCAL_MATCH","patient":{"identifier":"DEMO-PATIENT-002","name":"Demo Patient","active":false}}
```

A registration example after confirming the form (illustrative fields):

```json
{
  "identifier": "DEMO-PATIENT-001",
  "name": "Demo Patient",
  "birthDate": "1980-01-01",
  "address": "1 Example Street"
}
```

Validation examples for the contract discussion:

```jsonl
{"error":"MISSING_REQUIRED_FIELD","field":"name"}
{"error":"DUPLICATE_IDENTIFIER","field":"identifier"}
```

Confirm with #65 how these outcomes map to HTTP responses, which HCE fields are editable, and what the client receives after registration, update or deactivation.
