import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-10/cu-10.js', import.meta.url), 'utf8');
const {startExecutionPage, createExecutionApi} = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const SCHEDULED = {requestId: 7, appointmentId: 18, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
    slot: {startsAt: '2026-12-05T09:00:00', roomCode: 'RX-1'}};
const SAVED = {id: 20, requestId: 7, actualStart: '2026-12-05T09:00', actualEnd: '2026-12-05T09:15',
    roomOrEquipment: 'RX-1', observations: 'Demo observation', incidents: []};

class Element {
    children = [];
    events = {};
    value = '';
    hidden = false;
    disabled = false;

    replaceChildren(...children) { this.children = children; }
    setAttribute(name, value) { this[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    reset() {}
}

async function setup(overrides = {}, requireUser = async () => {}, confirm = () => true) {
    const ids = ['panel', 'status', 'queue', 'refresh', 'record', 'slot', 'start', 'end', 'room', 'observations',
        'lookup', 'request-id', 'details', 'summary', 'notes', 'incidents', 'incident', 'type', 'incident-time',
        'description'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element()]));
    for (const id of ['panel', 'record', 'details']) elements[id].hidden = true;
    const calls = [];
    const responses = {
        listScheduled: () => [SCHEDULED],
        findExecution: () => SAVED,
        recordExecution: () => SAVED,
        recordIncident: (_, incident) => incident,
        ...overrides,
    };
    const api = Object.fromEntries(Object.entries(responses).map(([name, response]) => [name, async (...args) => {
        calls.push([name, ...args]);
        return response(...args);
    }]));
    await startExecutionPage({
        createElement: () => new Element(),
        getElementById: id => elements[id.replace('cu-10-', '')],
    }, api, {requireUser, confirm});
    return {
        elements,
        calls,
        select() {
            elements.queue.value = '7';
            elements.queue.events.change();
            elements.start.value = SAVED.actualStart;
            elements.end.value = SAVED.actualEnd;
            elements.observations.value = SAVED.observations;
        },
        submit(form) { return elements[form].events.submit({preventDefault() {}}); },
    };
}

test('scheduled requests show the appointment context and default room', async () => {
    const page = await setup();
    assert.equal(page.elements.panel.hidden, false);
    assert.deepEqual(page.calls, [['listScheduled']]);
    page.select();
    assert.equal(page.elements.record.hidden, false);
    assert.equal(page.elements.room.value, 'RX-1');
    assert.equal(page.elements.slot.textContent, 'Scheduled: 2026-12-05 09:00:00 · RX-1');
});

test('recording validates the time order, confirms and leaves the saved execution available for incidents', async () => {
    const page = await setup();
    page.select();
    page.elements.end.value = '2026-12-05T08:55';
    await page.submit('record');
    assert.deepEqual(page.calls, [['listScheduled']]);
    assert.equal(page.elements.status.role, 'alert');

    page.elements.end.value = SAVED.actualEnd;
    await page.submit('record');
    assert.deepEqual(page.calls.at(-1), ['recordExecution', 18, {
        actualStart: SAVED.actualStart, actualEnd: SAVED.actualEnd, roomOrEquipment: 'RX-1',
        observations: SAVED.observations,
    }]);
    assert.equal(page.elements.queue.children.length, 1);
    assert.equal(page.elements.record.hidden, true);
    assert.equal(page.elements.details.hidden, false);
});

test('declining confirmation does not send an execution write', async () => {
    const page = await setup({}, undefined, () => false);
    page.select();
    await page.submit('record');
    assert.deepEqual(page.calls, [['listScheduled']]);
});

test('a recorded execution can be reopened and an incident appended without resubmitting the execution', async () => {
    const page = await setup();
    page.elements['request-id'].value = '7';
    await page.submit('lookup');
    assert.equal(page.elements.details.hidden, false);
    assert.deepEqual(page.calls.at(-1), ['findExecution', '7']);

    page.elements.type.value = 'PATIENT_ABSENT';
    page.elements['incident-time'].value = '2026-12-05T09:10';
    page.elements.description.value = '  Demo incident  ';
    await page.submit('incident');

    assert.deepEqual(page.calls.at(-1), ['recordIncident', 20, {
        type: 'PATIENT_ABSENT', occurredAt: '2026-12-05T09:10', description: 'Demo incident',
    }]);
    assert.equal(page.elements.incidents.children[0].textContent, 'Patient absent · 2026-12-05 09:10 · Demo incident');
});

test('a denied role never loads the queue', async () => {
    const page = await setup({}, async roles => {
        assert.deepEqual(roles, ['PHYSICIAN']);
        throw Object.assign(new Error('Forbidden'), {status: 403});
    });
    assert.deepEqual(page.calls, []);
    assert.equal(page.elements.panel.hidden, true);
    assert.equal(page.elements.status.textContent, 'Forbidden');
});

test('a stale or ineligible appointment rejected by the server stays in the queue', async () => {
    const page = await setup({recordExecution: () => {
        throw Object.assign(new Error('The appointment is cancelled.'), {status: 400});
    }});
    page.select();
    await page.submit('record');
    assert.equal(page.elements.status.textContent, 'The appointment is cancelled.');
    assert.equal(page.elements.record.hidden, false);
    assert.equal(page.elements.queue.children.length, 2);
    assert.equal(page.elements.details.hidden, true);
});

test('a forbidden execution lookup keeps the physician queue and unfinished form', async () => {
    const page = await setup({findExecution: () => {
        throw Object.assign(new Error('This request belongs to another physician'), {status: 403});
    }});
    page.select();
    page.elements['request-id'].value = '42';
    await page.submit('lookup');

    assert.deepEqual(page.calls.at(-1), ['findExecution', '42']);
    assert.equal(page.elements.status.role, 'alert');
    assert.equal(page.elements.status.textContent, 'This request belongs to another physician');
    assert.equal(page.elements.panel.hidden, false);
    assert.equal(page.elements.queue.children.length, 2);
    assert.equal(page.elements.queue.value, String(SCHEDULED.requestId));
    assert.equal(page.elements.record.hidden, false);
    assert.equal(page.elements.observations.value, SAVED.observations);
    assert.equal(page.elements.details.hidden, true);
});

test('the transport maps all execution operations through the supplied request function', async () => {
    const calls = [];
    const api = createExecutionApi((...args) => calls.push(args));
    await api.listScheduled();
    await api.findExecution('7');
    await api.recordExecution(18, {actualStart: SAVED.actualStart});
    await api.recordIncident(20, {type: 'TECHNICAL'});
    assert.deepEqual(calls, [
        ['/api/executions/scheduled'],
        ['/api/executions/by-request/7'],
        ['/api/executions/appointments/18', {method: 'POST', body: {actualStart: SAVED.actualStart}}],
        ['/api/executions/20/incidents', {method: 'POST', body: {type: 'TECHNICAL'}}],
    ]);
});

test('rejects equal start and end times before submitting', async () => {
    const page = await setup();
    page.select();
    page.elements.end.value = SAVED.actualStart;
    await page.submit('record');
    assert.deepEqual(page.calls, [['listScheduled']]);
    assert.match(page.elements.status.textContent, /valid actual times/);
});
