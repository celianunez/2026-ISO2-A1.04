import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-03/cu-03.js', import.meta.url), 'utf8');
const {startPatientHistoryPage} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const HISTORY = '/api/reports/patient/history';
const TESTS = [
    {requestId: 83, testTypeCode: 'RX-THORAX', performedOn: '2026-12-07', report: 'PENDING'},
    {requestId: 41, testTypeCode: 'US-ABD', performedOn: '2026-12-04', report: 'AVAILABLE'},
];
const SIGNED = {requestId: 41, version: 1, findings: 'Fictitious signed findings', conclusion: 'Fictitious conclusion',
    signerId: 'DEMO-PHYSICIAN-01', signedAt: '2026-12-04T11:30:00Z'};

class Element {
    children = [];
    events = {};
    attributes = {};
    textContent = '';
    value = '';
    hidden = true;

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
}

function page() {
    const ids = ['panel', 'status', 'table', 'rows', 'empty', 'detail', 'detail-status', 'report', 'from', 'to',
        'type', 'filters', 'clear'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element(id)]));
    elements.filters.reset = () => {
        for (const id of ['from', 'to', 'type']) elements[id].value = '';
    };
    return {
        elements,
        document: {createElement: tag => new Element(tag), getElementById: id => elements[id.slice(8)]},
        submit: () => elements.filters.events.submit({preventDefault() {}}),
        open: () => elements.rows.children[1].children[2].children.find(node => node.tag === 'button').events.click(),
    };
}

function stub(options = {}) {
    const paths = [];
    const roleChecks = [];
    const roles = options.roles ?? ['PATIENT'];
    return {
        paths,
        roleChecks,
        requireUser: async expected => {
            roleChecks.push(expected);
            if (!expected.some(role => roles.includes(role))) {
                throw Object.assign(new Error('Patient role is required.'), {status: 403});
            }
            return {roles};
        },
        request: async path => {
            paths.push(path);
            if (path === HISTORY + '/41') {
                if (options.detailStatus) throw Object.assign(new Error('Detail failed'), {status: options.detailStatus});
                return Object.hasOwn(options, 'report') ? options.report : SIGNED;
            }
            const url = new URL(path, 'https://stub.test');
            assert.equal(url.pathname, HISTORY);
            const from = url.searchParams.get('from');
            const to = url.searchParams.get('to');
            const type = url.searchParams.get('testTypeCode');
            return TESTS.filter(item => (!from || item.performedOn >= from) && (!to || item.performedOn <= to)
                && (!type || item.testTypeCode === type));
        },
    };
}

test('the patient sees newest first and a pending test has no report action', async () => {
    const p = page();
    const api = stub({roles: ['PHYSICIAN', 'PATIENT']});
    await startPatientHistoryPage(p.document, api);
    const {elements} = p;
    assert.equal(elements.panel.hidden, false);
    assert.deepEqual(api.roleChecks, [['PATIENT']]);
    assert.deepEqual(api.paths, [HISTORY]);
    assert.deepEqual(elements.rows.children.map(row => row.children[0].children[0].dateTime),
        ['2026-12-07', '2026-12-04']);
    const pending = elements.rows.children[0].children[2];
    assert.equal(pending.textContent, 'Pending');
    assert.equal(pending.children.length, 0);
});

test('date and type filters compose, include both bounds and can be cleared', async () => {
    const p = page();
    const api = stub();
    await startPatientHistoryPage(p.document, api);
    const {elements} = p;
    elements.from.value = '2026-12-04';
    elements.to.value = '2026-12-04';
    elements.type.value = ' US-ABD ';
    await p.submit();
    assert.equal(api.paths.at(-1), HISTORY + '?from=2026-12-04&to=2026-12-04&testTypeCode=US-ABD');
    assert.deepEqual(elements.rows.children.map(row => row.children[1].textContent), ['US-ABD']);
    await elements.clear.events.click();
    assert.equal(api.paths.at(-1), HISTORY);
    assert.equal(elements.rows.children.length, 2);
});

test('no matches show an empty state and reversed dates do not send a request', async () => {
    const p = page();
    const api = stub();
    await startPatientHistoryPage(p.document, api);
    p.elements.type.value = 'MG-BREAST';
    await p.submit();
    assert.equal(p.elements.empty.hidden, false);
    assert.equal(p.elements.table.hidden, true);
    p.elements.from.value = '2026-12-08';
    p.elements.to.value = '2026-12-07';
    await p.submit();
    assert.equal(api.paths.length, 2);
    assert.equal(p.elements.status.attributes.role, 'alert');
});

test('reversed dates keep the validation error when an earlier history request resolves', async () => {
    const p = page();
    const api = stub();
    const request = api.request;
    const paths = [];
    let finish;
    api.request = path => {
        paths.push(path);
        return path === HISTORY + '?from=2026-12-06'
            ? new Promise(resolve => { finish = resolve; })
            : request(path);
    };
    await startPatientHistoryPage(p.document, api);
    const {elements} = p;

    elements.from.value = '2026-12-06';
    const loading = p.submit();
    elements.to.value = '2026-12-05';
    await p.submit();
    finish([TESTS[0]]);
    await loading;

    assert.deepEqual(paths, [HISTORY, HISTORY + '?from=2026-12-06']);
    assert.equal(elements.status.attributes.role, 'alert');
    assert.equal(elements.status.textContent, 'The end date must be on or after the start date.');
    assert.equal(elements.table.hidden, true);
    assert.equal(elements.rows.children.length, 0);
});

test('the detail renders only the signed projection even when the fixture has a newer draft', async () => {
    const p = page();
    const latestDraft = {version: 2, findings: 'Unsigned draft must stay private'};
    const api = stub({report: {...SIGNED, latestDraft, draftId: 99, revision: 3}});
    await startPatientHistoryPage(p.document, api);
    await p.open();
    assert.deepEqual(api.paths, [HISTORY, HISTORY + '/41']);
    const report = p.elements.report.children[0].children;
    assert.deepEqual(report.filter(node => node.tag === 'dd').slice(0, 4).map(node => node.textContent),
        ['1', SIGNED.findings, SIGNED.conclusion, SIGNED.signerId]);
    assert.equal(JSON.stringify(report).includes(latestDraft.findings), false);
    assert.equal(report.at(-1).children[0].dateTime, SIGNED.signedAt);
});

test('a report that becomes pending keeps the authorized history visible', async () => {
    const p = page();
    await startPatientHistoryPage(p.document, stub({report: undefined}));
    await p.open();
    assert.equal(p.elements['detail-status'].textContent, 'This report is still pending.');
    assert.equal(p.elements.table.hidden, false);
    assert.equal(p.elements.report.children.length, 0);
});

for (const [status, message] of [
    [403, 'You are not allowed to open this report.'],
    [404, 'This test was not found or has not been performed.'],
]) {
    test('detail ' + status + ' displays an error without hiding the history', async () => {
        const p = page();
        await startPatientHistoryPage(p.document, stub({detailStatus: status}));
        await p.open();
        assert.equal(p.elements['detail-status'].textContent, message);
        assert.equal(p.elements.table.hidden, false);
        assert.equal(p.elements.rows.children.length, 2);
    });
}

test('a non-patient cannot request the history', async () => {
    const p = page();
    const api = stub({roles: ['PHYSICIAN']});
    await startPatientHistoryPage(p.document, api);
    assert.deepEqual(api.paths, []);
    assert.equal(p.elements.panel.hidden, true);
    assert.equal(p.elements.status.attributes.role, 'alert');
});

test('a late detail response cannot reopen the report after a filter change', async () => {
    const p = page();
    const api = stub();
    const request = api.request;
    let finish;
    api.request = path => path === HISTORY + '/41' ? new Promise(resolve => { finish = resolve; }) : request(path);
    await startPatientHistoryPage(p.document, api);
    const opening = p.open();
    p.elements.type.value = 'RX-THORAX';
    await p.submit();
    finish(SIGNED);
    await opening;
    assert.equal(p.elements.detail.hidden, true);
    assert.equal(p.elements.report.children.length, 0);
});
