/**
 * Menu of the application (F-3). One entry per use case page, with the roles that may use it.
 *
 * To add your page: one line here, in use case order. `path` is relative to `app.html`. The menu only hides the
 * entry: the server still checks the permission (`@PreAuthorize`).
 *
 * Roles: PATIENT, PHYSICIAN, ADMISSIONS, ADMINISTRATOR (es.uclm.sescam.common.api.Role).
 */
export const MENU = Object.freeze([
    {path: 'cu-01/index.html', label: 'My appointments', roles: ['PATIENT']},
    {path: 'cu-02/index.html', label: 'My notifications', roles: ['PATIENT']},
    {path: 'cu-03/index.html', label: 'My tests', roles: ['PATIENT']},
    {path: 'cu-04/index.html', label: 'Incidents and surveys', roles: ['PATIENT']},
    {path: 'cu-05/index.html', label: 'Guides and follow-ups', roles: ['PATIENT']},
    {path: 'cu-06/index.html', label: 'Prescribe a test', roles: ['PHYSICIAN']},
    {path: 'cu-07/index.html', label: 'Follow-up tests', roles: ['PHYSICIAN']},
    {path: 'cu-08/index.html', label: 'My requests', roles: ['PHYSICIAN']},
    {path: 'cu-09/index.html', label: 'Diagnostic reports', roles: ['PHYSICIAN']},
    {path: 'cu-10/index.html', label: 'Record execution', roles: ['PHYSICIAN']},
    {path: 'cu-11/index.html', label: 'My metrics', roles: ['PHYSICIAN']},
    {path: 'cu-12/index.html', label: 'Patients', roles: ['ADMISSIONS']},
    {path: 'cu-13/index.html', label: 'Assign appointments', roles: ['ADMISSIONS']},
    {path: 'cu-14/index.html', label: 'Daily worklist', roles: ['ADMISSIONS']},
    {path: 'cu-15/index.html', label: 'Waiting list', roles: ['ADMISSIONS']},
    {path: 'cu-16/index.html', label: 'Operational report', roles: ['ADMISSIONS']},
    {path: 'cu-17/index.html', label: 'System parameters', roles: ['ADMINISTRATOR']},
    {path: 'cu-18/index.html', label: 'Roles and permissions', roles: ['ADMINISTRATOR']},
    {path: 'cu-19/index.html', label: 'Audit log', roles: ['ADMINISTRATOR']},
    {path: 'cu-21/index.html', label: 'HCE integration status', roles: ['ADMINISTRATOR']},
    {path: 'cu-22/index.html', label: 'Global statistics', roles: ['ADMINISTRATOR']},
    {path: 'cu-23/index.html', label: 'Catalogue of test types', roles: ['ADMINISTRATOR']},
    {path: 'cu-24/index.html', label: 'RIS/PACS integration status', roles: ['ADMINISTRATOR']},
    {path: 'cu-26/index.html', label: 'Agenda and change requests', roles: ['ADMISSIONS']},
]);

/** The entries that a user with these roles may see, in menu order. */
export function entriesFor(roles, menu = MENU) {
    return menu.filter(entry => entry.roles.some(role => roles.includes(role)));
}
