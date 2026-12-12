/**
 * Client of CU-08 – Track my requests and consult the agendas (physician).
 *
 * *My requests* lists the requests prescribed by the physician of the session, newest first, with the date and room of
 * the appointment of each scheduled one, filtered by patient, priority and status (CU-08-S, D-61). *Available agenda*
 * shows the free slots of a test type in a period, read only: booking belongs to CU-13, and this page sends no change.
 * Every call goes through `../js/api.js` (injected here, so the tests run the same page code). The server checks the
 * role, the filters and the period again (README, rules 4 to 6).
 */

const REQUESTS = '/api/appointments/physician/requests';
const SLOTS = '/api/appointments/slots';
const TEST_TYPES = '/api/catalogue/test-types';
const PRIORITY_LEVELS = '/api/config/priority-levels';

/** The statuses of a request (`RequestStatus`), in the order of its life, with the text shown to the physician. */
export const STATUS_LABELS = Object.freeze({
    PENDING_APPOINTMENT: 'Pending appointment',
    SCHEDULED: 'Scheduled',
    PERFORMED: 'Performed',
    REPORTED: 'Reported',
    CANCELLED: 'Cancelled',
});

/**
 * The path of the requests of the physician with the filters that have a value; empty filters are not sent.
 *
 * @param {{patientId?: string, priority?: string, status?: string}} filters
 * @returns {string}
 */
export function requestsPath({patientId = '', priority = '', status = ''} = {}) {
    const params = new URLSearchParams();
    if (patientId.trim()) params.set('patientId', patientId.trim());
    if (priority) params.set('priority', priority);
    if (status) params.set('status', status);
    const query = params.toString();
    return query ? REQUESTS + '?' + query : REQUESTS;
}

/** A local date and time of the hospital (`2026-12-15T10:00:00`) as `2026-12-15 10:00`. */
export function formatTime(localDateTime) {
    return String(localDateTime).slice(0, 16).replace('T', ' ');
}

/** The appointment of a request as shown in the list: date, time and room, or a dash when it has none. */
export function appointmentText(appointment) {
    return appointment ? formatTime(appointment.startsAt) + ' · ' + appointment.roomCode : '—';
}

/**
 * Starts the page for physicians.
 *
 * @param {Document} document
 * @param {{request: Function, requireUser: Function}} api the functions of `../js/api.js`
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startPhysicianRequestsPage(document, {request, requireUser}) {
    const byId = name => document.getElementById('cu-08-' + name);
    const status = byId('status');
    const content = byId('content');
    const filters = byId('filters');
    const filterFields = byId('filter-fields');
    const patient = byId('patient');
    const priority = byId('priority');
    const state = byId('state');
    const table = byId('table');
    const rows = byId('rows');
    const agenda = byId('agenda');
    const agendaFields = byId('agenda-fields');
    const testType = byId('test-type');
    const from = byId('from');
    const to = byId('to');
    const agendaStatus = byId('agenda-status');
    const slots = byId('slots');
    let testTypeNames = new Map();
    let priorityNames = new Map();

    function show(target, message, isError = false) {
        target.setAttribute('role', isError ? 'alert' : 'status');
        target.textContent = message;
    }

    function make(tag, text) {
        const node = document.createElement(tag);
        if (text !== undefined) node.textContent = text;   // textContent, never innerHTML with server data
        return node;
    }

    function option(value, label) {
        const node = make('option', label);
        node.value = value;
        return node;
    }

    /** 401: `api.js` already went to the login. 403: no longer a physician, so nothing of the page stays. */
    function showFailure(target, failure) {
        if (failure.status === 401) return;
        if (failure.status === 403) {
            content.hidden = true;
            rows.replaceChildren();
            slots.replaceChildren();
            target = status;
        }
        show(target, failure.message || 'The request could not be completed.', true);
    }

    function renderRequests(items) {
        rows.replaceChildren(...items.map(({request: item, appointment}) => {
            const row = make('tr');
            row.replaceChildren(
                make('td', '#' + item.id),
                make('td', item.patientId),
                make('td', testTypeNames.get(item.testTypeCode) ?? item.testTypeCode),
                make('td', priorityNames.get(item.priority) ?? item.priority),
                make('td', STATUS_LABELS[item.status] ?? item.status),
                make('td', appointmentText(appointment)),
            );
            return row;
        }));
        table.hidden = items.length === 0;
    }

    async function loadRequests() {
        filterFields.disabled = true;
        show(status, 'Loading your requests…');
        try {
            const items = await request(requestsPath({patientId: patient.value, priority: priority.value,
                status: state.value}));
            renderRequests(items);
            show(status, items.length ? '' : 'No request matches the filters.');   // A1
        } catch (failure) {
            renderRequests([]);   // E1: an unknown filter lists nothing
            showFailure(status, failure);
        } finally {
            filterFields.disabled = false;
        }
    }

    filters.addEventListener('submit', event => {
        event.preventDefault();
        if (filterFields.disabled) return;
        return loadRequests();
    });

    agenda.addEventListener('submit', async event => {
        event.preventDefault();
        if (agendaFields.disabled) return;
        slots.replaceChildren();
        if (!testType.value || !from.value || !to.value || from.value > to.value) {
            show(agendaStatus, 'Choose a test type and a valid period: the last day cannot be before the first.', true);
            return;
        }
        agendaFields.disabled = true;
        show(agendaStatus, 'Searching for free slots…');
        try {
            const params = new URLSearchParams({testTypeCode: testType.value, from: from.value, to: to.value});
            const free = await request(SLOTS + '?' + params);
            slots.replaceChildren(...free.map(slot => make('li', formatTime(slot.startsAt) + ' – '
                + formatTime(slot.endsAt).slice(11) + ' · room ' + slot.roomCode)));
            show(agendaStatus, free.length
                ? free.length + ' free slot' + (free.length === 1 ? '' : 's') + '. Booking is done by Admissions.'
                : 'No free slots. Choose another period.');   // A2
        } catch (failure) {
            showFailure(agendaStatus, failure);
        } finally {
            agendaFields.disabled = false;
        }
    });

    try {
        await requireUser(['PHYSICIAN']);
        const [testTypes, priorityLevels] = await Promise.all([request(TEST_TYPES), request(PRIORITY_LEVELS)]);
        const levels = [...priorityLevels].sort((a, b) => a.rank - b.rank);
        testTypeNames = new Map(testTypes.map(type => [type.code, type.name]));
        priorityNames = new Map(levels.map(level => [level.code, level.name]));
        priority.replaceChildren(option('', 'All priorities'), ...levels.map(level => option(level.code, level.name)));
        state.replaceChildren(option('', 'All statuses'),
            ...Object.entries(STATUS_LABELS).map(([code, label]) => option(code, label)));
        testType.replaceChildren(option('', 'Choose a test type'),
            ...testTypes.map(type => option(type.code, type.name)));
        content.hidden = false;
    } catch (failure) {
        showFailure(status, failure);   // without the session, the catalogue or the levels the page stays hidden
        return;
    }
    await loadRequests();
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(api => startPhysicianRequestsPage(document, api));
}
