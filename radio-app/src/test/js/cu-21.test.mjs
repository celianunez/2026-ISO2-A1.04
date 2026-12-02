import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-21/cu-21.js', import.meta.url), 'utf8',
);
const { createDemoRequest, startHceStatusPage } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-21-status': 'p',
    'cu-21-admin': 'section',
    'cu-21-availability': 'span',
    'cu-21-summary': 'p',
    'cu-21-refresh': 'button',
    'cu-21-rows': 'tbody',
};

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
    descendants() { return this.children.flatMap(child => [child, ...child.descendants()]); }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    el['cu-21-admin'].hidden = true;
    el['cu-21-status'].textContent = 'Loading...';
    el['cu-21-admin'].append(el['cu-21-availability'], el['cu-21-summary'], el['cu-21-refresh'], el['cu-21-rows']);
    const document = { createElement: tag => new Element(tag), getElementById: id => el[id] };
    const rows = () => el['cu-21-rows'].children.map(row => row.children.map((cell, i) =>
        i === 0 ? cell.children[0].attributes.datetime : cell.textContent));
    return { document, el, rows };
}

test('administrator sees available status and no failures', async () => {
    const page = fixture();
    await startHceStatusPage(page.document, createDemoRequest('ADMINISTRATOR'));
    assert.equal(page.el['cu-21-admin'].hidden, false);
    assert.equal(page.el['cu-21-availability'].textContent, 'Available');
    assert.match(page.el['cu-21-summary'].textContent, /No integration failures/);
    assert.deepEqual(page.rows(), []);
});

test('administrator sees latest failures newest first', async () => {
    const page = fixture();
    const request = async (path) => {
        if (path === '/api/auth/me') return {id: 'admin01', displayName: 'Admin', roles: ['ADMINISTRATOR']};
        return {
            available: false,
            latestFailures: [
                {timestamp: '2026-12-01T09:00:00Z', operation: 'findPatient', message: 'cannot be reached'},
            ],
        };
    };
    await startHceStatusPage(page.document, request);
    assert.equal(page.el['cu-21-availability'].textContent, 'Unavailable');
    assert.equal(page.rows()[0][1], 'findPatient');
    assert.match(page.rows()[0][2], /cannot be reached/);
});

test('non administrator gets forbidden message and no data', async () => {
    const page = fixture();
    const requests = [];
    await startHceStatusPage(page.document, async path => {
        requests.push(path);
        return createDemoRequest('PHYSICIAN')(path);
    });
    assert.equal(page.el['cu-21-admin'].hidden, true);
    assert.equal(page.el['cu-21-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-21-status'].textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['/api/auth/me']);
});

test('refresh reloads status', async () => {
    const page = fixture();
    let calls = 0;
    await startHceStatusPage(page.document, async (path) => {
        if (path === '/api/auth/me') return {id: 'admin01', displayName: 'Admin', roles: ['ADMINISTRATOR']};
        calls += 1;
        return {available: calls < 2, latestFailures: []};
    });
    assert.equal(page.el['cu-21-availability'].textContent, 'Available');
    await page.el['cu-21-refresh'].events.click();
    assert.equal(page.el['cu-21-availability'].textContent, 'Unavailable');
});

test('401 leaves api.js redirect behavior (no local error override)', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('ended'), {status: 401});
    await startHceStatusPage(page.document, async () => { throw ended; });
    assert.equal(page.el['cu-21-admin'].hidden, true);
    assert.equal(page.el['cu-21-status'].textContent, 'Loading...');
});
