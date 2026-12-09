/**
 * CU-14 client (test cases C1–C8 of #202): the daily worklist page against a stub of the server, with a minimal DOM.
 */
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-14/cu-14.js', import.meta.url), 'utf8',
);
const { createDemoRequest, formatTime, startWorklistPage } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-14-status': 'p',
    'cu-14-admissions': 'section',
    'cu-14-filters': 'form',
    'cu-14-date': 'input',
    'cu-14-room': 'select',
    'cu-14-professional': 'input',
    'cu-14-show': 'button',
    'cu-14-refresh': 'button',
    'cu-14-summary': 'p',
    'cu-14-list': 'div',
    'cu-14-reassign': 'section',
    'cu-14-reassign-title': 'h2',
    'cu-14-reassign-form': 'form',
    'cu-14-target-room': 'select',
    'cu-14-target-professional': 'input',
    'cu-14-reassign-cancel': 'button',
};

const DAY = '2026-12-09';
const BASE = '/api/worklists/daily';
const CATALOGUE = '/api/catalogue/test-types';

const types = [
    {code: 'RX-THORAX', name: 'Chest X-ray', room: 'RX-1', durationMinutes: 15},
    {code: 'US-ABDOMEN', name: 'Abdominal ultrasound', room: 'US-1', durationMinutes: 20},
    {code: 'CT-HEAD', name: 'Head CT', room: 'CT-1', durationMinutes: 20},
];
const typesWithRx2 = types.map(type => type.code === 'RX-THORAX' ? {...type, room: 'RX-2'} : type);

const ENTRY_A = {
    appointment: {id: 12, requestId: 101, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
        slot: {roomCode: 'RX-1', startsAt: `${DAY}T10:00:00`, endsAt: `${DAY}T10:15:00`},
        bookedAt: '2026-12-01T08:00:00Z', status: 'BOOKED', changeRequest: null},
    professionalId: 'DEMO-PROFESSIONAL-01',
};
const ENTRY_B = {
    appointment: {id: 13, requestId: 102, patientId: 'DEMO-PATIENT-002', testTypeCode: 'RX-THORAX',
        slot: {roomCode: 'RX-1', startsAt: `${DAY}T09:00:00`, endsAt: `${DAY}T09:15:00`},
        bookedAt: '2026-12-01T08:05:00Z', status: 'CONFIRMED', changeRequest: null},
    professionalId: null,
};
const ENTRY_C = {
    appointment: {id: 14, requestId: 103, patientId: 'DEMO-PATIENT-003', testTypeCode: 'US-ABDOMEN',
        slot: {roomCode: 'US-1', startsAt: `${DAY}T09:30:00`, endsAt: `${DAY}T09:50:00`},
        bookedAt: '2026-12-01T08:10:00Z', status: 'CANCELLED', changeRequest: null},
    professionalId: null,
};
const ENTRY_D = {
    appointment: {id: 15, requestId: 104, patientId: 'DEMO-PATIENT-004', testTypeCode: 'RX-THORAX',
        slot: {roomCode: 'RX-1', startsAt: `${DAY}T08:30:00`, endsAt: `${DAY}T08:45:00`},
        bookedAt: '2026-12-01T08:15:00Z', status: 'BOOKED', changeRequest: null},
    professionalId: null,
};

class Element {
    children = [];
    events = {};
    attributes = {};
    textContent = '';
    hidden = false;
    disabled = false;
    className = '';
    value = '';

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    set innerHTML(value) { throw new Error('innerHTML must not be used'); }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    el['cu-14-admissions'].hidden = true;
    el['cu-14-reassign'].hidden = true;
    const document = {createElement: tag => new Element(tag), getElementById: id => el[id]};
    const rooms = () => el['cu-14-list'].children;
    const groups = roomSection => roomSection.children.filter(child => child.className === 'professional-group');
    const rows = () => rooms().flatMap(roomSection => groups(roomSection).flatMap(group =>
        group.children[1].children[0].children[1].children));
    const entries = () => rows().map(item => ({
        time: item.children[0].textContent,
        test: item.children[1].textContent,
        patient: item.children[2].textContent,
        status: item.children[3].children[0].textContent,
        reassign: item.children[4].children[0],
    }));
    const headings = () => rooms().map(roomSection => ({
        room: roomSection.children[0].textContent,
        professionals: groups(roomSection).map(group => group.children[0].textContent),
    }));
    const show = async () => el['cu-14-filters'].events.submit({preventDefault() {}});
    return {document, el, entries, headings, show};
}

/** An admissions session; `routes` answers by "METHOD path" and every call is recorded. */
function server(routes, user = {id: 'DEMO-ADMISSIONS-01', displayName: 'Demo admissions', roles: ['ADMISSIONS']}) {
    const calls = [];
    const request = async (path, {method = 'GET', body} = {}) => {
        calls.push({method, path, body});
        if (path === '/api/auth/me') return user;
        const answer = routes[`${method} ${path}`];
        if (answer === undefined) throw Object.assign(new Error('Not found.'), {status: 404});
        return structuredClone(typeof answer === 'function' ? answer(body) : answer);
    };
    const posts = () => calls.filter(call => call.method === 'POST');
    return {request, calls, posts};
}

test('C1 · the day is grouped by room and professional, in time order, with statuses', async () => {
    const page = fixture();
    const api = server({
        [`GET ${CATALOGUE}`]: types,
        [`GET ${BASE}?date=${DAY}`]: [ENTRY_A, ENTRY_C, ENTRY_B, ENTRY_D],
    });
    await startWorklistPage(page.document, api.request, {today: DAY});

    assert.equal(page.el['cu-14-admissions'].hidden, false);
    assert.equal(page.el['cu-14-date'].value, DAY);
    assert.deepEqual(page.el['cu-14-room'].children.map(option => option.value), ['', 'CT-1', 'RX-1', 'US-1']);
    assert.deepEqual(page.headings(), [
        {room: 'Room RX-1', professionals: ['DEMO-PROFESSIONAL-01', 'Unassigned professional']},
        {room: 'Room US-1', professionals: ['Unassigned professional']},
    ]);
    assert.deepEqual(page.entries().map(entry => `${entry.time} ${entry.test} ${entry.status}`), [
        '10:00 RX-THORAX Booked',
        '08:30 RX-THORAX Booked',
        '09:00 RX-THORAX Confirmed',
        '09:30 US-ABDOMEN Cancelled',
    ]);
    assert.equal(page.el['cu-14-summary'].textContent, '4 appointments on 2026-12-09.');
    assert.equal(formatTime('2026-12-09T09:30:00'), '09:30');
});

test('C2 · A1: a day without appointments shows an informative message and no groups', async () => {
    const page = fixture();
    const api = server({[`GET ${CATALOGUE}`]: types, [`GET ${BASE}?date=${DAY}`]: []});
    await startWorklistPage(page.document, api.request, {today: DAY});

    assert.deepEqual(page.entries(), []);
    assert.equal(page.el['cu-14-list'].children.length, 0);
    assert.equal(page.el['cu-14-summary'].textContent, 'There are no appointments on 2026-12-09 for this filter.');
    assert.equal(page.el['cu-14-status'].textContent, '');
});

test('C3 · A2: Refresh shows an appointment cancelled since the list was loaded', async () => {
    const page = fixture();
    const entries = [ENTRY_A];
    const api = server({[`GET ${CATALOGUE}`]: types, [`GET ${BASE}?date=${DAY}`]: () => entries});
    await startWorklistPage(page.document, api.request, {today: DAY});
    assert.equal(page.entries()[0].status, 'Booked');

    entries[0] = {...ENTRY_A, appointment: {...ENTRY_A.appointment, status: 'CANCELLED'}};
    await page.el['cu-14-refresh'].events.click();

    assert.equal(page.entries()[0].status, 'Cancelled');
    assert.equal(page.el['cu-14-summary'].textContent, '1 appointment on 2026-12-09.');
});

test('C4 · a confirmed reassignment sends the new room and reloads the day', async () => {
    const page = fixture();
    const entries = [ENTRY_A];
    const questions = [];
    const api = server({
        [`GET ${CATALOGUE}`]: typesWithRx2,
        [`GET ${BASE}?date=${DAY}`]: () => entries,
        [`POST /api/worklists/12/reassign`]: body => {
            entries[0] = {...ENTRY_A,
                appointment: {...ENTRY_A.appointment, slot: {...ENTRY_A.appointment.slot, roomCode: body.roomCode}}};
            return entries[0];
        },
    });
    const confirm = question => questions.push(question) > 0;
    await startWorklistPage(page.document, api.request, {today: DAY, confirm});

    page.entries()[0].reassign.events.click();
    assert.equal(page.el['cu-14-reassign'].hidden, false);
    assert.equal(page.el['cu-14-reassign-title'].textContent,
        'Reassign RX-THORAX of patient DEMO-PATIENT-001 (10:00, room RX-1)');
    assert.deepEqual(page.el['cu-14-target-room'].children.map(item => item.value), ['RX-1', 'RX-2']);
    page.el['cu-14-target-professional'].value = 'DEMO-PROFESSIONAL-01';
    page.el['cu-14-target-room'].value = 'RX-2';
    await page.el['cu-14-reassign-form'].events.submit({preventDefault() {}});

    assert.deepEqual(questions,
        ['Reassign RX-THORAX of patient DEMO-PATIENT-001 to room RX-2?']);
    assert.deepEqual(api.posts(),
        [{method: 'POST', path: '/api/worklists/12/reassign', body: {roomCode: 'RX-2'}}]);
    assert.equal(page.el['cu-14-reassign'].hidden, true);
    assert.equal(api.calls.filter(call => call.path === `${BASE}?date=${DAY}`).length, 2);
    assert.deepEqual(page.headings(), [{room: 'Room RX-2', professionals: ['DEMO-PROFESSIONAL-01']}]);
    assert.equal(page.el['cu-14-status'].textContent, 'Appointment reassigned.');
});

test('C5 · cancelling the confirmation sends nothing and keeps the day', async () => {
    const page = fixture();
    const api = server({[`GET ${CATALOGUE}`]: typesWithRx2, [`GET ${BASE}?date=${DAY}`]: [ENTRY_A]});
    await startWorklistPage(page.document, api.request, {today: DAY, confirm: () => false});

    page.entries()[0].reassign.events.click();
    page.el['cu-14-target-room'].value = 'RX-2';
    await page.el['cu-14-reassign-form'].events.submit({preventDefault() {}});

    assert.deepEqual(api.posts(), []);
    assert.equal(page.el['cu-14-reassign'].hidden, false);
    assert.equal(page.entries().length, 1);
});

test('C6 · E1/E2/E3: a server rejection shows its message and keeps the list and the panel', async () => {
    const page = fixture();
    const api = server({
        [`GET ${CATALOGUE}`]: typesWithRx2,
        [`GET ${BASE}?date=${DAY}`]: [ENTRY_A],
        [`POST /api/worklists/12/reassign`]: () => {
            throw Object.assign(new Error('The slot is no longer free'), {status: 400, error: 'bad_request'});
        },
    });
    await startWorklistPage(page.document, api.request, {today: DAY, confirm: () => true});

    page.entries()[0].reassign.events.click();
    page.el['cu-14-target-room'].value = 'RX-2';
    await page.el['cu-14-reassign-form'].events.submit({preventDefault() {}});

    assert.equal(page.el['cu-14-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-14-status'].textContent, 'The slot is no longer free');
    assert.equal(page.entries().length, 1);
    assert.equal(page.el['cu-14-reassign'].hidden, false);
    assert.equal(page.el['cu-14-refresh'].disabled, false);
});

test('C7 · E4: a user who is not admissions gets the permission error and no data is asked for', async () => {
    const page = fixture();
    const patient = {id: 'DEMO-PATIENT-001', displayName: 'Demo patient', roles: ['PATIENT']};
    const api = server({[`GET ${CATALOGUE}`]: types}, patient);
    await startWorklistPage(page.document, api.request, {today: DAY});

    assert.equal(page.el['cu-14-admissions'].hidden, true);
    assert.equal(page.el['cu-14-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-14-status'].textContent, 'You are not allowed to do this.');
    assert.deepEqual(api.calls.map(call => call.path), ['/api/auth/me']);
});

test('C8 · changing the day, the room and the professional queries that combination', async () => {
    const page = fixture();
    const tomorrow = '2026-12-10';
    const api = server({
        [`GET ${CATALOGUE}`]: types,
        [`GET ${BASE}?date=${DAY}`]: [ENTRY_A],
        [`GET ${BASE}?date=${tomorrow}&roomCode=US-1&professionalId=DEMO-PROFESSIONAL-01`]: [ENTRY_C],
    });
    await startWorklistPage(page.document, api.request, {today: DAY});

    page.el['cu-14-date'].value = tomorrow;
    page.el['cu-14-room'].value = 'US-1';
    page.el['cu-14-professional'].value = '  DEMO-PROFESSIONAL-01  ';
    await page.show();

    assert.equal(api.calls.at(-1).path,
        `${BASE}?date=${tomorrow}&roomCode=US-1&professionalId=DEMO-PROFESSIONAL-01`);
    assert.deepEqual(page.headings(), [{room: 'Room US-1', professionals: ['Unassigned professional']}]);
    assert.equal(page.el['cu-14-summary'].textContent, '1 appointment on 2026-12-10.');
});

test('the demo transport answers the worklist and rejects a professional change of a cancelled row', async () => {
    const demo = createDemoRequest('ADMISSIONS');
    assert.deepEqual((await demo(`${BASE}?date=${DAY}`)).map(entry => entry.appointment.id), [12, 13, 14]);
    await assert.rejects(demo('/api/worklists/14/reassign', {method: 'POST', body: {professionalId: 'P-1'}}),
        error => error.status === 400);
});
