// CU-22-C (#263): global statistics of the hospital, against a server stub.
// Run: node --test radio-app/src/test/js/
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-22/cu-22.js', import.meta.url), 'utf8',
);
const {
    createDemoRequest, exportPath, lastDays, startStatisticsPage, toQuery, validate,
} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const TAGS = {
    'cu-22-status': 'p',
    'cu-22-admin': 'section',
    'cu-22-form': 'form',
    'cu-22-from': 'input',
    'cu-22-to': 'input',
    'cu-22-apply': 'button',
    'cu-22-export': 'a',
    'cu-22-active-users': 'dd',
    'cu-22-requests': 'dd',
    'cu-22-appointments': 'dd',
    'cu-22-performed': 'dd',
    'cu-22-type-rows': 'tbody',
    'cu-22-role-rows': 'tbody',
};

/** The day the tests use as today: 13/12/2026 (a Sunday). */
const TODAY = new Date(2026, 11, 13);

class Element {
    children = [];
    events = {};
    attributes = {};
    value = '';
    textContent = '';
    hidden = false;
    disabled = false;
    className = '';

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    getAttribute(name) { return this.attributes[name] ?? null; }
    addEventListener(name, callback) { this.events[name] = callback; }

    descendants() {
        return this.children.flatMap(child => [child, ...child.descendants()]);
    }

    querySelectorAll(tags) {
        return this.descendants().filter(child => tags.split(', ').includes(child.tag));
    }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    el['cu-22-admin'].hidden = true;
    el['cu-22-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-22-export'].setAttribute('href', '#');  // the link of the page before the first answer
    el['cu-22-form'].append(el['cu-22-from'], el['cu-22-to'], el['cu-22-apply'], el['cu-22-export']);
    el['cu-22-admin'].append(el['cu-22-form'], el['cu-22-active-users'], el['cu-22-requests'],
        el['cu-22-appointments'], el['cu-22-performed'], el['cu-22-type-rows'], el['cu-22-role-rows']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = values => {
        for (const [id, value] of Object.entries(values)) el['cu-22-' + id].value = value;
    };
    const submit = () => el['cu-22-form'].events.submit({preventDefault() {}});
    const clickExport = () => {
        const event = {prevented: false, preventDefault() { this.prevented = true; }};
        el['cu-22-export'].events.click(event);
        return event;
    };
    /** The cells of a table as arrays of texts. */
    const rows = id => el['cu-22-' + id].children.map(row => row.children.map(cell => cell.textContent));
    const totals = () => [el['cu-22-active-users'].textContent, el['cu-22-requests'].textContent,
        el['cu-22-appointments'].textContent, el['cu-22-performed'].textContent];
    return { document, el, status: el['cu-22-status'], admin: el['cu-22-admin'], fill, submit, clickExport, rows, totals };
}

/** Wraps the demo server and keeps every request the page sends, as `METHOD path`. */
function recording(demo) {
    const requests = [];
    const request = (path, options) => {
        requests.push((options?.method || 'GET') + ' ' + path);
        return demo(path, options);
    };
    return { request, requests };
}

test('an administrator opens the statistics of the last 30 days (acceptance criterion 1)', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startStatisticsPage(page.document, request, {today: TODAY});

    assert.equal(page.admin.hidden, false);
    assert.deepEqual(requests, ['GET /api/auth/me', 'GET /api/metrics/global?from=2026-11-14&to=2026-12-13']);
    assert.equal(page.status.textContent, 'Statistics of 2026-11-14 to 2026-12-13.');
    assert.equal(page.status.attributes.role, 'status');
    assert.deepEqual(page.totals(), ['7', '12', '9', '8']);
    assert.deepEqual(page.rows('type-rows'), [
        ['CT-HEAD', '2', '2', '2'],
        ['RX-THORAX', '7', '5', '4'],
        ['US-ABDOMEN', '3', '2', '2'],
    ]);
    assert.deepEqual(page.rows('role-rows'), [
        ['Patient', '2'],
        ['Physician', '3'],
        ['Admissions', '1'],
        ['Administrator', '1'],
    ]);
    assert.equal(page.el['cu-22-export'].attributes.href,
        '/api/metrics/global/export?from=2026-11-14&to=2026-12-13');
});

test('A1: a period without activity shows zero totals and no rows', async () => {
    const page = fixture();
    await startStatisticsPage(page.document, createDemoRequest(), {today: TODAY});

    page.fill({from: '2026-10-01', to: '2026-10-31'});
    await page.submit();

    assert.deepEqual(page.totals(), ['0', '0', '0', '0']);
    assert.deepEqual(page.rows('type-rows'), []);
    assert.deepEqual(page.rows('role-rows'), []);
    assert.equal(page.status.textContent, 'No activity in this period.');
    assert.equal(page.admin.hidden, false);
});

test('applying another period sends it and updates the export link', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startStatisticsPage(page.document, request, {today: TODAY});

    page.fill({from: '2026-12-01', to: '2026-12-10'});
    await page.submit();

    assert.equal(requests.at(-1), 'GET /api/metrics/global?from=2026-12-01&to=2026-12-10');
    assert.equal(page.el['cu-22-export'].attributes.href,
        '/api/metrics/global/export?from=2026-12-01&to=2026-12-10');
    assert.equal(page.rows('type-rows').length, 3);
});

test('the export downloads the period on the screen, not the edited fields', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startStatisticsPage(page.document, request, {today: TODAY});

    page.fill({from: '2026-10-01', to: '2026-10-31'});   // edited but not applied
    const event = page.clickExport();

    assert.equal(event.prevented, false);
    assert.equal(page.el['cu-22-export'].attributes.href,
        '/api/metrics/global/export?from=2026-11-14&to=2026-12-13');
    assert.deepEqual(page.totals(), ['7', '12', '9', '8']);   // the figures of the screen do not change
    assert.deepEqual(requests, ['GET /api/auth/me', 'GET /api/metrics/global?from=2026-11-14&to=2026-12-13']);
});

test('an invalid period is rejected on the client and no request is sent', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startStatisticsPage(page.document, request, {today: TODAY});

    page.fill({from: '2026-12-10', to: '2026-12-09'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The start date must not be after the end date.');

    page.fill({from: '2025-01-01', to: '2026-12-12'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The period must not be longer than 366 days.');

    assert.deepEqual(requests, ['GET /api/auth/me', 'GET /api/metrics/global?from=2026-11-14&to=2026-12-13']);
    assert.equal(page.rows('type-rows').length, 3);
});

test('the server repeats the period check and the page shows its message (E1)', async () => {
    const demo = createDemoRequest();
    await assert.rejects(demo('/api/metrics/global?from=2026-12-10&to=2026-12-09'),
        {status: 400, message: 'The end of the period is before its start'});
    await assert.rejects(demo('/api/metrics/global?from=yesterday'), {status: 400});
    await assert.rejects(demo('/api/metrics/global?from=2025-01-01&to=2026-12-12'), {status: 400});

    const page = fixture();
    await startStatisticsPage(page.document, async (path, options) => {
        if (path === '/api/auth/me') return demo(path, options);
        throw Object.assign(new Error('The end of the period is before its start'), {status: 400});
    }, {today: TODAY});

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The end of the period is before its start');
    assert.equal(page.admin.hidden, false);   // the form is kept so the administrator can retry
});

test('a failure of the first load that is not a permission problem leaves the form to retry', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    let fail = true;
    await startStatisticsPage(page.document, async (path, options) => {
        if (fail && path.startsWith('/api/metrics/global')) {
            fail = false;
            throw Object.assign(new Error('Internal server error.'), {status: 500});
        }
        return demo(path, options);
    }, {today: TODAY});

    assert.equal(page.admin.hidden, false);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'Internal server error.');
    const refused = page.clickExport();   // nothing was loaded, so there is no file to download
    assert.equal(refused.prevented, true);
    assert.equal(page.status.textContent, 'There are no statistics to export yet.');

    await page.submit();   // the same period, without reloading the page

    assert.equal(page.admin.hidden, false);
    assert.deepEqual(page.totals(), ['7', '12', '9', '8']);
    assert.equal(page.el['cu-22-export'].attributes.href,
        '/api/metrics/global/export?from=2026-11-14&to=2026-12-13');
});

test('E2: a session without the administrator role sees the message and no statistics', async () => {
    const page = fixture();
    const demo = createDemoRequest('PHYSICIAN');
    const { request, requests } = recording(demo);
    await startStatisticsPage(page.document, request, {today: TODAY});

    assert.equal(page.admin.hidden, true);
    assert.deepEqual(page.rows('type-rows'), []);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['GET /api/auth/me']);
    await assert.rejects(demo('/api/metrics/global'), {status: 403});   // the server checks it again
});

test('a 403 of the server while filtering hides the statistics', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    let allowed = true;
    await startStatisticsPage(page.document, async (path, options) => {
        if (!allowed && path.startsWith('/api/metrics/global')) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, options);
    }, {today: TODAY});
    assert.equal(page.rows('type-rows').length, 3);

    allowed = false;   // for example, the role was removed by another administrator (CU-18)
    await page.submit();

    assert.equal(page.admin.hidden, true);
    assert.deepEqual(page.rows('type-rows'), []);
    assert.deepEqual(page.totals(), ['0', '0', '0', '0']);
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
});

test('the page only reads and the export is a plain download link (acceptance criterion 2)', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startStatisticsPage(page.document, request, {today: TODAY});

    page.fill({from: '2026-12-01', to: '2026-12-10'});
    await page.submit();
    const event = page.clickExport();

    assert.equal(event.prevented, false);   // with a server the browser follows the link and downloads the CSV
    assert.equal(page.el['cu-22-export'].attributes.href,
        '/api/metrics/global/export?from=2026-12-01&to=2026-12-10');
    assert.ok(requests.every(line => line.startsWith('GET ')));
});

test('in demo mode the export says that the file needs the server', async () => {
    const page = fixture();
    await startStatisticsPage(page.document, createDemoRequest(), {today: TODAY, demo: true});

    const event = page.clickExport();

    assert.equal(event.prevented, true);
    assert.match(page.status.textContent, /needs? the server|generated by the server/);
});

test('a finished session leaves api.js sending the browser to the login page', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('Your session has ended. Log in again.'), {status: 401});
    const requests = [];
    await startStatisticsPage(page.document, async path => {
        requests.push(path);
        throw ended;
    }, {today: TODAY});

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.admin.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('the period helpers: last 30 days, the checks and the query string', () => {
    assert.deepEqual(lastDays(new Date(2026, 11, 13)), {from: '2026-11-14', to: '2026-12-13'});
    assert.deepEqual(lastDays(new Date(2026, 0, 1)), {from: '2025-12-03', to: '2026-01-01'});
    assert.deepEqual(validate({from: '', to: ''}), []);
    assert.deepEqual(validate({from: '2026-12-01', to: '2026-12-01'}), []);
    assert.deepEqual(validate({from: '2025-12-12', to: '2026-12-12'}), []);   // 366 days
    assert.equal(toQuery({from: '', to: ''}), '');
    assert.equal(toQuery({from: '2026-12-01'}), '?from=2026-12-01');
    assert.equal(exportPath({from: '2026-12-01', to: '2026-12-10'}),
        '/api/metrics/global/export?from=2026-12-01&to=2026-12-10');
    assert.equal(exportPath({from: '', to: ''}), '/api/metrics/global/export');
});
