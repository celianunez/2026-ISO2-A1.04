import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-24/cu-24.js', import.meta.url), 'utf8',
);
const { createDemoRequest, startPacsStatusPage } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-24-status': 'p',
    'cu-24-admin': 'section',
    'cu-24-availability': 'span',
    'cu-24-last-check': 'p',
    'cu-24-summary': 'p',
    'cu-24-refresh': 'button',
    'cu-24-rows': 'tbody',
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
    el['cu-24-admin'].hidden = true;
    el['cu-24-status'].textContent = 'Loading...';
    el['cu-24-admin'].append(el['cu-24-availability'], el['cu-24-last-check'], el['cu-24-summary'],
        el['cu-24-refresh'], el['cu-24-rows']);
    const document = { createElement: tag => new Element(tag), getElementById: id => el[id] };
    const rows = () => el['cu-24-rows'].children.map(row => row.children.map((cell, i) =>
        i === 0 ? cell.children[0].attributes.datetime : cell.textContent));
    return { document, el, rows };
}

test('administrator sees available status and no failures', async () => {
    const page = fixture();
    await startPacsStatusPage(page.document, createDemoRequest('ADMINISTRATOR'));
    assert.equal(page.el['cu-24-admin'].hidden, false);
    assert.equal(page.el['cu-24-availability'].textContent, 'Available');
    assert.match(page.el['cu-24-last-check'].textContent, /No check recorded yet/);
    assert.match(page.el['cu-24-summary'].textContent, /No integration failures/);
    assert.deepEqual(page.rows(), []);
});

test('administrator sees last check and latest failures', async () => {
    const page = fixture();
    const request = async (path) => {
        if (path === '/api/auth/me') return {id: 'admin01', displayName: 'Admin', roles: ['ADMINISTRATOR']};
        return {
            available: false,
            lastCheck: '2026-12-06T09:00:00Z',
            latestFailures: [
                {timestamp: '2026-12-06T09:00:00Z', operation: 'findStudies', message: 'cannot be reached'},
            ],
        };
    };
    await startPacsStatusPage(page.document, request);
    assert.equal(page.el['cu-24-availability'].textContent, 'Unavailable');
    assert.match(page.el['cu-24-last-check'].textContent, /Last check:/);
    assert.equal(page.rows()[0][1], 'findStudies');
    assert.match(page.rows()[0][2], /cannot be reached/);
});

test('non administrator gets forbidden message and no data', async () => {
    const page = fixture();
    const requests = [];
    await startPacsStatusPage(page.document, async path => {
        requests.push(path);
        return createDemoRequest('PHYSICIAN')(path);
    });
    assert.equal(page.el['cu-24-admin'].hidden, true);
    assert.equal(page.el['cu-24-status'].attributes.role, 'alert');
    assert.equal(page.el['cu-24-status'].textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['/api/auth/me']);
});

test('refresh reloads status', async () => {
    const page = fixture();
    let calls = 0;
    await startPacsStatusPage(page.document, async (path) => {
        if (path === '/api/auth/me') return {id: 'admin01', displayName: 'Admin', roles: ['ADMINISTRATOR']};
        calls += 1;
        return {available: calls < 2, lastCheck: '2026-12-06T09:00:00Z', latestFailures: []};
    });
    assert.equal(page.el['cu-24-availability'].textContent, 'Available');
    await page.el['cu-24-refresh'].events.click();
    assert.equal(page.el['cu-24-availability'].textContent, 'Unavailable');
});

test('401 leaves api.js redirect behavior (no local error override)', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('ended'), {status: 401});
    await startPacsStatusPage(page.document, async () => { throw ended; });
    assert.equal(page.el['cu-24-admin'].hidden, true);
    assert.equal(page.el['cu-24-status'].textContent, 'Loading...');
});
