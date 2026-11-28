/**
 * Client of CU-19 – Audit activity and access to clinical data (the audit log viewer).
 *
 * An administrator filters the audit log by user, patient (or another resource), dates and action, and sees the
 * matching entries newest first. Every call goes through `../js/api.js` (injected here, so the demo and the tests
 * share the page code). The page checks the filters to help the user and shows what the server answers: the server
 * filters, checks the role and repeats every check (README, rules 4 to 6). The page never changes an entry: the log
 * is append-only (D-10).
 */

const BASE = '/api/audit';

/** Resources of a patient are written `patient/<id>` or `patient/<id>/…` by every module (`IAuditService`). */
const PATIENT_PREFIX = 'patient/';

const RESULT_LABELS = Object.freeze({SUCCESS: 'Success', FAILURE: 'Failure'});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

/**
 * The first instant of a day in the time zone of the browser, as an ISO-8601 instant for the server.
 *
 * @param {string} day `YYYY-MM-DD`, as an `<input type="date">` gives it
 * @returns {string} for example `2026-11-24T23:00:00.000Z` in Madrid
 */
export function startOfDay(day) {
    return new Date(day + 'T00:00:00').toISOString();
}

/**
 * The last instant of a day in the time zone of the browser, so the day of `to` is included.
 *
 * @param {string} day `YYYY-MM-DD`
 * @returns {string} an ISO-8601 instant
 */
export function endOfDay(day) {
    return new Date(day + 'T23:59:59.999').toISOString();
}

/**
 * What the client can see before sending. Empty when the filters can be sent. The server repeats the date check
 * (400 when `from` is after `to`).
 *
 * @param {object} filters `{user, patient, resource, action, from, to}`, trimmed; dates as `YYYY-MM-DD`
 * @returns {string[]} the problems, for the user to fix
 */
export function validate(filters) {
    const problems = [];
    if (filters.patient && filters.resource) {
        problems.push('Fill in either the patient or the other resource, not both.');
    }
    if (filters.from && filters.to && filters.from > filters.to) {
        problems.push('The start date must not be after the end date.');
    }
    return problems;
}

/**
 * The query string of `GET /api/audit` for some valid filters: only the filled ones, the dates as instants and the
 * action in upper case. The patient goes as `patient`, which the server matches as a whole id (`P-0001` never finds
 * `patient/P-00010`); `resource` is a prefix.
 *
 * @param {object} filters the same object as {@link validate}
 * @returns {string} `''` or `?user=…&…`
 */
export function toQuery(filters) {
    const params = new URLSearchParams();
    if (filters.user) params.set('user', filters.user);
    if (filters.from) params.set('from', startOfDay(filters.from));
    if (filters.to) params.set('to', endOfDay(filters.to));
    if (filters.resource) params.set('resource', filters.resource);
    if (filters.action) params.set('action', filters.action.toUpperCase());
    if (filters.patient) params.set('patient', filters.patient);
    const query = params.toString();
    return query ? '?' + query : '';
}

/**
 * The session of the page checked against its roles, with the contract of `requireUser` from `../js/api.js`. The
 * browser passes that function; this default works on the injected `request`, so the demo (`?demo=`) and the tests
 * run the same page code without a server.
 *
 * @param {Function} request the transport of the page
 * @param {string[]} roles the roles that may use the page
 * @returns {Promise<object>} the user of the session
 */
async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/**
 * Starts the page: checks the role, shows the latest entries and lets the administrator filter them.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startAuditPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles)} = options;
    const status = document.getElementById('cu-19-status');
    const admin = document.getElementById('cu-19-admin');
    const form = document.getElementById('cu-19-form');
    const rows = document.getElementById('cu-19-rows');
    const fields = {
        user: document.getElementById('cu-19-user'),
        patient: document.getElementById('cu-19-patient'),
        resource: document.getElementById('cu-19-resource'),
        action: document.getElementById('cu-19-action'),
        from: document.getElementById('cu-19-from'),
        to: document.getElementById('cu-19-to'),
    };
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function refreshControls(disabled) {
        for (const control of admin.querySelectorAll('input, button, select')) {
            control.disabled = disabled;
        }
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {
            admin.hidden = true;
            rows.replaceChildren();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function readFilters() {
        return {
            user: fields.user.value.trim(),
            patient: fields.patient.value.trim(),
            resource: fields.resource.value.trim(),
            action: fields.action.value.trim(),
            from: fields.from.value,
            to: fields.to.value,
        };
    }

    function renderEntry(entry) {
        const row = make(document, 'tr');
        const date = make(document, 'td');
        const time = make(document, 'time', new Date(entry.timestamp).toLocaleString());
        time.setAttribute('datetime', entry.timestamp);
        date.append(time);
        const resource = make(document, 'td', entry.resource);
        resource.className = 'resource';
        const result = make(document, 'td', RESULT_LABELS[entry.result] || entry.result);
        if (entry.result === 'FAILURE') result.className = 'failure';
        row.append(date, make(document, 'td', entry.userId), make(document, 'td', entry.role || '—'),
            make(document, 'td', entry.action), resource, result);
        return row;
    }

    async function load(query) {
        const entries = await request(BASE + query);
        rows.replaceChildren(...entries.map(renderEntry));
        show(entries.length
            ? entries.length + (entries.length === 1 ? ' entry.' : ' entries.')
            : 'No entries match the filters.');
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

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const filters = readFilters();
        const problems = validate(filters);
        if (problems.length) {   // nothing is sent: the user fixes the filters first.
            show(problems.join(' '), true);
            return;
        }
        return run(() => load(toQuery(filters)));
    });
    document.getElementById('cu-19-clear').addEventListener('click', () => {
        if (busy) return;
        for (const field of Object.values(fields)) field.value = '';
        return run(() => load(''));
    });

    try {
        await requireUser(['ADMINISTRATOR']);
        // Keep everything hidden until the server has answered the first query.
        await load('');
        admin.hidden = false;
    } catch (error) {
        showError(error);
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=admin` or `?demo=physician`) and the server stub of
 * the tests: it answers `GET /api/audit` the way `AuditController` does, including the errors, and records the
 * consultation of the log after answering it, as the server does.
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'ADMINISTRATOR') {
    const sessionId = sessionRole === 'ADMINISTRATOR' ? 'u-admin-01' : 'u-demo-01';
    const entries = [
        {timestamp: '2026-11-24T12:00:00Z', userId: 'anonymous', role: null, action: 'LOGIN',
            resource: 'auth/login', result: 'FAILURE'},
        {timestamp: '2026-11-25T12:00:00Z', userId: 'u-phys-01', role: 'PHYSICIAN', action: 'READ',
            resource: 'patient/P-0001', result: 'SUCCESS'},
        {timestamp: '2026-11-25T12:30:00Z', userId: 'u-adm-01', role: 'ADMISSIONS', action: 'UPDATE',
            resource: 'patient/P-0001', result: 'SUCCESS'},
        {timestamp: '2026-11-26T12:00:00Z', userId: 'u-phys-01', role: 'PHYSICIAN', action: 'READ',
            resource: 'patient/P-00010', result: 'SUCCESS'},
        {timestamp: '2026-11-27T12:00:00Z', userId: 'u-admin-01', role: 'ADMINISTRATOR', action: 'CREATE',
            resource: 'catalogue/MRI-BRAIN', result: 'SUCCESS'},
    ].map((entry, index) => ({id: index + 1, ...entry}));
    const failure = (status, message) => Object.assign(new Error(message), {status});
    const instant = (text, name) => {
        if (text === null) return null;
        const time = Date.parse(text);
        if (!/^\d{4}-\d{2}-\d{2}T/.test(text) || Number.isNaN(time)) {
            throw failure(400, 'Invalid value for ' + name + '.');
        }
        return time;
    };
    return async (path, {method = 'GET'} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: sessionId, displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname !== BASE) throw failure(404, 'Not found.');
        if (method !== 'GET') throw failure(405, 'The audit log cannot be changed.');
        if (sessionRole !== 'ADMINISTRATOR') throw failure(403, 'You are not allowed to do this.');
        const filter = name => (url.searchParams.get(name) || '').trim() || null;
        const user = filter('user');
        const resource = filter('resource');
        const action = filter('action')?.toUpperCase() ?? null;
        const patient = filter('patient');
        const onPatient = resource => patient === null || resource === PATIENT_PREFIX + patient
            || resource.startsWith(PATIENT_PREFIX + patient + '/');
        const from = instant(filter('from'), 'from') ?? -Infinity;
        const to = instant(filter('to'), 'to') ?? Infinity;
        if (from > to) throw failure(400, "'from' must not be after 'to'");
        const found = entries
            .filter(entry => (user === null || entry.userId === user)
                && Date.parse(entry.timestamp) >= from && Date.parse(entry.timestamp) <= to
                && (resource === null || entry.resource.startsWith(resource))
                && (action === null || entry.action === action)
                && onPatient(entry.resource))
            .sort((a, b) => Date.parse(b.timestamp) - Date.parse(a.timestamp) || b.id - a.id);
        entries.push({id: entries.length + 1, timestamp: new Date().toISOString(), userId: sessionId,
            role: 'ADMINISTRATOR', action: 'READ', resource: 'audit/log', result: 'SUCCESS'});
        return structuredClone(found);
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admin' || demo === 'physician') {
        startAuditPage(document, createDemoRequest(demo === 'admin' ? 'ADMINISTRATOR' : 'PHYSICIAN'));
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startAuditPage(document, api.request, {requireUser: api.requireUser}));
    }
}
