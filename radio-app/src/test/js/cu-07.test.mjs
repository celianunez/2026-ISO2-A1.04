import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-07/cu-07.js', import.meta.url), 'utf8',
);
const { createDemoRequest, describePeriod, startFollowUpPage, toPeriod, validateOrder, validateRecurrence } =
    await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const TODAY = '2026-12-02';

const TAGS = {
    'cu-07-status': 'p',
    'cu-07-form': 'form',
    'cu-07-patient': 'input',
    'cu-07-test-type': 'select',
    'cu-07-priority': 'select',
    'cu-07-indication': 'textarea',
    'cu-07-justification': 'textarea',
    'cu-07-every': 'input',
    'cu-07-unit': 'select',
    'cu-07-first-date': 'input',
    'cu-07-end-kind': 'select',
    'cu-07-repetitions': 'input',
    'cu-07-end-date': 'input',
    'cu-07-confirm': 'button',
    'cu-07-cancel': 'button',
    'cu-07-edit': 'form',
    'cu-07-edit-title': 'legend',
    'cu-07-edit-every': 'input',
    'cu-07-edit-unit': 'select',
    'cu-07-edit-end-kind': 'select',
    'cu-07-edit-repetitions': 'input',
    'cu-07-edit-end-date': 'input',
    'cu-07-edit-save': 'button',
    'cu-07-edit-cancel': 'button',
    'cu-07-list': 'section',
    'cu-07-series': 'ul',
};

const ORDER_FIELDS = {
    patientId: 'cu-07-patient', testTypeCode: 'cu-07-test-type', priority: 'cu-07-priority',
    clinicalIndication: 'cu-07-indication', justification: 'cu-07-justification', every: 'cu-07-every',
    unit: 'cu-07-unit', firstDate: 'cu-07-first-date', endKind: 'cu-07-end-kind', repetitions: 'cu-07-repetitions',
    endDate: 'cu-07-end-date',
};

const EDIT_FIELDS = {
    every: 'cu-07-edit-every', unit: 'cu-07-edit-unit', endKind: 'cu-07-edit-end-kind',
    repetitions: 'cu-07-edit-repetitions', endDate: 'cu-07-edit-end-date',
};

class Element {
    children = [];
    events = {};
    attributes = {};
    value = '';
    textContent = '';
    hidden = false;
    disabled = false;

    constructor(tag) { this.tag = tag; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this.attributes[name] = value; }
    addEventListener(name, callback) { this.events[name] = callback; }
    focus() {}

    descendants() {
        return this.children.flatMap(child => [child, ...child.descendants()]);
    }

    querySelectorAll(tags) {
        return this.descendants().filter(child => tags.split(', ').includes(child.tag));
    }
}

function fixture() {
    const el = Object.fromEntries(Object.entries(TAGS).map(([id, tag]) => [id, new Element(tag)]));
    for (const id of ['cu-07-form', 'cu-07-edit', 'cu-07-list']) el[id].hidden = true;
    el['cu-07-status'].textContent = 'Loading…';
    el['cu-07-form'].append(...Object.values(ORDER_FIELDS).map(id => el[id]), el['cu-07-confirm'], el['cu-07-cancel']);
    el['cu-07-edit'].append(el['cu-07-edit-title'], ...Object.values(EDIT_FIELDS).map(id => el[id]),
        el['cu-07-edit-save'], el['cu-07-edit-cancel']);
    el['cu-07-list'].append(el['cu-07-series']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = (ids, values) => {
        for (const [name, value] of Object.entries(values)) el[ids[name]].value = value;
    };
    const items = () => el['cu-07-series'].children;
    const summaries = () => items().map(item => item.children[0]?.textContent ?? item.textContent);
    const dates = index => items()[index].children[1].children.map(date => date.textContent);
    const buttons = index => items()[index].children[2].children;
    const button = (index, label) => buttons(index).find(candidate => candidate.textContent === label);
    return {
        document, el, summaries, dates, buttons, button,
        status: el['cu-07-status'],
        form: el['cu-07-form'],
        edit: el['cu-07-edit'],
        list: el['cu-07-list'],
        fillOrder: values => fill(ORDER_FIELDS, values),
        fillEdit: values => fill(EDIT_FIELDS, values),
        options: id => el[id].children.map(option => [option.value, option.textContent]),
        confirm: () => el['cu-07-form'].events.submit({preventDefault() {}}),
        cancel: () => el['cu-07-cancel'].events.click(),
        save: () => el['cu-07-edit'].events.submit({preventDefault() {}}),
    };
}

/** Starts the page on a server stub, recording every request as `METHOD path` and the bodies sent. */
async function start(demo = createDemoRequest()) {
    const page = fixture();
    const requests = [];
    const bodies = [];
    await startFollowUpPage(page.document, (path, init) => {
        requests.push((init?.method || 'GET') + ' ' + path);
        if (init?.body !== undefined) bodies.push(structuredClone(init.body));
        return demo(path, init);
    }, {today: TODAY});
    return { ...page, demo, requests, bodies };
}

const LOAD = ['GET /api/auth/me', 'GET /api/catalogue/test-types', 'GET /api/config/priority-levels',
    'GET /api/requests/series'];

const VALID = Object.freeze({
    patientId: 'DEMO-PATIENT-001',
    testTypeCode: 'RX-THORAX',
    priority: 'ROUTINE',
    clinicalIndication: 'Nodule follow-up',
    justification: 'Check the size of the nodule',
    every: '3',
    unit: 'M',
    firstDate: TODAY,
    endKind: 'repetitions',
    repetitions: '4',
    endDate: '',
});

/** A page with the series of {@link VALID} already ordered. */
async function withSeries() {
    const page = await start();
    page.fillOrder(VALID);
    await page.confirm();
    return page;
}

test('C-01 a session without the physician role sees the message of the server and no form (E4)', async () => {
    const page = await start(createDemoRequest('ADMISSIONS'));

    assert.equal(page.form.hidden, true);
    assert.equal(page.list.hidden, true);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(page.requests, ['GET /api/auth/me']);
    await assert.rejects(page.demo('/api/requests/series'), {status: 403});
});

test('C-02 only the test types suitable for follow-up are offered, priorities most urgent first (step 1)', async () => {
    const page = await start();

    assert.deepEqual(page.requests, LOAD);
    assert.equal(page.form.hidden, false);
    assert.deepEqual(page.options('cu-07-test-type'), [
        ['', 'Choose…'], ['CT-ABD-C', 'Abdominal CT with contrast'], ['RX-THORAX', 'Chest X-ray'],
    ]);
    assert.deepEqual(page.options('cu-07-priority'), [
        ['', 'Choose…'], ['URGENT', 'Urgent'], ['PREFERENTIAL', 'Preferential'], ['ROUTINE', 'Routine'],
    ]);
    assert.equal(page.el['cu-07-first-date'].value, TODAY);
    assert.equal(page.el['cu-07-end-kind'].value, 'repetitions');
    assert.equal(page.list.hidden, false);
    assert.deepEqual(page.summaries(), ['You have no follow-up series.']);
});

test('C-03 missing fields and an invalid recurrence are named and nothing is sent', async () => {
    const page = await start();

    page.fillOrder({...VALID, justification: ' ', every: '0', firstDate: '2026-12-01', repetitions: ''});
    await page.confirm();

    assert.deepEqual(page.requests, LOAD);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'Mandatory field missing: justification. '
        + 'The interval must be a whole number from 1. The first date cannot be in the past. '
        + 'The number of repetitions must be a whole number from 1.');
    assert.deepEqual(validateOrder(VALID, TODAY), []);
    assert.deepEqual(validateRecurrence({every: '2', endKind: 'endDate', endDate: '', firstDate: TODAY}, TODAY),
        ['The end date is required.']);
    assert.deepEqual(validateRecurrence({every: '2', endKind: 'endDate', endDate: '2026-12-01', firstDate: TODAY},
        TODAY), ['The end date cannot be before the first date.']);
});

test('C-04 every 3 months, 4 times: the exact body, 4 dates and the first request created today (main flow)', async () => {
    const page = await withSeries();

    assert.deepEqual(page.requests, [...LOAD, 'POST /api/requests/series', 'GET /api/requests/series']);
    assert.deepEqual(page.bodies, [{
        patientId: 'DEMO-PATIENT-001', testTypeCode: 'RX-THORAX', clinicalIndication: 'Nodule follow-up',
        justification: 'Check the size of the nodule', priority: 'ROUTINE', firstDate: TODAY, interval: 'P3M',
        repetitions: 4, endDate: null,
    }]);
    assert.equal(page.status.attributes.role, 'status');
    assert.equal(page.status.textContent, 'Series 1 ordered with 4 dates; 1 request created today.');
    assert.deepEqual(page.summaries(), ['Series 1 · Chest X-ray · patient DEMO-PATIENT-001 · every 3 months · Active']);
    assert.deepEqual(page.dates(0), ['2026-12-02 (request 101)', '2027-03-02', '2027-06-02', '2027-09-02']);
    assert.deepEqual(page.buttons(0).map(button => button.textContent), ['Suspend', 'Change recurrence']);
    assert.equal(page.el['cu-07-patient'].value, '');
    assert.equal(page.el['cu-07-first-date'].value, TODAY);
    assert.equal(page.el['cu-07-confirm'].disabled, false);
});

test('C-05 weekly until an end date sends the end date and no repetitions', async () => {
    const page = await start();

    page.fillOrder({...VALID, every: '2', unit: 'W', firstDate: '2026-12-10', endKind: 'endDate', repetitions: '',
        endDate: '2027-01-07'});
    await page.confirm();

    assert.deepEqual(page.bodies.map(body => [body.interval, body.repetitions, body.endDate]),
        [['P2W', null, '2027-01-07']]);
    assert.equal(page.status.textContent, 'Series 1 ordered with 3 dates.');
    assert.deepEqual(page.summaries(), ['Series 1 · Chest X-ray · patient DEMO-PATIENT-001 · every 2 weeks · Active']);
    assert.deepEqual(page.dates(0), ['2026-12-10', '2026-12-24', '2027-01-07']);
});

test('C-06 a rejection of the server shows its message and keeps what the physician typed (E1, E2)', async () => {
    const page = await start();

    page.fillOrder({...VALID, patientId: 'DEMO-PATIENT-002'});
    await page.confirm();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The patient DEMO-PATIENT-002 is not active');
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-07-patient'].value, 'DEMO-PATIENT-002');
    assert.equal(page.el['cu-07-every'].value, '3');
    assert.equal(page.el['cu-07-confirm'].disabled, false);
});

test('C-07 suspending a series keeps its requests and leaves no suspend or change button (A1)', async () => {
    const page = await withSeries();

    await page.button(0, 'Suspend').events.click();

    assert.deepEqual(page.requests.slice(-2), ['POST /api/requests/series/1/suspend', 'GET /api/requests/series']);
    assert.equal(page.status.textContent,
        'Series 1 suspended. No more requests will be created; the created ones are kept.');
    assert.deepEqual(page.summaries(), ['Series 1 · Chest X-ray · patient DEMO-PATIENT-001 · every 3 months · Suspended']);
    assert.deepEqual(page.dates(0), ['2026-12-02 (request 101)']);
    assert.deepEqual(page.buttons(0), []);
});

test('C-08 changing the recurrence sends it, recalculates the dates and closes the form (A2)', async () => {
    const page = await withSeries();

    page.button(0, 'Change recurrence').events.click();
    assert.equal(page.edit.hidden, false);
    assert.equal(page.el['cu-07-edit-title'].textContent, 'Change series 1');
    assert.equal(page.el['cu-07-edit-every'].value, '3');
    assert.equal(page.el['cu-07-edit-unit'].value, 'M');
    assert.equal(page.el['cu-07-edit-repetitions'].value, '4');

    page.fillEdit({every: '1', repetitions: '3'});
    await page.save();

    assert.deepEqual(page.requests.slice(-2), ['PUT /api/requests/series/1', 'GET /api/requests/series']);
    assert.deepEqual(page.bodies.at(-1), {interval: 'P1M', repetitions: 3, endDate: null});
    assert.equal(page.status.textContent, 'Series 1 changed: every month, active.');
    assert.equal(page.edit.hidden, true);
    assert.deepEqual(page.dates(0), ['2026-12-02 (request 101)', '2027-01-02', '2027-02-02']);
});

test('C-09 an invalid change is named and nothing is sent; cancel closes the form', async () => {
    const page = await withSeries();
    page.button(0, 'Change recurrence').events.click();
    const before = page.requests.length;

    page.fillEdit({every: '', endKind: 'endDate', endDate: ''});
    await page.save();

    assert.equal(page.requests.length, before);
    assert.equal(page.status.textContent, 'The interval must be a whole number from 1. The end date is required.');
    page.el['cu-07-edit-cancel'].events.click();
    assert.equal(page.edit.hidden, true);
    assert.equal(page.status.textContent, 'Change cancelled. Nothing was saved.');
});

test('C-10 a change rejected by the server shows its message and keeps the form open (E2)', async () => {
    const page = await withSeries();
    page.button(0, 'Change recurrence').events.click();

    page.fillEdit({endKind: 'endDate', repetitions: '', endDate: '2026-11-01'});
    await page.save();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The end date cannot be before the first date');
    assert.equal(page.edit.hidden, false);
    assert.equal(page.form.hidden, false);
});

test('C-11 a finished series can be changed but not suspended; the list is newest first (A3)', async () => {
    const page = await start();
    page.fillOrder({...VALID, repetitions: '1'});
    await page.confirm();
    page.fillOrder({...VALID, testTypeCode: 'CT-ABD-C', firstDate: '2026-12-09'});
    await page.confirm();

    assert.deepEqual(page.summaries(), [
        'Series 2 · Abdominal CT with contrast · patient DEMO-PATIENT-001 · every 3 months · Active',
        'Series 1 · Chest X-ray · patient DEMO-PATIENT-001 · every 3 months · Finished',
    ]);
    assert.deepEqual(page.buttons(1).map(button => button.textContent), ['Change recurrence']);
    await assert.rejects(page.demo('/api/requests/series/1/suspend', {method: 'POST'}), {status: 400});
});

test('C-11b a 403 on one series keeps the list and the form; a 403 on ordering hides the page (E3, E4)', async () => {
    const demo = createDemoRequest();
    let refuse = false;
    const page = await start(async (path, init) => {
        if (refuse && init?.method) {
            throw Object.assign(new Error('Only the physician who ordered the series can change it'), {status: 403});
        }
        return demo(path, init);
    });
    page.fillOrder(VALID);
    await page.confirm();
    refuse = true;

    await page.button(0, 'Suspend').events.click();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'Only the physician who ordered the series can change it');
    assert.equal(page.list.hidden, false);
    assert.equal(page.form.hidden, false);
    assert.equal(page.summaries().length, 1);
    assert.equal(page.button(0, 'Suspend').disabled, false);

    page.fillOrder(VALID);
    await page.confirm();
    assert.equal(page.form.hidden, true);
    assert.equal(page.list.hidden, true);
});

test('C-12 cancel clears the order and sends nothing', async () => {
    const page = await start();

    page.fillOrder(VALID);
    page.cancel();

    assert.deepEqual(page.requests, LOAD);
    assert.equal(page.el['cu-07-patient'].value, '');
    assert.equal(page.el['cu-07-every'].value, '');
    assert.equal(page.el['cu-07-first-date'].value, TODAY);
    assert.equal(page.status.textContent, 'Order cancelled. Nothing was saved.');
});

test('C-13 the interval is written as an ISO period and read back in words, weeks too', () => {
    assert.equal(toPeriod('3', 'M'), 'P3M');
    assert.equal(toPeriod(2, 'W'), 'P2W');
    assert.equal(describePeriod('P1M'), 'every month');
    assert.equal(describePeriod('P1Y6M'), 'every 18 months');
    assert.equal(describePeriod('P14D'), 'every 2 weeks');
    assert.equal(describePeriod('P1W'), 'every week');
    assert.equal(describePeriod('P10D'), 'every 10 days');
    assert.equal(describePeriod('nonsense'), 'nonsense');
});
