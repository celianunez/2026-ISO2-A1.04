/**
 * Client of CU-12 – Manage patient demographic data.
 *
 * Admissions looks a patient up by identifier: first the local records, then HCE / admission (CU-21). The page shows
 * the stored record, prefills the registration with the HCE data, or offers a manual registration when neither has
 * the patient or HCE is not available (D-08). It also edits and deactivates patients (logical deactivation) and
 * searches the local records. Every call goes through `../js/api.js` (injected here, so the demo and the tests share
 * the page code). The page checks the fields to help the user; the rules live on the server (README, rules 4 to 6).
 */

const BASE = '/api/patients';

/** Identifier the server accepts: one URL segment, never `.` or `..`, at most 192 characters (`PatientService`). */
const IDENTIFIER = /^[A-Za-z0-9._~-]+$/;
const MAX_IDENTIFIER_LENGTH = 192;

const SEX_LABELS = Object.freeze({
    FEMALE: 'Female',
    MALE: 'Male',
    OTHER: 'Other',
    UNKNOWN: 'Unknown',
});

const EMPTY_DATA = Object.freeze({name: '', birthDate: '', sex: 'UNKNOWN', address: '', phone: ''});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

/** Today in the browser's time zone, as `YYYY-MM-DD` (the format of `<input type="date">` and of the API). */
function localToday() {
    const now = new Date();
    const pad = value => String(value).padStart(2, '0');
    return now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate());
}

/**
 * What the client can see in an identifier before asking the server. Empty when it can be sent.
 *
 * @param {string} identifier the identifier, already trimmed
 * @returns {string[]} the problems, for the user to fix
 */
export function validateIdentifier(identifier) {
    if (!identifier) return ['Enter the patient identifier.'];
    if (identifier.length > MAX_IDENTIFIER_LENGTH) {
        return ['The identifier can have at most ' + MAX_IDENTIFIER_LENGTH + ' characters.'];
    }
    if (!IDENTIFIER.test(identifier) || identifier === '.' || identifier === '..') {
        return ['The identifier can only contain letters, digits and the characters . _ ~ -'];
    }
    return [];
}

/**
 * What the client can see in the form before sending: the mandatory fields and a date of birth that is not in the
 * future. Empty when the form can be sent. The server repeats every rule, so a wrong value still fails there.
 *
 * @param {object} data the fields of the form (`name`, `birthDate` as `YYYY-MM-DD`)
 * @param {string} today today as `YYYY-MM-DD`
 * @returns {string[]} the problems, for the user to fix
 */
export function validate(data, today = localToday()) {
    const missing = [];
    if (!data.name) missing.push('full name');
    if (!data.birthDate) missing.push('date of birth');
    const problems = [];
    if (missing.length) problems.push('Mandatory field missing: ' + missing.join(', ') + '.');
    if (data.birthDate && data.birthDate > today) problems.push('The date of birth cannot be in the future.');
    return problems;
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
 * Starts the page for admissions staff.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.confirmChange] asked before deactivating a patient
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @param {Function} [options.today] today as `YYYY-MM-DD`; the default is the browser's date
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startPatientsPage(document, request, options = {}) {
    const {
        confirmChange = message => window.confirm(message),
        requireUser = roles => requireRoles(request, roles),
        today = localToday,
    } = options;
    const byId = id => document.getElementById(id);
    const status = byId('cu-12-status');
    const admin = byId('cu-12-admin');
    const identifierInput = byId('cu-12-identifier');
    const record = byId('cu-12-record');
    const recordTitle = byId('cu-12-record-title');
    const recordNotice = byId('cu-12-record-notice');
    const recordDetails = byId('cu-12-record-details');
    const deactivateButton = byId('cu-12-deactivate');
    const form = byId('cu-12-form');
    const legend = byId('cu-12-legend');
    const formNotice = byId('cu-12-form-notice');
    const save = byId('cu-12-save');
    const results = byId('cu-12-results');
    const fields = {
        identifier: byId('cu-12-form-identifier'),
        name: byId('cu-12-name'),
        birthDate: byId('cu-12-birth-date'),
        sex: byId('cu-12-sex'),
        address: byId('cu-12-address'),
        phone: byId('cu-12-phone'),
    };
    let current = null;      // the patient shown in the record, as the server returned it
    let mode = null;         // 'register' or 'edit' while the form is open
    let lastSearch = null;   // query of the results on screen, repeated after every change
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function refreshControls(disabled) {
        for (const control of admin.querySelectorAll('input, button, select, textarea')) {
            control.disabled = disabled;
        }
    }

    function closeForm() {
        form.hidden = true;
        mode = null;
    }

    function hideRecord() {
        record.hidden = true;
        current = null;
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {
            admin.hidden = true;
            hideRecord();
            closeForm();
            results.replaceChildren();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        refreshControls(true);
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            refreshControls(false);
            busy = false;
        }
    }

    function showRecord(patient) {
        current = patient;
        closeForm();
        recordTitle.textContent = patient.name + ' (' + patient.identifier + ')';
        recordNotice.textContent = patient.active
                ? ''
                : 'Inactive patient: the history is kept, but they cannot receive new appointments.';
        const row = (term, value) => recordDetails.append(make(document, 'dt', term), make(document, 'dd', value));
        recordDetails.replaceChildren();
        row('Date of birth', patient.birthDate);
        row('Sex', SEX_LABELS[patient.sex] || patient.sex);
        row('Address', patient.address || '–');
        row('Phone', patient.phone || '–');
        row('Status', patient.active ? 'Active' : 'Inactive');
        deactivateButton.hidden = !patient.active;   // deactivation is logical and cannot be undone here.
        record.hidden = false;
    }

    function openForm(nextMode, identifier, data, notice) {
        mode = nextMode;
        record.hidden = true;
        legend.textContent = nextMode === 'edit' ? 'Edit patient ' + identifier : 'Register patient ' + identifier;
        save.textContent = nextMode === 'edit' ? 'Save changes' : 'Register patient';
        formNotice.textContent = notice;
        fields.identifier.value = identifier;   // read-only: the identifier never changes (D-27).
        fields.name.value = data.name || '';
        fields.birthDate.value = data.birthDate || '';
        fields.sex.value = data.sex || 'UNKNOWN';
        fields.address.value = data.address || '';
        fields.phone.value = data.phone || '';
        form.hidden = false;
        fields.name.focus();
    }

    function readForm() {
        return {
            name: fields.name.value.trim(),
            birthDate: fields.birthDate.value,
            sex: fields.sex.value || 'UNKNOWN',
            address: fields.address.value.trim(),
            phone: fields.phone.value.trim(),
        };
    }

    async function lookUp(identifier) {
        const result = await request(BASE + '/lookup/' + encodeURIComponent(identifier));
        switch (result.outcome) {
            case 'LOCAL_MATCH':
                showRecord(result.patient);
                show(result.patient.active ? 'Patient found.' : 'Patient found. The patient is inactive.');
                return;
            case 'HCE_MATCH':
                hideRecord();
                openForm('register', identifier, result.prefill,
                        'Data from HCE / admission. Complete the missing fields and confirm to register the patient.');
                show('Patient found in HCE / admission. Nothing is saved until you confirm.');
                return;
            case 'HCE_UNAVAILABLE':
                hideRecord();
                openForm('register', identifier, EMPTY_DATA, 'Enter the patient data by hand.');
                show('HCE / admission is not available right now. You can register the patient by hand.', true);
                return;
            default:   // NOT_FOUND
                hideRecord();
                openForm('register', identifier, EMPTY_DATA,
                        'Neither the local records nor HCE / admission have this patient. Enter the data by hand.');
                show('No patient with identifier ' + identifier + '.');
        }
    }

    function renderResult(patient) {
        const item = make(document, 'li');
        const label = patient.name + ' (' + patient.identifier + ')' + (patient.active ? '' : ' · inactive');
        const open = make(document, 'button', 'Open ' + patient.name);
        open.type = 'button';
        open.className = 'secondary';
        open.addEventListener('click', () => {
            if (busy) return;
            showRecord(patient);
            show('');
        });
        item.append(make(document, 'span', label), open);
        return item;
    }

    /** Runs the search and shows its results; returns how many patients it found. */
    async function search(query) {
        const patients = await request(BASE + '?' + query);
        lastSearch = query;
        results.replaceChildren(...patients.map(renderResult));
        return patients.length;
    }

    /**
     * After a registration, an update or a deactivation the results on screen are stale: a result opened later would
     * show the old data or status. Repeat the last search, so the list matches the server again.
     */
    async function refreshResults() {
        if (lastSearch !== null) await search(lastSearch);
    }

    byId('cu-12-lookup').addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const identifier = identifierInput.value.trim();
        const problems = validateIdentifier(identifier);
        if (problems.length) {   // nothing is sent: the user fixes the identifier first.
            show(problems.join(' '), true);
            return;
        }
        return run(() => lookUp(identifier));
    });

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const data = readForm();
        const problems = validate(data, today());
        if (problems.length) {   // nothing is sent: the user fixes the form first.
            show(problems.join(' '), true);
            return;
        }
        const identifier = fields.identifier.value;
        const editing = mode === 'edit';
        return run(async () => {
            const patient = editing
                    // The identifier travels in the path and the active flag never changes through an update.
                    ? await request(BASE + '/' + encodeURIComponent(identifier), {method: 'PUT', body: data})
                    : await request(BASE, {method: 'POST', body: {identifier, ...data}});
            showRecord(patient);
            show((editing ? 'Patient updated: ' : 'Patient registered: ') + patient.name + '.');
            await refreshResults();
        });
    });

    byId('cu-12-cancel').addEventListener('click', () => {
        if (busy) return;
        closeForm();
        if (current) record.hidden = false;   // back to the record that was being edited
        show('');
    });

    byId('cu-12-edit').addEventListener('click', () => {
        if (busy || !current) return;
        openForm('edit', current.identifier, current, current.active
                ? ''
                : 'The patient stays inactive after the change.');
        show('');
    });

    deactivateButton.addEventListener('click', () => {
        if (busy || !current) return;
        const patient = current;
        const question = 'Deactivate ' + patient.name + ' (' + patient.identifier
                + ')? The history is kept, but the patient will not be able to receive new appointments.';
        if (!confirmChange(question)) return;
        return run(async () => {
            const path = BASE + '/' + encodeURIComponent(patient.identifier);
            await request(path + '/deactivate', {method: 'POST'});
            showRecord(await request(path));
            show('Patient deactivated: ' + patient.name + '.');
            await refreshResults();
        });
    });

    byId('cu-12-search').addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const query = new URLSearchParams({
            text: byId('cu-12-text').value.trim(),
            includeInactive: String(byId('cu-12-include-inactive').checked),
        });
        return run(async () => {
            const found = await search(query.toString());
            show(found ? '' : 'No patients found.');
        });
    });

    try {
        await requireUser(['ADMISSIONS']);
        admin.hidden = false;
        show('');
        identifierInput.focus();
    } catch (error) {
        showError(error);
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=admissions`, `?demo=hce-down` or
 * `?demo=physician`) and the server stub of the tests: it answers `/api/patients` the way `PatientController` does,
 * with the patients of the HCE simulator (CU-21), including the errors.
 *
 * @param {string} [sessionRole] role of the simulated session
 * @param {object} [options]
 * @param {boolean} [options.hceDown] simulate HCE / admission out of service
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'ADMISSIONS', {hceDown = false} = {}) {
    const local = [
        {identifier: 'DEMO-PATIENT-001', name: 'Demo Patient One', birthDate: '1980-01-01', sex: 'FEMALE',
            address: '1 Example Street', phone: '600000001', active: true},
        {identifier: 'DEMO-PATIENT-004', name: 'Demo Patient Four', birthDate: '1968-03-15', sex: 'MALE',
            address: '4 Example Street', phone: '', active: false},
    ];
    const hce = [
        {identifier: 'DEMO-PATIENT-001', name: 'Demo Patient One', birthDate: '1980-01-01', sex: 'female',
            address: '1 Example Street', phone: '600000001'},
        {identifier: 'DEMO-PATIENT-002', name: 'Demo Patient Two', birthDate: '1975-05-20', sex: 'male',
            address: '2 Example Street', phone: '600000002'},
        {identifier: 'DEMO-PATIENT-003', name: 'Demo Patient Three', birthDate: '1992-09-12', sex: 'other',
            address: '', phone: ''},
    ];
    const failure = (status, message) => Object.assign(new Error(message), {status});
    const find = identifier => local.find(patient => patient.identifier === identifier);
    const check = (problems, data) => {   // the server repeats every check of the client.
        const all = [...problems, ...(data ? validate(data) : [])];
        if (all.length) throw failure(400, all.join(' '));
    };
    const dataOf = body => ({
        name: (body.name || '').trim(),
        birthDate: body.birthDate || '',
        sex: body.sex || 'UNKNOWN',
        address: (body.address || '').trim(),
        phone: (body.phone || '').trim(),
    });
    return async (path, {method = 'GET', body} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'demo-user', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        const [, api, resource, first, second] = url.pathname.split('/');
        if (api !== 'api' || resource !== 'patients') throw failure(400, 'Invalid patient request.');
        if (sessionRole !== 'ADMISSIONS') throw failure(403, 'You are not allowed to do this.');
        if (method === 'GET' && first === 'lookup') {
            const identifier = decodeURIComponent(second || '');
            check(validateIdentifier(identifier));
            const stored = find(identifier);
            if (stored) return {outcome: 'LOCAL_MATCH', patient: structuredClone(stored), prefill: null};
            if (hceDown) return {outcome: 'HCE_UNAVAILABLE', patient: null, prefill: null};
            const external = hce.find(patient => patient.identifier === identifier);
            if (!external) return {outcome: 'NOT_FOUND', patient: null, prefill: null};
            const {name, birthDate, sex, address, phone} = external;
            return {outcome: 'HCE_MATCH', patient: null,
                prefill: {name, birthDate, sex: sex.toUpperCase(), address, phone}};
        }
        if (method === 'GET' && first === undefined) {
            const text = (url.searchParams.get('text') || '').toLowerCase();
            const includeInactive = url.searchParams.get('includeInactive') === 'true';
            return structuredClone(local
                    .filter(patient => includeInactive || patient.active)
                    .filter(patient => !text || patient.identifier.toLowerCase().startsWith(text)
                            || patient.name.toLowerCase().includes(text))
                    .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase())));
        }
        const identifier = first === undefined ? undefined : decodeURIComponent(first);
        if (method === 'GET') {
            const stored = find(identifier);
            if (!stored) throw failure(404, 'No patient with identifier ' + identifier);
            return structuredClone(stored);
        }
        if (method === 'POST' && first === undefined) {
            const id = (body.identifier || '').trim();
            const data = dataOf(body);
            check(validateIdentifier(id), data);
            if (find(id)) throw failure(400, 'A patient with identifier ' + id + ' already exists');
            local.push({identifier: id, ...data, active: true});
            return structuredClone(local.at(-1));
        }
        const stored = find(identifier);
        if (!stored) throw failure(404, 'No patient with identifier ' + identifier);
        if (method === 'POST' && second === 'deactivate') {
            stored.active = false;
            return undefined;   // HTTP 204, as the controller answers it.
        }
        if (method === 'PUT' && second === undefined) {
            const data = dataOf(body);
            check([], data);
            Object.assign(stored, data);   // the identifier and the active flag do not change.
            return structuredClone(stored);
        }
        throw failure(400, 'Invalid patient request.');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admissions' || demo === 'hce-down' || demo === 'physician') {
        const role = demo === 'physician' ? 'PHYSICIAN' : 'ADMISSIONS';
        startPatientsPage(document, createDemoRequest(role, {hceDown: demo === 'hce-down'}));
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startPatientsPage(document, api.request, {requireUser: api.requireUser}));
    }
}
