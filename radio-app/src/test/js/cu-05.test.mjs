import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-05/cu-05.js', import.meta.url), 'utf8');
const {startPreparationPage} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const TYPES = '/api/catalogue/test-types';
const CALENDAR = '/api/requests/follow-up/calendar';
const ME = '/api/auth/me';

class Element {
    children = [];
    events = {};
    attributes = {};
    textContent = '';
    value = '';
    hidden = true;
    className = '';

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
}

function dom() {
    const ids = {
        'cu-05-status': 'p', 'cu-05-content': 'div', 'cu-05-test-type': 'select',
        'cu-05-show-guides': 'button', 'cu-05-guides-status': 'p', 'cu-05-guides': 'div',
        'cu-05-refresh': 'button', 'cu-05-calendar-status': 'p', 'cu-05-calendar': 'ul',
    };
    const elements = Object.fromEntries(Object.entries(ids).map(([id, tag]) => [id, new Element(tag)]));
    elements['cu-05-content'].hidden = true;
    const document = {
        createElement(tag) { return new Element(tag); },
        getElementById(id) { return elements[id]; },
    };
    return {document, elements};
}

function texts(nodes) {
    return nodes.map(node => node.textContent);
}

function calendarGuideStubs(overrides = {}) {
    return {
        [ME]: {id: 'PAT-1', roles: ['PATIENT']},
        [TYPES]: [{code: 'RX-THORAX', name: 'Chest X-ray'}, {code: 'ECO-ABD', name: 'Abdominal ultrasound'}],
        '/api/catalogue/test-types/RX-THORAX/guides': [
            {testTypeCode: 'RX-THORAX', title: 'Prep', content: 'Remove metal.'}],
        '/api/catalogue/test-types/ECO-ABD/guides': [],
        [CALENDAR]: [{
            seriesId: 10, testTypeCode: 'RX-THORAX', status: 'ACTIVE',
            plannedDates: [{date: '2026-12-15', requestId: null}, {date: '2027-01-15', requestId: 99}],
        }],
        ...overrides,
    };
}

test('C1 loads guides and upcoming follow-up calendar for patient', async () => {
    const {document, elements} = dom();
    const calls = [];
    const responses = calendarGuideStubs();
    const request = async (path) => { calls.push(path); return structuredClone(responses[path]); };

    await startPreparationPage(document, request);

    assert.equal(elements['cu-05-content'].hidden, false);
    assert.deepEqual(calls, [ME, TYPES, CALENDAR]);
    assert.deepEqual(texts(elements['cu-05-test-type'].children),
        ['Chest X-ray (RX-THORAX)', 'Abdominal ultrasound (ECO-ABD)']);
    assert.match(elements['cu-05-calendar'].children[0].children[0].textContent, /Series #10/);
    assert.deepEqual(texts(elements['cu-05-calendar'].children[0].children[2].children),
        ['2026-12-15', '2027-01-15 (request 99)']);
});

test('C2 shows guide for selected test type', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs();
    const request = async (path) => structuredClone(responses[path]);
    await startPreparationPage(document, request);

    elements['cu-05-test-type'].value = 'RX-THORAX';
    await elements['cu-05-show-guides'].events.click();

    assert.equal(elements['cu-05-guides'].children[0].children[0].textContent, 'Prep');
    assert.equal(elements['cu-05-guides'].children[0].children[1].textContent, 'Remove metal.');
});

test('C3 shows empty guide message', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs();
    const request = async (path) => structuredClone(responses[path]);
    await startPreparationPage(document, request);

    elements['cu-05-test-type'].value = 'ECO-ABD';
    await elements['cu-05-show-guides'].events.click();

    assert.equal(elements['cu-05-guides'].children[0].textContent,
        'No preparation guide is available for this test type.');
});

test('C4 shows empty calendar message', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs({[CALENDAR]: []});
    const request = async (path) => structuredClone(responses[path]);
    await startPreparationPage(document, request);

    assert.equal(elements['cu-05-calendar'].children[0].textContent, 'No upcoming follow-up dates.');
    assert.equal(elements['cu-05-calendar-status'].textContent, 'No upcoming follow-up dates.');
});

test('C5 requires patient role / handles forbidden', async () => {
    const {document, elements} = dom();
    const request = async () => {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
    };
    await startPreparationPage(document, request, {requireUser: async () => {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
    }});

    assert.equal(elements['cu-05-content'].hidden, true);
    assert.equal(elements['cu-05-status'].textContent, 'You are not allowed to do this.');
    assert.equal(elements['cu-05-status'].attributes.role, 'alert');
});

test('C6 reports guide load failure', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs();
    const request = async (path) => {
        if (path === '/api/catalogue/test-types/RX-THORAX/guides') {
            throw Object.assign(new Error('Boom'), {status: 500});
        }
        return structuredClone(responses[path]);
    };
    await startPreparationPage(document, request);
    elements['cu-05-test-type'].value = 'RX-THORAX';
    await elements['cu-05-show-guides'].events.click();

    assert.equal(elements['cu-05-guides-status'].textContent, 'Boom');
    assert.equal(elements['cu-05-guides-status'].attributes.role, 'alert');
});

test('C7 offers the test types of the calendar even when they are not in the catalogue', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs({
        [TYPES]: [{code: 'RX-THORAX', name: 'Chest X-ray'}],
        [CALENDAR]: [{
            seriesId: 11, testTypeCode: 'RM-RODILLA', status: 'ACTIVE',
            plannedDates: [{date: '2027-02-01', requestId: null}],
        }],
    });
    const request = async (path) => structuredClone(responses[path]);
    await startPreparationPage(document, request);

    assert.deepEqual(texts(elements['cu-05-test-type'].children),
        ['Chest X-ray (RX-THORAX)', 'RM-RODILLA (RM-RODILLA)']);
});

test('C8 keeps the newest guide response when an earlier request finishes later', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs();
    let resolveDelayedGuides;
    const delayedGuides = new Promise(resolve => { resolveDelayedGuides = resolve; });
    const request = async (path) => {
        if (path === '/api/catalogue/test-types/RX-THORAX/guides') return delayedGuides;
        return structuredClone(responses[path]);
    };
    await startPreparationPage(document, request);

    elements['cu-05-test-type'].value = 'RX-THORAX';
    const delayedLoad = elements['cu-05-show-guides'].events.click();
    elements['cu-05-test-type'].value = 'ECO-ABD';
    await elements['cu-05-show-guides'].events.click();

    assert.equal(elements['cu-05-guides'].children[0].textContent,
        'No preparation guide is available for this test type.');

    resolveDelayedGuides([{testTypeCode: 'RX-THORAX', title: 'Prep', content: 'Remove metal.'}]);
    await delayedLoad;

    assert.equal(elements['cu-05-guides'].children[0].textContent,
        'No preparation guide is available for this test type.');
    assert.equal(elements['cu-05-guides-status'].textContent,
        'No preparation guide is available for this test type.');
});

test('C9 clears a rendered guide when the next test type load fails', async () => {
    const {document, elements} = dom();
    const responses = calendarGuideStubs();
    const request = async (path) => {
        if (path === '/api/catalogue/test-types/ECO-ABD/guides') {
            throw Object.assign(new Error('Boom'), {status: 500});
        }
        return structuredClone(responses[path]);
    };
    await startPreparationPage(document, request);

    elements['cu-05-test-type'].value = 'RX-THORAX';
    await elements['cu-05-show-guides'].events.click();
    assert.equal(elements['cu-05-guides'].children[0].children[0].textContent, 'Prep');

    elements['cu-05-test-type'].value = 'ECO-ABD';
    await elements['cu-05-test-type'].events.change();

    assert.equal(elements['cu-05-guides'].children.length, 0);
    assert.equal(elements['cu-05-guides-status'].textContent, 'Boom');
    assert.equal(elements['cu-05-guides-status'].attributes.role, 'alert');
});
