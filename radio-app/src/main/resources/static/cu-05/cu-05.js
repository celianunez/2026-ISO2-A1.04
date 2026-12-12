/**
 * Client of CU-05 - Consult clinical guides and follow-up calendar.
 *
 * The patient reads the preparation guides of the test types of the catalogue (CU-05, D-65) and sees the planned
 * dates of their own active follow-up series (CU-07, D-51). The page only shows what the server returns: the
 * patient of the session is never asked for, so another patient's calendar cannot be shown.
 */

const TEST_TYPES = '/api/catalogue/test-types';
const GUIDES = code => `/api/catalogue/test-types/${encodeURIComponent(code)}/guides`;
const CALENDAR = '/api/requests/follow-up/calendar';

function element(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function announce(node, message, failed = false) {
    node.textContent = message;
    node.setAttribute('role', failed ? 'alert' : 'status');
}

function clear(node) {
    node.replaceChildren();
}

function renderGuides(document, container, guides) {
    clear(container);
    if (!guides.length) {
        container.append(element(document, 'p', 'No preparation guide is available for this test type.'));
        return;
    }
    for (const guide of guides) {
        const article = element(document, 'article');
        article.className = 'guide';
        article.append(element(document, 'h3', guide.title || 'Preparation guide'));
        article.append(element(document, 'p', guide.content || ''));
        container.append(article);
    }
}

function plannedText(planned) {
    return planned.requestId == null ? planned.date : `${planned.date} (request ${planned.requestId})`;
}

function renderCalendar(document, list, seriesList) {
    clear(list);
    if (!seriesList.length) {
        list.append(element(document, 'li', 'No upcoming follow-up dates.'));
        return;
    }
    for (const series of seriesList) {
        const item = element(document, 'li');
        item.append(element(document, 'p', `Series #${series.seriesId} - ${series.testTypeCode}`));
        item.append(element(document, 'p', `Status: ${series.status}`));
        const dates = element(document, 'ul');
        for (const planned of series.plannedDates || []) {
            dates.append(element(document, 'li', plannedText(planned)));
        }
        item.append(dates);
        list.append(item);
    }
}

/**
 * Starts the page of CU-05.
 *
 * @param {Document} document the page
 * @param {Function} request the API client, `request(path, options)`
 * @param {object} [options] `{ requireUser }`, the check of the session and the role
 */
export async function startPreparationPage(document, request, options = {}) {
    const requireUser = options.requireUser ?? (async () => {
        const session = await request('/api/auth/me');
        if (!session.roles.includes('PATIENT')) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return session;
    });
    const byId = id => document.getElementById(id);
    const status = byId('cu-05-status');
    const content = byId('cu-05-content');
    const typeSelect = byId('cu-05-test-type');
    const showGuides = byId('cu-05-show-guides');
    const guidesStatus = byId('cu-05-guides-status');
    const guidesBox = byId('cu-05-guides');
    const refresh = byId('cu-05-refresh');
    const calendarStatus = byId('cu-05-calendar-status');
    const calendarList = byId('cu-05-calendar');
    let knownTypes = [];
    let latestGuideRequest = 0;

    function showFailure(node, failure, fallback) {
        if (failure && (failure.status === 401 || failure.status === 403)) {
            content.hidden = true;
            clear(guidesBox);
            clear(calendarList);
        }
        if (!failure || failure.status !== 401) {
            announce(node, (failure && failure.message) || fallback, true);
        }
    }

    function addType(code, name) {
        if (!code || knownTypes.some(type => type.code === code)) return;
        knownTypes.push({code, name});
        const option = element(document, 'option', `${name || code} (${code})`);
        option.value = code;
        typeSelect.append(option);
    }

    async function loadTypes() {
        const types = await request(TEST_TYPES);
        for (const type of types) {
            addType(type.code, type.name);
        }
    }

    async function loadGuides() {
        const requestNumber = ++latestGuideRequest;
        const code = typeSelect.value;
        if (!code) {
            announce(guidesStatus, 'Select a test type to see its guide.', true);
            clear(guidesBox);
            return;
        }
        announce(guidesStatus, 'Loading guide...');
        try {
            const guides = await request(GUIDES(code));
            if (requestNumber !== latestGuideRequest) return;
            renderGuides(document, guidesBox, guides);
            announce(guidesStatus, guides.length ? '' : 'No preparation guide is available for this test type.');
        } catch (failure) {
            if (requestNumber !== latestGuideRequest) return;
            showFailure(guidesStatus, failure, 'The guide could not be loaded.');
        }
    }

    async function loadCalendar() {
        announce(calendarStatus, 'Loading follow-up calendar...');
        try {
            const series = await request(CALENDAR);
            for (const one of series) {
                addType(one.testTypeCode, one.testTypeCode);
            }
            renderCalendar(document, calendarList, series);
            announce(calendarStatus, series.length ? '' : 'No upcoming follow-up dates.');
        } catch (failure) {
            showFailure(calendarStatus, failure, 'The follow-up calendar could not be loaded.');
        }
    }

    showGuides.addEventListener('click', () => loadGuides());
    refresh.addEventListener('click', () => loadCalendar());
    typeSelect.addEventListener('change', () => loadGuides());

    try {
        await requireUser(['PATIENT']);
        content.hidden = false;
        await Promise.all([loadTypes(), loadCalendar()]);
        announce(status, '');
    } catch (failure) {
        showFailure(status, failure, 'The page could not be loaded.');
    }
}

const DEMO_TYPES = [
    {code: 'RX-THORAX', name: 'Chest X-ray'},
    {code: 'ECO-ABD', name: 'Abdominal ultrasound'},
];
const DEMO_GUIDES = {
    'RX-THORAX': [{testTypeCode: 'RX-THORAX', title: 'Chest X-ray preparation',
        content: 'Remove metal objects. No fasting required. (demo)'}],
    'ECO-ABD': [{testTypeCode: 'ECO-ABD', title: 'Abdominal ultrasound preparation',
        content: 'Fasting 6 hours. Drink water before the test. (demo)'}],
};
const DEMO_CALENDAR = [{
    seriesId: 91,
    testTypeCode: 'RX-THORAX',
    status: 'ACTIVE',
    plannedDates: [
        {date: '2026-12-15', requestId: null},
        {date: '2027-01-15', requestId: null},
    ],
}];

/** Fictitious data only. Demo stub, never a production permission check. */
export function createDemoRequest(role = 'PATIENT') {
    return async (path, {method = 'GET'} = {}) => {
        if (path === '/api/auth/me' && method === 'GET') return {id: 'DEMO-PATIENT-01', roles: [role]};
        if (role !== 'PATIENT') throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        if (path === TEST_TYPES && method === 'GET') return structuredClone(DEMO_TYPES);
        const guidesMatch = /^\/api\/catalogue\/test-types\/([^/]+)\/guides$/.exec(path);
        if (guidesMatch && method === 'GET') {
            return structuredClone(DEMO_GUIDES[decodeURIComponent(guidesMatch[1])] || []);
        }
        if (path === CALENDAR && method === 'GET') return structuredClone(DEMO_CALENDAR);
        throw Object.assign(new Error('Not found.'), {status: 404});
    };
}

if (typeof document !== 'undefined') {
    const mode = new URLSearchParams(window.location.search).get('demo');
    if (mode === 'patient' || mode === 'physician') {
        startPreparationPage(document, createDemoRequest(mode === 'patient' ? 'PATIENT' : 'PHYSICIAN'));
    } else {
        import('../js/api.js').then(api =>
            startPreparationPage(document, api.request, {requireUser: api.requireUser}));
    }
}
