/**
 * Client of CU-22 – Global statistics of the hospital.
 *
 * An administrator chooses a period of up to 366 days and sees the totals (active users, requests prescribed,
 * appointments booked and tests performed), the breakdown by test type and the breakdown by role, and can export the
 * same figures as a CSV. Every call goes through `../js/api.js` (injected here, so the demo and the tests share the
 * page code): the page checks the period to help the user and shows what the server answers, and the server checks
 * the role and repeats every check (README, rules 4 to 6). The page only reads: the metrics engine never writes
 * clinical data (D-63).
 */

const BASE = '/api/metrics/global';
const EXPORT = BASE + '/export';

/** Days of the period shown when the page opens, the same default as the server (`PeriodBounds.DEFAULT_DAYS`). */
export const DEFAULT_DAYS = 30;

/** The longest period the server accepts, in days, both included (`IMetricsService.MAX_PERIOD_DAYS`). */
export const MAX_PERIOD_DAYS = 366;

const ROLE_LABELS = Object.freeze({
    PATIENT: 'Patient',
    PHYSICIAN: 'Physician',
    ADMISSIONS: 'Admissions',
    ADMINISTRATOR: 'Administrator',
});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

/** A local date (`YYYY-MM-DD`) of a `Date`, as the `<input type="date">` fields use it. */
function day(date) {
    const pad = value => String(value).padStart(2, '0');
    return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate());
}

/**
 * The period the page shows when it opens: {@link DEFAULT_DAYS} days up to today, both included, as the server does.
 *
 * @param {Date} [today] the day of the hospital; the current day by default
 * @returns {{from: string, to: string}} two `YYYY-MM-DD` days
 */
export function lastDays(today = new Date()) {
    const first = new Date(today.getFullYear(), today.getMonth(), today.getDate() - (DEFAULT_DAYS - 1));
    return {from: day(first), to: day(today)};
}

/**
 * What the client can see before sending. Empty when the period can be sent; the server repeats the checks (400 on
 * the field `to`).
 *
 * @param {{from: string, to: string}} period two `YYYY-MM-DD` days, either may be empty
 * @returns {string[]} the problems, for the user to fix
 */
export function validate(period) {
    const problems = [];
    if (period.from && period.to && period.from > period.to) {
        problems.push('The start date must not be after the end date.');
    }
    if (period.from && period.to
        && (Date.parse(period.to) - Date.parse(period.from)) / 86_400_000 + 1 > MAX_PERIOD_DAYS) {
        problems.push('The period must not be longer than ' + MAX_PERIOD_DAYS + ' days.');
    }
    return problems;
}

/**
 * The query string of `GET /api/metrics/global` for a period: only the filled dates. Without dates, the server shows
 * the last {@link DEFAULT_DAYS} days.
 *
 * @param {{from: string, to: string}} period
 * @returns {string} `''` or `?from=…&to=…`
 */
export function toQuery(period) {
    const params = new URLSearchParams();
    if (period.from) params.set('from', period.from);
    if (period.to) params.set('to', period.to);
    const query = params.toString();
    return query ? '?' + query : '';
}

/**
 * The URL of the CSV export of a period. The browser downloads the file with the name of the server (the response
 * carries `Content-Disposition`), so no JavaScript reads it; a GET needs no CSRF token and the session cookie travels
 * on its own.
 *
 * @param {{from: string, to: string}} period
 * @returns {string} the path of the export
 */
export function exportPath(period) {
    return EXPORT + toQuery(period);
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
 * Starts the page: checks the role, shows the statistics of the period and lets the administrator change it and
 * export the figures.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @param {Date} [options.today] the day of the hospital, for the default period and the demo
 * @param {boolean} [options.demo] the page runs without a server, so the CSV cannot be downloaded
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startStatisticsPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles), today = new Date(), demo = false} = options;
    const status = document.getElementById('cu-22-status');
    const admin = document.getElementById('cu-22-admin');
    const form = document.getElementById('cu-22-form');
    const fields = {
        from: document.getElementById('cu-22-from'),
        to: document.getElementById('cu-22-to'),
    };
    const totals = {
        activeUsers: document.getElementById('cu-22-active-users'),
        requests: document.getElementById('cu-22-requests'),
        appointments: document.getElementById('cu-22-appointments'),
        performed: document.getElementById('cu-22-performed'),
    };
    const typeRows = document.getElementById('cu-22-type-rows');
    const roleRows = document.getElementById('cu-22-role-rows');
    const exportLink = document.getElementById('cu-22-export');
    const initial = lastDays(today);
    fields.from.value = initial.from;
    fields.to.value = initial.to;
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function refreshControls(disabled) {
        for (const control of admin.querySelectorAll('input, button')) {
            control.disabled = disabled;
        }
    }

    function clear() {
        for (const total of Object.values(totals)) total.textContent = '0';
        typeRows.replaceChildren();
        roleRows.replaceChildren();
        exportLink.setAttribute('href', '#');
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {
            admin.hidden = true;
            clear();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function readPeriod() {
        return {from: fields.from.value.trim(), to: fields.to.value.trim()};
    }

    function render(statistics) {
        totals.activeUsers.textContent = String(statistics.activeUsers);
        totals.requests.textContent = String(statistics.requests);
        totals.appointments.textContent = String(statistics.appointments);
        totals.performed.textContent = String(statistics.performedTests);
        typeRows.replaceChildren(...statistics.byTestType.map(type => {
            const row = make(document, 'tr');
            row.append(make(document, 'td', type.testTypeCode),
                make(document, 'td', String(type.requests)),
                make(document, 'td', String(type.appointments)),
                make(document, 'td', String(type.performedTests)));
            return row;
        }));
        roleRows.replaceChildren(...statistics.byRole.map(entry => {
            const row = make(document, 'tr');
            row.append(make(document, 'td', ROLE_LABELS[entry.role] || entry.role),
                make(document, 'td', String(entry.activeUsers)));
            return row;
        }));
        const empty = statistics.byTestType.length === 0 && statistics.byRole.length === 0;
        show(empty
            ? 'No activity in this period.'
            : 'Statistics of ' + statistics.period.from + ' to ' + statistics.period.to + '.');
    }

    async function load(period) {
        const statistics = await request(BASE + toQuery(period));
        render(statistics);
        // The link follows the figures on the screen, not the fields: editing the dates without pressing "Show
        // statistics" must not download a file that differs from what is displayed.
        exportLink.setAttribute('href', exportPath(statistics.period));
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
        const period = readPeriod();
        const problems = validate(period);
        if (problems.length) {   // nothing is sent: the user fixes the period first.
            show(problems.join(' '), true);
            return;
        }
        return run(() => load(period));
    });
    exportLink.addEventListener('click', event => {
        if (demo) {   // there is no server, so there is no file to download.
            event.preventDefault();
            show('The CSV is generated by the server; open the page without ?demo= to download it.');
            return;
        }
        if (exportLink.getAttribute('href') === '#') {   // the first load failed: there is nothing to export.
            event.preventDefault();
            show('There are no statistics to export yet.', true);
        }
    });

    try {
        await requireUser(['ADMINISTRATOR']);
        // Keep everything hidden until the server has answered the first query.
        await load(initial);
        admin.hidden = false;
    } catch (error) {
        showError(error);
        // An unexpected failure (for example a 500) leaves the page usable: the administrator can retry with the
        // form instead of reloading. A 401 and a 403 keep it hidden (api.js redirects and there is no permission).
        if (error.status !== 401 && error.status !== 403) admin.hidden = false;
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=admin` or `?demo=physician`) and the server stub of
 * the tests: it answers `GET /api/metrics/global` the way `MetricsController` does, checks the period again (400) and
 * the administrator role (403), and returns an empty period for October 2026 (A1).
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'ADMINISTRATOR') {
    const sessionId = sessionRole === 'ADMINISTRATOR' ? 'u-admin-01' : 'u-demo-01';
    const failure = (status, message) => Object.assign(new Error(message), {status});
    const isDay = text => /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text + 'T00:00:00'));
    const shiftDay = (text, days) => {
        const date = new Date(text + 'T00:00:00Z');
        date.setUTCDate(date.getUTCDate() + days);
        return date.toISOString().slice(0, 10);
    };
    const statistics = {
        activeUsers: 7,
        requests: 12,
        appointments: 9,
        performedTests: 8,
        byTestType: [
            {testTypeCode: 'CT-HEAD', requests: 2, appointments: 2, performedTests: 2},
            {testTypeCode: 'RX-THORAX', requests: 7, appointments: 5, performedTests: 4},
            {testTypeCode: 'US-ABDOMEN', requests: 3, appointments: 2, performedTests: 2},
        ],
        byRole: [
            {role: 'PATIENT', activeUsers: 2},
            {role: 'PHYSICIAN', activeUsers: 3},
            {role: 'ADMISSIONS', activeUsers: 1},
            {role: 'ADMINISTRATOR', activeUsers: 1},
        ],
    };
    const emptyStatistics = asked => ({
        period: asked, activeUsers: 0, requests: 0, appointments: 0, performedTests: 0, byTestType: [], byRole: [],
    });
    return async (path, {method = 'GET'} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: sessionId, displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname !== BASE) throw failure(404, 'Not found.');
        if (method !== 'GET') throw failure(405, 'The statistics cannot be changed.');
        if (sessionRole !== 'ADMINISTRATOR') throw failure(403, 'You are not allowed to do this.');
        const param = name => (url.searchParams.get(name) || '').trim() || null;
        const from = param('from');
        const to = param('to');
        if (from !== null && !isDay(from)) throw failure(400, 'Invalid value for from.');
        if (to !== null && !isDay(to)) throw failure(400, 'Invalid value for to.');
        const end = to ?? '2026-12-12';
        const start = from ?? shiftDay(end, -(DEFAULT_DAYS - 1));
        if (start > end) throw failure(400, 'The end of the period is before its start');
        if ((Date.parse(end) - Date.parse(start)) / 86_400_000 + 1 > MAX_PERIOD_DAYS) {
            throw failure(400, 'The period is longer than ' + MAX_PERIOD_DAYS + ' days');
        }
        const asked = {from: start, to: end};
        return structuredClone(start.startsWith('2026-10') ? emptyStatistics(asked) : {...statistics, period: asked});
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admin' || demo === 'physician') {
        startStatisticsPage(document, createDemoRequest(demo === 'admin' ? 'ADMINISTRATOR' : 'PHYSICIAN'),
            {demo: true});
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startStatisticsPage(document, api.request, {requireUser: api.requireUser}));
    }
}
