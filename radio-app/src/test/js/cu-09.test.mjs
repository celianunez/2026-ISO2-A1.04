import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-09/cu-09.js', import.meta.url), 'utf8');
const {startReportsPage, createReportsApi} = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);
// The viewer of CU-25-C is injected into the page, as in the browser (a data: module cannot import by path).
const viewerSource = await readFile(new URL('../../main/resources/static/cu-25/cu-25.js', import.meta.url), 'utf8');
const {createImageViewer} = await import('data:text/javascript;base64,' + Buffer.from(viewerSource).toString('base64'));

const REQUEST = {requestId: 7, testTypeCode: 'RX-THORAX', status: 'NONE'};
const DRAFT = {reportId: 20, draftId: 31, version: 1, revision: 11, status: 'DRAFT',
    findings: 'Demo findings', conclusion: ''};
const SIGNED = {...DRAFT, status: 'SIGNED', signerId: 'DEMO-PHYSICIAN-01', signedAt: '2026-12-05T10:20:00Z'};

class Element {
    children = [];
    events = {};
    value = '';
    hidden = false;
    disabled = false;

    replaceChildren(...children) { this.children = children; }
    setAttribute(name, value) { this[name] = value; }
    removeAttribute(name) { delete this[name]; }
    addEventListener(name, callback) { this.events[name] = callback; }
}

async function setup(overrides = {}, {requireUser = async () => {}, confirm = () => true} = {}) {
    const ids = ['panel', 'status', 'requests', 'detail', 'findings', 'conclusion', 'sign', 'viewer', 'title',
        'execution', 'incidents', 'report-state', 'versions', 'images-status', 'refresh', 'editor', 'history',
        'view-images', 'studies'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element()]));
    for (const id of ['panel', 'detail', 'viewer', 'studies']) elements[id].hidden = true;
    const calls = [];
    const responses = {
        listRequests: () => [structuredClone(REQUEST)],
        getReport: () => ({report: null, execution: {roomOrEquipment: 'RX-1', incidents: []}}),
        saveDraft: (_, content) => ({...DRAFT, ...content}),
        sign: () => SIGNED,
        getVersions: () => [SIGNED],
        getViewer: () => ({status: 'PACS_UNAVAILABLE'}),
        ...overrides,
    };
    const api = Object.fromEntries(Object.entries(responses).map(([name, response]) => [name, async (...args) => {
        calls.push([name, ...args]);
        return response(...args);
    }]));
    await startReportsPage({
        baseURI: 'https://example.invalid/cu-09/',
        createElement: () => new Element(),
        getElementById: id => elements[id.replace('cu-09-', '')],
    }, api, {requireUser, confirm, createImageViewer});
    return {
        elements,
        calls,
        select(id = '7') {
            elements.requests.value = id;
            return elements.requests.events.change();
        },
        input(id, value) {
            elements[id].value = value;
            elements[id].events.input();
        },
        save() { return elements.editor.events.submit({preventDefault() {}}); },
        sign() { return elements.sign.events.click(); },
    };
}

test('a valid request without a report opens the editor and an empty draft can be saved but not signed', async () => {
    const page = await setup();
    assert.match(page.elements.requests.children[1].textContent, /No report/);
    await page.select();
    assert.equal(page.elements.detail.hidden, false);
    assert.equal(page.elements.execution.textContent, 'RX-1');
    assert.equal(page.elements.findings.value, '');

    await page.save();
    assert.deepEqual(page.calls.at(-1), ['saveDraft', 7, {findings: '', conclusion: ''}]);
    assert.match(page.elements.requests.children[1].textContent, /Draft v1/);
    assert.equal(page.elements.sign.disabled, true);
});

test('signing uses the exact saved revision, and unsaved edits must be saved and reviewed first', async () => {
    const page = await setup({getReport: () => ({report: DRAFT}), saveDraft: (_, content) => ({
        ...DRAFT, ...content, revision: 12,
    })});
    await page.select();
    assert.equal(page.elements.sign.disabled, false);
    page.input('findings', 'Amended demo findings');
    assert.equal(page.elements.sign.disabled, true);
    await page.sign();
    assert.equal(page.calls.some(([name]) => name === 'sign'), false);
    await page.save();
    await page.sign();
    assert.deepEqual(page.calls.at(-1), ['sign', 20, {draftId: 31, expectedRevision: 12}]);
    assert.match(page.elements.requests.children[1].textContent, /Signed v1/);
    assert.equal(page.elements.sign.disabled, true);
});

test('refreshing the queue retains the selection and updates its report state after a save', async () => {
    const page = await setup();
    await page.select();
    page.input('findings', 'Unsaved findings');
    await page.elements.refresh.events.click();
    assert.equal(page.elements.findings.value, 'Unsaved findings');
    await page.save();
    assert.match(page.elements.requests.children[1].textContent, /Draft v1/);
});

test('declining confirmation sends no signing request', async () => {
    const page = await setup({getReport: () => ({report: DRAFT})}, {confirm: () => false});
    await page.select();
    await page.sign();
    assert.equal(page.calls.some(([name]) => name === 'sign'), false);
});

test('a stale revision rejection is shown and never triggers signing a different revision', async () => {
    const page = await setup({
        getReport: () => ({report: DRAFT}),
        sign: () => { throw Object.assign(new Error('The draft has changed.'), {status: 400, reason: 'DRAFT_REPLACED'}); },
    });
    await page.select();
    await page.sign();
    assert.deepEqual(page.calls.filter(([name]) => name === 'sign'), [
        ['sign', 20, {draftId: 31, expectedRevision: 11}],
    ]);
    assert.equal(page.elements.status.textContent, 'The draft has changed.');
    assert.equal(page.elements['report-state'].textContent, 'Draft v1');
});

test('editing a signed version creates a new draft and history stays read-only', async () => {
    const page = await setup({
        getReport: () => ({report: SIGNED}),
        saveDraft: (_, content) => ({...DRAFT, ...content, version: 2, draftId: 32, revision: 12}),
    });
    await page.select();
    page.input('conclusion', 'Demo addendum');
    await page.save();
    assert.equal(page.elements['report-state'].textContent, 'Draft v2');
    await page.elements.history.events.click();
    assert.deepEqual(page.calls.at(-1), ['getVersions', 7]);
    assert.match(page.elements.versions.children[0].textContent, /^Signed v1/);
    assert.equal(page.elements.conclusion.value, 'Demo addendum');
});

test('PACS unavailable feedback leaves in-progress report text in the editor', async () => {
    const page = await setup();
    await page.select();
    page.input('findings', 'Unsaved findings');
    await page.elements['view-images'].events.click();
    assert.match(page.elements['images-status'].textContent, /PACS is unavailable/);
    assert.equal(page.elements.findings.value, 'Unsaved findings');
    assert.equal(page.elements.viewer.hidden, true);
});

test('C-12 several studies are listed on the report page and the unsaved report text stays (CU-25-C, A2)', async () => {
    const studies = [
        {studyUid: '1.2.3.2', modality: 'CT', studyDate: '2026-12-06', description: 'Chest CT',
            viewerUrl: 'https://viewer.example/study/1.2.3.2'},
        {studyUid: '1.2.3.1', modality: 'CR', studyDate: '2026-12-05', description: 'Chest X-ray',
            viewerUrl: 'https://viewer.example/study/1.2.3.1'},
    ];
    const page = await setup({getViewer: () => ({status: 'AVAILABLE', viewerUrl: studies[0].viewerUrl, studies})});
    await page.select();
    page.input('findings', 'Unsaved findings');

    await page.elements['view-images'].events.click();

    assert.equal(page.elements.studies.hidden, false);
    assert.equal(page.elements.studies.children.length, 2);
    assert.equal(page.elements.viewer.hidden, true);
    assert.equal(page.elements.findings.value, 'Unsaved findings');
    assert.deepEqual(page.calls.filter(([name]) => name === 'getViewer'), [['getViewer', 7]]);

    await page.select('');
    assert.equal(page.elements.studies.hidden, true, 'another request clears the studies');
});

test('C-13 a denied or missing request on the viewer is a message and keeps the editor (CU-25-C, E2, E3)', async () => {
    for (const status of [403, 404]) {
        const page = await setup({getViewer: () => { throw Object.assign(new Error('refused'), {status}); }});
        await page.select();
        page.input('findings', 'Unsaved findings');

        await page.elements['view-images'].events.click();

        assert.match(page.elements['images-status'].textContent, status === 403 ? /prescribed/ : /not found/);
        assert.equal(page.elements.findings.value, 'Unsaved findings');
        assert.equal(page.elements.status.textContent, '', 'the page itself does not fail');
    }
});

test('a denied initial role never requests reports', async () => {
    const page = await setup({}, {requireUser: async roles => {
        assert.deepEqual(roles, ['PHYSICIAN']);
        throw Object.assign(new Error('Forbidden'), {status: 403});
    }});
    assert.deepEqual(page.calls, []);
    assert.equal(page.elements.panel.hidden, true);
});

test('a forbidden report lookup keeps the selected report and unsaved findings', async () => {
    const other = {requestId: 42, testTypeCode: 'RX-THORAX', status: 'NONE'};
    const page = await setup({
        listRequests: () => [structuredClone(REQUEST), other],
        getReport: requestId => {
            if (requestId === other.requestId) {
                throw Object.assign(new Error('The request belongs to another physician'), {status: 403});
            }
            return {report: DRAFT};
        },
    });
    await page.select();
    page.input('findings', 'Unsaved findings');
    await page.select(String(other.requestId));

    assert.deepEqual(page.calls.at(-1), ['getReport', other.requestId]);
    assert.match(page.elements.status.textContent, /another physician/);
    assert.equal(page.elements.panel.hidden, false);
    assert.equal(page.elements.detail.hidden, false);
    assert.equal(page.elements.requests.value, String(REQUEST.requestId));
    assert.equal(page.elements.findings.value, 'Unsaved findings');
});

test('the adapter uses request ids for reads and a report id plus the draft revision for signing',
    async () => {
        const calls = [];
        const api = createReportsApi((...args) => calls.push(args));
        await api.getReport(7);
        await api.getVersions(7);
        await api.sign(20, {draftId: 31, expectedRevision: 11});
        assert.deepEqual(calls, [
            ['/api/reports/by-request/7'], ['/api/reports/by-request/7/versions'],
            ['/api/reports/20/sign', {method: 'POST', body: {draftId: 31, expectedRevision: 11}}],
        ]);
    });
