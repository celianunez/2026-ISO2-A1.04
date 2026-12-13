// CU-11-C (#257): operational metrics of the requests of the physician of the session, against a server stub.
// Run: node --test radio-app/src/test/js/
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-11/cu-11.js', import.meta.url), 'utf8',
);
const {
    createDemoRequest, formatValue, hospitalDay, startMetricsPage, toQuery, validate,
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

/** The clock of the stub server: 13/12/2026 at 12:00 in Madrid, so its default period is 14/11 to 13/12. */
const NOW = () => new Date('2026-12-13T11:00:00Z');
/** The first query carries no dates: the server chooses the period (D-63). */
const FIRST_QUERY = 'GET /api/metrics/physician';
const demoServer = (role = 'PHYSICIAN', now = NOW) => createDemoRequest(role, {now});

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
        const { request, requests } = recording(demoServer());
        await startMetricsPage(page.document, request);

        assert.equal(page.section.hidden, false);
        assert.deepEqual(requests, ['GET /api/auth/me', FIRST_QUERY]);
        assert.equal(page.status.textContent, 'Metrics of 2026-11-14 to 2026-12-13.');
        assert.equal(page.status.attributes.role, 'status');
        assert.deepEqual([page.el['cu-11-from'].value, page.el['cu-11-to'].value], ['2026-11-14', '2026-12-13']);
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
        const { request, requests } = recording(demoServer());
        await startMetricsPage(page.document, request);

        page.fill({from: '2026-12-01', to: '2026-12-10'});
        await page.submit();

        const queries = requests.filter(line => line.includes('/api/metrics/'));
        assert.equal(queries.length, 2);
        const keys = queries.map(line => [...new URL(line.slice('GET '.length), 'https://example.invalid')
            .searchParams.keys()]);
        assert.deepEqual(keys, [[], ['from', 'to']]);   // the server's default period, then the chosen one
        assert.ok(requests.every(line => line.startsWith('GET ')));   // the page only reads (D-63)
    });

test('3: a period without requests shows empty indicators and no error (A1, criterion 3)', async () => {
    const page = fixture();
    await startMetricsPage(page.document, demoServer());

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
    const { request, requests } = recording(demoServer());
    await startMetricsPage(page.document, request);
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
    const { request, requests } = recording(demoServer());
    await startMetricsPage(page.document, request);

    page.fill({from: '2026-12-10', to: '2026-12-09'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The start date must not be after the end date.');

    page.fill({from: '2025-12-11', to: '2026-12-12'});   // 367 days
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The period must not be longer than 366 days.');

    assert.deepEqual(requests, ['GET /api/auth/me', FIRST_QUERY]);
    assert.equal(page.rows('resource-rows').length, 3);   // the metrics on screen stay
});

test('6: the server repeats the period check and the page shows its message (E1)', async () => {
    const demo = demoServer();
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
    });

    allowed = false;
    await page.submit();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The period is longer than 366 days');
    assert.equal(page.section.hidden, false);   // a 400 keeps the page working
});

test('7: E2: a user without the physician role sees the message and no metrics', async () => {
    const page = fixture();
    const demo = demoServer('ADMISSIONS');
    const { request, requests } = recording(demo);
    await startMetricsPage(page.document, request);

    assert.equal(page.section.hidden, true);
    assert.deepEqual(page.rows('wait-rows'), []);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['GET /api/auth/me']);
    await assert.rejects(demo('/api/metrics/physician'), {status: 403});   // the server checks it again
});

test('8: a 403 of the server while filtering hides the metrics', async () => {
    const page = fixture();
    const demo = demoServer();
    let allowed = true;
    await startMetricsPage(page.document, async (path, options) => {
        if (!allowed && path.startsWith('/api/metrics/')) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, options);
    });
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
    });

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.section.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('10: the helpers: the hospital day, the period checks, the query string and the empty values', () => {
    assert.equal(hospitalDay(new Date('2026-12-13T22:59:00Z')), '2026-12-13');   // 23:59 in Madrid (UTC+1)
    assert.equal(hospitalDay(new Date('2026-12-13T23:30:00Z')), '2026-12-14');   // 00:30 in Madrid
    assert.equal(hospitalDay(new Date('2026-06-30T22:30:00Z')), '2026-07-01');   // summer time (UTC+2)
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
    await startMetricsPage(physician.document, demoServer('PHYSICIAN'));
    assert.equal(physician.section.hidden, false);
    assert.deepEqual(physician.followUps(), ['4', '3', '75 %']);

    const admissions = fixture();
    await startMetricsPage(admissions.document, demoServer('ADMISSIONS'));
    assert.equal(admissions.section.hidden, true);
    assert.equal(admissions.status.textContent, 'You are not allowed to do this.');

    await assert.rejects(demoServer()('/api/metrics/physician', {method: 'POST'}), {status: 405});
});

test('12: around midnight in Madrid, a browser in another time zone gets the period of the server (D-63)', async () => {
    const zone = process.env.TZ;
    process.env.TZ = 'America/New_York';   // there it is still 13/12 at 18:30
    try {
        const page = fixture();
        const now = () => new Date('2026-12-13T23:30:00Z');   // 00:30 of 14/12 in Madrid
        const { request, requests } = recording(demoServer('PHYSICIAN', now));
        await startMetricsPage(page.document, request);

        assert.deepEqual(requests, ['GET /api/auth/me', FIRST_QUERY]);   // the browser sends no dates
        assert.deepEqual([page.el['cu-11-from'].value, page.el['cu-11-to'].value], ['2026-11-15', '2026-12-14']);
        assert.equal(page.status.textContent, 'Metrics of 2026-11-15 to 2026-12-14.');
    } finally {
        if (zone === undefined) delete process.env.TZ; else process.env.TZ = zone;
    }
});

test('13: a failure of the first load that is not a permission problem leaves the form to retry', async () => {
    const page = fixture();
    const demo = demoServer();
    let failures = 1;
    const requests = [];
    await startMetricsPage(page.document, async (path, options) => {
        requests.push(path);
        if (path.startsWith('/api/metrics/') && failures-- > 0) {
            throw Object.assign(new Error('The server could not answer.'), {status: 500});
        }
        return demo(path, options);
    });

    assert.equal(page.section.hidden, false);   // the physician can retry without reloading
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The server could not answer.');
    assert.deepEqual(page.rows('wait-rows'), []);

    page.fill({from: '2026-12-01', to: '2026-12-10'});
    await page.submit();

    assert.equal(requests.at(-1), '/api/metrics/physician?from=2026-12-01&to=2026-12-10');
    assert.equal(page.status.attributes.role, 'status');
    assert.deepEqual(page.followUps(), ['4', '3', '75 %']);

    // If the session itself cannot be checked, nothing is shown: the role was never verified.
    const unverified = fixture();
    await startMetricsPage(unverified.document, async () => {
        throw Object.assign(new Error('The server could not answer.'), {status: 500});
    });
    assert.equal(unverified.section.hidden, true);
    assert.equal(unverified.status.textContent, 'The server could not answer.');
});
