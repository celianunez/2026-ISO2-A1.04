import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-12/cu-12.js', import.meta.url), 'utf8',
);
const { createDemoRequest, startPatientsPage, validate, validateIdentifier } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TODAY = '2026-12-01';
const TOMORROW = '2026-12-02';

const TAGS = {
    'cu-12-status': 'p',
    'cu-12-admin': 'section',
    'cu-12-lookup': 'form',
    'cu-12-identifier': 'input',
    'cu-12-find': 'button',
    'cu-12-record': 'article',
    'cu-12-record-title': 'h2',
    'cu-12-record-notice': 'p',
    'cu-12-record-details': 'dl',
    'cu-12-edit': 'button',
    'cu-12-deactivate': 'button',
    'cu-12-form': 'form',
    'cu-12-legend': 'legend',
    'cu-12-form-notice': 'p',
    'cu-12-form-identifier': 'input',
    'cu-12-name': 'input',
    'cu-12-birth-date': 'input',
    'cu-12-sex': 'select',
    'cu-12-address': 'input',
    'cu-12-phone': 'input',
    'cu-12-save': 'button',
    'cu-12-cancel': 'button',
    'cu-12-search': 'form',
    'cu-12-text': 'input',
    'cu-12-include-inactive': 'input',
    'cu-12-search-button': 'button',
    'cu-12-results': 'ul',
};

class Element {
    children = [];
    events = {};
    attributes = {};
    value = '';
    checked = false;
    textContent = '';
    hidden = false;
    readOnly = false;
    disabled = false;
    className = '';
    type = '';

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
    for (const id of ['cu-12-admin', 'cu-12-record', 'cu-12-form']) el[id].hidden = true;
    el['cu-12-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-12-form-identifier'].readOnly = true;
    el['cu-12-lookup'].append(el['cu-12-identifier'], el['cu-12-find']);
    el['cu-12-record'].append(el['cu-12-record-title'], el['cu-12-record-notice'], el['cu-12-record-details'],
        el['cu-12-edit'], el['cu-12-deactivate']);
    el['cu-12-form'].append(el['cu-12-legend'], el['cu-12-form-notice'], el['cu-12-form-identifier'],
        el['cu-12-name'], el['cu-12-birth-date'], el['cu-12-sex'], el['cu-12-address'], el['cu-12-phone'],
        el['cu-12-save'], el['cu-12-cancel']);
    el['cu-12-search'].append(el['cu-12-text'], el['cu-12-include-inactive'], el['cu-12-search-button']);
    el['cu-12-admin'].append(el['cu-12-lookup'], el['cu-12-record'], el['cu-12-form'], el['cu-12-search'],
        el['cu-12-results']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const submit = id => el[id].events.submit({preventDefault() {}});
    const find = identifier => {
        el['cu-12-identifier'].value = identifier;
        return submit('cu-12-lookup');
    };
    const details = () => {
        const nodes = el['cu-12-record-details'].children;
        const pairs = {};
        for (let i = 0; i < nodes.length; i += 2) pairs[nodes[i].textContent] = nodes[i + 1].textContent;
        return pairs;
    };
    return {
        document, el, find, details,
        status: el['cu-12-status'],
        admin: el['cu-12-admin'],
        record: el['cu-12-record'],
        form: el['cu-12-form'],
        results: el['cu-12-results'],
        save: () => submit('cu-12-form'),
        search: () => submit('cu-12-search'),
        click: id => el[id].events.click(),
    };
}

/** Starts the page on the demo server, recording every request as `METHOD path` and the bodies sent. */
async function start(demo = createDemoRequest(), options = {}) {
    const page = fixture();
    const requests = [];
    const bodies = [];
    await startPatientsPage(page.document, (path, init) => {
        requests.push((init?.method || 'GET') + ' ' + path);
        if (init?.body !== undefined) bodies.push(structuredClone(init.body));
        return demo(path, init);
    }, {today: () => TODAY, confirmChange: () => true, ...options});
    return { ...page, demo, requests, bodies };
}

test('C-01 a session without the admissions role sees the message of the server and no actions', async () => {
    const page = await start(createDemoRequest('PHYSICIAN'));

    assert.equal(page.admin.hidden, true);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(page.requests, ['GET /api/auth/me']);
    await assert.rejects(page.demo('/api/patients/lookup/DEMO-PATIENT-001'), {status: 403});
});

test('C-02 a finished session leaves api.js sending the browser to the login page', async () => {
    const page = fixture();
    const requests = [];
    await startPatientsPage(page.document, async path => {
        requests.push(path);
        throw Object.assign(new Error('Your session has ended. Log in again.'), {status: 401});
    });

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.admin.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('C-03 a local active patient is shown with the actions to edit and deactivate', async () => {
    const page = await start();
    assert.equal(page.admin.hidden, false);

    await page.find('DEMO-PATIENT-001');

    assert.deepEqual(page.requests, ['GET /api/auth/me', 'GET /api/patients/lookup/DEMO-PATIENT-001']);
    assert.equal(page.record.hidden, false);
    assert.equal(page.form.hidden, true);
    assert.equal(page.el['cu-12-record-title'].textContent, 'Demo Patient One (DEMO-PATIENT-001)');
    assert.equal(page.details().Status, 'Active');
    assert.equal(page.el['cu-12-edit'].hidden, false);
    assert.equal(page.el['cu-12-deactivate'].hidden, false);
    assert.equal(page.status.textContent, 'Patient found.');
});

test('C-04 a patient known only by HCE prefills the registration and nothing is saved before confirming', async () => {
    const page = await start();

    await page.find('DEMO-PATIENT-002');

    assert.equal(page.form.hidden, false);
    assert.equal(page.record.hidden, true);
    assert.equal(page.el['cu-12-form-identifier'].value, 'DEMO-PATIENT-002');
    assert.equal(page.el['cu-12-form-identifier'].readOnly, true);
    assert.equal(page.el['cu-12-name'].value, 'Demo Patient Two');
    assert.equal(page.el['cu-12-birth-date'].value, '1975-05-20');
    assert.equal(page.el['cu-12-sex'].value, 'MALE');
    assert.match(page.el['cu-12-form-notice'].textContent, /Data from HCE/);
    assert.match(page.status.textContent, /Nothing is saved until you confirm/);
    assert.equal(page.requests.some(request => request.startsWith('POST')), false);
    assert.equal((await page.demo('/api/patients/lookup/DEMO-PATIENT-002')).outcome, 'HCE_MATCH');
});

test('C-05 admissions completes the missing HCE fields and confirms the registration', async () => {
    const page = await start();

    await page.find('DEMO-PATIENT-003');
    assert.equal(page.el['cu-12-sex'].value, 'OTHER');
    assert.equal(page.el['cu-12-address'].value, '');
    page.el['cu-12-address'].value = '3 Example Street';
    page.el['cu-12-phone'].value = '600000003';
    await page.save();

    assert.deepEqual(page.requests.at(-1), 'POST /api/patients');
    assert.deepEqual(page.bodies, [{identifier: 'DEMO-PATIENT-003', name: 'Demo Patient Three',
        birthDate: '1992-09-12', sex: 'OTHER', address: '3 Example Street', phone: '600000003'}]);
    assert.equal(page.form.hidden, true);
    assert.equal(page.record.hidden, false);
    assert.equal(page.details().Address, '3 Example Street');
    assert.equal(page.status.textContent, 'Patient registered: Demo Patient Three.');
    assert.equal((await page.demo('/api/patients/DEMO-PATIENT-003')).active, true);
});

test('C-06 a patient that neither source has can be registered by hand', async () => {
    const page = await start();

    await page.find('DEMO-PATIENT-099');
    assert.match(page.status.textContent, /No patient with identifier DEMO-PATIENT-099/);
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-12-form-identifier'].value, 'DEMO-PATIENT-099');
    assert.equal(page.el['cu-12-name'].value, '');

    page.el['cu-12-name'].value = 'Demo Patient Ninety-Nine';
    page.el['cu-12-birth-date'].value = '2001-04-30';
    await page.save();

    assert.equal(page.requests.at(-1), 'POST /api/patients');
    assert.equal(page.record.hidden, false);
    assert.equal(page.el['cu-12-record-title'].textContent, 'Demo Patient Ninety-Nine (DEMO-PATIENT-099)');
    assert.equal(page.details().Sex, 'Unknown');
});

test('C-07 HCE out of service shows a warning and the manual registration still works', async () => {
    const page = await start(createDemoRequest('ADMISSIONS', {hceDown: true}));

    await page.find('DEMO-PATIENT-002');
    assert.equal(page.status.attributes.role, 'alert');
    assert.match(page.status.textContent, /HCE \/ admission is not available/);
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-12-name'].value, '');

    page.el['cu-12-name'].value = 'Demo Patient Two';
    page.el['cu-12-birth-date'].value = '1975-05-20';
    await page.save();

    assert.equal(page.requests.at(-1), 'POST /api/patients');
    assert.equal(page.status.textContent, 'Patient registered: Demo Patient Two.');
});

test('C-08 a missing mandatory field or a future date of birth is rejected on the client', async () => {
    const page = await start();
    await page.find('DEMO-PATIENT-099');
    const sent = page.requests.length;

    for (const [name, birthDate, expected] of [
        ['', '2001-04-30', /Mandatory field missing: full name/],
        ['Demo Patient', '', /Mandatory field missing: date of birth/],
        ['Demo Patient', TOMORROW, /cannot be in the future/],
    ]) {
        page.el['cu-12-name'].value = name;
        page.el['cu-12-birth-date'].value = birthDate;
        await page.save();
        assert.equal(page.status.attributes.role, 'alert');
        assert.match(page.status.textContent, expected);
        assert.equal(page.form.hidden, false);
    }
    assert.equal(page.requests.length, sent);

    assert.deepEqual(validate({name: 'Demo Patient', birthDate: TODAY}, TODAY), []);
    assert.deepEqual(validate({name: '', birthDate: ''}, TODAY), ['Mandatory field missing: full name, date of birth.']);
});

test('C-09 an identifier outside one URL segment is rejected before looking it up', async () => {
    const page = await start();

    for (const identifier of ['DEMO/1', '.', '..', '   ', 'DEMO%2F1']) {
        await page.find(identifier);
        assert.equal(page.status.attributes.role, 'alert', identifier);
    }

    assert.deepEqual(page.requests, ['GET /api/auth/me']);
    assert.deepEqual(validateIdentifier('DEMO-PATIENT-001'), []);
    assert.deepEqual(validateIdentifier('A'.repeat(192)), []);
    assert.equal(validateIdentifier('A'.repeat(193)).length, 1);
});

test('C-10 a duplicate answered by the server keeps the form open with the data', async () => {
    const demo = createDemoRequest();
    const page = await start(async (path, init) => {
        if (init?.method === 'POST' && path === '/api/patients') {
            await demo(path, {method: 'POST', body: {...init.body, name: 'Registered meanwhile'}});
        }
        return demo(path, init);
    });

    await page.find('DEMO-PATIENT-099');
    page.el['cu-12-name'].value = 'Demo Patient Ninety-Nine';
    page.el['cu-12-birth-date'].value = '2001-04-30';
    await page.save();

    assert.equal(page.status.attributes.role, 'alert');
    assert.match(page.status.textContent, /already exists/);
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-12-name'].value, 'Demo Patient Ninety-Nine');
    assert.equal(page.record.hidden, true);
});

test('C-11 editing sends a PUT without the identifier or the active flag', async () => {
    const page = await start();
    await page.find('DEMO-PATIENT-001');

    page.click('cu-12-edit');
    assert.equal(page.form.hidden, false);
    assert.equal(page.el['cu-12-name'].value, 'Demo Patient One');
    page.el['cu-12-phone'].value = '600000999';
    await page.save();

    assert.equal(page.requests.at(-1), 'PUT /api/patients/DEMO-PATIENT-001');
    assert.deepEqual(page.bodies, [{name: 'Demo Patient One', birthDate: '1980-01-01', sex: 'FEMALE',
        address: '1 Example Street', phone: '600000999'}]);
    assert.equal(page.details().Phone, '600000999');
    assert.equal(page.details().Status, 'Active');
    assert.equal(page.status.textContent, 'Patient updated: Demo Patient One.');
});

test('C-12 cancelling the form sends nothing', async () => {
    const page = await start();
    await page.find('DEMO-PATIENT-001');
    const sent = page.requests.length;

    page.click('cu-12-edit');
    page.el['cu-12-name'].value = 'Changed name';
    page.click('cu-12-cancel');

    assert.equal(page.requests.length, sent);
    assert.equal(page.form.hidden, true);
    assert.equal(page.record.hidden, false);
    assert.equal((await page.demo('/api/patients/DEMO-PATIENT-001')).name, 'Demo Patient One');
});

test('C-13 cancelling the confirmation of a deactivation sends nothing', async () => {
    const questions = [];
    const page = await start(createDemoRequest(), {
        confirmChange: question => {
            questions.push(question);
            return false;
        },
    });
    await page.find('DEMO-PATIENT-001');
    const sent = page.requests.length;

    await page.click('cu-12-deactivate');

    assert.equal(page.requests.length, sent);
    assert.equal(questions.length, 1);
    assert.match(questions[0], /Demo Patient One \(DEMO-PATIENT-001\)/);
    assert.equal((await page.demo('/api/patients/DEMO-PATIENT-001')).active, true);
});

test('C-14 confirming a deactivation keeps the record, marks it inactive and still allows editing', async () => {
    const page = await start();
    await page.find('DEMO-PATIENT-001');

    await page.click('cu-12-deactivate');

    assert.deepEqual(page.requests.slice(-2),
        ['POST /api/patients/DEMO-PATIENT-001/deactivate', 'GET /api/patients/DEMO-PATIENT-001']);
    assert.equal(page.record.hidden, false);
    assert.equal(page.details().Status, 'Inactive');
    assert.equal(page.details()['Date of birth'], '1980-01-01');
    assert.equal(page.el['cu-12-deactivate'].hidden, true);
    assert.equal(page.el['cu-12-edit'].hidden, false);
    assert.equal(page.status.textContent, 'Patient deactivated: Demo Patient One.');
});

test('C-15 an inactive patient is shown with its history and the notice about new appointments', async () => {
    const page = await start();

    await page.find('DEMO-PATIENT-004');

    assert.equal(page.record.hidden, false);
    assert.match(page.el['cu-12-record-notice'].textContent, /cannot receive new appointments/);
    assert.equal(page.details().Status, 'Inactive');
    assert.equal(page.el['cu-12-deactivate'].hidden, true);
    assert.equal(page.status.textContent, 'Patient found. The patient is inactive.');
});

test('C-16 the search lists local patients, with or without the inactive ones, and opens a record', async () => {
    const page = await start();
    const names = () => page.results.children.map(item => item.children[0].textContent);

    page.el['cu-12-text'].value = ' demo ';
    await page.search();
    assert.equal(page.requests.at(-1), 'GET /api/patients?text=demo&includeInactive=false');
    assert.deepEqual(names(), ['Demo Patient One (DEMO-PATIENT-001)']);

    page.el['cu-12-include-inactive'].checked = true;
    await page.search();
    assert.equal(page.requests.at(-1), 'GET /api/patients?text=demo&includeInactive=true');
    assert.deepEqual(names(), ['Demo Patient Four (DEMO-PATIENT-004) · inactive',
        'Demo Patient One (DEMO-PATIENT-001)']);

    const sent = page.requests.length;
    page.results.children[0].children[1].events.click();
    assert.equal(page.requests.length, sent);   // the record comes from the search answer: no second read
    assert.equal(page.el['cu-12-record-title'].textContent, 'Demo Patient Four (DEMO-PATIENT-004)');

    page.el['cu-12-text'].value = 'nobody';
    await page.search();
    assert.equal(page.results.children.length, 0);
    assert.equal(page.status.textContent, 'No patients found.');
});

test('C-17 a write answered with 403 shows the message of the server and hides the page', async () => {
    const demo = createDemoRequest();
    const page = await start(async (path, init) => {
        if (init?.method === 'PUT') {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, init);
    });
    await page.find('DEMO-PATIENT-001');

    page.click('cu-12-edit');
    page.el['cu-12-name'].value = 'Changed name';
    await page.save();

    assert.equal(page.admin.hidden, true);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.equal((await demo('/api/patients/DEMO-PATIENT-001')).name, 'Demo Patient One');
});

/** Search with the given text and inactive flag; returns the labels of the results. */
async function searchFor(page, text, includeInactive) {
    page.el['cu-12-text'].value = text;
    page.el['cu-12-include-inactive'].checked = includeInactive;
    await page.search();
    return page.results.children.map(item => item.children[0].textContent);
}

/** Clicks the *Open* button of the result with that identifier. */
function openResult(page, identifier) {
    const item = page.results.children.find(row => row.children[0].textContent.includes('(' + identifier + ')'));
    assert.ok(item, identifier + ' is in the results');
    item.children[1].events.click();
}

test('C-18 a result reopened after a deactivation shows the patient as inactive', async () => {
    const page = await start();
    await searchFor(page, 'demo', true);
    openResult(page, 'DEMO-PATIENT-001');
    assert.equal(page.details().Status, 'Active');

    await page.click('cu-12-deactivate');

    assert.equal(page.requests.at(-1), 'GET /api/patients?text=demo&includeInactive=true');   // the list is refreshed
    assert.ok(page.results.children.some(row =>
        row.children[0].textContent === 'Demo Patient One (DEMO-PATIENT-001) · inactive'));
    openResult(page, 'DEMO-PATIENT-001');
    assert.equal(page.details().Status, 'Inactive');
    assert.equal(page.el['cu-12-deactivate'].hidden, true);
    assert.match(page.el['cu-12-record-notice'].textContent, /cannot receive new appointments/);
});

test('C-19 a deactivated patient leaves a search without inactive patients', async () => {
    const page = await start();
    assert.deepEqual(await searchFor(page, 'demo', false), ['Demo Patient One (DEMO-PATIENT-001)']);
    openResult(page, 'DEMO-PATIENT-001');

    await page.click('cu-12-deactivate');

    assert.equal(page.requests.at(-1), 'GET /api/patients?text=demo&includeInactive=false');
    assert.equal(page.results.children.length, 0);
    assert.equal(page.status.textContent, 'Patient deactivated: Demo Patient One.');   // the refresh keeps the message
});

test('C-20 a result reopened after an edit shows the new details', async () => {
    const page = await start();
    await searchFor(page, 'demo', false);
    openResult(page, 'DEMO-PATIENT-001');

    page.click('cu-12-edit');
    page.el['cu-12-phone'].value = '600000999';
    await page.save();

    assert.equal(page.requests.at(-1), 'GET /api/patients?text=demo&includeInactive=false');
    page.click('cu-12-cancel');   // leave whatever is on screen, then reopen from the list
    openResult(page, 'DEMO-PATIENT-001');
    assert.equal(page.details().Phone, '600000999');
    assert.equal(page.status.textContent, '');
});

test('C-21 without a previous search a change does not ask for the list', async () => {
    const page = await start();
    await page.find('DEMO-PATIENT-001');

    await page.click('cu-12-deactivate');

    assert.equal(page.requests.some(request => request.startsWith('GET /api/patients?')), false);
    assert.equal(page.results.children.length, 0);
});
