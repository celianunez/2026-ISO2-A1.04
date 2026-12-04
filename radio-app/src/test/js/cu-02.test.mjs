import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-02/cu-02.js', import.meta.url), 'utf8',
);
const { createDemoRequest, startInboxPage } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-02-status': 'p',
    'cu-02-inbox': 'section',
    'cu-02-refresh': 'button',
    'cu-02-summary': 'p',
    'cu-02-messages': 'ol',
};

const PATIENT = {id: 'DEMO-PATIENT-001', displayName: 'Demo patient', roles: ['PATIENT']};

class Element {
    children = [];
    events = {};
    attributes = {};
    textContent = '';
    hidden = false;
    disabled = false;
    className = '';

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    set innerHTML(value) { throw new Error('innerHTML must not be used'); }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    el['cu-02-inbox'].hidden = true;
    el['cu-02-status'].textContent = 'Loading...';
    el['cu-02-inbox'].append(el['cu-02-refresh'], el['cu-02-summary'], el['cu-02-messages']);
    const document = { createElement: tag => new Element(tag), getElementById: id => el[id] };
    const messages = () => el['cu-02-messages'].children.map(item => {
        const [header, text] = item.children;
        const [type, time] = header.children;
        return {type: type.textContent, datetime: time.attributes.datetime, text: text.textContent};
    });
    return { document, el, messages };
}

/** A patient session whose inbox is the given list; records every path asked for. */
function patientServer(...inboxes) {
    const requests = [];
    let call = 0;
    const request = async path => {
        requests.push(path);
        if (path === '/api/auth/me') return PATIENT;
        const inbox = inboxes[Math.min(call, inboxes.length - 1)];
        call += 1;
        return structuredClone(inbox);
    };
    return { request, requests };
}

const BOOKED = {id: 1, type: 'APPOINTMENT_BOOKED', createdAt: '2026-12-03T11:30:00Z',
    text: 'Your appointment for Head CT is booked on 05/12/2026 at 10:00, room CT-1.'};
const REMINDER = {id: 2, type: 'APPOINTMENT_REMINDER', createdAt: '2026-12-04T09:00:00Z',
    text: 'Reminder: Head CT on 05/12/2026 at 10:00, room CT-1.'};

test('C1 · a patient sees their messages in the order of the server, with type, date and text', async () => {
    const page = fixture();
    const server = patientServer([REMINDER, BOOKED]);
    await startInboxPage(page.document, server.request);

    assert.equal(page.el['cu-02-inbox'].hidden, false);
    assert.deepEqual(page.messages(), [
        {type: 'Appointment reminder', datetime: REMINDER.createdAt, text: REMINDER.text},
        {type: 'Appointment booked', datetime: BOOKED.createdAt, text: BOOKED.text},
    ]);
    assert.equal(page.el['cu-02-summary'].textContent, '2 notifications.');
    assert.deepEqual(server.requests, ['/api/auth/me', '/api/notifications']);
});

test('C2 · an empty inbox says that there are no notifications', async () => {
    const page = fixture();
    await startInboxPage(page.document, patientServer([]).request);

    assert.equal(page.el['cu-02-inbox'].hidden, false);
    assert.deepEqual(page.messages(), []);
    assert.equal(page.el['cu-02-summary'].textContent, 'You have no notifications.');
});

test('C3 · a user who is not a patient gets the permission error and the inbox is not asked for', async () => {
    const page = fixture();
    const requests = [];
    await startInboxPage(page.document, async path => {
        requests.push(path);
        return createDemoRequest('PHYSICIAN')(path);
    });

    assert.equal(page.el['cu-02-inbox'].hidden, true);
    assert.equal(page.el['cu-02-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-02-status'].textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['/api/auth/me']);
});

test('C4 · a 403 of the server shows its message and clears the list', async () => {
    const page = fixture();
    let call = 0;
    const request = async path => {
        if (path === '/api/auth/me') return PATIENT;
        call += 1;
        if (call === 1) return [BOOKED];
        throw Object.assign(new Error('A patient can only read their own notifications'), {status: 403});
    };
    await startInboxPage(page.document, request);
    assert.equal(page.messages().length, 1);

    await page.el['cu-02-refresh'].events.click();

    assert.equal(page.el['cu-02-inbox'].hidden, true);
    assert.deepEqual(page.messages(), []);
    assert.equal(page.el['cu-02-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-02-status'].textContent, 'A patient can only read their own notifications');
});

test('C5 · a reminder with preparation is shown whole and as plain text, never as HTML', async () => {
    const page = fixture();
    const text = 'Reminder: Abdominal ultrasound on 05/12/2026 at 10:00, room US-1. '
        + 'Preparation: fast for 6 hours <b>before</b> & bring <script>alert(1)</script> previous reports.';
    await startInboxPage(page.document, patientServer([{...REMINDER, text}]).request);

    assert.equal(page.messages()[0].text, text);
});

test('C6 · Refresh asks for the inbox again and shows the new messages', async () => {
    const page = fixture();
    const server = patientServer([BOOKED], [REMINDER, BOOKED]);
    await startInboxPage(page.document, server.request);
    assert.equal(page.messages().length, 1);

    await page.el['cu-02-refresh'].events.click();

    assert.deepEqual(page.messages().map(message => message.type), ['Appointment reminder', 'Appointment booked']);
    assert.equal(page.el['cu-02-refresh'].disabled, false);
    assert.deepEqual(server.requests, ['/api/auth/me', '/api/notifications', '/api/notifications']);
});

test('C7 · if the first load of the inbox fails (503), the inbox stays on screen and Refresh tries again',
    async () => {
        const page = fixture();
        let down = true;
        const request = async path => {
            if (path === '/api/auth/me') return PATIENT;
            if (down) throw Object.assign(new Error('The service is not available. Try again later.'), {status: 503});
            return [BOOKED];
        };
        await startInboxPage(page.document, request);

        assert.equal(page.el['cu-02-inbox'].hidden, false);
        assert.equal(page.el['cu-02-status'].attributes.role, 'alert');
        assert.equal(page.el['cu-02-status'].textContent, 'The service is not available. Try again later.');
        assert.equal(page.el['cu-02-summary'].textContent,
            'Your notifications could not be loaded. Use Refresh to try again.');
        assert.equal(page.el['cu-02-refresh'].disabled, false);

        down = false;
        await page.el['cu-02-refresh'].events.click();
        assert.equal(page.messages().length, 1);
        assert.equal(page.el['cu-02-summary'].textContent, '1 notification.');
        assert.equal(page.el['cu-02-status'].textContent, '');
    });

test('a 401 leaves the redirect to api.js (no local error)', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('ended'), {status: 401});
    await startInboxPage(page.document, async () => { throw ended; });

    assert.equal(page.el['cu-02-inbox'].hidden, true);
    assert.equal(page.el['cu-02-status'].textContent, 'Loading...');
});

test('the demo transport answers like the server for a patient and refuses other roles', async () => {
    const inbox = await createDemoRequest('PATIENT')('/api/notifications');
    assert.equal(inbox.length, 2);
    assert.ok(inbox[0].createdAt > inbox[1].createdAt);
    await assert.rejects(createDemoRequest('ADMISSIONS')('/api/notifications'), {status: 403});
});
