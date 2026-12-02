import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-06/cu-06.js', import.meta.url), 'utf8',
);
const { createDemoRequest, startPrescriptionPage, validate, warningsFor } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-06-status': 'p',
    'cu-06-form': 'form',
    'cu-06-patient': 'input',
    'cu-06-test-type': 'select',
    'cu-06-priority': 'select',
    'cu-06-warnings': 'ul',
    'cu-06-indication': 'textarea',
    'cu-06-justification': 'textarea',
    'cu-06-confirm': 'button',
    'cu-06-cancel': 'button',
    'cu-06-result': 'article',
    'cu-06-result-details': 'dl',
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
    el['cu-06-form'].hidden = true;
    el['cu-06-result'].hidden = true;
    el['cu-06-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-06-form'].append(el['cu-06-patient'], el['cu-06-test-type'], el['cu-06-priority'], el['cu-06-warnings'],
        el['cu-06-indication'], el['cu-06-justification'], el['cu-06-confirm'], el['cu-06-cancel']);
    el['cu-06-result'].append(el['cu-06-result-details']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = values => {
        const ids = {patientId: 'cu-06-patient', testTypeCode: 'cu-06-test-type', clinicalIndication: 'cu-06-indication',
            justification: 'cu-06-justification', priority: 'cu-06-priority'};
        for (const [name, value] of Object.entries(values)) el[ids[name]].value = value;
        if ('testTypeCode' in values) el['cu-06-test-type'].events.change();
    };
    const options = id => el[id].children.map(option => [option.value, option.textContent]);
    const details = () => {
        const nodes = el['cu-06-result-details'].children;
        const pairs = {};
        for (let i = 0; i < nodes.length; i += 2) pairs[nodes[i].textContent] = nodes[i + 1].textContent;
        return pairs;
    };
    return {
        document, el, fill, options, details,
        status: el['cu-06-status'],
        form: el['cu-06-form'],
        result: el['cu-06-result'],
        warnings: () => el['cu-06-warnings'].children.map(item => item.textContent),
        confirm: () => el['cu-06-form'].events.submit({preventDefault() {}}),
        cancel: () => el['cu-06-cancel'].events.click(),
    };
}

/** Starts the page on a server stub, recording every request as `METHOD path` and the bodies sent. */
async function start(demo = createDemoRequest()) {
    const page = fixture();
    const requests = [];
    const bodies = [];
    await startPrescriptionPage(page.document, (path, init) => {
        requests.push((init?.method || 'GET') + ' ' + path);
        if (init?.body !== undefined) bodies.push(structuredClone(init.body));
        return demo(path, init);
    });
    return { ...page, demo, requests, bodies };
}

const LOAD = ['GET /api/auth/me', 'GET /api/catalogue/test-types', 'GET /api/config/priority-levels'];

const VALID = Object.freeze({
    patientId: 'DEMO-PATIENT-001',
    testTypeCode: 'RX-THORAX',
    clinicalIndication: 'Persistent cough for three weeks',
    justification: 'Rule out pneumonia',
    priority: 'URGENT',
});

test('C-01 a session without the physician role sees the message of the server and no form', async () => {
    const page = await start(createDemoRequest('ADMISSIONS'));

    assert.equal(page.form.hidden, true);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(page.requests, ['GET /api/auth/me']);
    await assert.rejects(page.demo('/api/requests', {method: 'POST', body: VALID}), {status: 403});
});

test('C-02 the lists show the names of the test types and priority levels and keep their codes', async () => {
    const page = await start();

    assert.deepEqual(page.requests, LOAD);
    assert.equal(page.form.hidden, false);
    assert.equal(page.status.textContent, '');
    assert.deepEqual(page.options('cu-06-test-type'), [
        ['', 'Choose…'], ['CT-HEAD', 'Head CT'], ['CT-ABD-C', 'Abdominal CT with contrast'], ['RX-THORAX', 'Chest X-ray'],
    ]);
    // Most urgent first (rank of CU-17), whatever the order of the answer.
    assert.deepEqual(page.options('cu-06-priority'), [
        ['', 'Choose…'], ['URGENT', 'Urgent'], ['PREFERENTIAL', 'Preferential'], ['ROUTINE', 'Routine'],
    ]);
});

test('C-03 a test type with restrictions, contrast and consent shows the three warnings; one without, none', async () => {
    const page = await start();

    page.fill({testTypeCode: 'CT-ABD-C'});
    assert.deepEqual(page.warnings(), [
        'Safety restrictions: Contrast allergy.',
        'This test needs contrast.',
        'This test needs the informed consent of the patient.',
    ]);

    page.fill({testTypeCode: 'RX-THORAX'});
    assert.deepEqual(page.warnings(), []);

    page.fill({testTypeCode: 'CT-HEAD'});
    assert.deepEqual(page.warnings(), ['Safety restrictions: Pregnancy.']);
    assert.deepEqual(warningsFor(undefined), []);
});

test('C-04 a missing field is named and nothing is sent (E1)', async () => {
    const page = await start();

    page.fill({...VALID, clinicalIndication: '   ', priority: ''});
    await page.confirm();

    assert.deepEqual(page.requests, LOAD);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'Mandatory field missing: clinical indication, priority.');
    assert.deepEqual(validate({}), ['Mandatory field missing: patient, test type, clinical indication, justification, priority.']);
    assert.deepEqual(validate(VALID), []);
});

test('C-05 a valid prescription sends exactly its five fields, trimmed, and shows the pending request', async () => {
    const page = await start();

    page.fill({...VALID, patientId: '  DEMO-PATIENT-001 ', justification: ' Rule out pneumonia\n'});
    await page.confirm();

    assert.deepEqual(page.requests, [...LOAD, 'POST /api/requests']);
    assert.deepEqual(page.bodies, [VALID]);
    assert.equal(page.result.hidden, false);
    assert.deepEqual(page.details(), {
        Request: '1', Patient: 'DEMO-PATIENT-001', 'Test type': 'Chest X-ray', Priority: 'Urgent',
        Status: 'Pending appointment',
    });
    assert.equal(page.status.attributes.role, 'status');
    assert.equal(page.status.textContent, 'Request 1 created. Admissions can now book it.');
    // The form is ready for the next prescription.
    assert.equal(page.el['cu-06-patient'].value, '');
    assert.equal(page.el['cu-06-test-type'].value, '');
    assert.deepEqual(page.warnings(), []);
    assert.equal(page.el['cu-06-confirm'].disabled, false);
});

test('C-06 a rejection of the server shows its message and keeps what the physician typed (E2)', async () => {
    const page = await start();

    page.fill({...VALID, patientId: 'DEMO-PATIENT-002', testTypeCode: 'CT-HEAD'});
    await page.confirm();

    assert.deepEqual(page.requests, [...LOAD, 'POST /api/requests']);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The patient DEMO-PATIENT-002 is not active');
    assert.equal(page.result.hidden, true);
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-06-patient'].value, 'DEMO-PATIENT-002');
    assert.equal(page.el['cu-06-indication'].value, VALID.clinicalIndication);
    assert.deepEqual(page.warnings(), ['Safety restrictions: Pregnancy.']);
    assert.equal(page.el['cu-06-confirm'].disabled, false);
});

test('C-07 cancel clears the form and sends nothing (A1)', async () => {
    const page = await start();

    page.fill({...VALID, testTypeCode: 'CT-ABD-C'});
    page.cancel();

    assert.deepEqual(page.requests, LOAD);
    for (const id of ['cu-06-patient', 'cu-06-test-type', 'cu-06-indication', 'cu-06-justification', 'cu-06-priority']) {
        assert.equal(page.el[id].value, '', id);
    }
    assert.deepEqual(page.warnings(), []);
    assert.equal(page.status.textContent, 'Prescription cancelled. Nothing was saved.');
});

test('C-08 without the catalogue or the priority levels the form cannot be used', async () => {
    for (const broken of ['/api/catalogue/test-types', '/api/config/priority-levels']) {
        const demo = createDemoRequest();
        const page = await start(async (path, init) => {
            if (path === broken) {
                throw Object.assign(new Error('The service is not available, try again later.'), {status: 503});
            }
            return demo(path, init);
        });

        assert.equal(page.form.hidden, true, broken);
        assert.equal(page.status.attributes.role, 'alert', broken);
        assert.equal(page.status.textContent, 'The service is not available, try again later.', broken);
    }
});

test('C-09 a server that cannot be reached on confirm shows the message of api.js', async () => {
    const demo = createDemoRequest();
    const page = await start(async (path, init) => {
        if (init?.method === 'POST') {
            throw Object.assign(new Error('The server cannot be reached. Check the connection and try again.'),
                {status: 0});
        }
        return demo(path, init);
    });

    page.fill(VALID);
    await page.confirm();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The server cannot be reached. Check the connection and try again.');
    assert.equal(page.el['cu-06-patient'].value, VALID.patientId);
    assert.equal(page.result.hidden, true);
});

test('C-10 a 403 after a created request hides the form and clears the previous result (E3)', async () => {
    const demo = createDemoRequest();
    let posts = 0;
    const page = await start(async (path, init) => {
        if (init?.method === 'POST' && ++posts > 1) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, init);
    });

    page.fill(VALID);
    await page.confirm();
    assert.equal(page.result.hidden, false);
    assert.equal(page.details().Patient, VALID.patientId);

    page.fill({...VALID, patientId: 'DEMO-PATIENT-003'});
    await page.confirm();

    assert.deepEqual(page.requests, [...LOAD, 'POST /api/requests', 'POST /api/requests']);
    assert.equal(page.form.hidden, true);
    assert.equal(page.result.hidden, true);
    assert.deepEqual(page.details(), {});
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
});
