/**
 * Client of CU-26 - Reschedule and cancel appointments and resolve change requests (admissions).
 *
 * Admissions sees the pending change requests and accepts them with a new slot (A2) or rejects them with an answer
 * for the patient (A3), and looks up the appointments of a patient to reschedule one (main flow) or cancel it with a
 * reason (A1). New slots come from the free-slot search of CU-13. Every call goes through ../js/api.js; the server
 * checks the role and every booking rule again.
 */

const BASE = '/api/appointments/admissions';
const SLOTS = '/api/appointments/slots';
const DATE = /^\d{4}-\d{2}-\d{2}$/;

const STATUS_LABELS = Object.freeze({BOOKED: 'Booked', CONFIRMED: 'Confirmed', CANCELLED: 'Cancelled'});
const CHANGE_LABELS = Object.freeze({
    PENDING: 'Change requested', ACCEPTED: 'Change accepted', REJECTED: 'Change rejected', CLOSED: 'Change closed',
});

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

/** "2026-12-05T09:00:00" (hospital time) → "05/12/2026 09:00", without converting time zones. */
export function formatStart(startsAt) {
    const [date, time = ''] = String(startsAt || '').split('T');
    const [year, month, day] = date.split('-');
    return day && month && year ? `${day}/${month}/${year} ${time.slice(0, 5)}` : String(startsAt || '');
}

const REQUESTED_AT = new Intl.DateTimeFormat('en-GB', {timeZone: 'Europe/Madrid', day: '2-digit', month: '2-digit',
    year: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'});

/** "2026-12-03T08:00:00Z" (an instant) → "03/12/2026 09:00", in hospital time like the slots. */
export function formatInstant(instant) {
    const date = new Date(instant);
    if (instant == null || Number.isNaN(date.getTime())) return String(instant ?? '');
    const part = type => REQUESTED_AT.formatToParts(date).find(item => item.type === type).value;
    return `${part('day')}/${part('month')}/${part('year')} ${part('hour')}:${part('minute')}`;
}

function slotText(slot) {
    return slot ? `${formatStart(slot.startsAt)} · room ${slot.roomCode}` : '';
}

/** A labelled text field, its button and the button that opens the slot picker, inside the item. */
function actionBox(document, id, label, buttonText, multiline, moveText) {
    const box = make(document, 'div');
    box.className = 'action';
    const caption = make(document, 'label', label);
    caption.setAttribute('for', id);
    const field = make(document, multiline ? 'textarea' : 'input');
    field.id = id;
    field.value = '';
    field.setAttribute('maxlength', '500');
    const button = make(document, 'button', buttonText);
    button.setAttribute('type', 'button');
    const move = make(document, 'button', moveText);
    move.setAttribute('type', 'button');
    box.append(caption, field, button, move);
    return {box, field, button, move};
}

/** "2026-12-03" plus a number of days, in the calendar (no time zone involved). */
function addDays(isoDate, days) {
    const [year, month, day] = isoDate.split('-').map(Number);
    const date = new Date(Date.UTC(year, month - 1, day + days));
    return date.toISOString().slice(0, 10);
}

/** Today in the browser, as "YYYY-MM-DD". */
function localToday() {
    const now = new Date();
    return [now.getFullYear(), String(now.getMonth() + 1).padStart(2, '0'), String(now.getDate()).padStart(2, '0')]
        .join('-');
}

/**
 * Starts the agenda page of admissions.
 *
 * @param {Document} document
 * @param {Function} request transport from ../js/api.js or a demo/test stub
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate; default uses request
 * @param {Function} [options.confirm] asks before cancelling or moving; default window.confirm
 * @param {string} [options.today] first day offered by the slot picker, "YYYY-MM-DD"; default today
 * @returns {Promise<void>}
 */
export async function startAgendaPage(document, request, options = {}) {
    const {
        requireUser = roles => requireRoles(request, roles),
        confirm = message => globalThis.confirm(message),
        today = localToday(),
    } = options;
    const status = document.getElementById('cu-26-status');
    const admissions = document.getElementById('cu-26-admissions');
    const changesSummary = document.getElementById('cu-26-changes-summary');
    const changeList = document.getElementById('cu-26-changes');
    const refresh = document.getElementById('cu-26-refresh');
    const search = document.getElementById('cu-26-search');
    const patient = document.getElementById('cu-26-patient');
    const appointmentsSummary = document.getElementById('cu-26-appointments-summary');
    const appointmentList = document.getElementById('cu-26-appointments');
    const picker = document.getElementById('cu-26-picker');
    const pickerTitle = document.getElementById('cu-26-picker-title');
    const slotsForm = document.getElementById('cu-26-slots-form');
    const from = document.getElementById('cu-26-from');
    const to = document.getElementById('cu-26-to');
    const slotsSummary = document.getElementById('cu-26-slots-summary');
    const slotList = document.getElementById('cu-26-slots');
    const closePicker = document.getElementById('cu-26-picker-close');
    let busy = false;
    let searchedPatient = '';
    let target = null;
    let changeIds = new Set();
    let appointmentIds = new Set();

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return; // api.js redirects to login.
        if (error.status === 403) {
            admissions.hidden = true;
            changeList.replaceChildren();
            appointmentList.replaceChildren();
            changesSummary.textContent = '';
            appointmentsSummary.textContent = '';
            hidePicker();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function renderChange(change) {
        const item = make(document, 'li');
        item.className = 'item';
        const header = make(document, 'header');
        const title = make(document, 'span', `${change.testTypeCode} · ${slotText(change.slot)}`);
        title.className = 'title';
        const meta = make(document, 'span', `Patient ${change.patientId} · requested `
            + formatInstant(change.requestedAt));
        meta.className = 'meta';
        header.append(title, meta);
        const reason = make(document, 'p', change.reason ? 'Reason: ' + change.reason : 'No reason given.');
        reason.className = 'text';
        const {box, field, button, move} = actionBox(document, `cu-26-answer-${change.id}`,
            'Answer for the patient', 'Reject', true, 'Accept change');
        button.addEventListener('click', () => run(() => reject(change, field)));
        move.addEventListener('click', () => openPicker({kind: 'accept', id: change.id,
            testTypeCode: change.testTypeCode, slot: change.slot, patientId: change.patientId}));
        item.append(header, reason, box);
        return item;
    }

    function renderAppointment(appointment) {
        const item = make(document, 'li');
        item.className = 'item';
        const header = make(document, 'header');
        const title = make(document, 'span', `${appointment.testTypeCode} · ${slotText(appointment.slot)}`);
        title.className = 'title';
        const state = [STATUS_LABELS[appointment.status] || appointment.status];
        if (appointment.changeRequest) state.push(CHANGE_LABELS[appointment.changeRequest] || appointment.changeRequest);
        const meta = make(document, 'span', state.join(' · '));
        meta.className = 'meta';
        header.append(title, meta);
        const {box, field, button, move} = actionBox(document, `cu-26-reason-${appointment.id}`,
            'Reason for the patient (optional)', 'Cancel appointment', false, 'Reschedule');
        button.addEventListener('click', () => run(() => cancel(appointment, field)));
        move.addEventListener('click', () => openPicker({kind: 'reschedule', id: appointment.id,
            testTypeCode: appointment.testTypeCode, slot: appointment.slot, patientId: appointment.patientId}));
        item.append(header, box);
        return item;
    }

    async function loadChanges() {
        const data = await request(BASE + '/change-requests');
        const list = Array.isArray(data) ? data : [];
        changeIds = new Set(list.map(change => change.id));
        changeList.replaceChildren(...list.map(renderChange));
        changesSummary.textContent = list.length
            ? list.length + (list.length === 1 ? ' pending change request.' : ' pending change requests.')
            : 'There are no pending change requests.';
        closeIfGone();
    }

    async function loadAppointments(patientId) {
        const data = await request(BASE + '?patientId=' + encodeURIComponent(patientId));
        const list = Array.isArray(data) ? data : [];
        searchedPatient = patientId;
        appointmentIds = new Set(list.map(appointment => appointment.id));
        appointmentList.replaceChildren(...list.map(renderAppointment));
        appointmentsSummary.textContent = list.length
            ? `${list.length} upcoming ${list.length === 1 ? 'appointment' : 'appointments'} of ${patientId}.`
            : `${patientId} has no upcoming appointments.`;
        closeIfGone();
    }

    /**
     * Closes the picker if its change request left the queue (rejected, or closed by a cancellation) or its
     * appointment left the list of its patient (cancelled), so nothing can be moved for an item that is gone.
     */
    function closeIfGone() {
        if (!target) return;
        const gone = target.kind === 'accept'
            ? !changeIds.has(target.id)
            : searchedPatient === target.patientId && !appointmentIds.has(target.id);
        if (gone) hidePicker();
    }

    async function reject(change, field) {
        const answer = field.value.trim();
        if (!answer) {
            show('Write the answer for the patient before rejecting.', true);
            return;
        }
        await request(`${BASE}/change-requests/${change.id}/reject`, {method: 'POST', body: {answer}});
        await Promise.all([loadChanges(), searchedPatient ? loadAppointments(searchedPatient) : Promise.resolve()]);
        show('Change request rejected. The patient has been notified.');
    }

    async function cancel(appointment, field) {
        if (!confirm(`Cancel the appointment for ${appointment.testTypeCode} on ${formatStart(appointment.slot?.startsAt)}?`)) {
            return; // A4: nothing changes.
        }
        await request(`${BASE}/${appointment.id}/cancel`, {method: 'POST', body: {reason: field.value.trim()}});
        await Promise.all([loadAppointments(searchedPatient), loadChanges()]);
        show('Appointment cancelled. The patient has been notified.');
    }

    function hidePicker() {
        target = null;
        picker.hidden = true;
        slotList.replaceChildren();
        slotsSummary.textContent = '';
    }

    /**
     * Opens the picker for an appointment or a change request. Not while a call is running: the free slots or the
     * move on the way belong to the current target, and must not end up under another one.
     */
    function openPicker(chosen) {
        if (busy) return;
        target = chosen;
        pickerTitle.textContent = (chosen.kind === 'accept' ? 'Accept the change of ' : 'Reschedule ')
            + `${chosen.testTypeCode} · ${slotText(chosen.slot)} · patient ${chosen.patientId}`;
        from.value = today;
        to.value = addDays(today, 7);
        slotList.replaceChildren();
        slotsSummary.textContent = 'Choose the period and find the free slots.';
        picker.hidden = false;
        pickerTitle.focus?.();
    }

    function renderSlot(slot) {
        const item = make(document, 'li');
        item.className = 'item';
        const title = make(document, 'span', slotText(slot));
        title.className = 'title';
        const choose = make(document, 'button', 'Choose');
        choose.setAttribute('type', 'button');
        choose.addEventListener('click', () => run(() => moveTo(slot)));
        item.append(title, choose);
        return item;
    }

    async function findSlots() {
        const first = from.value;
        const last = to.value;
        if (!DATE.test(first) || !DATE.test(last) || first > last) {
            show('Choose a valid period: the first day must not be after the last one.', true);
            return;
        }
        const searched = target;
        const query = new URLSearchParams({testTypeCode: searched.testTypeCode, from: first, to: last});
        const data = await request(`${SLOTS}?${query}`);
        if (target !== searched) return; // The picker was closed or opened for another one meanwhile.
        const list = Array.isArray(data) ? data : [];
        slotList.replaceChildren(...list.map(renderSlot));
        slotsSummary.textContent = list.length
            ? list.length + (list.length === 1 ? ' free slot.' : ' free slots.')
            : 'No free slots in this period.';
        show('');
    }

    async function moveTo(slot) {
        const question = (target.kind === 'accept' ? 'Accept the change and move ' : 'Move ')
            + `${target.testTypeCode} to ${slotText(slot)}?`;
        if (!confirm(question)) {
            return; // A4: nothing changes.
        }
        const path = target.kind === 'accept'
            ? `${BASE}/change-requests/${target.id}/accept`
            : `${BASE}/${target.id}/reschedule`;
        const accepted = target.kind === 'accept';
        await request(path, {method: 'POST', body: {roomCode: slot.roomCode, startsAt: slot.startsAt}});
        hidePicker();
        await Promise.all([loadChanges(), searchedPatient ? loadAppointments(searchedPatient) : Promise.resolve()]);
        show(accepted ? 'Change accepted. The patient has been notified of the new date.'
            : 'Appointment rescheduled. The patient has been notified.');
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

    slotsForm.addEventListener('submit', event => {
        event?.preventDefault?.();
        return run(findSlots);
    });
    closePicker.addEventListener('click', () => {
        if (!busy) hidePicker();
    });
    refresh.addEventListener('click', () => run(async () => {
        await loadChanges();
        show('');
    }));
    search.addEventListener('submit', event => {
        event?.preventDefault?.();
        return run(async () => {
            const patientId = patient.value.trim();
            if (!patientId) {
                show('Write the identifier of the patient.', true);
                return;
            }
            await loadAppointments(patientId);
            show('');
        });
    });

    try {
        await requireUser(['ADMISSIONS']);
    } catch (error) {
        showError(error);
        return;
    }
    // The role is checked: the agenda is shown even if the queue fails to load, so Refresh can try again.
    admissions.hidden = false;
    try {
        await loadChanges();
        show('');
    } catch (error) {
        if (error.status !== 401 && error.status !== 403) {
            changesSummary.textContent = 'The change requests could not be loaded. Use Refresh to try again.';
        }
        showError(error);
    }
}

/**
 * Fictitious transport for demo/tests. Answers the endpoints of AdmissionsAppointmentsController (#139) and the
 * free-slot search of CU-13 (#151).
 *
 * @param {string} [sessionRole]
 * @returns {Function}
 */
export function createDemoRequest(sessionRole = 'ADMISSIONS') {
    const slot = (start, end) => ({roomCode: 'RX-1', startsAt: start, endsAt: end});
    const appointments = [
        {id: 12, requestId: 101, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
            slot: slot('2026-12-09T09:00:00', '2026-12-09T09:15:00'), status: 'BOOKED', changeRequest: 'PENDING'},
        {id: 13, requestId: 102, patientId: 'DEMO-PATIENT-001', testTypeCode: 'US-ABDOMEN',
            slot: slot('2026-12-11T10:00:00', '2026-12-11T10:20:00'), status: 'CONFIRMED', changeRequest: null},
    ];
    const changes = [
        {id: 4, appointmentId: 12, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
            slot: appointments[0].slot, reason: 'Mornings only, please', status: 'PENDING',
            requestedAt: '2026-12-03T08:00:00Z', answer: null},
    ];
    const failure = (status, message) => Object.assign(new Error(message), {status});
    return async (path, {method = 'GET', body} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'DEMO-ADMISSIONS-01', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (sessionRole !== 'ADMISSIONS' && url.pathname.startsWith('/api/appointments')) {
            throw failure(403, 'You are not allowed to do this.');
        }
        if (url.pathname === SLOTS && method === 'GET') {
            const free = [];
            for (let day = url.searchParams.get('from'); day <= url.searchParams.get('to'); day = addDays(day, 1)) {
                for (const time of ['09:00', '09:15', '09:30']) {
                    const startsAt = `${day}T${time}:00`;
                    if (!appointments.some(a => a.status !== 'CANCELLED' && a.slot.startsAt === startsAt)) {
                        free.push(slot(startsAt, startsAt.replace(/:(\d{2}):00$/, (m, mm) =>
                            `:${String(Number(mm) + 15).padStart(2, '0')}:00`)));
                    }
                }
            }
            return free;
        }
        if (!url.pathname.startsWith(BASE)) throw failure(404, 'Not found.');
        const rest = url.pathname.slice(BASE.length);
        if (rest === '' && method === 'GET') {
            const id = url.searchParams.get('patientId');
            return structuredClone(appointments.filter(a => a.patientId === id && a.status !== 'CANCELLED'));
        }
        if (rest === '/change-requests' && method === 'GET') {
            return structuredClone(changes.filter(c => c.status === 'PENDING'));
        }
        let match = rest.match(/^\/change-requests\/(\d+)\/reject$/);
        if (match && method === 'POST') {
            const change = changes.find(c => c.id === Number(match[1]));
            if (!change) throw failure(404, 'Change request not found.');
            if (change.status !== 'PENDING') throw failure(400, 'This change request has already been resolved.');
            if (!body?.answer?.trim()) throw failure(400, 'Write the answer for the patient.');
            Object.assign(change, {status: 'REJECTED', answer: body.answer.trim()});
            appointments.find(a => a.id === change.appointmentId).changeRequest = 'REJECTED';
            return structuredClone(change);
        }
        const moveTo = (appointment, body) => {
            if (!body?.roomCode || !body?.startsAt) throw failure(400, 'A room and a start time are required');
            if (appointments.some(a => a !== appointment && a.status !== 'CANCELLED'
                && a.slot.startsAt === body.startsAt)) {
                throw failure(400, 'The slot is no longer free');
            }
            appointment.slot = slot(body.startsAt, body.endsAt ?? body.startsAt);
            appointment.status = 'BOOKED';
        };
        match = rest.match(/^\/change-requests\/(\d+)\/accept$/);
        if (match && method === 'POST') {
            const change = changes.find(c => c.id === Number(match[1]));
            if (!change) throw failure(404, 'Change request not found.');
            if (change.status !== 'PENDING') throw failure(400, 'This change request has already been resolved.');
            const appointment = appointments.find(a => a.id === change.appointmentId);
            moveTo(appointment, body);
            change.status = 'ACCEPTED';
            appointment.changeRequest = 'ACCEPTED';
            return structuredClone(appointment);
        }
        match = rest.match(/^\/(\d+)\/reschedule$/);
        if (match && method === 'POST') {
            const appointment = appointments.find(a => a.id === Number(match[1]));
            if (!appointment) throw failure(404, 'Appointment not found.');
            if (appointment.status === 'CANCELLED') throw failure(400, 'This appointment is cancelled.');
            moveTo(appointment, body);
            changes.filter(c => c.appointmentId === appointment.id && c.status === 'PENDING')
                .forEach(c => { c.status = 'CLOSED'; appointment.changeRequest = 'CLOSED'; });
            return structuredClone(appointment);
        }
        match = rest.match(/^\/(\d+)\/cancel$/);
        if (match && method === 'POST') {
            const appointment = appointments.find(a => a.id === Number(match[1]));
            if (!appointment) throw failure(404, 'Appointment not found.');
            if (appointment.status === 'CANCELLED') throw failure(400, 'This appointment is cancelled.');
            appointment.status = 'CANCELLED';
            changes.filter(c => c.appointmentId === appointment.id && c.status === 'PENDING')
                .forEach(c => { c.status = 'CLOSED'; appointment.changeRequest = 'CLOSED'; });
            return structuredClone(appointment);
        }
        throw failure(404, 'Not found.');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'admissions' || demo === 'patient') {
        startAgendaPage(document, createDemoRequest(demo === 'admissions' ? 'ADMISSIONS' : 'PATIENT'));
    } else {
        import('../js/api.js').then(api => startAgendaPage(document, api.request, {requireUser: api.requireUser}));
    }
}
