/**
 * Client of CU-11 – Operational metrics of my requests.
 *
 * A physician chooses a period of up to 366 days and sees three indicators of the requests they prescribed: the
 * average wait from prescription to performance by priority level, the tests performed by room or equipment and
 * modality, and the follow-up dates performed on time. Every call goes through `../js/api.js` (injected here, so the
 * demo and the tests share the page code). The page never sends the physician: the server takes it from the session
 * (D-47), checks the role and repeats every check of the period (README, rules 4 to 6). The page only reads (D-63).
 */

const BASE = '/api/metrics/physician';

/** Days of the period shown when the page opens, the same default as the server (`PeriodBounds.DEFAULT_DAYS`). */
export const DEFAULT_DAYS = 30;

/** The longest period the server accepts, in days, both included (`IMetricsService.MAX_PERIOD_DAYS`). */
export const MAX_PERIOD_DAYS = 366;

/** What the page shows for an average or a percentage that has no value (no test, nothing due). */
export const NO_VALUE = '–';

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
    } else if (period.from && period.to
        && (Date.parse(period.to) - Date.parse(period.from)) / 86_400_000 + 1 > MAX_PERIOD_DAYS) {
        problems.push('The period must not be longer than ' + MAX_PERIOD_DAYS + ' days.');
    }
    return problems;
}

/**
 * The query string of `GET /api/metrics/physician` for a period: only the dates, never the physician (D-47). Without
 * dates, the server shows the last {@link DEFAULT_DAYS} days.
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
 * A number with decimals as the page shows it, or {@link NO_VALUE} when the server sends none (`null`).
 *
 * @param {number|null} value
 * @param {string} [suffix] for example `' %'`
 * @returns {string}
 */
export function formatValue(value, suffix = '') {
    return value === null || value === undefined ? NO_VALUE : String(value) + suffix;
}

/**
 * Whether the metrics of a period hold no activity at all (A1): no test in any priority level, no resource used and
 * no follow-up date due.
 *
 * @param {object} metrics the answer of the server
 * @returns {boolean}
 */
export function isEmpty(metrics) {
    return metrics.waitByPriority.every(level => level.performedTests === 0)
        && metrics.resourceUse.length === 0
        && metrics.followUps.dueDates === 0;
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
 * Starts the page: checks the role, shows the metrics of the last days and lets the physician choose another period.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @param {Date} [options.today] the day of the hospital, for the default period
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startMetricsPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles), today = new Date()} = options;
    const status = document.getElementById('cu-11-status');
    const metricsSection = document.getElementById('cu-11-metrics');
    const form = document.getElementById('cu-11-form');
    const fields = {
        from: document.getElementById('cu-11-from'),
        to: document.getElementById('cu-11-to'),
    };
    const waitRows = document.getElementById('cu-11-wait-rows');
    const resourceRows = document.getElementById('cu-11-resource-rows');
    const followUps = {
        due: document.getElementById('cu-11-due'),
        onTime: document.getElementById('cu-11-on-time'),
        percentage: document.getElementById('cu-11-percentage'),
    };
    const initial = lastDays(today);
    fields.from.value = initial.from;
    fields.to.value = initial.to;
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function setDisabled(disabled) {
        for (const control of metricsSection.querySelectorAll('input, button')) {
            control.disabled = disabled;
        }
    }

    function clear() {
        waitRows.replaceChildren();
        resourceRows.replaceChildren();
        followUps.due.textContent = '0';
        followUps.onTime.textContent = '0';
        followUps.percentage.textContent = NO_VALUE;
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {
            metricsSection.hidden = true;
            clear();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function row(cells, numeric) {
        const tr = make(document, 'tr');
        cells.forEach((text, index) => {
            const td = make(document, 'td', text);
            if (numeric.includes(index)) td.className = 'number';
            tr.append(td);
        });
        return tr;
    }

    function render(metrics) {
        waitRows.replaceChildren(...metrics.waitByPriority.map(level => row(
            [level.priority, String(level.performedTests), formatValue(level.averageWaitDays)], [1, 2])));
        resourceRows.replaceChildren(...metrics.resourceUse.map(use => row(
            [use.roomCode, use.modality, String(use.performedTests)], [2])));
        followUps.due.textContent = String(metrics.followUps.dueDates);
        followUps.onTime.textContent = String(metrics.followUps.performedOnTime);
        followUps.percentage.textContent = formatValue(metrics.followUps.onTimePercentage, ' %');
        show(isEmpty(metrics)
            ? 'No activity in this period.'
            : 'Metrics of ' + metrics.period.from + ' to ' + metrics.period.to + '.');
    }

    async function load(period) {
        render(await request(BASE + toQuery(period)));
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        setDisabled(true);
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            setDisabled(false);
            busy = false;
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const period = {from: fields.from.value.trim(), to: fields.to.value.trim()};
        const problems = validate(period);
        if (problems.length) {   // nothing is sent: the user fixes the period first.
            show(problems.join(' '), true);
            return;
        }
        return run(() => load(period));
    });

    try {
        await requireUser(['PHYSICIAN']);
        // Keep everything hidden until the server has answered the first query.
        await load(initial);
        metricsSection.hidden = false;
    } catch (error) {
        showError(error);
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=physician` or `?demo=admissions`) and the server stub
 * of the tests: it answers `GET /api/metrics/physician` the way `MetricsController` does, with the figures of the
 * hand calculation of CU-11-S (#276), checks the period again (400 on `to`) and the physician role (403), and returns
 * an empty period for October 2026 (A1).
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'PHYSICIAN') {
    const failure = (status, message, field) => Object.assign(new Error(message), {status, field});
    const isDay = text => /^\d{4}-\d{2}-\d{2}$/.test(text) && !Number.isNaN(Date.parse(text + 'T00:00:00Z'));
    const shiftDay = (text, days) => {
        const date = new Date(text + 'T00:00:00Z');
        date.setUTCDate(date.getUTCDate() + days);
        return date.toISOString().slice(0, 10);
    };
    const levels = ['URGENT', 'PREFERENTIAL', 'ROUTINE'];
    const metrics = {
        waitByPriority: [
            {priority: 'URGENT', performedTests: 2, averageWaitDays: 1.5},
            {priority: 'PREFERENTIAL', performedTests: 0, averageWaitDays: null},
            {priority: 'ROUTINE', performedTests: 4, averageWaitDays: 5.03},
        ],
        resourceUse: [
            {roomCode: 'RX-2', modality: 'XRAY', performedTests: 3},
            {roomCode: 'RX-1', modality: 'XRAY', performedTests: 2},
            {roomCode: 'CT-1', modality: 'CT', performedTests: 1},
        ],
        followUps: {dueDates: 4, performedOnTime: 3, onTimePercentage: 75.0},
    };
    const emptyMetrics = {
        waitByPriority: levels.map(priority => ({priority, performedTests: 0, averageWaitDays: null})),
        resourceUse: [],
        followUps: {dueDates: 0, performedOnTime: 0, onTimePercentage: null},
    };
    return async (path, {method = 'GET'} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'u-demo-01', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname !== BASE) throw failure(404, 'Not found.');
        if (method !== 'GET') throw failure(405, 'The metrics cannot be changed.');
        if (sessionRole !== 'PHYSICIAN') throw failure(403, 'You are not allowed to do this.');
        const param = name => (url.searchParams.get(name) || '').trim() || null;
        const from = param('from');
        const to = param('to');
        if (from !== null && !isDay(from)) throw failure(400, 'Invalid value for from.', 'from');
        if (to !== null && !isDay(to)) throw failure(400, 'Invalid value for to.', 'to');
        const end = to ?? '2026-12-12';
        const start = from ?? shiftDay(end, -(DEFAULT_DAYS - 1));
        if (start > end) throw failure(400, 'The end of the period is before its start', 'to');
        if ((Date.parse(end) - Date.parse(start)) / 86_400_000 + 1 > MAX_PERIOD_DAYS) {
            throw failure(400, 'The period is longer than ' + MAX_PERIOD_DAYS + ' days', 'to');
        }
        const answer = start.startsWith('2026-10') ? emptyMetrics : metrics;
        return structuredClone({period: {from: start, to: end}, ...answer});
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'physician' || demo === 'admissions') {
        startMetricsPage(document, createDemoRequest(demo.toUpperCase()));
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startMetricsPage(document, api.request, {requireUser: api.requireUser}));
    }
}
