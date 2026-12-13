// CU-11-C (#257): operational metrics of the requests of the physician of the session, against a server stub.
// Run: node --test radio-app/src/test/js/
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-11/cu-11.js', import.meta.url), 'utf8',
);
const {
    createDemoRequest, formatValue, lastDays, startMetricsPage, toQuery, validate,
} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const TAGS = {
    'cu-11-status': 'p',
    'cu-11-metrics': 'section',
    'cu-11-form': 'form',
    'cu-11-from': 'input',
    'cu-11-to': 'input',
    'cu-11-apply': 'button',
    'cu-11-wait-rows': 'tbody',
    'cu-11-resource-rows': 'tbody',
    'cu-11-due': 'dd',
    'cu-11-on-time': 'dd',
    'cu-11-percentage': 'dd',
};

/** The day the tests use as today: 13/12/2026. */
const TODAY = new Date(2026, 11, 13);
const DEFAULT_QUERY = 'GET /api/metrics/physician?from=2026-11-14&to=2026-12-13';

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
    el['cu-11-metrics'].hidden = true;
    el['cu-11-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-11-percentage'].textContent = '–';
    el['cu-11-form'].append(el['cu-11-from'], el['cu-11-to'], el['cu-11-apply']);
    el['cu-11-metrics'].append(el['cu-11-form'], el['cu-11-wait-rows'], el['cu-11-resource-rows'],
        el['cu-11-due'], el['cu-11-on-time'], el['cu-11-percentage']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = values => {
        for (const [id, value] of Object.entries(values)) el['cu-11-' + id].value = value;
    };
    const submit = () => el['cu-11-form'].events.submit({preventDefault() {}});
    /** The cells of a table as arrays of texts. */
    const rows = id => el['cu-11-' + id].children.map(row => row.children.map(cell => cell.textContent));
    const followUps = () => [el['cu-11-due'].textContent, el['cu-11-on-time'].textContent,
        el['cu-11-percentage'].textContent];
    return { document, el, status: el['cu-11-status'], section: el['cu-11-metrics'], fill, submit, rows, followUps };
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

test('1: a physician opens the metrics of the last 30 days and they match the hand calculation (criterion 2)',
    async () => {
        const page = fixture();
        const { request, requests } = recording(createDemoRequest());
        await startMetricsPage(page.document, request, {today: TODAY});

        assert.equal(page.section.hidden, false);
        assert.deepEqual(requests, ['GET /api/auth/me', DEFAULT_QUERY]);
        assert.equal(page.status.textContent, 'Metrics of 2026-11-14 to 2026-12-13.');
        assert.equal(page.status.attributes.role, 'status');
        assert.deepEqual(page.rows('wait-rows'), [
            ['URGENT', '2', '1.5'],
            ['PREFERENTIAL', '0', '–'],
            ['ROUTINE', '4', '5.03'],
        ]);
        assert.deepEqual(page.rows('resource-rows'), [
            ['RX-2', 'XRAY', '3'],
            ['RX-1', 'XRAY', '2'],
            ['CT-1', 'CT', '1'],
        ]);
        assert.deepEqual(page.followUps(), ['4', '3', '75 %']);
        assert.equal(page.el['cu-11-wait-rows'].children[0].children[2].className, 'number');
    });

test('2: the page sends only the period, never the physician: the server takes it from the session (criterion 1)',
    async () => {
        const page = fixture();
        const { request, requests } = recording(createDemoRequest());
        await startMetricsPage(page.document, request, {today: TODAY});

        page.fill({from: '2026-12-01', to: '2026-12-10'});
        await page.submit();

        const queries = requests.filter(line => line.includes('/api/metrics/'));
        assert.equal(queries.length, 2);
        for (const line of queries) {
            const url = new URL(line.slice('GET '.length), 'https://example.invalid');
            assert.deepEqual([...url.searchParams.keys()], ['from', 'to']);
        }
        assert.ok(requests.every(line => line.startsWith('GET ')));   // the page only reads (D-63)
    });

test('3: a period without requests shows empty indicators and no error (A1, criterion 3)', async () => {
    const page = fixture();
    await startMetricsPage(page.document, createDemoRequest(), {today: TODAY});

    page.fill({from: '2026-10-01', to: '2026-10-31'});
    await page.submit();

    assert.deepEqual(page.rows('wait-rows'), [
        ['URGENT', '0', '–'],
        ['PREFERENTIAL', '0', '–'],
        ['ROUTINE', '0', '–'],
    ]);
    assert.deepEqual(page.rows('resource-rows'), []);
    assert.deepEqual(page.followUps(), ['0', '0', '–']);
    assert.equal(page.status.textContent, 'No activity in this period.');
    assert.equal(page.status.attributes.role, 'status');
    assert.equal(page.section.hidden, false);
});

test('4: applying another period sends it and shows its metrics', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startMetricsPage(page.document, request, {today: TODAY});
    page.fill({from: '2026-10-01', to: '2026-10-31'});
    await page.submit();

    page.fill({from: '2026-12-01', to: '2026-12-10'});
    await page.submit();

    assert.equal(requests.at(-1), 'GET /api/metrics/physician?from=2026-12-01&to=2026-12-10');
    assert.equal(page.status.textContent, 'Metrics of 2026-12-01 to 2026-12-10.');
    assert.equal(page.rows('resource-rows').length, 3);
    assert.deepEqual(page.followUps(), ['4', '3', '75 %']);
});

test('5: an invalid period is rejected on the client and no request is sent', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startMetricsPage(page.document, request, {today: TODAY});

    page.fill({from: '2026-12-10', to: '2026-12-09'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The start date must not be after the end date.');

    page.fill({from: '2025-12-11', to: '2026-12-12'});   // 367 days
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The period must not be longer than 366 days.');

    assert.deepEqual(requests, ['GET /api/auth/me', DEFAULT_QUERY]);
    assert.equal(page.rows('resource-rows').length, 3);   // the metrics on screen stay
});

test('6: the server repeats the period check and the page shows its message (E1)', async () => {
    const demo = createDemoRequest();
    await assert.rejects(demo('/api/metrics/physician?from=2026-12-10&to=2026-12-09'),
        {status: 400, field: 'to', message: 'The end of the period is before its start'});
    await assert.rejects(demo('/api/metrics/physician?from=2025-12-11&to=2026-12-12'),
        {status: 400, field: 'to', message: 'The period is longer than 366 days'});
    await assert.rejects(demo('/api/metrics/physician?from=yesterday'), {status: 400});

    const page = fixture();
    let allowed = true;
    await startMetricsPage(page.document, async (path, options) => {
        if (!allowed && path.startsWith('/api/metrics/')) {
            throw Object.assign(new Error('The period is longer than 366 days'), {status: 400, field: 'to'});
        }
        return demo(path, options);
    }, {today: TODAY});

    allowed = false;
    await page.submit();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The period is longer than 366 days');
    assert.equal(page.section.hidden, false);   // a 400 keeps the page working
});

test('7: E2: a user without the physician role sees the message and no metrics', async () => {
    const page = fixture();
    const demo = createDemoRequest('ADMISSIONS');
    const { request, requests } = recording(demo);
    await startMetricsPage(page.document, request, {today: TODAY});

    assert.equal(page.section.hidden, true);
    assert.deepEqual(page.rows('wait-rows'), []);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['GET /api/auth/me']);
    await assert.rejects(demo('/api/metrics/physician'), {status: 403});   // the server checks it again
});

test('8: a 403 of the server while filtering hides the metrics', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    let allowed = true;
    await startMetricsPage(page.document, async (path, options) => {
        if (!allowed && path.startsWith('/api/metrics/')) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, options);
    }, {today: TODAY});
    assert.equal(page.rows('resource-rows').length, 3);

    allowed = false;   // for example, the role was removed by an administrator (CU-18)
    await page.submit();

    assert.equal(page.section.hidden, true);
    assert.deepEqual(page.rows('wait-rows'), []);
    assert.deepEqual(page.rows('resource-rows'), []);
    assert.deepEqual(page.followUps(), ['0', '0', '–']);
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
});

test('9: a finished session leaves api.js sending the browser to the login page', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('Your session has ended. Log in again.'), {status: 401});
    const requests = [];
    await startMetricsPage(page.document, async path => {
        requests.push(path);
        throw ended;
    }, {today: TODAY});

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.section.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('10: the helpers: last 30 days, the period checks, the query string and the empty values', () => {
    assert.deepEqual(lastDays(new Date(2026, 11, 13)), {from: '2026-11-14', to: '2026-12-13'});
    assert.deepEqual(lastDays(new Date(2026, 0, 1)), {from: '2025-12-03', to: '2026-01-01'});
    assert.deepEqual(validate({from: '', to: ''}), []);
    assert.deepEqual(validate({from: '2026-12-01', to: '2026-12-01'}), []);
    assert.deepEqual(validate({from: '2025-12-12', to: '2026-12-12'}), []);   // 366 days
    assert.equal(validate({from: '2025-12-11', to: '2026-12-12'}).length, 1);   // 367 days
    assert.equal(toQuery({from: '', to: ''}), '');
    assert.equal(toQuery({from: '2026-12-01'}), '?from=2026-12-01');
    assert.equal(toQuery({from: '2026-12-01', to: '2026-12-10'}), '?from=2026-12-01&to=2026-12-10');
    assert.equal(formatValue(null), '–');
    assert.equal(formatValue(0), '0');
    assert.equal(formatValue(66.67, ' %'), '66.67 %');
});

test('11: the demo runs the page without a server, also for a user without the role', async () => {
    const physician = fixture();
    await startMetricsPage(physician.document, createDemoRequest('PHYSICIAN'), {today: TODAY});
    assert.equal(physician.section.hidden, false);
    assert.deepEqual(physician.followUps(), ['4', '3', '75 %']);

    const admissions = fixture();
    await startMetricsPage(admissions.document, createDemoRequest('ADMISSIONS'), {today: TODAY});
    assert.equal(admissions.section.hidden, true);
    assert.equal(admissions.status.textContent, 'You are not allowed to do this.');

    await assert.rejects(createDemoRequest()('/api/metrics/physician', {method: 'POST'}), {status: 405});
});
