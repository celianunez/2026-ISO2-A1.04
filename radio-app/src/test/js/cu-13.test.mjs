import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-13/cu-13.js', import.meta.url), 'utf8');
const {startSchedulingPage} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const PENDING = '/api/requests/pending';
const APPOINTMENTS = '/api/appointments';
const SEARCH = APPOINTMENTS + '/slots?testTypeCode=RX-THORAX&from=2026-12-07&to=2026-12-08';
const REQUEST = {id: 42, testTypeCode: 'RX-THORAX', priority: 'URGENT'};
const SLOT = {roomCode: 'RX-1', startsAt: '2026-12-07T10:00:00', endsAt: '2026-12-07T10:10:00'};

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

async function setup({forbidden = false, pending = [REQUEST], slots = [SLOT], failure = null,
    booked = {id: 61, slot: SLOT}, authFailure, searchFailure} = {}) {
    const names = ['form', 'fields', 'request', 'from', 'to', 'search', 'status', 'results', 'slot', 'confirm', 'cancel'];
    const fields = Object.fromEntries(names.map(name => [name, new Element()]));
    const document = {getElementById: id => fields[id.slice('booking-'.length)], createElement: () => new Element()};
    const calls = [];
    await startSchedulingPage(document, {
        requireUser: async roles => {
            assert.deepEqual(roles, ['ADMISSIONS']);
            if (authFailure) throw authFailure;
            if (forbidden) throw Object.assign(new Error('You are not allowed.'), {status: 403});
        },
        request: async (path, init) => {
            calls.push([path, init]);
            switch (path) {
                case PENDING: return pending;
                case SEARCH:
                    if (searchFailure) throw searchFailure;
                    return slots;
                case APPOINTMENTS:
                    if (failure) throw failure;
                    return booked;
                default: throw new Error('Unexpected request: ' + path);
            }
        },
    });
    const search = async (lastDay = '2026-12-08') => {
        fields.request.value = '42';
        fields.from.value = '2026-12-07';
        fields.to.value = lastDay;
        await fields.form.events.submit({preventDefault() {}});
    };
    const selectSlot = () => {
        fields.slot.value = '0';
        fields.slot.events.change();
    };
    return {fields, calls, search, selectSlot};
}

test('the admissions menu links to the booking page and hides it from other roles', async () => {
    const menuSource = await readFile(new URL('../../main/resources/static/js/menu.js', import.meta.url), 'utf8');
    const {entriesFor} = await import('data:text/javascript;base64,' + Buffer.from(menuSource).toString('base64'));
    const bookingPath = 'cu-13/index.html';
    const admissionsEntries = entriesFor(['ADMISSIONS']).filter(entry => entry.path === bookingPath);
    assert.deepEqual(admissionsEntries.map(entry => entry.label), ['Assign appointments']);
    assert.equal(entriesFor(['PATIENT', 'PHYSICIAN', 'ADMINISTRATOR']).some(entry => entry.path === bookingPath), false);
    await readFile(new URL('../../main/resources/static/' + bookingPath, import.meta.url));
});

test('a forbidden user does not fetch the queue or see the form', async () => {
    const {fields, calls} = await setup({forbidden: true});
    assert.equal(fields.form.hidden, true);
    assert.equal(fields.status.attributes.role, 'alert');
    assert.deepEqual(calls, []);
});

test('pending requests are shown in the server order', async () => {
    const {fields} = await setup({pending: [REQUEST, {...REQUEST, id: 34, priority: 'NORMAL'}]});
    assert.equal(fields.form.hidden, false);
    assert.deepEqual(fields.request.children.map(item => item.value), ['', '42', '34']);
});

test('booking sends the selected request and slot, then removes the request from the queue', async () => {
    const {fields, calls, search, selectSlot} = await setup();
    await search();
    assert.equal(fields.results.hidden, false);
    selectSlot();
    await fields.confirm.events.click();
    assert.deepEqual(calls, [[PENDING, undefined], [SEARCH, undefined], [APPOINTMENTS, {method: 'POST', body: {
        requestId: 42, roomCode: 'RX-1', startsAt: SLOT.startsAt,
    }}]]);
    assert.match(fields.status.textContent, /Appointment #61 booked/);
    assert.deepEqual(fields.request.children.map(item => item.value), ['']);
});

test('a successful booking without a returned slot still confirms the selected slot', async () => {
    const {fields, calls, search, selectSlot} = await setup({booked: {id: 61}});
    await search();
    selectSlot();
    await fields.confirm.events.click();

    assert.equal(fields.status.textContent, 'Appointment #61 booked for 2026-12-07 10:00 in room RX-1.');
    assert.equal(fields.status.attributes.role, 'status');
    assert.deepEqual(fields.request.children.map(item => item.value), ['']);
    assert.equal(fields.results.hidden, true);
    assert.deepEqual(calls.map(([path]) => path), [PENDING, SEARCH, APPOINTMENTS]);
});

test('an expired session shows no alert while the API redirects to login', async t => {
    const expired = Object.assign(new Error('Your session has ended.'), {status: 401});

    await t.test('when opening the page', async () => {
        const {fields, calls} = await setup({authFailure: expired});
        assert.equal(fields.form.hidden, true);
        assert.equal(fields.status.textContent, '');
        assert.deepEqual(calls, []);
    });

    await t.test('when searching for slots', async () => {
        const {fields, search} = await setup({searchFailure: expired});
        await search();
        assert.equal(fields.status.attributes.role, 'status');
        assert.equal(fields.fields.disabled, false);
    });

    await t.test('when confirming a booking', async () => {
        const {fields, calls, search, selectSlot} = await setup({failure: expired});
        await search();
        selectSlot();
        await fields.confirm.events.click();
        assert.equal(fields.status.attributes.role, 'status');
        assert.equal(fields.fields.disabled, false);
        assert.deepEqual(calls.map(([path]) => path), [PENDING, SEARCH, APPOINTMENTS]);
    });
});

test('an occupied slot displays the rejection and reloads the queue and slots', async () => {
    const failure = Object.assign(new Error('The slot is no longer free'), {status: 400});
    const {fields, calls, search, selectSlot} = await setup({failure});
    await search();
    selectSlot();
    await fields.confirm.events.click();
    assert.equal(fields.status.textContent, failure.message);
    assert.equal(fields.status.attributes.role, 'alert');
    assert.deepEqual(calls.slice(-2), [[PENDING, undefined], [SEARCH, undefined]]);
    assert.equal(fields.confirm.disabled, true);
});

test('no free slots offers another period', async () => {
    const {fields, search} = await setup({slots: []});
    await search();
    assert.match(fields.status.textContent, /Choose another period/);
    assert.equal(fields.results.hidden, true);
});

test('a reversed period is rejected before the search', async () => {
    const {fields, calls, search} = await setup();
    await search('2026-12-06');
    assert.match(fields.status.textContent, /valid date range/);
    assert.deepEqual(calls, [[PENDING, undefined]]);
});

test('cancelling the selection sends no booking', async () => {
    const {fields, calls, search, selectSlot} = await setup();
    await search();
    selectSlot();
    fields.cancel.events.click();
    await fields.confirm.events.click();
    assert.equal(fields.results.hidden, true);
    assert.deepEqual(calls, [[PENDING, undefined], [SEARCH, undefined]]);
});
