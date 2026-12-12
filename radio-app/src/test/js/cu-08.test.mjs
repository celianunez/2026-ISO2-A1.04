import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-08/cu-08.js', import.meta.url), 'utf8');
const {startPhysicianRequestsPage, requestsPath, appointmentText} =
    await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const REQUESTS = '/api/appointments/physician/requests';
const TEST_TYPES = '/api/catalogue/test-types';
const PRIORITY_LEVELS = '/api/config/priority-levels';
const SLOTS = '/api/appointments/slots?testTypeCode=RX-THORAX&from=2026-12-15&to=2026-12-16';

const LEVELS = [{code: 'NORMAL', name: 'Normal', rank: 2}, {code: 'URGENT', name: 'Urgent', rank: 1}];
const TYPES = [{code: 'RX-THORAX', name: 'Chest X-ray'}];
const SCHEDULED = {
    request: {id: 42, patientId: 'CLM-0001', testTypeCode: 'RX-THORAX', priority: 'URGENT', status: 'SCHEDULED'},
    appointment: {roomCode: 'RX-1', startsAt: '2026-12-15T10:00:00', endsAt: '2026-12-15T10:10:00'},
};
const PENDING = {
    request: {id: 41, patientId: 'CLM-0002', testTypeCode: 'TC-HEAD', priority: 'NORMAL', status: 'PENDING_APPOINTMENT'},
    appointment: null,
};
const SLOT = {roomCode: 'RX-1', startsAt: '2026-12-15T11:00:00', endsAt: '2026-12-15T11:10:00'};

class Element {
    value = '';
    textContent = '';
    hidden = true;
    disabled = false;
    children = [];
    events = {};
    attributes = {};

    addEventListener(name, callback) { this.events[name] = callback; }
    setAttribute(name, value) { this.attributes[name] = value; }
    replaceChildren(...children) { this.children = children; }
}

const fail = (status, message) => Object.assign(new Error(message), {status});

/**
 * Starts the page with a server stub. `answers` maps a path to its answer (a value, or an Error to throw); every call
 * is recorded with its options, so a test can check that the page never sends a change.
 */
async function setup({role = 'PHYSICIAN', answers = {}} = {}) {
    const names = ['status', 'content', 'filters', 'filter-fields', 'patient', 'priority', 'state', 'table', 'rows',
        'agenda', 'agenda-fields', 'test-type', 'from', 'to', 'agenda-status', 'slots'];
    const fields = Object.fromEntries(names.map(name => [name, new Element()]));
    const document = {getElementById: id => fields[id.slice('cu-08-'.length)], createElement: () => new Element()};
    const server = {[TEST_TYPES]: TYPES, [PRIORITY_LEVELS]: LEVELS, [REQUESTS]: [SCHEDULED, PENDING], ...answers};
    const calls = [];
    await startPhysicianRequestsPage(document, {
        requireUser: async roles => {
            assert.deepEqual(roles, ['PHYSICIAN']);
            if (role instanceof Error) throw role;
            if (!roles.includes(role)) throw fail(403, 'You are not allowed to do this.');
        },
        request: async (path, init) => {
            calls.push([path, init]);
            if (!(path in server)) throw new Error('Unexpected request: ' + path);
            if (server[path] instanceof Error) throw server[path];
            return server[path];
        },
    });
    const filter = async ({patientId = '', priority = '', status = ''} = {}) => {
        fields.patient.value = patientId;
        fields.priority.value = priority;
        fields.state.value = status;
        await fields.filters.events.submit({preventDefault() {}});
    };
    const findSlots = async (first = '2026-12-15', last = '2026-12-16', type = 'RX-THORAX') => {
        fields['test-type'].value = type;
        fields.from.value = first;
        fields.to.value = last;
        await fields.agenda.events.submit({preventDefault() {}});
    };
    const cells = () => fields.rows.children.map(row => row.children.map(cell => cell.textContent));
    return {fields, calls, server, filter, findSlots, cells};
}

test('the menu shows My requests to physicians only', async () => {
    const menuSource = await readFile(new URL('../../main/resources/static/js/menu.js', import.meta.url), 'utf8');
    const {entriesFor} = await import('data:text/javascript;base64,' + Buffer.from(menuSource).toString('base64'));
    const path = 'cu-08/index.html';
    assert.deepEqual(entriesFor(['PHYSICIAN']).filter(entry => entry.path === path).map(entry => entry.label),
        ['My requests']);
    assert.equal(entriesFor(['PATIENT', 'ADMISSIONS', 'ADMINISTRATOR']).some(entry => entry.path === path), false);
    await readFile(new URL('../../main/resources/static/' + path, import.meta.url));
});

test('E2: a user without the physician role gets the alert, no call and no page', async () => {
    const {fields, calls} = await setup({role: 'ADMISSIONS'});
    assert.equal(fields.content.hidden, true);
    assert.equal(fields.status.attributes.role, 'alert');
    assert.equal(fields.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(calls, []);
});

test('E2: an expired session shows no alert while api.js goes to the login', async () => {
    const {fields, calls} = await setup({role: fail(401, 'Your session has ended.')});
    assert.equal(fields.content.hidden, true);
    assert.notEqual(fields.status.attributes.role, 'alert');
    assert.deepEqual(calls, []);
});

test('main flow: the requests in the server order with their status and the appointment of the scheduled ones',
    async () => {
        const {fields, calls, cells} = await setup();
        assert.equal(fields.content.hidden, false);
        assert.deepEqual(calls.map(([path]) => path), [TEST_TYPES, PRIORITY_LEVELS, REQUESTS]);
        assert.deepEqual(cells(), [
            ['#42', 'CLM-0001', 'Chest X-ray', 'Urgent', 'Scheduled', '2026-12-15 10:00 · RX-1'],
            ['#41', 'CLM-0002', 'TC-HEAD', 'Normal', 'Pending appointment', '—'],
        ]);
        assert.equal(fields.table.hidden, false);
        assert.equal(fields.status.textContent, '');
    });

test('the filters offer the configured priorities by rank and the five statuses', async () => {
    const {fields} = await setup();
    assert.deepEqual(fields.priority.children.map(item => item.value), ['', 'URGENT', 'NORMAL']);
    assert.deepEqual(fields.state.children.map(item => item.value),
        ['', 'PENDING_APPOINTMENT', 'SCHEDULED', 'PERFORMED', 'REPORTED', 'CANCELLED']);
    assert.deepEqual(fields['test-type'].children.map(item => item.value), ['', 'RX-THORAX']);
});

test('only the filters with a value are sent, the patient without spaces', async () => {
    assert.equal(requestsPath(), REQUESTS);
    assert.equal(requestsPath({patientId: '  ', priority: '', status: ''}), REQUESTS);
    const path = REQUESTS + '?patientId=CLM-0001&priority=URGENT&status=SCHEDULED';
    const {calls, filter, cells} = await setup({answers: {[path]: [SCHEDULED]}});
    await filter({patientId: ' CLM-0001 ', priority: 'URGENT', status: 'SCHEDULED'});
    assert.deepEqual(calls.at(-1), [path, undefined]);
    assert.equal(cells().length, 1);
});

test('A1: no request matches, and the page says so', async () => {
    const path = REQUESTS + '?status=CANCELLED';
    const {fields, filter} = await setup({answers: {[path]: []}});
    await filter({status: 'CANCELLED'});
    assert.equal(fields.table.hidden, true);
    assert.deepEqual(fields.rows.children, []);
    assert.equal(fields.status.textContent, 'No request matches the filters.');
    assert.equal(fields.status.attributes.role, 'status');
});

test('E1: a filter the server rejects shows its message, lists nothing and the page keeps working', async () => {
    const path = REQUESTS + '?priority=URGENT';
    const rejected = fail(400, 'The priority URGENT is not a configured level');
    const {fields, filter, cells} = await setup({answers: {[path]: rejected}});
    await filter({priority: 'URGENT'});
    assert.equal(fields.status.textContent, rejected.message);
    assert.equal(fields.status.attributes.role, 'alert');
    assert.deepEqual(cells(), []);
    assert.equal(fields.content.hidden, false);
    assert.equal(fields['filter-fields'].disabled, false);

    await filter();
    assert.equal(cells().length, 2);
});

test('E2: a 403 while filtering hides the page', async () => {
    const path = REQUESTS + '?status=SCHEDULED';
    const {fields, filter} = await setup({answers: {[path]: fail(403, 'You are not allowed to do this.')}});
    await filter({status: 'SCHEDULED'});
    assert.equal(fields.content.hidden, true);
    assert.deepEqual(fields.rows.children, []);
    assert.equal(fields.status.attributes.role, 'alert');
});

test('agenda: the free slots of the test type and period, read only', async () => {
    const {fields, calls, findSlots} = await setup({answers: {[SLOTS]: [SLOT]}});
    await findSlots();
    assert.deepEqual(calls.at(-1), [SLOTS, undefined]);
    assert.deepEqual(fields.slots.children.map(item => item.textContent), ['2026-12-15 11:00 – 11:10 · room RX-1']);
    assert.match(fields['agenda-status'].textContent, /1 free slot\. Booking is done by Admissions\./);
    assert.ok(calls.every(([, init]) => init === undefined), 'the page only reads');
});

test('A2: no free slots in the period, and the page asks for another one', async () => {
    const {fields, findSlots} = await setup({answers: {[SLOTS]: []}});
    await findSlots();
    assert.deepEqual(fields.slots.children, []);
    assert.equal(fields['agenda-status'].textContent, 'No free slots. Choose another period.');
    assert.equal(fields['agenda-fields'].disabled, false);
});

test('E1: a period whose last day is before the first is rejected without calling the server', async () => {
    const {fields, calls, findSlots} = await setup();
    const before = calls.length;
    await findSlots('2026-12-16', '2026-12-15');
    assert.equal(calls.length, before);
    assert.equal(fields['agenda-status'].attributes.role, 'alert');
    assert.match(fields['agenda-status'].textContent, /valid period/);

    await findSlots('2026-12-15', '2026-12-16', '');
    assert.equal(calls.length, before);
});

test('E1: a period the server rejects shows its message under the agenda', async () => {
    const rejected = fail(400, 'The period is outside the booking window');
    const {fields, findSlots} = await setup({answers: {[SLOTS]: rejected}});
    await findSlots();
    assert.equal(fields['agenda-status'].textContent, rejected.message);
    assert.equal(fields['agenda-status'].attributes.role, 'alert');
    assert.equal(fields.content.hidden, false);
});

test('appointmentText shows a dash when the request has no appointment', () => {
    assert.equal(appointmentText(null), '—');
    assert.equal(appointmentText(SCHEDULED.appointment), '2026-12-15 10:00 · RX-1');
});
