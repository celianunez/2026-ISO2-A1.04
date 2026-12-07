/**
 * Client of CU-24 - Integrate RIS/PACS (integration status page).
 *
 * An administrator sees the state of the RIS/PACS connection, the last check and the latest failures. The page is
 * read-only; images are never copied or shown here (D-12). Every call goes through ../js/api.js. The server checks
 * the role and never exposes patient data in failures.
 */

const BASE = '/api/pacs/status';

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

function renderFailure(document, failure) {
    const row = make(document, 'tr');
    const date = make(document, 'td');
    const time = make(document, 'time', new Date(failure.timestamp).toLocaleString());
    time.setAttribute('datetime', failure.timestamp);
    date.append(time);
    const operation = make(document, 'td', failure.operation || '');
    const message = make(document, 'td', failure.message || '');
    message.className = 'message';
    row.append(date, operation, message);
    return row;
}

/**
 * Starts the RIS/PACS integration status page.
 *
 * @param {Document} document
 * @param {Function} request transport from ../js/api.js or a demo/test stub
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate; default uses request
 * @returns {Promise<void>}
 */
export async function startPacsStatusPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles)} = options;
    const status = document.getElementById('cu-24-status');
    const admin = document.getElementById('cu-24-admin');
    const availability = document.getElementById('cu-24-availability');
    const lastCheck = document.getElementById('cu-24-last-check');
    const summary = document.getElementById('cu-24-summary');
    const rows = document.getElementById('cu-24-rows');
    const refresh = document.getElementById('cu-24-refresh');
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return; // api.js redirects to login.
        if (error.status === 403) {
            admin.hidden = true;
            rows.replaceChildren();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    async function load() {
        const data = await request(BASE);
        availability.textContent = data.available ? 'Available' : 'Unavailable';
        availability.className = 'badge ' + (data.available ? 'ok' : 'down');
        lastCheck.textContent = data.lastCheck
            ? 'Last check: ' + new Date(data.lastCheck).toLocaleString()
            : 'No check recorded yet.';
        const failures = Array.isArray(data.latestFailures) ? data.latestFailures : [];
        rows.replaceChildren(...failures.map(failure => renderFailure(document, failure)));
        summary.textContent = failures.length
            ? failures.length + (failures.length === 1 ? ' failure recorded.' : ' failures recorded.')
            : 'No integration failures recorded.';
        show('');
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        refresh.disabled = true;
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            refresh.disabled = false;
            busy = false;
        }
    }

    refresh.addEventListener('click', () => run(load));

    try {
        await requireUser(['ADMINISTRATOR']);
        await load();
        admin.hidden = false;
    } catch (error) {
        showError(error);
    }
}

/**
 * Fictitious transport for demo/tests. Answers GET /api/pacs/status as PacsStatusController does.
 *
 * @param {string} [sessionRole]
 * @param {object} [options]
 * @param {boolean} [options.withFailures] seed the demo with integration failures
 * @returns {Function}
 */
export function createDemoRequest(sessionRole = 'ADMINISTRATOR', {withFailures = false} = {}) {
    const failures = withFailures ? [
        {timestamp: '2026-12-06T09:00:00Z', operation: 'findStudies', message: 'The RIS/PACS cannot be reached (simulator in failure mode)'},
        {timestamp: '2026-12-06T08:45:00Z', operation: 'getViewerUrl', message: 'The RIS/PACS did not answer in time'},
    ] : [];
    const failure = (status, message) => Object.assign(new Error(message), {status});
    return async (path, {method = 'GET'} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'demo-user', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname !== BASE) throw failure(404, 'Not found.');
        if (method !== 'GET') throw failure(405, 'Method not allowed.');
        if (sessionRole !== 'ADMINISTRATOR') throw failure(403, 'You are not allowed to do this.');
        return {available: failures.length === 0, lastCheck: failures.length ? failures[0].timestamp : null,
            latestFailures: structuredClone(failures)};
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admin' || demo === 'admin-down' || demo === 'physician') {
        startPacsStatusPage(document, createDemoRequest(
            demo === 'physician' ? 'PHYSICIAN' : 'ADMINISTRATOR',
            {withFailures: demo === 'admin-down'}));
    } else {
        import('../js/api.js').then(api => startPacsStatusPage(document, api.request, {requireUser: api.requireUser}));
    }
}
