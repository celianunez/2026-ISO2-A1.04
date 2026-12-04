import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-01/cu-01.js', import.meta.url), 'utf8');
const {startAppointmentsPage, createDemoRequest} = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

class Element {
    children = [];
    events = {};
    value = '';
    hidden = false;
    disabled = false;

    constructor(tag) { this.tag = tag; }
    append(...children) { this.children.push(...children); }
    replaceChildren(...children) { this.children = children; }
    setAttribute(name, value) { this[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    focus() { this.focused = true; }
}

async function start(transport = createDemoRequest()) {
    const ids = ['title', 'status', 'content', 'list', 'confirmation', 'action', 'reason', 'reason-label', 'submit',
        'back'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element(id)]));
    elements.content.hidden = true;
    elements.confirmation.hidden = true;
    const calls = [];
    await startAppointmentsPage({
        createElement: tag => new Element(tag),
        getElementById: id => elements[id.replace('cu-01-', '')],
    }, (path, init) => {
        calls.push([path, init]);
        return transport(path, init);
    });
    return {
        elements, calls,
        choose(label) {
            const button = elements.list.children[0].children.find(node => node.textContent === label);
            button.events.click();
            return button;
        },
        submit() { return elements.confirmation.events.submit({preventDefault() {}}); },
    };
}

test('loads only upcoming appointments owned by the session and shows test, date, time, room and status', async () => {
    const page = await start();
    assert.equal(page.elements.content.hidden, false);
    assert.deepEqual(page.calls.map(([path]) => path), ['/api/auth/me', '/api/appointments/mine']);
    assert.equal(page.elements.list.children.length, 1);
    assert.deepEqual(page.elements.list.children[0].children.slice(0, 2).map(node => node.textContent),
        ['RX-THORAX · 2030-12-03 · 10:00 · RX-1', 'Status: BOOKED']);
});

test('confirmation requires consent and shows the new appointment status', async () => {
    const page = await start();
    page.choose('Confirm attendance');
    assert.equal(page.calls.length, 2);
    assert.equal(page.elements.action.focused, true);
    await page.submit();

    assert.deepEqual(page.calls.at(-1), ['/api/appointments/1/confirm', {method: 'POST', body: undefined}]);
    assert.equal(page.elements.confirmation.hidden, true);
    assert.equal(page.elements.list.children[0].children[1].textContent, 'Status: CONFIRMED');
    assert.equal(page.elements.title.focused, true);
});

test('going back sends no mutation; confirming cancellation removes the appointment', async () => {
    const page = await start();
    const button = page.choose('Cancel appointment');
    page.elements.back.events.click();
    assert.equal(page.calls.length, 2);
    assert.equal(page.elements.confirmation.hidden, true);
    assert.equal(button.focused, true);

    page.choose('Cancel appointment');
    assert.equal(page.elements.reason.hidden, true);
    assert.equal(page.elements['reason-label'].hidden, true);
    await page.submit();
    assert.deepEqual(page.calls.at(-1), ['/api/appointments/1/cancel',
        {method: 'POST', body: undefined}]);
    assert.equal(page.elements.list.children.length, 0);
});

test('shows a pending change request and removes the duplicate request action', async () => {
    const page = await start();
    page.choose('Request a change');
    assert.equal(page.elements.reason.hidden, false);
    assert.equal(page.elements['reason-label'].hidden, false);
    await page.submit();

    assert.deepEqual(page.calls.at(-1), ['/api/appointments/1/request-change',
        {method: 'POST', body: {reason: ''}}]);
    const labels = page.elements.list.children[0].children.map(node => node.textContent);
    assert.ok(labels.includes('Change request: PENDING'));
    assert.ok(!labels.includes('Request a change'));
});

test('sends the optional reason only with a change request', async () => {
    const page = await start();
    page.choose('Request a change');
    page.elements.reason.value = '  Mornings if available  ';
    await page.submit();

    assert.deepEqual(page.calls.at(-1), ['/api/appointments/1/request-change',
        {method: 'POST', body: {reason: 'Mornings if available'}}]);
});

test('does not disclose appointments to an unsupported role', async () => {
    const page = await start(createDemoRequest('PHYSICIAN'));
    assert.equal(page.elements.content.hidden, true);
    assert.deepEqual(page.calls.map(([path]) => path), ['/api/auth/me']);
    assert.equal(page.elements.status.role, 'alert');
});

test('clears the visible list after a forbidden action', async () => {
    const demo = createDemoRequest();
    const page = await start((path, init) => {
        if (init?.method === 'POST') throw Object.assign(new Error('Forbidden'), {status: 403});
        return demo(path, init);
    });
    page.choose('Cancel appointment');
    await page.submit();
    assert.equal(page.elements.content.hidden, true);
    assert.equal(page.elements.confirmation.hidden, true);
    assert.equal(page.elements.list.children.length, 0);
});

test('the contract stub denies mutation of a past appointment or one owned by another patient', async () => {
    const demo = createDemoRequest();
    await assert.rejects(demo('/api/appointments/2/cancel', {method: 'POST'}), {status: 403});
    await assert.rejects(demo('/api/appointments/3/request-change', {method: 'POST'}), {status: 400});
});

test('shows the server deadline rejection and keeps the selected appointment', async () => {
    const demo = createDemoRequest();
    const page = await start((path, init) => {
        if (path.endsWith('/cancel')) {
            throw Object.assign(new Error('The cancellation deadline has passed.'), {status: 400});
        }
        return demo(path, init);
    });
    page.choose('Cancel appointment');
    await page.submit();

    assert.equal(page.elements.status.textContent, 'The cancellation deadline has passed.');
    assert.equal(page.elements.status.role, 'alert');
    assert.equal(page.elements.confirmation.hidden, false);
    assert.equal(page.elements.list.children.length, 1);
});
