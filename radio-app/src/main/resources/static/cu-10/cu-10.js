const EXECUTIONS = '/api/executions';
const INCIDENT_TYPES = Object.freeze({TECHNICAL: 'Technical', CLINICAL: 'Clinical', PATIENT_ABSENT: 'Patient absent'});

// Provisional HTTP adapter until the CU-10-S endpoint and payload examples are available in #173.
export function createExecutionApi(request) {
    return {
        listScheduled: () => request(EXECUTIONS + '/scheduled'),
        findExecution: requestId => request(EXECUTIONS + '/by-request/' + encodeURIComponent(requestId)),
        recordExecution: (appointmentId, body) => request(
            EXECUTIONS + '/appointments/' + encodeURIComponent(appointmentId), {method: 'POST', body}),
        recordIncident: (executionId, body) => request(
            EXECUTIONS + '/' + encodeURIComponent(executionId) + '/incidents', {method: 'POST', body}),
    };
}

function hospitalTime(value) {
    return (value ?? '').replace('T', ' ');
}

export async function startExecutionPage(document, api, {
    requireUser, confirm = message => globalThis.confirm(message),
} = {}) {
    const field = name => document.getElementById('cu-10-' + name);
    const panel = field('panel');
    const status = field('status');
    const queue = field('queue');
    const record = field('record');
    const details = field('details');
    const incidentForm = field('incident');
    let scheduled = [];
    let execution;
    let busy = false;

    function announce(message, failed = false) {
        status.textContent = message;
        status.setAttribute('role', failed ? 'alert' : 'status');
    }

    function renderQueue(selected = '') {
        const option = (value, label) => {
            const node = document.createElement('option');
            node.value = value;
            node.textContent = label;
            return node;
        };
        queue.replaceChildren(option('', 'Choose a scheduled request'), ...scheduled.map(item =>
            option(String(item.requestId), '#' + item.requestId + ' · ' + item.testTypeCode + ' · ' + item.patientId)));
        queue.value = scheduled.some(item => String(item.requestId) === selected) ? selected : '';
    }

    function resetRecord() {
        record.reset();
        record.hidden = true;
        field('slot').textContent = '';
    }

    function renderExecution(value) {
        execution = value;
        details.hidden = !value;
        incidentForm.reset();
        field('summary').textContent = value
            ? '#' + value.requestId + ' · ' + hospitalTime(value.actualStart)
                + ' to ' + hospitalTime(value.actualEnd) + ' · ' + value.roomOrEquipment
            : '';
        field('notes').textContent = value?.observations ?? '';
        field('incidents').replaceChildren(...(value?.incidents ?? []).map(incident => {
            const item = document.createElement('li');
            item.textContent = (INCIDENT_TYPES[incident.type] ?? incident.type) + ' · '
                + hospitalTime(incident.occurredAt) + ' · ' + incident.description;
            return item;
        }));
    }

    async function run(task) {
        if (busy) return;
        busy = true;
        panel.disabled = true;
        try {
            await task();
        } catch (error) {
            if (error.status === 401 || error.status === 403) {
                panel.hidden = true;
                scheduled = [];
                renderQueue();
                resetRecord();
                renderExecution();
            }
            if (error.status !== 401) announce(error.message || 'The request could not be completed.', true);
        } finally {
            busy = false;
            panel.disabled = false;
        }
    }

    function selectRequest() {
        resetRecord();
        const selected = scheduled.find(item => String(item.requestId) === queue.value);
        if (!selected) return;
        renderExecution();
        field('slot').textContent = 'Scheduled: ' + hospitalTime(selected.slot.startsAt) + ' · ' + selected.slot.roomCode;
        field('room').value = selected.slot.roomCode;
        record.hidden = false;
    }

    async function refreshQueue() {
        scheduled = await api.listScheduled();
        renderQueue(queue.value);
        if (!queue.value) resetRecord();
        announce(scheduled.length ? '' : 'No scheduled requests.');
    }

    queue.addEventListener('change', selectRequest);
    field('refresh').addEventListener('click', () => run(refreshQueue));
    record.addEventListener('submit', event => {
        event.preventDefault();
        return run(async () => {
            const selected = scheduled.find(item => String(item.requestId) === queue.value);
            if (!selected) return;
            const actualStart = field('start').value;
            const actualEnd = field('end').value;
            const roomOrEquipment = field('room').value.trim();
            if (!actualStart || !actualEnd || actualEnd < actualStart || !roomOrEquipment) {
                announce('Enter a room or equipment and valid actual times.', true);
                return;
            }
            if (!confirm('Save the execution for request #' + selected.requestId + '?')) return;
            const saved = await api.recordExecution(selected.appointmentId, {
                actualStart, actualEnd, roomOrEquipment, observations: field('observations').value.trim(),
            });
            scheduled = scheduled.filter(item => item !== selected);
            renderQueue();
            resetRecord();
            renderExecution(saved);
            announce('Execution saved.');
        });
    });

    field('lookup').addEventListener('submit', event => {
        event.preventDefault();
        return run(async () => {
            const requestId = field('request-id').value.trim();
            if (!/^[1-9][0-9]*$/.test(requestId)) {
                announce('Enter a valid request ID.', true);
                return;
            }
            renderExecution();
            const found = await api.findExecution(requestId);
            queue.value = '';
            resetRecord();
            renderExecution(found);
            announce(found ? '' : 'No execution recorded for this request.');
        });
    });

    incidentForm.addEventListener('submit', event => {
        event.preventDefault();
        return run(async () => {
            if (!execution) return;
            const type = field('type').value;
            const occurredAt = field('incident-time').value;
            const description = field('description').value.trim();
            if (!Object.hasOwn(INCIDENT_TYPES, type) || !occurredAt || !description) {
                announce('Enter the incident type, time and description.', true);
                return;
            }
            const incident = await api.recordIncident(execution.id, {type, occurredAt, description});
            renderExecution({...execution, incidents: [...(execution.incidents ?? []), incident]});
            announce('Incident saved.');
        });
    });

    await run(async () => {
        await requireUser(['PHYSICIAN']);
        panel.hidden = false;
        await refreshQueue();
    });
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(({request, requireUser}) =>
        startExecutionPage(document, createExecutionApi(request), {requireUser}));
}
