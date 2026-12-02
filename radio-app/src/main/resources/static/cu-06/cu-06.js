/**
 * Client of CU-06 – Prescribe a diagnostic test.
 *
 * The physician enters the patient identifier, chooses an active test type of the catalogue (CU-23) and a priority
 * level (CU-17), reads the warnings of the test type, writes the clinical indication and the justification, and
 * confirms. The server checks everything again (active patient, requestable test type, configured priority) and
 * creates the request in status *pending appointment* (CU-06-S). Every call goes through `../js/api.js` (injected here,
 * so the demo and the tests share the page code). The page checks the fields to help the user; the rules live on the
 * server (README, rules 4 to 6).
 */

const REQUESTS = '/api/requests';
const TEST_TYPES = '/api/catalogue/test-types';
const PRIORITY_LEVELS = '/api/config/priority-levels';

/** The fields of a prescription, in the order the server checks them, with the name shown to the user. */
const FIELDS = Object.freeze([
    ['patientId', 'patient'],
    ['testTypeCode', 'test type'],
    ['clinicalIndication', 'clinical indication'],
    ['justification', 'justification'],
    ['priority', 'priority'],
]);

const STATUS_LABELS = Object.freeze({
    PENDING_APPOINTMENT: 'Pending appointment',
    SCHEDULED: 'Scheduled',
    PERFORMED: 'Performed',
    REPORTED: 'Reported',
    CANCELLED: 'Cancelled',
});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

/**
 * The mandatory fields missing in a prescription. Empty when it can be sent. The server repeats the check.
 *
 * @param {object} data the fields of the form, already trimmed
 * @returns {string[]} the problems, for the user to fix
 */
export function validate(data) {
    const missing = FIELDS.filter(([field]) => !data[field]).map(([, label]) => label);
    return missing.length ? ['Mandatory field missing: ' + missing.join(', ') + '.'] : [];
}

/**
 * The warnings the physician must read before prescribing a test type (CU-06, step 3).
 *
 * @param {object|undefined} testType a test type of the catalogue (`restrictions`, `needsContrast`, `needsConsent`)
 * @returns {string[]} one text per warning; empty when the test type has none or none is chosen
 */
export function warningsFor(testType) {
    if (!testType) return [];
    const warnings = [];
    if (testType.restrictions) warnings.push('Safety restrictions: ' + testType.restrictions + '.');
    if (testType.needsContrast) warnings.push('This test needs contrast.');
    if (testType.needsConsent) warnings.push('This test needs the informed consent of the patient.');
    return warnings;
}

/**
 * The session of the page checked against its roles, with the contract of `requireUser` from `../js/api.js`. The
 * browser passes that function; this default works on the injected `request`, so the demo (`?demo=`) and the tests
 * run the same page code without a server.
 */
async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/**
 * Starts the page for physicians.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startPrescriptionPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles)} = options;
    const byId = id => document.getElementById(id);
    const status = byId('cu-06-status');
    const form = byId('cu-06-form');
    const warnings = byId('cu-06-warnings');
    const result = byId('cu-06-result');
    const details = byId('cu-06-result-details');
    const fields = {
        patientId: byId('cu-06-patient'),
        testTypeCode: byId('cu-06-test-type'),
        clinicalIndication: byId('cu-06-indication'),
        justification: byId('cu-06-justification'),
        priority: byId('cu-06-priority'),
    };
    let testTypes = [];
    let priorityLevels = [];
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {   // no longer a physician: nothing of the page stays on screen.
            form.hidden = true;
            result.hidden = true;
            details.replaceChildren();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function setControlsDisabled(disabled) {
        for (const control of form.querySelectorAll('input, button, select, textarea')) {
            control.disabled = disabled;
        }
    }

    function fillSelect(select, items, valueOf, labelOf) {
        const empty = make(document, 'option', 'Choose…');
        empty.value = '';
        select.replaceChildren(empty, ...items.map(item => {
            const option = make(document, 'option', labelOf(item));
            option.value = valueOf(item);
            return option;
        }));
        select.value = '';
    }

    function showWarnings() {
        const chosen = testTypes.find(type => type.code === fields.testTypeCode.value);
        warnings.replaceChildren(...warningsFor(chosen).map(text => make(document, 'li', text)));
    }

    function readForm() {
        return Object.fromEntries(Object.entries(fields).map(([name, field]) => [name, field.value.trim()]));
    }

    function clearForm() {
        for (const field of Object.values(fields)) field.value = '';
        warnings.replaceChildren();
    }

    function showResult(created) {
        const testType = testTypes.find(type => type.code === created.testTypeCode);
        const level = priorityLevels.find(item => item.code === created.priority);
        const row = (term, value) => details.append(make(document, 'dt', term), make(document, 'dd', value));
        details.replaceChildren();
        row('Request', String(created.id));
        row('Patient', created.patientId);
        row('Test type', testType ? testType.name : created.testTypeCode);
        row('Priority', level ? level.name : created.priority);
        row('Status', STATUS_LABELS[created.status] || created.status);
        result.hidden = false;
    }

    fields.testTypeCode.addEventListener('change', showWarnings);

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const data = readForm();
        const problems = validate(data);
        if (problems.length) {   // nothing is sent: the user fixes the form first (E1).
            show(problems.join(' '), true);
            return;
        }
        busy = true;
        setControlsDisabled(true);
        return request(REQUESTS, {method: 'POST', body: data})
                .then(created => {
                    showResult(created);
                    clearForm();
                    show('Request ' + created.id + ' created. Admissions can now book it.');
                })
                .catch(showError)   // the form keeps what the physician typed, to fix it and send again (E2).
                .finally(() => {
                    setControlsDisabled(false);
                    busy = false;
                });
    });

    byId('cu-06-cancel').addEventListener('click', () => {
        if (busy) return;
        clearForm();   // A1: nothing is created.
        show('Prescription cancelled. Nothing was saved.');
    });

    try {
        await requireUser(['PHYSICIAN']);
        [testTypes, priorityLevels] = await Promise.all([request(TEST_TYPES), request(PRIORITY_LEVELS)]);
        fillSelect(fields.testTypeCode, testTypes, type => type.code, type => type.name);
        fillSelect(fields.priority, [...priorityLevels].sort((a, b) => a.rank - b.rank),
                level => level.code, level => level.name);
        form.hidden = false;
        show('');
        fields.patientId.focus();
    } catch (error) {
        showError(error);   // without the catalogue or the priority levels the form stays hidden.
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=physician` or `?demo=admissions`) and the server stub
 * of the tests. It answers like the catalogue (CU-23), the priority levels (CU-17) and `POST /api/requests` of
 * CU-06-S (#123), with the same checks and messages, and fictitious patients only.
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'PHYSICIAN') {
    const testTypes = [
        {code: 'CT-HEAD', name: 'Head CT', modality: 'CT', room: 'CT-1', durationMinutes: 25,
            preparationInstructions: '', needsContrast: false, needsConsent: false, restrictions: 'Pregnancy',
            suitableForFollowUp: false, active: true},
        {code: 'CT-ABD-C', name: 'Abdominal CT with contrast', modality: 'CT', room: 'CT-1', durationMinutes: 30,
            preparationInstructions: 'Fasting for 6 hours', needsContrast: true, needsConsent: true,
            restrictions: 'Contrast allergy', suitableForFollowUp: true, active: true},
        {code: 'RX-THORAX', name: 'Chest X-ray', modality: 'XRAY', room: 'RX-1', durationMinutes: 10,
            preparationInstructions: 'Remove metal objects', needsContrast: false, needsConsent: false,
            restrictions: '', suitableForFollowUp: true, active: true},
    ];
    const priorityLevels = [
        {code: 'ROUTINE', name: 'Routine', rank: 3},
        {code: 'URGENT', name: 'Urgent', rank: 1},
        {code: 'PREFERENTIAL', name: 'Preferential', rank: 2},
    ];
    const patients = {'DEMO-PATIENT-001': true, 'DEMO-PATIENT-002': false, 'DEMO-PATIENT-003': true};
    const messages = {
        patientId: 'The patient is required',
        testTypeCode: 'The test type is required',
        clinicalIndication: 'The clinical indication is required',
        justification: 'The justification is required',
        priority: 'The priority is required',
    };
    const created = [];
    const failure = (status, message, field) => Object.assign(new Error(message), {status, field});

    function create(body) {   // the checks of RequestService.create, in its order (one field at a time).
        const data = Object.fromEntries(FIELDS.map(([field]) => [field, String(body?.[field] ?? '').trim()]));
        for (const [field] of FIELDS) {
            if (!data[field]) throw failure(400, messages[field], field);
        }
        if (!(data.patientId in patients)) {
            throw failure(400, 'No patient with identifier ' + data.patientId, 'patientId');
        }
        if (!patients[data.patientId]) throw failure(400, 'The patient ' + data.patientId + ' is not active', 'patientId');
        data.testTypeCode = data.testTypeCode.toUpperCase();
        if (!testTypes.some(type => type.code === data.testTypeCode)) {
            throw failure(400, 'The test type ' + data.testTypeCode + ' cannot be requested', 'testTypeCode');
        }
        if (!priorityLevels.some(level => level.code === data.priority)) {
            throw failure(400, 'The priority ' + data.priority + ' is not a configured level', 'priority');
        }
        created.push({id: created.length + 1, ...data, status: 'PENDING_APPOINTMENT', physicianId: 'demo-user',
            createdAt: '2026-12-02T09:00:00Z'});
        return structuredClone(created.at(-1));
    }

    return async (path, {method = 'GET', body} = {}) => {
        if (path === '/api/auth/me' && method === 'GET') {
            return {id: 'demo-user', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (path === TEST_TYPES && method === 'GET') return structuredClone(testTypes);
        if (path === PRIORITY_LEVELS && method === 'GET') return structuredClone(priorityLevels);
        if (path === REQUESTS && method === 'POST') {
            if (sessionRole !== 'PHYSICIAN') throw failure(403, 'You are not allowed to do this.');
            return create(body);
        }
        throw failure(400, 'Invalid request.');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'physician' || demo === 'admissions') {
        startPrescriptionPage(document, createDemoRequest(demo === 'physician' ? 'PHYSICIAN' : 'ADMISSIONS'));
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startPrescriptionPage(document, api.request, {requireUser: api.requireUser}));
    }
}
