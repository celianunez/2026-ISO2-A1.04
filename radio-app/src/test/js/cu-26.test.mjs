import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-26/cu-26.js', import.meta.url), 'utf8',
);
const { createDemoRequest, formatInstant, formatStart, startAgendaPage } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-26-status': 'p',
    'cu-26-admissions': 'div',
    'cu-26-refresh': 'button',
    'cu-26-changes-summary': 'p',
    'cu-26-changes': 'ol',
    'cu-26-search': 'form',
    'cu-26-patient': 'input',
    'cu-26-appointments-summary': 'p',
    'cu-26-appointments': 'ol',
    'cu-26-picker': 'section',
    'cu-26-picker-title': 'h2',
    'cu-26-slots-form': 'form',
    'cu-26-from': 'input',
    'cu-26-to': 'input',
    'cu-26-slots-summary': 'p',
    'cu-26-slots': 'ol',
    'cu-26-picker-close': 'button',
};

const ADMISSIONS = {id: 'DEMO-ADMISSIONS-01', displayName: 'Demo admissions', roles: ['ADMISSIONS']};
const BASE = '/api/appointments/admissions';

class Element {
    children = [];
    events = {};
    attributes = {};
    textContent = '';
    hidden = false;
    disabled = false;
    className = '';
    value = '';
    id = '';

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    set innerHTML(value) { throw new Error('innerHTML must not be used'); }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    el['cu-26-admissions'].hidden = true;
    el['cu-26-picker'].hidden = true;
    el['cu-26-status'].textContent = 'Loading...';
    const document = { createElement: tag => new Element(tag), getElementById: id => el[id] };
    const parts = item => {
        const header = item.children[0];
        const box = item.children[item.children.length - 1];
        const [, field, button, move] = box.children;
        return {
            move,
            title: header.children[0].textContent,
            meta: header.children[1].textContent,
            text: item.children.length === 3 ? item.children[1].textContent : undefined,
            field,
            button,
        };
    };
    const changes = () => el['cu-26-changes'].children.map(parts);
    const appointments = () => el['cu-26-appointments'].children.map(parts);
    const search = async patientId => {
        el['cu-26-patient'].value = patientId;
        await el['cu-26-search'].events.submit({preventDefault() {}});
    };
    const slots = () => el['cu-26-slots'].children.map(item => ({
        title: item.children[0].textContent, choose: item.children[1]}));
    const findSlots = async (first, last) => {
        if (first !== undefined) el['cu-26-from'].value = first;
        if (last !== undefined) el['cu-26-to'].value = last;
        await el['cu-26-slots-form'].events.submit({preventDefault() {}});
    };
    return { document, el, changes, appointments, search, slots, findSlots };
}

const CHANGE_OLD = {id: 4, appointmentId: 12, patientId: 'DEMO-PATIENT-002', testTypeCode: 'US-ABDOMEN',
    slot: {roomCode: 'US-1', startsAt: '2026-12-09T10:00:00', endsAt: '2026-12-09T10:20:00'},
    reason: null, status: 'PENDING', requestedAt: '2026-12-02T08:00:00Z', answer: null};
const CHANGE_NEW = {id: 5, appointmentId: 13, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
    slot: {roomCode: 'RX-1', startsAt: '2026-12-05T09:00:00', endsAt: '2026-12-05T09:15:00'},
    reason: 'Mornings only', status: 'PENDING', requestedAt: '2026-12-03T08:00:00Z', answer: null};
const APPOINTMENT = {id: 13, requestId: 101, patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX',
    slot: CHANGE_NEW.slot, bookedAt: '2026-12-01T08:00:00Z', status: 'BOOKED', changeRequest: 'PENDING'};

/** An admissions session; `routes` answers by "METHOD path" and every call is recorded. */
function server(routes) {
    const calls = [];
    const request = async (path, {method = 'GET', body} = {}) => {
        calls.push({method, path, body});
        if (path === '/api/auth/me') return ADMISSIONS;
        const answer = routes[`${method} ${path}`];
        if (answer === undefined) throw Object.assign(new Error('Not found.'), {status: 404});
        const value = typeof answer === 'function' ? answer(body) : answer;
        return structuredClone(value);
    };
    const posts = () => calls.filter(call => call.method === 'POST');
    return { request, calls, posts };
}

test('K1 · admissions sees the pending change requests oldest first, with patient, test, date, room and reason',
    async () => {
        const page = fixture();
        const api = server({[`GET ${BASE}/change-requests`]: [CHANGE_OLD, CHANGE_NEW]});
        await startAgendaPage(page.document, api.request);

        assert.equal(page.el['cu-26-admissions'].hidden, false);
        const [first, second] = page.changes();
        assert.equal(first.title, 'US-ABDOMEN · 09/12/2026 10:00 · room US-1');
        assert.equal(first.meta, 'Patient DEMO-PATIENT-002 · requested 02/12/2026 09:00');
        assert.equal(first.text, 'No reason given.');
        assert.equal(second.title, 'RX-THORAX · 05/12/2026 09:00 · room RX-1');
        assert.equal(second.text, 'Reason: Mornings only');
        assert.equal(page.el['cu-26-changes-summary'].textContent, '2 pending change requests.');
    });

test('K2 · rejecting with an answer sends it, removes the request and says so', async () => {
    const page = fixture();
    let pending = [CHANGE_OLD, CHANGE_NEW];
    const api = server({
        [`GET ${BASE}/change-requests`]: () => pending,
        [`POST ${BASE}/change-requests/5/reject`]: body => {
            pending = [CHANGE_OLD];
            return {...CHANGE_NEW, status: 'REJECTED', answer: body.answer};
        },
    });
    await startAgendaPage(page.document, api.request);

    const target = page.changes()[1];
    target.field.value = '  No morning slots this month  ';
    await target.button.events.click();

    assert.deepEqual(api.posts(), [{method: 'POST', path: `${BASE}/change-requests/5/reject`,
        body: {answer: 'No morning slots this month'}}]);
    assert.deepEqual(page.changes().map(change => change.title), ['US-ABDOMEN · 09/12/2026 10:00 · room US-1']);
    assert.equal(page.el['cu-26-status'].attributes.role, 'status');
    assert.equal(page.el['cu-26-status'].textContent, 'Change request rejected. The patient has been notified.');
});

test('K3 · rejecting with a blank answer warns and sends nothing', async () => {
    const page = fixture();
    const api = server({[`GET ${BASE}/change-requests`]: [CHANGE_NEW]});
    await startAgendaPage(page.document, api.request);

    page.changes()[0].field.value = '   ';
    await page.changes()[0].button.events.click();

    assert.deepEqual(api.posts(), []);
    assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-26-status'].textContent, 'Write the answer for the patient before rejecting.');
    assert.equal(page.changes().length, 1);
});

test('K4 · searching shows the appointments of the patient; a blank identifier warns and sends nothing', async () => {
    const page = fixture();
    const api = server({
        [`GET ${BASE}/change-requests`]: [],
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: [APPOINTMENT],
    });
    await startAgendaPage(page.document, api.request);

    await page.search('   ');
    assert.equal(page.el['cu-26-status'].textContent, 'Write the identifier of the patient.');
    assert.equal(api.calls.filter(call => call.path.includes('patientId')).length, 0);

    await page.search(' DEMO-PATIENT-001 ');
    const [appointment] = page.appointments();
    assert.equal(appointment.title, 'RX-THORAX · 05/12/2026 09:00 · room RX-1');
    assert.equal(appointment.meta, 'Booked · Change requested');
    assert.equal(page.el['cu-26-appointments-summary'].textContent, '1 upcoming appointment of DEMO-PATIENT-001.');
    assert.equal(page.el['cu-26-status'].textContent, '');
});

test('K5 · cancelling with a reason and confirming sends it, removes the appointment and says so', async () => {
    const page = fixture();
    let upcoming = [APPOINTMENT];
    let pending = [CHANGE_NEW];
    const questions = [];
    const api = server({
        [`GET ${BASE}/change-requests`]: () => pending,
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: () => upcoming,
        [`POST ${BASE}/13/cancel`]: () => {
            upcoming = [];
            pending = [];
            return {...APPOINTMENT, status: 'CANCELLED', changeRequest: 'CLOSED'};
        },
    });
    await startAgendaPage(page.document, api.request, {confirm: question => questions.push(question) > 0});
    await page.search('DEMO-PATIENT-001');

    page.appointments()[0].field.value = ' Scanner under maintenance ';
    await page.appointments()[0].button.events.click();

    assert.deepEqual(questions, ['Cancel the appointment for RX-THORAX on 05/12/2026 09:00?']);
    assert.deepEqual(api.posts(), [{method: 'POST', path: `${BASE}/13/cancel`,
        body: {reason: 'Scanner under maintenance'}}]);
    assert.deepEqual(page.appointments(), []);
    assert.deepEqual(page.changes(), [], 'the closed change request leaves the queue');
    assert.equal(page.el['cu-26-status'].textContent, 'Appointment cancelled. The patient has been notified.');
});

test('K6 · A4 · cancelling without confirming sends nothing', async () => {
    const page = fixture();
    const api = server({
        [`GET ${BASE}/change-requests`]: [],
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: [APPOINTMENT],
    });
    await startAgendaPage(page.document, api.request, {confirm: () => false});
    await page.search('DEMO-PATIENT-001');

    await page.appointments()[0].button.events.click();

    assert.deepEqual(api.posts(), []);
    assert.equal(page.appointments().length, 1);
});

test('K7 · a user who is not admissions gets the permission error and no data is asked for', async () => {
    const page = fixture();
    const calls = [];
    await startAgendaPage(page.document, async path => {
        calls.push(path);
        return createDemoRequest('PATIENT')(path);
    });

    assert.equal(page.el['cu-26-admissions'].hidden, true);
    assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-26-status'].textContent, 'You are not allowed to do this.');
    assert.deepEqual(calls, ['/api/auth/me']);
});

test('K8 · a 400 shows the server message and keeps the lists; a 403 shows it and clears everything', async () => {
    const page = fixture();
    let next = 400;
    const api = server({
        [`GET ${BASE}/change-requests`]: [CHANGE_NEW],
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: [APPOINTMENT],
        [`POST ${BASE}/13/cancel`]: () => {
            throw Object.assign(new Error(next === 400 ? 'This appointment is cancelled.' : 'Not allowed.'),
                {status: next});
        },
    });
    await startAgendaPage(page.document, api.request, {confirm: () => true});
    await page.search('DEMO-PATIENT-001');

    await page.appointments()[0].button.events.click();
    assert.equal(page.el['cu-26-status'].textContent, 'This appointment is cancelled.');
    assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
    assert.equal(page.appointments().length, 1);
    assert.equal(page.changes().length, 1);
    assert.equal(page.el['cu-26-admissions'].hidden, false);

    next = 403;
    await page.appointments()[0].button.events.click();
    assert.equal(page.el['cu-26-status'].textContent, 'Not allowed.');
    assert.equal(page.el['cu-26-admissions'].hidden, true);
    assert.deepEqual(page.appointments(), []);
    assert.deepEqual(page.changes(), []);
    assert.equal(page.el['cu-26-refresh'].disabled, false);
});

const TODAY = '2026-12-03';
const FREE = [
    {roomCode: 'RX-1', startsAt: '2026-12-07T10:30:00', endsAt: '2026-12-07T10:45:00'},
    {roomCode: 'RX-2', startsAt: '2026-12-08T09:00:00', endsAt: '2026-12-08T09:15:00'},
];
const SLOTS_RX = '/api/appointments/slots?testTypeCode=RX-THORAX&from=2026-12-03&to=2026-12-10';

test('K10 · rescheduling: find the free slots of the test type, choose one, confirm and the move is sent',
    async () => {
        const page = fixture();
        let upcoming = [APPOINTMENT];
        const questions = [];
        const api = server({
            [`GET ${BASE}/change-requests`]: [],
            [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: () => upcoming,
            [`GET ${SLOTS_RX}`]: FREE,
            [`POST ${BASE}/13/reschedule`]: body => {
                upcoming = [{...APPOINTMENT, slot: {...FREE[0]}, changeRequest: 'CLOSED'}];
                return upcoming[0];
            },
        });
        await startAgendaPage(page.document, api.request,
            {today: TODAY, confirm: question => questions.push(question) > 0});
        await page.search('DEMO-PATIENT-001');

        page.appointments()[0].move.events.click();
        assert.equal(page.el['cu-26-picker'].hidden, false);
        assert.equal(page.el['cu-26-picker-title'].textContent,
            'Reschedule RX-THORAX · 05/12/2026 09:00 · room RX-1 · patient DEMO-PATIENT-001');
        assert.equal(page.el['cu-26-from'].value, '2026-12-03');
        assert.equal(page.el['cu-26-to'].value, '2026-12-10');

        await page.findSlots();
        assert.deepEqual(page.slots().map(slot => slot.title),
            ['07/12/2026 10:30 · room RX-1', '08/12/2026 09:00 · room RX-2']);
        assert.equal(page.el['cu-26-slots-summary'].textContent, '2 free slots.');

        await page.slots()[0].choose.events.click();
        assert.deepEqual(questions, ['Move RX-THORAX to 07/12/2026 10:30 · room RX-1?']);
        assert.deepEqual(api.posts(), [{method: 'POST', path: `${BASE}/13/reschedule`,
            body: {roomCode: 'RX-1', startsAt: '2026-12-07T10:30:00'}}]);
        assert.equal(page.el['cu-26-picker'].hidden, true);
        assert.equal(page.appointments()[0].title, 'RX-THORAX · 07/12/2026 10:30 · room RX-1');
        assert.equal(page.el['cu-26-status'].textContent, 'Appointment rescheduled. The patient has been notified.');
    });

test('K11 · accepting a change: choose a slot, confirm and the request leaves the queue', async () => {
    const page = fixture();
    let pending = [CHANGE_OLD, CHANGE_NEW];
    const api = server({
        [`GET ${BASE}/change-requests`]: () => pending,
        [`GET ${SLOTS_RX}`]: FREE,
        [`POST ${BASE}/change-requests/5/accept`]: () => {
            pending = [CHANGE_OLD];
            return {...APPOINTMENT, slot: {...FREE[1]}, changeRequest: 'ACCEPTED'};
        },
    });
    await startAgendaPage(page.document, api.request, {today: TODAY, confirm: () => true});

    page.changes()[1].move.events.click();
    assert.match(page.el['cu-26-picker-title'].textContent, /^Accept the change of RX-THORAX · 05\/12\/2026 09:00/);
    await page.findSlots();
    await page.slots()[1].choose.events.click();

    assert.deepEqual(api.posts(), [{method: 'POST', path: `${BASE}/change-requests/5/accept`,
        body: {roomCode: 'RX-2', startsAt: '2026-12-08T09:00:00'}}]);
    assert.deepEqual(page.changes().map(change => change.title), ['US-ABDOMEN · 09/12/2026 10:00 · room US-1']);
    assert.equal(page.el['cu-26-picker'].hidden, true);
    assert.equal(page.el['cu-26-status'].textContent,
        'Change accepted. The patient has been notified of the new date.');
});

test('K16 · while the free slots are on the way, no other picker opens and the picker does not close, so the '
    + 'slots and the move stay with their appointment', async () => {
    const page = fixture();
    let slotsArrive;
    const slotsOnTheWay = new Promise(resolve => { slotsArrive = resolve; });
    const api = server({
        [`GET ${BASE}/change-requests`]: [CHANGE_OLD],
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: [APPOINTMENT],
        [`GET ${SLOTS_RX}`]: FREE,
        [`POST ${BASE}/13/reschedule`]: () => ({...APPOINTMENT, slot: {...FREE[0]}}),
    });
    const slow = async (path, options) => {
        if (path === SLOTS_RX) await slotsOnTheWay;
        return api.request(path, options);
    };
    await startAgendaPage(page.document, slow, {today: TODAY, confirm: () => true});
    await page.search('DEMO-PATIENT-001');

    page.appointments()[0].move.events.click();
    const searching = page.findSlots();
    page.changes()[0].move.events.click();
    page.el['cu-26-picker-close'].events.click();
    assert.equal(page.el['cu-26-picker'].hidden, false);
    assert.match(page.el['cu-26-picker-title'].textContent, /^Reschedule RX-THORAX/);

    slotsArrive();
    await searching;
    assert.equal(page.slots().length, 2);
    await page.slots()[0].choose.events.click();
    assert.deepEqual(api.posts(), [{method: 'POST', path: `${BASE}/13/reschedule`,
        body: {roomCode: 'RX-1', startsAt: '2026-12-07T10:30:00'}}]);
});

test('K17 · rejecting a change of the patient on screen also refreshes their appointments', async () => {
    const page = fixture();
    let pending = [CHANGE_NEW];
    let upcoming = [APPOINTMENT];
    const api = server({
        [`GET ${BASE}/change-requests`]: () => pending,
        [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: () => upcoming,
        [`POST ${BASE}/change-requests/5/reject`]: body => {
            pending = [];
            upcoming = [{...APPOINTMENT, changeRequest: 'REJECTED'}];
            return {...CHANGE_NEW, status: 'REJECTED', answer: body.answer};
        },
    });
    await startAgendaPage(page.document, api.request);
    await page.search('DEMO-PATIENT-001');
    assert.equal(page.appointments()[0].meta, 'Booked · Change requested');

    const change = page.changes()[0];
    change.field.value = 'No morning slots';
    await change.button.events.click();

    assert.equal(page.appointments()[0].meta, 'Booked · Change rejected');
    assert.deepEqual(page.changes(), []);
});

test('K18 · rejecting the change request whose picker is open closes the picker; rejecting another one does not',
    async () => {
        const page = fixture();
        let pending = [CHANGE_OLD, CHANGE_NEW];
        const reject = id => () => {
            const rejected = pending.find(change => change.id === id);
            pending = pending.filter(change => change !== rejected);
            return {...rejected, status: 'REJECTED'};
        };
        const api = server({
            [`GET ${BASE}/change-requests`]: () => pending,
            [`POST ${BASE}/change-requests/4/reject`]: reject(4),
            [`POST ${BASE}/change-requests/5/reject`]: reject(5),
        });
        await startAgendaPage(page.document, api.request, {today: TODAY});

        page.changes()[1].move.events.click();
        const other = page.changes()[0];
        other.field.value = 'No slots';
        await other.button.events.click();
        assert.equal(page.el['cu-26-picker'].hidden, false);
        assert.match(page.el['cu-26-picker-title'].textContent, /^Accept the change of RX-THORAX/);

        const same = page.changes()[0];
        same.field.value = 'No morning slots';
        await same.button.events.click();
        assert.deepEqual(page.changes(), []);
        assert.equal(page.el['cu-26-picker'].hidden, true);
        assert.equal(page.el['cu-26-status'].textContent, 'Change request rejected. The patient has been notified.');
    });

test('K19 · cancelling an appointment closes the picker open to reschedule it or to accept its change request',
    async () => {
        for (const opens of ['reschedule', 'accept']) {
            const page = fixture();
            let pending = [CHANGE_NEW];
            let upcoming = [APPOINTMENT];
            const api = server({
                [`GET ${BASE}/change-requests`]: () => pending,
                [`GET ${BASE}?patientId=DEMO-PATIENT-001`]: () => upcoming,
                [`POST ${BASE}/13/cancel`]: () => {
                    pending = [];
                    upcoming = [];
                    return {...APPOINTMENT, status: 'CANCELLED', changeRequest: 'CLOSED'};
                },
            });
            await startAgendaPage(page.document, api.request, {today: TODAY, confirm: () => true});
            await page.search('DEMO-PATIENT-001');

            (opens === 'reschedule' ? page.appointments() : page.changes())[0].move.events.click();
            assert.equal(page.el['cu-26-picker'].hidden, false, opens);
            await page.appointments()[0].button.events.click();
            assert.equal(page.el['cu-26-picker'].hidden, true, opens);
        }
    });

test('K20 · if the first load of the queue fails (503), the agenda stays on screen and Refresh tries again',
    async () => {
        const page = fixture();
        let down = true;
        const api = server({
            [`GET ${BASE}/change-requests`]: () => {
                if (down) throw Object.assign(new Error('The service is not available. Try again later.'), {status: 503});
                return [CHANGE_NEW];
            },
        });
        await startAgendaPage(page.document, api.request);

        assert.equal(page.el['cu-26-admissions'].hidden, false);
        assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
        assert.equal(page.el['cu-26-status'].textContent, 'The service is not available. Try again later.');
        assert.equal(page.el['cu-26-changes-summary'].textContent,
            'The change requests could not be loaded. Use Refresh to try again.');
        assert.equal(page.el['cu-26-refresh'].disabled, false);

        down = false;
        await page.el['cu-26-refresh'].events.click();
        assert.equal(page.changes().length, 1);
        assert.equal(page.el['cu-26-changes-summary'].textContent, '1 pending change request.');
        assert.equal(page.el['cu-26-status'].textContent, '');
    });

test('K12 · an empty period or a first day after the last one warns and asks for nothing', async () => {
    const page = fixture();
    const api = server({[`GET ${BASE}/change-requests`]: [CHANGE_NEW]});
    await startAgendaPage(page.document, api.request, {today: TODAY});
    page.changes()[0].move.events.click();

    for (const [first, last] of [['', '2026-12-10'], ['2026-12-03', ''], ['2026-12-10', '2026-12-03']]) {
        await page.findSlots(first, last);
        assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
        assert.equal(page.el['cu-26-status'].textContent,
            'Choose a valid period: the first day must not be after the last one.');
    }
    assert.equal(api.calls.filter(call => call.path.startsWith('/api/appointments/slots')).length, 0);
});

test('K13 · no free slots in the period says so', async () => {
    const page = fixture();
    const api = server({[`GET ${BASE}/change-requests`]: [CHANGE_NEW], [`GET ${SLOTS_RX}`]: []});
    await startAgendaPage(page.document, api.request, {today: TODAY});
    page.changes()[0].move.events.click();

    await page.findSlots();
    assert.deepEqual(page.slots(), []);
    assert.equal(page.el['cu-26-slots-summary'].textContent, 'No free slots in this period.');
});

test('K14 · A4 · choosing a slot without confirming sends nothing and keeps the picker open', async () => {
    const page = fixture();
    const api = server({[`GET ${BASE}/change-requests`]: [CHANGE_NEW], [`GET ${SLOTS_RX}`]: FREE});
    await startAgendaPage(page.document, api.request, {today: TODAY, confirm: () => false});
    page.changes()[0].move.events.click();
    await page.findSlots();

    await page.slots()[0].choose.events.click();
    assert.deepEqual(api.posts(), []);
    assert.equal(page.el['cu-26-picker'].hidden, false);
    assert.equal(page.changes().length, 1);
});

test('K15 · a 400 (slot taken meanwhile) shows the server message and the slots can be searched again',
    async () => {
        const page = fixture();
        let free = FREE;
        const api = server({
            [`GET ${BASE}/change-requests`]: [CHANGE_NEW],
            [`GET ${SLOTS_RX}`]: () => free,
            [`POST ${BASE}/change-requests/5/accept`]: () => {
                throw Object.assign(new Error('The slot is no longer free'), {status: 400});
            },
        });
        await startAgendaPage(page.document, api.request, {today: TODAY, confirm: () => true});
        page.changes()[0].move.events.click();
        await page.findSlots();

        await page.slots()[0].choose.events.click();
        assert.equal(page.el['cu-26-status'].attributes.role, 'alert');
        assert.equal(page.el['cu-26-status'].textContent, 'The slot is no longer free');
        assert.equal(page.el['cu-26-picker'].hidden, false);
        assert.equal(page.changes().length, 1);

        free = [FREE[1]];
        await page.findSlots();
        assert.deepEqual(page.slots().map(slot => slot.title), ['08/12/2026 09:00 · room RX-2']);
        assert.equal(page.el['cu-26-status'].textContent, '');
    });

test('closing the picker sends nothing; a 403 while moving closes it with everything else', async () => {
    const page = fixture();
    const api = server({
        [`GET ${BASE}/change-requests`]: [CHANGE_NEW],
        [`GET ${SLOTS_RX}`]: FREE,
        [`POST ${BASE}/change-requests/5/accept`]: () => {
            throw Object.assign(new Error('Not allowed.'), {status: 403});
        },
    });
    await startAgendaPage(page.document, api.request, {today: TODAY, confirm: () => true});
    page.changes()[0].move.events.click();
    page.el['cu-26-picker-close'].events.click();
    assert.equal(page.el['cu-26-picker'].hidden, true);
    assert.deepEqual(api.posts(), []);

    page.changes()[0].move.events.click();
    await page.findSlots();
    await page.slots()[0].choose.events.click();
    assert.equal(page.el['cu-26-picker'].hidden, true);
    assert.equal(page.el['cu-26-admissions'].hidden, true);
});

test('K9 · texts with markup are shown as plain text, never as HTML', async () => {
    const page = fixture();
    const reason = '<b>Mornings</b> & <script>alert(1)</script>';
    const api = server({[`GET ${BASE}/change-requests`]: [{...CHANGE_NEW, reason}]});
    await startAgendaPage(page.document, api.request);

    assert.equal(page.changes()[0].text, 'Reason: ' + reason);
});

test('a 401 leaves the redirect to api.js (no local error)', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('ended'), {status: 401});
    await startAgendaPage(page.document, async () => { throw ended; });

    assert.equal(page.el['cu-26-admissions'].hidden, true);
    assert.equal(page.el['cu-26-status'].textContent, 'Loading...');
});

test('formatStart shows the hospital time without converting time zones', () => {
    assert.equal(formatStart('2026-12-05T09:00:00'), '05/12/2026 09:00');
    assert.equal(formatStart(undefined), '');
});

test('formatInstant shows an instant in hospital time, winter and summer', () => {
    assert.equal(formatInstant('2026-12-03T08:00:00Z'), '03/12/2026 09:00');
    assert.equal(formatInstant('2026-07-01T08:00:00Z'), '01/07/2026 10:00');
    assert.equal(formatInstant('not a date'), 'not a date');
    assert.equal(formatInstant(undefined), '');
});

test('the demo transport answers like the server for admissions and refuses other roles', async () => {
    const demo = createDemoRequest('ADMISSIONS');
    const [change] = await demo(`${BASE}/change-requests`);
    const rejected = await demo(`${BASE}/change-requests/${change.id}/reject`,
        {method: 'POST', body: {answer: 'No slots'}});
    assert.equal(rejected.status, 'REJECTED');
    assert.deepEqual(await demo(`${BASE}/change-requests`), []);
    const cancelled = await demo(`${BASE}/13/cancel`, {method: 'POST', body: {reason: ''}});
    assert.equal(cancelled.status, 'CANCELLED');
    await assert.rejects(demo(`${BASE}/13/cancel`, {method: 'POST'}), {status: 400});

    const free = await demo('/api/appointments/slots?testTypeCode=RX-THORAX&from=2026-12-07&to=2026-12-07');
    assert.equal(free.length, 3);
    const [appointment] = await demo(`${BASE}?patientId=DEMO-PATIENT-001`);
    const moved = await demo(`${BASE}/${appointment.id}/reschedule`, {method: 'POST', body: free[0]});
    assert.equal(moved.slot.startsAt, free[0].startsAt);
    await assert.rejects(demo(`${BASE}/${appointment.id}/reschedule`, {method: 'POST', body: {}}), {status: 400});
    await assert.rejects(createDemoRequest('PHYSICIAN')(`${BASE}/change-requests`), {status: 403});
});
