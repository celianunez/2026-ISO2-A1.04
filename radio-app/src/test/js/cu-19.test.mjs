import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-19/cu-19.js', import.meta.url), 'utf8',
);
const { createDemoRequest, endOfDay, startAuditPage, startOfDay, toQuery, validate } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const TAGS = {
    'cu-19-status': 'p',
    'cu-19-admin': 'section',
    'cu-19-form': 'form',
    'cu-19-rows': 'tbody',
    'cu-19-user': 'input',
    'cu-19-patient': 'input',
    'cu-19-resource': 'input',
    'cu-19-action': 'input',
    'cu-19-from': 'input',
    'cu-19-to': 'input',
    'cu-19-search': 'button',
    'cu-19-clear': 'button',
};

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
    el['cu-19-admin'].hidden = true;
    el['cu-19-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-19-form'].append(
        el['cu-19-user'], el['cu-19-patient'], el['cu-19-resource'], el['cu-19-action'], el['cu-19-from'],
        el['cu-19-to'], el['cu-19-search'], el['cu-19-clear'],
    );
    el['cu-19-admin'].append(el['cu-19-form'], el['cu-19-rows']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = values => {
        for (const [id, value] of Object.entries(values)) el['cu-19-' + id].value = value;
    };
    const submit = () => el['cu-19-form'].events.submit({preventDefault() {}});
    /** The rows of the table as arrays of cell texts (the date cell gives the `datetime` of its `<time>`). */
    const rows = () => el['cu-19-rows'].children.map(row => row.children.map((cell, index) =>
        index === 0 ? cell.children[0].attributes.datetime : cell.textContent));
    return { document, el, status: el['cu-19-status'], admin: el['cu-19-admin'], fill, submit, rows };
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

test('an administrator opens the audit log and sees every entry newest first', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    assert.equal(page.admin.hidden, false);
    assert.deepEqual(requests, ['GET /api/auth/me', 'GET /api/audit']);
    assert.equal(page.status.textContent, '5 entries.');
    assert.deepEqual(page.rows()[0],
        ['2026-11-27T12:00:00Z', 'u-admin-01', 'ADMINISTRATOR', 'CREATE', 'catalogue/MRI-BRAIN', 'Success']);
    assert.deepEqual(page.rows().map(row => row[0]), [
        '2026-11-27T12:00:00Z', '2026-11-26T12:00:00Z', '2026-11-25T12:30:00Z', '2026-11-25T12:00:00Z',
        '2026-11-24T12:00:00Z',
    ]);
    const anonymous = page.rows()[4];
    assert.deepEqual(anonymous.slice(1), ['anonymous', '—', 'LOGIN', 'auth/login', 'Failure']);
    assert.equal(page.el['cu-19-rows'].children[4].children[5].className, 'failure');
});

test('filtering by user and dates shows only the matching entries (acceptance criterion 2)', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    page.fill({user: ' u-phys-01 ', from: '2026-11-25', to: '2026-11-25'});
    await page.submit();

    const query = new URLSearchParams({user: 'u-phys-01', from: startOfDay('2026-11-25'),
        to: endOfDay('2026-11-25')});
    assert.equal(requests.at(-1), 'GET /api/audit?' + query);
    assert.deepEqual(page.rows(),
        [['2026-11-25T12:00:00Z', 'u-phys-01', 'PHYSICIAN', 'READ', 'patient/P-0001', 'Success']]);
    assert.equal(page.status.textContent, '1 entry.');
    assert.equal(page.status.attributes.role, 'status');
});

test('the patient is sent as patient=<id> and the action in upper case', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    page.fill({patient: 'P-0001', action: 'update'});
    await page.submit();

    assert.equal(requests.at(-1), 'GET /api/audit?action=UPDATE&patient=P-0001');
    assert.deepEqual(page.rows(),
        [['2026-11-25T12:30:00Z', 'u-adm-01', 'ADMISSIONS', 'UPDATE', 'patient/P-0001', 'Success']]);
});

test('the patient filter matches the whole id: P-0001 does not show the entries of P-00010', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    page.fill({patient: 'P-0001'});
    await page.submit();

    assert.equal(requests.at(-1), 'GET /api/audit?patient=P-0001');
    assert.deepEqual(page.rows().map(row => row[4]), ['patient/P-0001', 'patient/P-0001']);

    page.fill({patient: 'P-00010'});
    await page.submit();

    assert.deepEqual(page.rows().map(row => row[4]), ['patient/P-00010']);
});

test('A1: when no entry matches, the page says so and the table is empty', async () => {
    const page = fixture();
    await startAuditPage(page.document, createDemoRequest());

    page.fill({user: 'nobody'});
    await page.submit();

    assert.deepEqual(page.rows(), []);
    assert.equal(page.status.textContent, 'No entries match the filters.');
    assert.equal(page.admin.hidden, false);
});

test('wrong filters are rejected on the client and no request is sent', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    page.fill({from: '2026-11-26', to: '2026-11-25'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The start date must not be after the end date.');

    page.fill({from: '', to: '', patient: 'P-0001', resource: 'catalogue/'});
    await page.submit();
    assert.equal(page.status.attributes.role, 'alert');
    assert.match(page.status.textContent, /either the patient or the other resource/);

    assert.deepEqual(requests, ['GET /api/auth/me', 'GET /api/audit']);
    assert.equal(page.rows().length, 5);
});

test('the server repeats the date check and the page shows its message', async () => {
    const demo = createDemoRequest();
    await assert.rejects(demo('/api/audit?from=2026-11-26T00:00:00Z&to=2026-11-25T00:00:00Z'),
        {status: 400, message: "'from' must not be after 'to'"});
    await assert.rejects(demo('/api/audit?from=yesterday'), {status: 400});

    const page = fixture();
    await startAuditPage(page.document, async (path, options) => {
        if (path.startsWith('/api/audit?')) {
            throw Object.assign(new Error("'from' must not be after 'to'"), {status: 400});
        }
        return demo(path, options);
    });
    page.fill({user: 'u-phys-01'});
    await page.submit();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, "'from' must not be after 'to'");
    assert.equal(page.admin.hidden, false);
});

test('E1: a session without the administrator role sees the message and no entries', async () => {
    const page = fixture();
    const demo = createDemoRequest('PHYSICIAN');
    const { request, requests } = recording(demo);
    await startAuditPage(page.document, request);

    assert.equal(page.admin.hidden, true);
    assert.deepEqual(page.rows(), []);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['GET /api/auth/me']);
    await assert.rejects(demo('/api/audit'), {status: 403});   // the server checks it again
});

test('a 403 of the server while filtering hides the log', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    let allowed = true;
    await startAuditPage(page.document, async (path, options) => {
        if (!allowed && path.startsWith('/api/audit')) {
            throw Object.assign(new Error('You are not allowed to do this.'), {status: 403});
        }
        return demo(path, options);
    });
    assert.equal(page.rows().length, 5);

    allowed = false;   // for example, the role was removed by another administrator (CU-18)
    await page.submit();

    assert.equal(page.admin.hidden, true);
    assert.deepEqual(page.rows(), []);
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
});

test('consulting the log is itself audited and the page only reads', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);

    page.fill({action: 'READ', resource: 'audit/'});
    await page.submit();

    assert.deepEqual(page.rows().map(row => row.slice(1)),
        [['u-admin-01', 'ADMINISTRATOR', 'READ', 'audit/log', 'Success']]);
    assert.ok(requests.every(line => line.startsWith('GET ')));
});

test('clear filters empties every field and shows the whole log again', async () => {
    const page = fixture();
    const { request, requests } = recording(createDemoRequest());
    await startAuditPage(page.document, request);
    page.fill({user: 'u-phys-01', patient: 'P-00010', action: 'READ', from: '2026-11-26', to: '2026-11-26'});
    await page.submit();
    assert.equal(page.rows().length, 1);

    await page.el['cu-19-clear'].events.click();

    for (const id of ['user', 'patient', 'resource', 'action', 'from', 'to']) {
        assert.equal(page.el['cu-19-' + id].value, '');
    }
    assert.equal(requests.at(-1), 'GET /api/audit');
    assert.equal(page.rows().length, 7);   // the 5 entries and the 2 consultations of the log
});

test('a finished session leaves api.js sending the browser to the login page', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('Your session has ended. Log in again.'), {status: 401});
    const requests = [];
    await startAuditPage(page.document, async path => {
        requests.push(path);
        throw ended;
    });

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.admin.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('validate and toQuery only send the filled filters', () => {
    assert.deepEqual(validate({user: '', patient: '', resource: '', action: '', from: '', to: ''}), []);
    assert.deepEqual(validate({from: '2026-11-25', to: '2026-11-25'}), []);
    assert.equal(toQuery({user: '', patient: '', resource: '', action: '', from: '', to: ''}), '');
    assert.equal(toQuery({resource: 'catalogue/', action: 'create'}), '?resource=catalogue%2F&action=CREATE');
    assert.equal(toQuery({patient: 'P-0001'}), '?patient=P-0001');
    assert.ok(Date.parse(endOfDay('2026-11-25')) - Date.parse(startOfDay('2026-11-25')) === 86_399_999);
});
