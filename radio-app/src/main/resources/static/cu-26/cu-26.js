/**
 * Client of CU-26 - Reschedule and cancel appointments and resolve change requests (admissions).
 *
 * Admissions sees the pending change requests and rejects them with an answer for the patient (A3), and looks up the
 * appointments of a patient to cancel one with a reason (A1). Rescheduling and accepting a change come with the
 * booking rules of CU-13. Every call goes through ../js/api.js; the server checks the role and every rule again.
 */

const BASE = '/api/appointments/admissions';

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

function slotText(slot) {
    return slot ? `${formatStart(slot.startsAt)} · room ${slot.roomCode}` : '';
}

/** A labelled text field and a button, inside the item. */
function actionBox(document, id, label, buttonText, multiline) {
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
    box.append(caption, field, button);
    return {box, field, button};
}

/**
 * Starts the agenda page of admissions.
 *
 * @param {Document} document
 * @param {Function} request transport from ../js/api.js or a demo/test stub
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate; default uses request
 * @param {Function} [options.confirm] asks before cancelling; default window.confirm
 * @returns {Promise<void>}
 */
export async function startAgendaPage(document, request, options = {}) {
    const {
        requireUser = roles => requireRoles(request, roles),
        confirm = message => globalThis.confirm(message),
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
    let busy = false;
    let searchedPatient = '';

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
            + new Date(change.requestedAt).toLocaleString());
        meta.className = 'meta';
        header.append(title, meta);
        const reason = make(document, 'p', change.reason ? 'Reason: ' + change.reason : 'No reason given.');
        reason.className = 'text';
        const {box, field, button} = actionBox(document, `cu-26-answer-${change.id}`, 'Answer for the patient',
            'Reject', true);
        button.addEventListener('click', () => run(() => reject(change, field)));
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
        const {box, field, button} = actionBox(document, `cu-26-reason-${appointment.id}`,
            'Reason for the patient (optional)', 'Cancel appointment', false);
        button.addEventListener('click', () => run(() => cancel(appointment, field)));
        item.append(header, box);
        return item;
    }

    async function loadChanges() {
        const data = await request(BASE + '/change-requests');
        const list = Array.isArray(data) ? data : [];
        changeList.replaceChildren(...list.map(renderChange));
        changesSummary.textContent = list.length
            ? list.length + (list.length === 1 ? ' pending change request.' : ' pending change requests.')
            : 'There are no pending change requests.';
    }

    async function loadAppointments(patientId) {
        const data = await request(BASE + '?patientId=' + encodeURIComponent(patientId));
        const list = Array.isArray(data) ? data : [];
        searchedPatient = patientId;
        appointmentList.replaceChildren(...list.map(renderAppointment));
        appointmentsSummary.textContent = list.length
            ? `${list.length} upcoming ${list.length === 1 ? 'appointment' : 'appointments'} of ${patientId}.`
            : `${patientId} has no upcoming appointments.`;
    }

    async function reject(change, field) {
        const answer = field.value.trim();
        if (!answer) {
            show('Write the answer for the patient before rejecting.', true);
            return;
        }
        await request(`${BASE}/change-requests/${change.id}/reject`, {method: 'POST', body: {answer}});
        await loadChanges();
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
        await loadChanges();
        admissions.hidden = false;
        show('');
    } catch (error) {
        showError(error);
    }
}

/**
 * Fictitious transport for demo/tests. Answers the four endpoints as AdmissionsAppointmentsController does (#139).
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
        if (!url.pathname.startsWith(BASE)) throw failure(404, 'Not found.');
        if (sessionRole !== 'ADMISSIONS') throw failure(403, 'You are not allowed to do this.');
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
