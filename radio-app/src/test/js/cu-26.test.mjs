import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-26/cu-26.js', import.meta.url), 'utf8',
);
const { createDemoRequest, formatStart, startAgendaPage } = await import(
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
    el['cu-26-status'].textContent = 'Loading...';
    const document = { createElement: tag => new Element(tag), getElementById: id => el[id] };
    const parts = item => {
        const header = item.children[0];
        const box = item.children[item.children.length - 1];
        const [, field, button] = box.children;
        return {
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
    return { document, el, changes, appointments, search };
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
        assert.match(first.meta, /^Patient DEMO-PATIENT-002 · requested /);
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
    await assert.rejects(createDemoRequest('PHYSICIAN')(`${BASE}/change-requests`), {status: 403});
});
