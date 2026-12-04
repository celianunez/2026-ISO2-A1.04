const APPOINTMENTS = '/api/appointments';
const ACTIONS = Object.freeze({
    confirm: 'Confirm attendance',
    cancel: 'Cancel appointment',
    'request-change': 'Request a change',
});

function element(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function appointmentDetails(appointment) {
    const [day, time] = appointment.slot.startsAt.split('T');
    return [appointment.testTypeCode, day, time.slice(0, 5), appointment.slot.roomCode].join(' · ');
}

export async function startAppointmentsPage(document, request, options = {}) {
    const requireUser = options.requireUser ?? (async () => {
        const session = await request('/api/auth/me');
        if (!session.roles.includes('PATIENT')) throw error(403, 'You are not allowed to do this.');
    });
    const byId = id => document.getElementById('cu-01-' + id);
    const status = byId('status');
    const content = byId('content');
    const list = byId('list');
    const form = byId('confirmation');
    const actionHeading = byId('action');
    const reason = byId('reason');
    const reasonLabel = byId('reason-label');
    const submit = byId('submit');
    let appointments = [];
    let selection;
    let busy = false;

    function announce(message, failed = false) {
        status.textContent = message;
        status.setAttribute('role', failed ? 'alert' : 'status');
    }

    function closeConfirmation() {
        selection = undefined;
        reason.value = '';
        form.hidden = true;
    }

    function showFailure(failure) {
        if (failure.status === 401 || failure.status === 403) {
            appointments = [];
            list.replaceChildren();
            closeConfirmation();
            content.hidden = true;
        }
        if (failure.status !== 401) {
            announce(failure.message || 'The request could not be completed.', true);
        }
    }

    function choose(appointment, action, trigger) {
        if (busy) return;
        selection = {appointment, action, trigger};
        actionHeading.textContent = ACTIONS[action] + ' — ' + appointmentDetails(appointment);
        reason.hidden = action === 'confirm';
        reasonLabel.hidden = reason.hidden;
        reasonLabel.textContent = action === 'cancel' ? 'Reason (optional)' : 'Reason or preferred dates (optional)';
        reason.value = '';
        submit.textContent = ACTIONS[action];
        form.hidden = false;
        actionHeading.focus();
    }

    function render() {
        list.replaceChildren();
        for (const appointment of appointments) {
            const item = element(document, 'li');
            item.append(element(document, 'p', appointmentDetails(appointment)),
                element(document, 'p', 'Status: ' + appointment.status));
            if (appointment.changeRequest) {
                item.append(element(document, 'p', 'Change request: ' + appointment.changeRequest));
            }
            const available = Object.keys(ACTIONS).filter(action =>
                !(action === 'confirm' && appointment.status === 'CONFIRMED')
                && !(action === 'request-change' && appointment.changeRequest === 'PENDING'));
            for (const action of available) {
                const button = element(document, 'button', ACTIONS[action]);
                button.type = 'button';
                button.addEventListener('click', () => choose(appointment, action, button));
                item.append(button);
            }
            list.append(item);
        }
    }

    byId('back').addEventListener('click', () => {
        if (busy || !selection) return;
        const {trigger} = selection;
        closeConfirmation();
        trigger.focus();
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (busy || !selection) return;
        const {appointment, action} = selection;
        busy = true;
        submit.disabled = true;
        try {
            const input = action === 'confirm' ? undefined : {reason: reason.value.trim()};
            const updated = await request(APPOINTMENTS + '/' + encodeURIComponent(appointment.id) + '/' + action,
                {method: 'POST', body: input});
            if (action === 'cancel') {
                appointments = appointments.filter(item => item.id !== appointment.id);
            } else {
                const next = action === 'request-change' ? {...appointment, changeRequest: updated.status} : updated;
                appointments = appointments.map(item => item.id === appointment.id ? next : item);
            }
            closeConfirmation();
            render();
            announce(appointments.length ? 'Appointment updated.' : 'Appointment updated. No upcoming appointments.');
            byId('title').focus();
        } catch (failure) {
            showFailure(failure);
        } finally {
            busy = false;
            submit.disabled = false;
        }
    });

    try {
        await requireUser(['PATIENT']);
        appointments = await request(APPOINTMENTS + '/mine');
        render();
        content.hidden = false;
        announce(appointments.length ? '' : 'No upcoming appointments.');
    } catch (failure) {
        showFailure(failure);
    }
}

function error(status, message) {
    return Object.assign(new Error(message), {status});
}

// Fictitious data only. This stub implements the proposed HTTP adapter, never a production permission check.
export function createDemoRequest(role = 'PATIENT', now = '2026-12-03T09:00:00') {
    const patientId = 'DEMO-PATIENT-001';
    const appointments = new Map([
        [1, {id: 1, patientId, testTypeCode: 'RX-THORAX', status: 'BOOKED', changeRequest: null,
            slot: {roomCode: 'RX-1', startsAt: '2030-12-03T10:00:00', endsAt: '2030-12-03T10:10:00'}}],
        [2, {id: 2, patientId: 'DEMO-PATIENT-002', testTypeCode: 'RX-THORAX', status: 'BOOKED',
            changeRequest: null, slot: {roomCode: 'RX-1', startsAt: '2030-12-03T11:00:00', endsAt: '2030-12-03T11:10:00'}}],
        [3, {id: 3, patientId, testTypeCode: 'RX-THORAX', status: 'BOOKED', changeRequest: null,
            slot: {roomCode: 'RX-1', startsAt: '2026-12-02T10:00:00', endsAt: '2026-12-02T10:10:00'}}],
    ]);

    return async (path, {method = 'GET', body} = {}) => {
        if (path === '/api/auth/me' && method === 'GET') return {id: patientId, roles: [role]};
        if (role !== 'PATIENT') throw error(403, 'You are not allowed to do this.');
        if (path === APPOINTMENTS + '/mine' && method === 'GET') {
            return [...appointments.values()].filter(item => item.patientId === patientId
                && item.status !== 'CANCELLED' && item.slot.startsAt > now)
                .map(item => structuredClone(item));
        }
        const action = /^\/api\/appointments\/(\d+)\/(confirm|cancel|request-change)$/.exec(path);
        if (!action || method !== 'POST') throw error(404, 'Appointment action not found.');
        const appointment = appointments.get(Number(action[1]));
        if (!appointment) throw error(404, 'Appointment not found.');
        if (appointment.patientId !== patientId) throw error(403, 'This appointment belongs to another patient.');
        if (appointment.slot.startsAt <= now) throw error(400, 'This appointment has already started.');
        if (appointment.status === 'CANCELLED') throw error(400, 'This appointment is cancelled.');
        if (action[2] === 'confirm') appointment.status = 'CONFIRMED';
        if (action[2] === 'cancel') {
            appointment.status = 'CANCELLED';
            if (appointment.changeRequest === 'PENDING') appointment.changeRequest = 'CLOSED';
        }
        if (action[2] === 'request-change') {
            if (appointment.changeRequest === 'PENDING') throw error(400, 'A change request is already pending.');
            appointment.changeRequest = 'PENDING';
            return {appointmentId: appointment.id, status: 'PENDING', reason: body?.reason || null};
        }
        return structuredClone(appointment);
    };
}

if (typeof document !== 'undefined') {
    const mode = new URLSearchParams(window.location.search).get('demo');
    if (mode === 'patient' || mode === 'physician') {
        startAppointmentsPage(document, createDemoRequest(mode === 'patient' ? 'PATIENT' : 'PHYSICIAN'));
    } else {
        import('../js/api.js').then(api =>
            startAppointmentsPage(document, api.request, {requireUser: api.requireUser}));
    }
}
