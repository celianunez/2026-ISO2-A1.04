/**
 * Client of CU-14 - Manage daily worklists (admissions).
 *
 * Admissions chooses a day and, optionally, a room or equipment and a professional. The page shows the appointments
 * in time order, grouped by room and professional, cancelled ones included with their status, so Refresh shows the
 * changes made since it was loaded (A2). An appointment can be reassigned to another compatible room or to another
 * professional after a confirmation (main flow, step 4); the server checks the room, the overlap, the audit and the
 * notice. Every call goes through ../js/api.js and the server repeats every check.
 */

const BASE = '/api/worklists/daily';
const REASSIGN = '/api/worklists';
const CATALOGUE = '/api/catalogue/test-types';
const DATE = /^\d{4}-\d{2}-\d{2}$/;

const STATUS_LABELS = Object.freeze({BOOKED: 'Booked', CONFIRMED: 'Confirmed', CANCELLED: 'Cancelled'});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function option(document, value, label) {
    const node = make(document, 'option', label);
    node.value = value;
    return node;
}

async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/** "2026-12-09T09:00:00" (hospital time) -> "09:00", without converting time zones. */
export function formatTime(startsAt) {
    const time = String(startsAt || '').split('T')[1] || '';
    return time.slice(0, 5);
}

function localToday() {
    const now = new Date();
    return [now.getFullYear(), String(now.getMonth() + 1).padStart(2, '0'), String(now.getDate()).padStart(2, '0')]
        .join('-');
}

function statusBadge(document, status) {
    const badge = make(document, 'span', STATUS_LABELS[status] || status || '');
    badge.className = 'badge ' + String(status || '').toLowerCase();
    return badge;
}

/**
 * Starts the daily worklist page.
 *
 * @param {Document} document
 * @param {Function} request transport from ../js/api.js or a demo/test stub
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate; default uses request
 * @param {Function} [options.confirm] asks before reassigning; default window.confirm
 * @param {string} [options.today] day loaded first, "YYYY-MM-DD"; default today
 * @returns {Promise<void>}
 */
export async function startWorklistPage(document, request, options = {}) {
    const {
        requireUser = roles => requireRoles(request, roles),
        confirm = message => globalThis.confirm(message),
        today = localToday(),
    } = options;
    const status = document.getElementById('cu-14-status');
    const admissions = document.getElementById('cu-14-admissions');
    const filters = document.getElementById('cu-14-filters');
    const date = document.getElementById('cu-14-date');
    const room = document.getElementById('cu-14-room');
    const professional = document.getElementById('cu-14-professional');
    const show = document.getElementById('cu-14-show');
    const refresh = document.getElementById('cu-14-refresh');
    const summary = document.getElementById('cu-14-summary');
    const list = document.getElementById('cu-14-list');
    const panel = document.getElementById('cu-14-reassign');
    const title = document.getElementById('cu-14-reassign-title');
    const form = document.getElementById('cu-14-reassign-form');
    const targetRoom = document.getElementById('cu-14-target-room');
    const targetProfessional = document.getElementById('cu-14-target-professional');
    const cancel = document.getElementById('cu-14-reassign-cancel');
    let rooms = [];
    let roomByTestType = new Map();
    let target = null;
    let busy = false;

    function showMessage(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return; // api.js redirects to login.
        if (error.status === 403) {
            admissions.hidden = true;
            list.replaceChildren();
            summary.textContent = '';
            hideReassign();
        }
        showMessage(error.message || 'The request could not be completed.', true);
    }

    function hideReassign() {
        target = null;
        panel.hidden = true;
        form.reset?.();
    }

    function openReassign(entry) {
        if (busy) return;
        target = entry;
        const appointment = entry.appointment;
        title.textContent = `Reassign ${appointment.testTypeCode} of patient ${appointment.patientId} (`
            + `${formatTime(appointment.slot.startsAt)}, room ${appointment.slot.roomCode})`;
        const catalogueRoom = roomByTestType.get(appointment.testTypeCode);
        const choices = [...new Set([appointment.slot.roomCode, catalogueRoom].filter(Boolean))];
        targetRoom.replaceChildren(...choices.map(value => option(document, value, value)));
        targetRoom.value = appointment.slot.roomCode;
        targetProfessional.value = entry.professionalId || '';
        panel.hidden = false;
    }

    function renderRow(entry) {
        const appointment = entry.appointment;
        const row = make(document, 'tr');
        const time = make(document, 'td', formatTime(appointment.slot.startsAt));
        const test = make(document, 'td', appointment.testTypeCode);
        const patient = make(document, 'td', appointment.patientId);
        const state = make(document, 'td');
        state.append(statusBadge(document, appointment.status));
        const action = make(document, 'td');
        const choose = make(document, 'button', 'Reassign');
        choose.setAttribute('type', 'button');
        choose.addEventListener('click', () => openReassign(entry));
        action.append(choose);
        row.append(time, test, patient, state, action);
        return row;
    }

    function renderProfessional(document, entries) {
        const section = make(document, 'section');
        section.className = 'professional-group';
        const heading = make(document, 'h3', entries[0]?.professionalId || 'Unassigned professional');
        heading.className = 'professional';
        const wrap = make(document, 'div');
        wrap.className = 'table-wrap';
        const table = make(document, 'table');
        const head = make(document, 'thead');
        const headRow = make(document, 'tr');
        for (const label of ['Time', 'Test type', 'Patient', 'Status', 'Action']) {
            const cell = make(document, 'th', label);
            cell.setAttribute('scope', 'col');
            headRow.append(cell);
        }
        head.append(headRow);
        const body = make(document, 'tbody');
        body.append(...entries.map(renderRow));
        table.append(head, body);
        wrap.append(table);
        section.append(heading, wrap);
        return section;
    }

    function renderRoom(document, roomCode, entries) {
        const section = make(document, 'section');
        section.className = 'room';
        section.append(make(document, 'h2', `Room ${roomCode}`));
        const byProfessional = new Map();
        for (const entry of entries) {
            const key = entry.professionalId || '';
            if (!byProfessional.has(key)) byProfessional.set(key, []);
            byProfessional.get(key).push(entry);
        }
        const groups = [...byProfessional.entries()].sort(([left], [right]) => {
            if (left === right) return 0;
            if (left === '') return 1;
            if (right === '') return -1;
            return left.localeCompare(right);
        });
        for (const [, group] of groups) {
            section.append(renderProfessional(document, group));
        }
        return section;
    }

    function render(entries) {
        const byRoom = new Map();
        for (const entry of [...entries].sort((left, right) =>
            left.appointment.slot.startsAt.localeCompare(right.appointment.slot.startsAt)
            || left.appointment.id - right.appointment.id)) {
            const key = entry.appointment.slot.roomCode;
            if (!byRoom.has(key)) byRoom.set(key, []);
            byRoom.get(key).push(entry);
        }
        const sections = [...byRoom.entries()]
            .sort(([left], [right]) => left.localeCompare(right))
            .map(([roomCode, group]) => renderRoom(document, roomCode, group));
        list.replaceChildren(...sections);
        if (target && !entries.some(entry => entry.appointment.id === target.appointment.id)) {
            hideReassign();
        }
    }

    async function loadRooms() {
        const types = await request(CATALOGUE);
        const catalogueTypes = Array.isArray(types) ? types : [];
        roomByTestType = new Map(catalogueTypes
            .filter(type => type?.code && type?.room)
            .map(type => [type.code, type.room]));
        rooms = [...new Set(catalogueTypes.map(type => type?.room).filter(Boolean))].sort();
        room.replaceChildren(option(document, '', 'All rooms'),
            ...rooms.map(value => option(document, value, value)));
    }

    async function load() {
        const day = date.value;
        if (!DATE.test(day)) {
            showMessage('Choose a valid day.', true);
            return;
        }
        const query = new URLSearchParams({date: day});
        if (room.value) query.set('roomCode', room.value);
        const professionalId = professional.value.trim();
        if (professionalId) query.set('professionalId', professionalId);
        const data = await request(`${BASE}?${query}`);
        const entries = Array.isArray(data) ? data : [];
        render(entries);
        summary.textContent = entries.length
            ? `${entries.length} ${entries.length === 1 ? 'appointment' : 'appointments'} on ${day}.`
            : `There are no appointments on ${day} for this filter.`;
        showMessage('');
    }

    async function reassign() {
        if (!target) return;
        const appointment = target.appointment;
        const currentRoom = appointment.slot.roomCode;
        const currentProfessional = target.professionalId || '';
        const nextRoom = targetRoom.value.trim();
        const nextProfessional = targetProfessional.value.trim();
        const roomChanged = nextRoom !== '' && nextRoom !== currentRoom;
        const professionalChanged = nextProfessional !== '' && nextProfessional !== currentProfessional;
        if (!roomChanged && !professionalChanged) {
            showMessage('Choose another room or write a different professional.', true);
            return;
        }
        const changes = [];
        if (roomChanged) changes.push(`room ${nextRoom}`);
        if (professionalChanged) changes.push(`professional ${nextProfessional}`);
        if (!confirm(`Reassign ${appointment.testTypeCode} of patient ${appointment.patientId} to `
                + changes.join(' and ') + '?')) {
            return; // The user cancelled the confirmation: nothing changes.
        }
        const body = {};
        if (roomChanged) body.roomCode = nextRoom;
        if (professionalChanged) body.professionalId = nextProfessional;
        await request(`${REASSIGN}/${appointment.id}/reassign`, {method: 'POST', body});
        hideReassign();
        await load();
        showMessage('Appointment reassigned.');
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        show.disabled = true;
        refresh.disabled = true;
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            show.disabled = false;
            refresh.disabled = false;
            busy = false;
        }
    }

    filters.addEventListener('submit', event => {
        event?.preventDefault?.();
        return run(load);
    });
    refresh.addEventListener('click', () => run(load));
    form.addEventListener('submit', event => {
        event?.preventDefault?.();
        return run(reassign);
    });
    cancel.addEventListener('click', () => {
        if (!busy) hideReassign();
    });

    try {
        await requireUser(['ADMISSIONS']);
    } catch (error) {
        showError(error);
        return;
    }
    admissions.hidden = false;
    if (!date.value) date.value = today;
    try {
        await loadRooms();
    } catch (error) {
        showError(error);
    }
    try {
        await load();
    } catch (error) {
        if (error.status !== 401 && error.status !== 403) {
            summary.textContent = 'The worklist could not be loaded. Use Refresh to try again.';
        }
        showError(error);
    }
}

/**
 * Fictitious transport for demo/tests. Answers the worklist endpoints and the catalogue as the real server does.
 *
 * @param {string} [sessionRole]
 * @returns {Function}
 */
export function createDemoRequest(sessionRole = 'ADMISSIONS') {
    const day = '2026-12-09';
    const types = [
        {code: 'RX-THORAX', name: 'Chest X-ray', room: 'RX-1', durationMinutes: 15},
        {code: 'US-ABDOMEN', name: 'Abdominal ultrasound', room: 'US-1', durationMinutes: 20},
        {code: 'CT-HEAD', name: 'Head CT', room: 'CT-1', durationMinutes: 20},
    ];
    const entries = [
        {appointment: {id: 12, requestId: 101, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
            slot: {roomCode: 'RX-1', startsAt: `${day}T09:00:00`, endsAt: `${day}T09:15:00`},
            bookedAt: '2026-12-01T08:00:00Z', status: 'BOOKED', changeRequest: null},
        professionalId: 'DEMO-PROFESSIONAL-01'},
        {appointment: {id: 13, requestId: 102, patientId: 'DEMO-PATIENT-002', testTypeCode: 'RX-THORAX',
            slot: {roomCode: 'RX-1', startsAt: `${day}T10:00:00`, endsAt: `${day}T10:15:00`},
            bookedAt: '2026-12-01T08:05:00Z', status: 'CONFIRMED', changeRequest: null},
        professionalId: null},
        {appointment: {id: 14, requestId: 103, patientId: 'DEMO-PATIENT-003', testTypeCode: 'US-ABDOMEN',
            slot: {roomCode: 'US-1', startsAt: `${day}T09:30:00`, endsAt: `${day}T09:50:00`},
            bookedAt: '2026-12-01T08:10:00Z', status: 'CANCELLED', changeRequest: null},
        professionalId: null},
    ];
    const failure = (status, message) => Object.assign(new Error(message), {status});
    return async (path, {method = 'GET', body} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'DEMO-ADMISSIONS-01', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname === CATALOGUE && method === 'GET') {
            return structuredClone(types);
        }
        if (!url.pathname.startsWith(REASSIGN)) throw failure(404, 'Not found.');
        if (sessionRole !== 'ADMISSIONS') throw failure(403, 'You are not allowed to do this.');
        if (url.pathname === BASE && method === 'GET') {
            const room = url.searchParams.get('roomCode');
            const professional = url.searchParams.get('professionalId');
            return structuredClone(entries.filter(entry => entry.appointment.slot.startsAt.startsWith(day)
                && (!room || entry.appointment.slot.roomCode === room)
                && (!professional || entry.professionalId === professional)));
        }
        const match = url.pathname.match(/^\/api\/worklists\/(\d+)\/reassign$/);
        if (match && method === 'POST') {
            const entry = entries.find(item => item.appointment.id === Number(match[1]));
            if (!entry) throw failure(404, 'Appointment not found.');
            if (entry.appointment.status === 'CANCELLED') throw failure(400, 'This appointment is cancelled.');
            if (body?.roomCode && body.roomCode !== entry.appointment.slot.roomCode) {
                if (entries.some(other => other !== entry && other.appointment.status !== 'CANCELLED'
                    && other.appointment.slot.roomCode === body.roomCode
                    && other.appointment.slot.startsAt === entry.appointment.slot.startsAt)) {
                    throw failure(400, 'The slot is no longer free');
                }
                entry.appointment.slot.roomCode = body.roomCode;
            }
            if (body?.professionalId) entry.professionalId = body.professionalId;
            return structuredClone(entry);
        }
        throw failure(404, 'Not found.');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admissions' || demo === 'patient') {
        startWorklistPage(document, createDemoRequest(demo === 'admissions' ? 'ADMISSIONS' : 'PATIENT'));
    } else {
        import('../js/api.js').then(api => startWorklistPage(document, api.request, {requireUser: api.requireUser}));
    }
}
