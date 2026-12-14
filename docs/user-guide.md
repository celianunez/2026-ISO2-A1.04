# SESCAM user guide

## Getting started

Use JDK 17 or later and Maven 3.8 or later. Run these commands from the repository root. Replace the placeholder in the second command with the version printed on the JAR in `radio-app/target/`, for example `1.0.0-rc.1` when testing that candidate.

```text
mvn -B package
java -jar radio-app/target/radio-app-<version>.jar --spring.profiles.active=demo --server.address=127.0.0.1
```

Open [the sign-in page](http://127.0.0.1:8080/) and choose a **Corporate user (simulated SSO)**. Sign in, then select a page from your menu (CU-20).

| Role | Demo account |
| --- | --- |
| Administrator | Demo Administrator (`admin01`) |
| Admissions | Demo Admissions One (`admissions01`) |
| Physician | Demo Physician One (`physician01`) |
| Patient | Demo Patient One (`DEMO-PATIENT-001`) |

Sign out before switching roles, or keep each role in a separate browser profile. If the session expires, return to sign-in. If the SSO is unavailable, retry once it recovers. Use fictitious data throughout. The demo keeps its H2 database in `data/radio.mv.db` relative to the directory where you started Java.

To see the full workflow, start in **Patients** as Admissions, then prescribe a test as the physician, book it as Admissions, and confirm as the patient. After the appointment starts, the physician can record the execution and sign the report. The patient can then read it in **My tests**.

## Administrator

### System parameters (CU-17)

Select the parameter group and parameter, then choose **Load current value**. Enter the new value and its validity date and select **Save**. Use **Add priority level** to add one. For **Reminder lead time**, enter a positive whole number of hours such as `48`, or an ISO 8601 duration such as `PT48H` or `PT30M`. If the duration is rejected, read the message next to **Save**, correct the value and submit again.

### Roles and permissions (CU-18)

Find the corporate user by identifier. Select the applicable role, then use the action to grant or revoke it. Check the displayed roles after the update. A search for an unknown account shows that the user could not be found.

### Audit log (CU-19)

Choose the filters you need, such as a date range, action or patient identifier, and select **Search**. Check the actor, resource and outcome on each matching record. **Clear filters** resets the search criteria. If the result is empty, check the spelling or widen the period.

### HCE integration status (CU-21) and RIS/PACS integration status (CU-24)

Open the integration's menu page and select **Refresh status**. It shows availability, the latest activity and any recorded failure. An unavailable HCE allows Admissions to use manual registration. If RIS/PACS is unavailable, the physician can continue work on the report and retry the viewer later.

### Global statistics (CU-22)

Choose the start and end dates and select **Show statistics**. Review the totals and breakdowns by role and test type. Select **Export CSV** to download the period currently shown. Apply edited dates before exporting a different period. Use a period of at most 366 days.

### Catalogue of test types (CU-23)

Choose **New test type**, enter the code and required fields, then select **Create test type**. To update a type, select it in the catalogue and save the changes. Deactivate types that should no longer be requested. If the code is already in use, choose a different one for the new type.

## Admissions

### Patients (CU-12)

Enter a health-card identifier and select **Find patient**. Review any HCE prefill, complete missing required fields, then select **Register patient**. If the HCE is unavailable, enter the details manually. Use **Search** to find an existing patient, **Edit data** to update the record or **Deactivate patient** to mark it inactive. A duplicate identifier is rejected.

### Assign appointments (CU-13)

Select the pending request for the test. Choose **Find free slots**, pick a room and time from the available slots and select **Confirm appointment**. If the slot has just been taken, search again before confirming.

### Daily worklist (CU-14)

Choose the worklist date and optional room or professional filters, then select **Show worklist**. To change the assignment for an eligible appointment, select its reassignment action, choose the new assignment and select **Confirm reassignment**. Cancelled appointments remain visible with their status and cannot be reassigned.

### Waiting list (CU-15)

Select **Refresh** to see waiting requests and the days they have waited. To change a priority, select the request and a configured priority, supply the reason and select **Save priority**. Review the slot proposals shown when capacity becomes available. A priority change without a justification is rejected.

### Operational report (CU-16)

Choose the period and any room, test-type or priority filters, then select **Generate report**. Review the room capacity or occupancy, waiting times and cancellation figures. Use the CSV download to retain the displayed report. If dates are rejected, check their order and use a period of at most 366 days.

### Agenda and change requests (CU-26)

Use **Refresh** to see pending change requests and **Search** to find appointments in the agenda. Open the request or appointment, then choose the action to move or cancel the appointment or to accept or reject a patient change request. Use **Find slots** when moving an appointment and confirm the selected slot. Refresh the list if a request has already been resolved.

## Physician

### Prescribe a test (CU-06)

Enter the patient's health-card identifier, select the test type and priority, and fill in the clinical indication and justification. Select **Confirm prescription**. Correct any indicated field and submit again if the identifier cannot be found or a required value is missing.

### Follow-up tests (CU-07)

Enter the patient and a test type suitable for follow-up. Complete the prescription details, select a first date and recurrence, then enter either the number of occurrences or the end date. Select **Order series**. Use **Change recurrence** to edit future occurrences or **Suspend** to stop future requests from being generated.

### My requests (CU-08)

Set any status, priority or other available filters and select **Show requests**. Review the appointment details shown with scheduled requests. Use **Find free slots** to consult availability. Admissions confirms bookings.

### Diagnostic reports (CU-09) and image viewer (CU-25)

Select an executed request under **Diagnostic reports**. Enter findings and a conclusion, select **Save draft**, and review it before choosing **Sign saved draft**. Use **Load versions** to consult signed versions. If the draft changed after you loaded it, reload and review the current draft before signing.

Select **View images** on the report to open an available study. If no images are available or the PACS fails, the page displays the status and the report remains accessible.

### Record execution (CU-10)

Select the scheduled request, enter the actual start and end and the room or equipment, then select **Save execution**. Once the appointment has started and is eligible, the saved execution is shown. Use **Find execution** to reopen a record and **Add incident** to log an incident. If the test was moved or the recording is too early, refresh the queue and check the appointment details.

### My metrics (CU-11)

Choose the period and select **Show metrics**. Review your average wait by priority, counts by room or equipment and modality, and follow-up compliance. A dash means no value can be calculated for that figure. Correct invalid dates or retry a failed load from the form.

## Patient

### My appointments (CU-01)

Open the upcoming appointment and choose **Confirm attendance**, **Cancel appointment** or **Request a change**. Give a reason when requesting a change, then select **Continue** to confirm the action. A pending change remains visible while Admissions reviews it. A cancellation may be refused if the permitted time window has passed.

### My notifications (CU-02)

Open the page to read appointment, reminder and report notifications. Select **Refresh** after an appointment or report changes. If the list is empty, there are no notifications for the signed-in patient.

### My tests (CU-03)

Use the date and test-type filters, then select **Apply filters**. Choose an available report to read the latest signed version. A completed test with no signed report shows that the report is pending. Only completed tests appear in this history. If the end date precedes the start date, correct the range before applying it again.

### Incidents and surveys (CU-04)

Write the incident description, optionally select one of your appointments, and select **Send incident**. Check the saved incident in the list. To answer a survey, choose a completed test awaiting a response, enter the three ratings and an optional comment, then submit it. The system accepts one survey per test and asks for a description if the incident text is empty.

### Guides and follow-ups (CU-05)

Open the page to see the upcoming dates of your active follow-up series. Select a test type and choose **Show guide** to view the available preparation guide, or select a guide from the follow-up shown. Use **Refresh** to check for schedule updates. The page indicates when no guide is available for a type.

For the configuration backup and rollback, see the [restore runbook](testing/restore-rehearsal.md).
