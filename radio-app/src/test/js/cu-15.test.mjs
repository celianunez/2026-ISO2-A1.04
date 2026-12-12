import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';
import {startWaitingListPage} from '../../main/resources/static/cu-15/cu-15.js';

const BASE = '/api/appointments/admissions/waiting-list';
const PRIORITIES = '/api/config/priority-levels';
const APPOINTMENTS = '/api/appointments';
const slot = {roomCode: 'MRI-01', startsAt: '2026-12-09T10:30:00', endsAt: '2026-12-09T11:00:00'};

class Element {
    children = [];
    handlers = {};
    value = '';
    textContent = '';
    hidden = true;
    disabled = true;

    addEventListener(event, handler) {
        this.handlers[event] = handler;
    }

    async fire(event) {
        await this.handlers[event]({preventDefault() {}});
    }

    append(...children) {
        this.children.push(...children);
    }

    replaceChildren(...children) {
        this.children = children;
    }

    setAttribute(name, value) {
        this[name] = value;
    }
}

function waiting(id, priority, waitingDays) {
    return {request: {id, patientId: 'DEMO-' + id, testTypeCode: 'MRI', priority}, waitingDays};
}

async function start({rows = [waiting(9, 'URGENT', 1), waiting(2, 'ROUTINE', 12)], deny = false,
    rejectBooking = false, priorityError = null} = {}) {
    const fields = new Map();
    const calls = [];
    let list = rows;
    let proposed = rows.length ? [{slot, testTypeCode: 'MRI', proposedRequest: rows[0].request}] : [];
    const field = name => {
        if (!fields.has(name)) fields.set(name, new Element());
        return fields.get(name);
    };
    const document = {getElementById: id => field(id.slice('waiting-'.length)), createElement: () => new Element()};
    const request = async (path, params) => {
        calls.push({path, params});
        if (path === BASE) return list;
        if (path === PRIORITIES) return [
            {code: 'URGENT', name: 'Urgent', rank: 1}, {code: 'ROUTINE', name: 'Routine', rank: 2},
        ];
        if (path === BASE + '/proposals') return proposed;
        if (path === BASE + '/2/priority') {
            if (priorityError) list = list.filter(item => item.request.id !== 2);
            if (priorityError) {
                throw Object.assign(new Error('Request is no longer pending.'), {status: priorityError});
            }
            list = [waiting(2, params.body.priority, 12), ...list.filter(item => item.request.id !== 2)];
            return list[0].request;
        }
        if (path === APPOINTMENTS) {
            proposed = [];
            if (rejectBooking) throw Object.assign(new Error('The slot is already taken.'), {status: 400});
            list = list.filter(item => item.request.id !== params.body.requestId);
            return {id: 20};
        }
        assert.fail('Unexpected path: ' + path);
    };
    await startWaitingListPage(document, {request, requireUser: async roles => {
        assert.deepEqual(roles, ['ADMISSIONS']);
        if (deny) throw Object.assign(new Error('Forbidden.'), {status: 403});
    }});
    return {field, calls};
}

function requestIds(field) {
    return field('rows').children.map(row => row.children[0].textContent);
}

test('displays the server order and waiting days, and shows the empty state when applicable', async () => {
    const {field} = await start();
    assert.deepEqual(requestIds(field), ['#9', '#2']);
    assert.equal(field('rows').children[1].children[4].textContent, '12');
    const empty = await start({rows: []});
    assert.equal(empty.field('empty').hidden, false);
    assert.equal(empty.field('no-proposals').hidden, false);
});

test('rejects whitespace justification, then saves the justified priority and reloads the order', async () => {
    const {field, calls} = await start();
    field('request').value = '2';
    field('priority').value = 'URGENT';
    field('justification').value = '  ';
    await field('priority-form').fire('submit');
    assert.equal(calls.length, 3);
    assert.equal(field('status').role, 'alert');

    field('justification').value = ' Clinical reassessment ';
    await field('priority-form').fire('submit');
    assert.deepEqual(calls[3], {path: BASE + '/2/priority', params: {
        method: 'PUT', body: {priority: 'URGENT', justification: 'Clinical reassessment'},
    }});
    assert.deepEqual(requestIds(field), ['#2', '#9']);
    assert.equal(field('status').textContent, 'Priority updated.');
});

test('refreshes after a priority update is rejected because the request is no longer pending', async () => {
    const {field, calls} = await start({priorityError: 400});
    field('request').value = '2';
    field('priority').value = 'URGENT';
    field('justification').value = 'Clinical reassessment';
    await field('priority-form').fire('submit');
    assert.equal(field('status').textContent, 'Request is no longer pending.');
    assert.equal(field('justification').value, 'Clinical reassessment');
    assert.deepEqual(requestIds(field), ['#9']);
    assert.equal(field('request').value, '');
    assert.equal(calls.filter(({params}) => params?.method === 'PUT').length, 1);
});

test('refreshes after a conflicting priority update without retrying the write', async () => {
    const {field, calls} = await start({priorityError: 409});
    field('request').value = '2';
    field('priority').value = 'URGENT';
    field('justification').value = 'Clinical reassessment';

    await field('priority-form').fire('submit');

    assert.deepEqual(requestIds(field), ['#9']);
    assert.equal(field('request').value, '');
    assert.equal(field('justification').value, 'Clinical reassessment');
    assert.match(field('status').textContent, /request has changed/);
    assert.equal(field('status').role, 'alert');
    assert.equal(calls.filter(({params}) => params?.method === 'PUT').length, 1);
});

test('discards a suggestion in the page and allows refresh to return it', async () => {
    const {field, calls} = await start();
    await field('proposals').children[0].children[1].fire('click');
    assert.equal(field('no-proposals').hidden, false);
    assert.equal(calls.length, 3);
    await field('refresh').fire('click');
    assert.equal(field('proposals').children.length, 1);
});

test('books the proposed request using CU-13 and refreshes the waiting list', async () => {
    const {field, calls} = await start();
    await field('proposals').children[0].children[0].fire('click');
    assert.deepEqual(calls[3], {path: APPOINTMENTS, params: {method: 'POST', body: {
        requestId: 9, roomCode: slot.roomCode, startsAt: slot.startsAt,
    }}});
    assert.deepEqual(requestIds(field), ['#2']);
    assert.equal(field('status').textContent, 'Appointment booked.');
});

test('refreshes suggestions and reports a slot that was taken before booking', async () => {
    const {field} = await start({rejectBooking: true});
    await field('proposals').children[0].children[0].fire('click');
    assert.equal(field('no-proposals').hidden, false);
    assert.equal(field('status').textContent, 'The slot is already taken.');
    assert.deepEqual(requestIds(field), ['#9', '#2']);
});

test('a forbidden user sees the error without fetching clinical data', async () => {
    const {field, calls} = await start({deny: true});
    assert.deepEqual(calls, []);
    assert.equal(field('controls').hidden, true);
    assert.equal(field('status').role, 'alert');
});

test('links the waiting list from the Admissions menu only', async () => {
    const menuSource = await readFile(new URL('../../main/resources/static/js/menu.js', import.meta.url), 'utf8');
    const {entriesFor} = await import('data:text/javascript;base64,' + Buffer.from(menuSource).toString('base64'));
    const path = 'cu-15/index.html';
    const visible = roles => entriesFor(roles).filter(entry => entry.path === path);
    assert.deepEqual(visible(['ADMISSIONS']).map(entry => entry.label), ['Waiting list']);
    assert.deepEqual(visible(['PATIENT', 'PHYSICIAN', 'ADMINISTRATOR']), []);
});
