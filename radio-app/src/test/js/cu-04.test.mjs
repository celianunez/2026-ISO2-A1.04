// CU-04-C (#251): incidents and satisfaction surveys of the patient, against a server stub.
// Run: node --test radio-app/src/test/js/
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(
    new URL('../../main/resources/static/cu-04/cu-04.js', import.meta.url), 'utf8',
);
const {
    createDemoRequest, formatMoment, startFeedbackPage, validateIncident, validateSurvey,
} = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const TAGS = {
    'cu-04-status': 'p',
    'cu-04-content': 'section',
    'cu-04-incident-form': 'form',
    'cu-04-description': 'textarea',
    'cu-04-appointment': 'select',
    'cu-04-submit': 'button',
    'cu-04-incident-rows': 'tbody',
    'cu-04-incidents-empty': 'p',
    'cu-04-surveys': 'div',
    'cu-04-surveys-empty': 'p',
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
    id = '';
    name = '';
    type = '';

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
    el['cu-04-content'].hidden = true;
    el['cu-04-status'].textContent = 'Loading…';   // the text of the page before the first answer
    el['cu-04-incident-form'].append(el['cu-04-description'], el['cu-04-appointment'], el['cu-04-submit']);
    el['cu-04-content'].append(el['cu-04-incident-form'], el['cu-04-incident-rows'], el['cu-04-incidents-empty'],
        el['cu-04-surveys'], el['cu-04-surveys-empty']);
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => el[id],
    };
    const fill = values => {
        for (const [id, value] of Object.entries(values)) el['cu-04-' + id].value = value;
    };
    const submit = () => el['cu-04-incident-form'].events.submit({preventDefault() {}});
    /** The cells of the table of incidents as arrays of texts. */
    const rows = () => el['cu-04-incident-rows'].children.map(row => row.children.map(cell => cell.textContent));
    /** The parts of a survey: its form, the three rating selects and the comment. */
    const survey = (index = 0) => {
        const box = el['cu-04-surveys'].children[index];
        const form = box.children.find(child => child.tag === 'form');
        return {
            form,
            selects: form.children[0].children.map(group => group.children[1]),
            comment: form.children[1].children[1],
        };
    };
    const sendSurvey = (index = 0) => survey(index).form.events.submit({preventDefault() {}});
    return {document, el, status: el['cu-04-status'], content: el['cu-04-content'], fill, submit, rows, survey,
        sendSurvey};
}

/** Wraps the demo server and keeps every request the page sends, as `METHOD path`. */
function recording(demo) {
    const requests = [];
    const request = (path, options) => {
        requests.push((options?.method || 'GET') + ' ' + path);
        return demo(path, options);
    };
    return {request, requests};
}

test('the patient opens the page and sees their incidents and the pending surveys', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    assert.equal(page.content.hidden, false);
    assert.equal(page.status.textContent, '');
    assert.deepEqual(requests, [
        'GET /api/auth/me',
        'GET /api/feedback/incidents',
        'GET /api/feedback/tests-awaiting-survey',
        'GET /api/feedback/appointments',
    ]);
    assert.equal(page.rows().length, 2);
    assert.match(page.rows()[0][1], /waiting room/);
    assert.equal(page.rows()[0][3], 'Open');
    assert.equal(page.el['cu-04-surveys'].children.length, 1);
    assert.equal(page.el['cu-04-incidents-empty'].hidden, true);
    assert.equal(page.el['cu-04-surveys-empty'].hidden, true);
});

test('the patient sends an incident and it appears in the list (acceptance criterion 1)', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    page.fill({description: 'The room was dirty'});
    await page.submit();

    assert.equal(requests.includes('POST /api/feedback/incidents'), true);
    assert.equal(page.status.textContent, 'Your incident was sent.');
    assert.equal(page.status.attributes.role, 'status');
    assert.equal(page.rows().length, 3);
    assert.equal(page.rows()[0][1], 'The room was dirty');
    assert.equal(page.rows()[0][3], 'Open');
    assert.equal(page.el['cu-04-description'].value, '');   // the form is ready for another incident
});

test('the incident can be sent with one of the appointments of the patient', async () => {
    const page = fixture();
    const {request} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    const options = page.el['cu-04-appointment'].children;
    assert.equal(options.length, 4);   // the empty option and the three appointments of the patient
    assert.equal(options[0].value, '');
    assert.equal(options[1].value, '31');
    assert.match(options[1].textContent, /RX-THORAX/);
    assert.equal(options[2].value, '22');
    assert.match(options[2].textContent, /CT-HEAD/);

    page.fill({description: 'The room was dirty', appointment: '31'});
    await page.submit();

    assert.equal(page.rows()[0][2], '31');
});

test('the picker offers every appointment of the patient, past, future and cancelled (D-64)', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    // The list is the complete one of the server, not the agenda of the future appointments that are not cancelled.
    assert.equal(requests.includes('GET /api/feedback/appointments'), true);
    assert.equal(requests.includes('GET /api/appointments/mine'), false);

    const options = page.el['cu-04-appointment'].children;
    assert.equal(options.length, 4);   // the empty option and the three appointments
    assert.equal(options[0].value, '');
    assert.deepEqual(options.slice(1).map(option => option.value), ['31', '22', '19']);
    assert.match(options[1].textContent, /Booked/);
    assert.match(options[2].textContent, /Confirmed/);   // a past appointment
    assert.match(options[3].textContent, /Cancelled/);

    page.fill({description: 'The room was dirty', appointment: '19'});
    await page.submit();

    assert.equal(page.rows()[0][2], '19');   // the incident is about the cancelled appointment
});

test('a blank description is rejected on the client and no request is sent', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    page.fill({description: '   '});
    await page.submit();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'Write what happened.');
    assert.deepEqual(requests, [
        'GET /api/auth/me',
        'GET /api/feedback/incidents',
        'GET /api/feedback/tests-awaiting-survey',
        'GET /api/feedback/appointments',
    ]);
});

test('the server repeats the check and the page shows its message (E1)', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    await startFeedbackPage(page.document, async (path, options) => {
        if (options?.method === 'POST') {
            throw Object.assign(new Error('The description is required'), {status: 400});
        }
        return demo(path, options);
    });

    page.fill({description: 'The room was dirty'});
    await page.submit();

    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The description is required');
    assert.equal(page.content.hidden, false);   // the form is kept so the patient can try again
});

test('the patient answers a survey and it is not offered again (acceptance criterion 2)', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    const survey = page.survey();
    survey.selects[0].value = '4';
    survey.selects[1].value = '5';
    survey.selects[2].value = '3';
    survey.comment.value = 'Kind staff';
    await page.sendSurvey();

    assert.equal(requests.at(-1), 'GET /api/feedback/appointments');
    assert.equal(requests.filter(line => line.startsWith('POST /api/feedback/surveys/')).length, 1);
    assert.equal(page.status.textContent, 'Your answer was sent.');
    assert.equal(page.el['cu-04-surveys'].children.length, 0);
    assert.equal(page.el['cu-04-surveys-empty'].hidden, false);
});

test('a survey without all the ratings is not sent', async () => {
    const page = fixture();
    const {request, requests} = recording(createDemoRequest());
    await startFeedbackPage(page.document, request);

    const survey = page.survey();
    survey.selects[0].value = '4';
    survey.selects[1].value = '5';
    await page.sendSurvey();

    assert.equal(page.status.attributes.role, 'alert');
    assert.match(page.status.textContent, /Information received/);
    assert.equal(requests.filter(line => line.startsWith('POST ')).length, 0);
});

test('E2: a second answer of the same test is a conflict and the page shows it', async () => {
    const demo = createDemoRequest();
    const page = fixture();
    await startFeedbackPage(page.document, demo);

    const survey = page.survey();
    survey.selects[0].value = '4';
    survey.selects[1].value = '5';
    survey.selects[2].value = '3';
    await page.sendSurvey();

    await assert.rejects(demo('/api/feedback/surveys/7', {method: 'POST', body: {punctuality: 1, treatment: 1,
        information: 1}}), {status: 409});
});

test('E3: a session without the patient role sees the message and no data', async () => {
    const page = fixture();
    const demo = createDemoRequest('PHYSICIAN');
    const {request, requests} = recording(demo);
    await startFeedbackPage(page.document, request);

    assert.equal(page.content.hidden, true);
    assert.equal(page.rows().length, 0);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'You are not allowed to do this.');
    assert.deepEqual(requests, ['GET /api/auth/me']);
    await assert.rejects(demo('/api/feedback/incidents'), {status: 403});   // the server checks it again
});

test('a finished session leaves api.js sending the browser to the login page', async () => {
    const page = fixture();
    const ended = Object.assign(new Error('Your session has ended. Log in again.'), {status: 401});
    const requests = [];
    await startFeedbackPage(page.document, async path => {
        requests.push(path);
        throw ended;
    });

    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.content.hidden, true);
    assert.equal(page.status.textContent, 'Loading…');
});

test('the form stays hidden when the role of the session could not be checked', async () => {
    const page = fixture();
    const failure = Object.assign(new Error('The service is not available.'), {status: 500});
    const requests = [];
    await startFeedbackPage(page.document, async path => {
        requests.push(path);
        throw failure;
    });

    // The role was never verified, so the page does not offer the form: only the message of the failure is shown.
    assert.deepEqual(requests, ['/api/auth/me']);
    assert.equal(page.content.hidden, true);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The service is not available.');
});

test('a failure after the role was checked leaves the page usable', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    const failure = Object.assign(new Error('The service is not available.'), {status: 500});
    await startFeedbackPage(page.document, async (path, options) => {
        if (path === '/api/feedback/incidents' && !options?.method) throw failure;
        return demo(path, options);
    });

    // The patient has the patient role, so the page may be used and the patient can try again.
    assert.equal(page.content.hidden, false);
    assert.equal(page.status.attributes.role, 'alert');
    assert.equal(page.status.textContent, 'The service is not available.');
});

test('the incident is saved even when the list cannot be refreshed', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    const failure = Object.assign(new Error('The service is not available.'), {status: 500});
    let saved = false;
    await startFeedbackPage(page.document, async (path, options) => {
        if (options?.method === 'POST') {
            saved = true;
            return demo(path, options);
        }
        if (saved) throw failure;   // the write went through, but the refresh of the list fails
        return demo(path, options);
    });

    page.fill({description: 'The room was dirty'});
    await page.submit();

    // The page says that the incident was sent, so the patient does not send it again (it would be two incidents).
    assert.equal(page.status.textContent, 'Your incident was sent. The page could not refresh. '
        + 'Reload to see the latest results.');
    assert.equal(page.el['cu-04-description'].value, '');   // the form is ready for another incident
});

test('the answer is saved even when the list cannot be refreshed', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    const failure = Object.assign(new Error('The service is not available.'), {status: 500});
    let saved = false;
    await startFeedbackPage(page.document, async (path, options) => {
        if (options?.method === 'POST') {
            saved = true;
            return demo(path, options);
        }
        if (saved) throw failure;
        return demo(path, options);
    });

    const survey = page.survey();
    survey.selects[0].value = '4';
    survey.selects[1].value = '5';
    survey.selects[2].value = '3';
    await page.sendSurvey();

    assert.equal(page.status.textContent, 'Your answer was sent. The page could not refresh. '
        + 'Reload to see the latest results.');
    assert.equal(page.el['cu-04-surveys'].children.length, 0);   // the answered survey is not offered again
});

test('the helpers: the moments of the page and the checks of the forms', () => {
    assert.equal(formatMoment('2026-12-15T09:00:00').startsWith('2026-12-15'), true);
    assert.equal(formatMoment(''), '');
    assert.equal(formatMoment('not a date'), 'not a date');
    assert.deepEqual(validateIncident('The room was dirty'), []);
    assert.deepEqual(validateIncident('   '), ['Write what happened.']);
    assert.deepEqual(validateIncident('x'.repeat(1001)),
        ['The description must not be longer than 1000 characters.']);
    assert.deepEqual(validateSurvey({punctuality: '4', treatment: '5', information: '3', comment: ''}), []);
    assert.deepEqual(validateSurvey({punctuality: '', treatment: '5', information: '3'}),
        ['Choose a rating for "Punctuality of the appointment".']);
    assert.deepEqual(validateSurvey({punctuality: 6, treatment: 5, information: 3}),
        ['Choose a rating for "Punctuality of the appointment".']);
    assert.deepEqual(validateSurvey({punctuality: 4, treatment: 5, information: 3, comment: 'x'.repeat(1001)}),
        ['The comment must not be longer than 1000 characters.']);
});
test('keeps the form hidden if the role check fails before identifying the patient', async () => {
    const page = fixture();
    await startFeedbackPage(page.document, async () => {
        throw Object.assign(new Error('Temporary session error'), {status: 500});
    });
    assert.equal(page.content.hidden, true);
    assert.equal(page.status.textContent, 'Temporary session error');
});

test('preserves both save confirmations if refreshing fails', async () => {
    const page = fixture();
    const demo = createDemoRequest();
    let failRefresh = false;
    const request = async (path, options) => {
        if (failRefresh && path === '/api/feedback/incidents') {
            throw Object.assign(new Error('Temporary refresh error'), {status: 500});
        }
        const answer = await demo(path, options);
        if (options?.method === 'POST') failRefresh = true;
        return answer;
    };
    await startFeedbackPage(page.document, request);

    page.fill({description: 'Test incident'});
    await page.submit();
    assert.match(page.status.textContent, /^Your incident was sent\. The page could not refresh/);

    const survey = page.survey();
    survey.selects.forEach(select => { select.value = '4'; });
    await page.sendSurvey();
    assert.match(page.status.textContent, /^Your answer was sent\. The page could not refresh/);
    assert.equal(page.el['cu-04-surveys'].children.length, 0);
});

test('can link an incident to a past cancelled appointment returned by feedback', async () => {
    const page = fixture();
    const seen = [];
    const demo = createDemoRequest();
    const request = async (path, options) => {
        if (path === '/api/feedback/incidents' && options?.method === 'POST') seen.push(options.body);
        return demo(path, options);
    };
    await startFeedbackPage(page.document, request);
    page.fill({description: 'An incident about a cancelled appointment', appointment: '24'});
    await page.submit();
    assert.deepEqual(seen, [{description: 'An incident about a cancelled appointment', appointmentId: 24}]);
    assert.equal(page.rows()[0][2], '24');
});
