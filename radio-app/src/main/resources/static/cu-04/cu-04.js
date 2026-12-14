/**
 * Client of CU-04 – Incidents and satisfaction surveys.
 *
 * A patient reports an incident (with a description and, optionally, one of their appointments), sees the list of
 * their incidents with their status, and rates every completed test that has no answer yet. Every call goes through
 * `../js/api.js` (injected here, so the demo and the tests share the page code): the page checks what it can before
 * sending and shows what the server answers, and the server checks the role and repeats every check (README, rules 4
 * to 6).
 */

const INCIDENTS = '/api/feedback/incidents';
const TESTS = '/api/feedback/tests-awaiting-survey';
/**
 * Every appointment of the patient, in any status (past, future and cancelled): the server accepts an incident about
 * any of them (D-64), so the picker offers the same ones. The agenda of `/api/appointments/mine` only has the future
 * appointments that are not cancelled, and it would leave the patient without the past or cancelled appointments they
 * can report.
 */
const APPOINTMENTS = '/api/feedback/appointments';

/** The longest description of an incident (`IFeedbackService.MAX_DESCRIPTION_LENGTH`). */
export const MAX_DESCRIPTION_LENGTH = 1000;

/** The longest comment of a survey (`IFeedbackService.MAX_COMMENT_LENGTH`). */
export const MAX_COMMENT_LENGTH = 1000;

/** The lowest rating of a question (`IFeedbackService.MIN_RATING`). */
export const MIN_RATING = 1;

/** The highest rating of a question (`IFeedbackService.MAX_RATING`). */
export const MAX_RATING = 5;

const STATUS_LABELS = Object.freeze({
    OPEN: 'Open',
    IN_PROGRESS: 'In progress',
    RESOLVED: 'Resolved',
});

/** The state of an appointment, so the patient tells a past or cancelled one apart in the picker. */
const APPOINTMENT_STATUS_LABELS = Object.freeze({
    BOOKED: 'Booked',
    CONFIRMED: 'Confirmed',
    CANCELLED: 'Cancelled',
});

const RATING_LABELS = Object.freeze({
    1: '1 - Very poor',
    2: '2 - Poor',
    3: '3 - Fair',
    4: '4 - Good',
    5: '5 - Very good',
});

const QUESTIONS = Object.freeze([
    {field: 'punctuality', label: 'Punctuality of the appointment'},
    {field: 'treatment', label: 'Treatment by the staff'},
    {field: 'information', label: 'Information received'},
]);

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

/**
 * A date and a time as the page shows them: `YYYY-MM-DD HH:mm`. The value of the server is an instant (`Z`) or a
 * local date and time of the hospital, so both are read in the time zone of the browser.
 *
 * @param {string} value the value of the server
 * @returns {string} the text to show, or the value itself when it is not a date
 */
export function formatMoment(value) {
    if (!value) return '';
    const date = new Date(String(value));
    if (Number.isNaN(date.getTime())) return String(value);
    const pad = number => String(number).padStart(2, '0');
    return date.getFullYear() + '-' + pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' '
        + pad(date.getHours()) + ':' + pad(date.getMinutes());
}

/**
 * What the client can see before sending an incident. Empty when it can be sent; the server repeats the checks (400 on
 * the field `description`).
 *
 * @param {string} description what the patient wrote
 * @returns {string[]} the problems, for the user to fix
 */
export function validateIncident(description) {
    const problems = [];
    const text = (description ?? '').trim();
    if (!text) {
        problems.push('Write what happened.');
    } else if (text.length > MAX_DESCRIPTION_LENGTH) {
        problems.push('The description must not be longer than ' + MAX_DESCRIPTION_LENGTH + ' characters.');
    }
    return problems;
}

/**
 * What the client can see before sending a survey: every question needs a rating between 1 and 5, and the comment, when
 * there is one, must not be too long. The server repeats the checks (400 on the field of the question).
 *
 * @param {{punctuality: string|number, treatment: string|number, information: string|number, comment?: string}} answers
 * @returns {string[]} the problems, for the user to fix
 */
export function validateSurvey(answers) {
    const problems = [];
    for (const question of QUESTIONS) {
        const value = Number(answers?.[question.field]);
        if (!Number.isInteger(value) || value < MIN_RATING || value > MAX_RATING) {
            problems.push('Choose a rating for "' + question.label + '".');
        }
    }
    const comment = (answers?.comment ?? '').trim();
    if (comment.length > MAX_COMMENT_LENGTH) {
        problems.push('The comment must not be longer than ' + MAX_COMMENT_LENGTH + ' characters.');
    }
    return problems;
}

/**
 * The session of the page checked against its roles, with the contract of `requireUser` from `../js/api.js`. The
 * browser passes that function; this default works on the injected `request`, so the demo (`?demo=`) and the tests run
 * the same page code without a server.
 *
 * @param {Function} request the transport of the page
 * @param {string[]} roles the roles that may use the page
 * @returns {Promise<object>} the user of the session
 */
async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/**
 * Starts the page: checks the role, shows the incidents of the patient and the tests that can be rated, and lets the
 * patient send an incident and answer the surveys.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startFeedbackPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles)} = options;
    const status = document.getElementById('cu-04-status');
    const content = document.getElementById('cu-04-content');
    const form = document.getElementById('cu-04-incident-form');
    const description = document.getElementById('cu-04-description');
    const appointment = document.getElementById('cu-04-appointment');
    const incidentRows = document.getElementById('cu-04-incident-rows');
    const incidentsEmpty = document.getElementById('cu-04-incidents-empty');
    const surveys = document.getElementById('cu-04-surveys');
    const surveysEmpty = document.getElementById('cu-04-surveys-empty');
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403) {
            content.hidden = true;
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function refreshControls(disabled) {
        for (const control of content.querySelectorAll('input, select, button, textarea')) {
            control.disabled = disabled;
        }
    }

    function renderIncidents(found) {
        incidentRows.replaceChildren(...found.map(incident => {
            const row = make(document, 'tr');
            row.append(
                make(document, 'td', formatMoment(incident.createdAt)),
                make(document, 'td', incident.description),
                make(document, 'td', incident.appointmentId ? String(incident.appointmentId) : '—'),
                make(document, 'td', STATUS_LABELS[incident.status] || incident.status));
            return row;
        }));
        incidentsEmpty.hidden = found.length > 0;
    }

    function ratingSelect(document, requestId, question) {
        const select = make(document, 'select');
        select.id = 'cu-04-survey-' + requestId + '-' + question.field;
        select.name = question.field;
        const empty = make(document, 'option', 'Choose…');
        empty.value = '';
        select.append(empty);
        for (let rating = MIN_RATING; rating <= MAX_RATING; rating += 1) {
            const option = make(document, 'option', RATING_LABELS[rating]);
            option.value = String(rating);
            select.append(option);
        }
        return select;
    }

    function renderSurveys(pending) {
        surveys.replaceChildren(...pending.map(test => {
            const box = make(document, 'article');
            box.className = 'survey';
            box.append(make(document, 'h3', 'Test ' + (test.testTypeCode || test.id) + ' of '
                + formatMoment(test.createdAt)));
            const surveyForm = make(document, 'form');
            const questions = make(document, 'div');
            questions.className = 'questions';
            const selects = {};
            for (const question of QUESTIONS) {
                const group = make(document, 'div');
                const label = make(document, 'label', question.label);
                const select = ratingSelect(document, test.id, question);
                label.setAttribute('for', select.id);
                group.append(label, select);
                questions.append(group);
                selects[question.field] = select;
            }
            const commentGroup = make(document, 'div');
            commentGroup.className = 'field';
            const commentLabel = make(document, 'label', 'Comment (optional)');
            commentLabel.setAttribute('for', 'cu-04-survey-' + test.id + '-comment');
            const comment = make(document, 'textarea');
            comment.id = 'cu-04-survey-' + test.id + '-comment';
            comment.name = 'comment';
            comment.rows = 2;
            commentGroup.append(commentLabel, comment);
            const actions = make(document, 'div');
            actions.className = 'form-actions';
            const send = make(document, 'button', 'Send answer');
            send.type = 'submit';
            actions.append(send);
            surveyForm.append(questions, commentGroup, actions);
            surveyForm.addEventListener('submit', event => {
                event.preventDefault();
                const answers = {
                    punctuality: selects.punctuality.value,
                    treatment: selects.treatment.value,
                    information: selects.information.value,
                    comment: comment.value.trim(),
                };
                const problems = validateSurvey(answers);
                if (problems.length) {   // nothing is sent: the user answers every question first.
                    show(problems.join(' '), true);
                    return;
                }
                return run(() => sendSurvey(test.id, answers, box));
            });
            box.append(surveyForm);
            return box;
        }));
        surveysEmpty.hidden = pending.length > 0;
    }

    function renderAppointments(found) {
        const chosen = appointment.value;
        const options = [make(document, 'option', 'Not about a particular appointment')];
        options[0].value = '';
        for (const item of found) {
            const state = APPOINTMENT_STATUS_LABELS[item.status] || item.status || '';
            const option = make(document, 'option', formatMoment(item.slot?.startsAt) + ' · '
                + (item.testTypeCode || '') + ' · room ' + (item.slot?.roomCode || '') + (state ? ' · ' + state : ''));
            option.value = String(item.id);
            options.push(option);
        }
        appointment.replaceChildren(...options);
        appointment.value = chosen;   // the appointment the patient had chosen is kept
    }

    async function load() {
        const [found, pending] = await Promise.all([
            request(INCIDENTS),
            request(TESTS),
        ]);
        renderIncidents(found ?? []);
        renderSurveys(pending ?? []);
        try {
            renderAppointments(await request(APPOINTMENTS) ?? []);
        } catch (error) {
            // The incident can be sent without an appointment, so a failure of the list does not stop the page.
            if (error.status === 401 || error.status === 403) throw error;
        }
    }

    async function sendIncident() {
        const text = description.value.trim();
        const chosen = appointment.value;
        const body = {description: text};
        if (chosen) body.appointmentId = Number(chosen);
        await request(INCIDENTS, {method: 'POST', body});
        description.value = '';   // the incident is saved: the form is ready for another one.
        await refreshAfterSend('Your incident was sent.');
    }

    async function sendSurvey(requestId, answers, box) {
        const body = {
            punctuality: Number(answers.punctuality),
            treatment: Number(answers.treatment),
            information: Number(answers.information),
        };
        if (answers.comment) body.comment = answers.comment;
        await request('/api/feedback/surveys/' + requestId, {method: 'POST', body});
        const remaining = Array.from(surveys.children).filter(survey => survey !== box);
        surveys.replaceChildren(...remaining);
        surveysEmpty.hidden = remaining.length > 0;
        await refreshAfterSend('Your answer was sent.');
    }

    /**
     * Refreshes the page after a write that the server has confirmed. When the refresh fails, the message says that
     * the write was saved, so the patient does not send it again (an incident sent twice is two incidents, and a
     * survey sent twice is a conflict).
     *
     * @param {string} confirmation what the page says when everything goes well
     */
    async function refreshAfterSend(confirmation) {
        try {
            await load();
            show(confirmation);
        } catch (error) {
            if (error.status === 401 || error.status === 403) throw error;
            show(confirmation + ' The page could not refresh. Reload to see the latest results.');
        }
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        refreshControls(true);
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            refreshControls(false);
            busy = false;
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const problems = validateIncident(description.value);
        if (problems.length) {   // nothing is sent: the patient writes the description first.
            show(problems.join(' '), true);
            return;
        }
        return run(() => sendIncident());
    });

    try {
        await requireUser(['PATIENT']);
    } catch (error) {
        // The role was not verified, so the form stays hidden: the page never offers the patient to send an incident
        // or an answer until the server has confirmed that the session may use them. The server checks the role again
        // on every call, so this is only the first barrier of the page.
        showError(error);
        return;
    }

    try {
        await load();
        show('');
        content.hidden = false;
    } catch (error) {
        showError(error);
        // A failure after the role was checked leaves the page usable: the patient can try again. A 401 and a 403
        // keep it hidden (api.js redirects and there is no permission).
        if (error.status !== 401 && error.status !== 403) content.hidden = false;
    }
}

/**
 * Fictitious transport to try the page without a server (`?demo=patient` or `?demo=physician`) and the server stub of
 * the tests: it answers the calls of the page the way the server does, checks the description and the ratings
 * again (400), refuses a second answer of the same test (409) and refuses a session without the patient role (403).
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'PATIENT') {
    const sessionId = 'u-patient-01';
    const failure = (status, message, error) => Object.assign(new Error(message), {status, error});
    const incidents = [
        {id: 2, patientId: sessionId, description: 'The waiting room was full', appointmentId: 31,
            status: 'OPEN', createdAt: '2026-12-12T09:15:00Z'},
        {id: 1, patientId: sessionId, description: 'The room was dirty', appointmentId: null,
            status: 'RESOLVED', createdAt: '2026-11-30T11:40:00Z'},
    ];
    const tests = [
        {id: 7, patientId: sessionId, testTypeCode: 'RX-THORAX', clinicalIndication: 'Fictitious indication',
            justification: 'Fictitious justification', priority: 'ROUTINE', status: 'PERFORMED',
            physicianId: 'u-physician-01', createdAt: '2026-12-01T08:00:00Z'},
    ];
    const appointments = [
        {id: 31, requestId: 7, patientId: sessionId, testTypeCode: 'RX-THORAX',
            slot: {roomCode: 'R-1', startsAt: '2026-12-20T09:00:00', endsAt: '2026-12-20T09:30:00'},
            bookedAt: '2026-12-10T08:00:00Z', status: 'BOOKED'},
        {id: 22, requestId: 4, patientId: sessionId, testTypeCode: 'CT-HEAD',
            slot: {roomCode: 'R-2', startsAt: '2026-11-05T10:00:00', endsAt: '2026-11-05T10:30:00'},
            bookedAt: '2026-10-30T08:00:00Z', status: 'CONFIRMED'},
        {id: 19, requestId: 2, patientId: sessionId, testTypeCode: 'US-ABDOMEN',
            slot: {roomCode: 'R-3', startsAt: '2026-10-12T08:00:00', endsAt: '2026-10-12T08:30:00'},
            bookedAt: '2026-10-01T08:00:00Z', status: 'CANCELLED'},
    ];
    const answered = new Set();

    return async (path, {method = 'GET', body} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        const route = url.pathname;
        if (route === '/api/auth/me' && method === 'GET') {
            return {id: sessionId, displayName: 'Demo patient', roles: [sessionRole]};
        }
        if (sessionRole !== 'PATIENT') {
            throw failure(403, 'You are not allowed to do this.', 'forbidden');
        }
        if (route === INCIDENTS && method === 'GET') {
            return structuredClone(incidents);
        }
        if (route === INCIDENTS && method === 'POST') {
            const description = (body?.description ?? '').trim();
            if (!description) throw failure(400, 'The description is required.', 'bad_request');
            if (description.length > MAX_DESCRIPTION_LENGTH) {
                throw failure(400, 'The description is longer than ' + MAX_DESCRIPTION_LENGTH + ' characters.',
                    'bad_request');
            }
            const incident = {id: incidents.length + 1, patientId: sessionId, description,
                appointmentId: body?.appointmentId ?? null, status: 'OPEN', createdAt: '2026-12-13T10:00:00Z'};
            incidents.unshift(incident);
            return structuredClone(incident);
        }
        if (route === TESTS && method === 'GET') {
            return structuredClone(tests.filter(test => !answered.has(test.id)));
        }
        if (route === APPOINTMENTS && method === 'GET') {
            return structuredClone(appointments);
        }
        if (route.startsWith('/api/feedback/surveys/') && method === 'POST') {
            const requestId = Number(route.split('/').pop());
            if (!tests.some(test => test.id === requestId)) {
                throw failure(404, 'Request ' + requestId + ' was not found.', 'not_found');
            }
            if (answered.has(requestId)) {
                throw failure(409, 'The survey of request ' + requestId + ' is already answered.',
                    'survey_already_answered');
            }
            for (const question of QUESTIONS) {
                const rating = Number(body?.[question.field]);
                if (!Number.isInteger(rating) || rating < MIN_RATING || rating > MAX_RATING) {
                    throw failure(400, 'The rating must be between ' + MIN_RATING + ' and ' + MAX_RATING, 'bad_request');
                }
            }
            answered.add(requestId);
            return {requestId, answers: {punctuality: Number(body.punctuality), treatment: Number(body.treatment),
                information: Number(body.information), comment: body?.comment ?? null}, answeredAt: '2026-12-13T10:05:00Z'};
        }
        throw failure(404, 'Not found.', 'not_found');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'patient' || demo === 'physician') {
        startFeedbackPage(document, createDemoRequest(demo === 'patient' ? 'PATIENT' : 'PHYSICIAN'));
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startFeedbackPage(document, api.request, {requireUser: api.requireUser}));
    }
}
