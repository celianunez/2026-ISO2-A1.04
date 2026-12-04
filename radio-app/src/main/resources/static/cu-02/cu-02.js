/**
 * Client of CU-02 - Receive notifications and reminders (inbox of the patient).
 *
 * A patient reads the notices about their appointments and the reminders, newest first, as the server orders them.
 * The page is read-only and asks for its own inbox without a patient identifier: the server takes the user of the
 * session, checks the role again (E2, E3) and audits every read (D-10). Every call goes through ../js/api.js.
 */

const BASE = '/api/notifications';

/** Text for each NotificationType of the server; an unknown type is shown as it comes. */
const TYPE_LABELS = Object.freeze({
    APPOINTMENT_BOOKED: 'Appointment booked',
    APPOINTMENT_RESCHEDULED: 'Appointment rescheduled',
    APPOINTMENT_CANCELLED: 'Appointment cancelled',
    CHANGE_REQUEST_RESOLVED: 'Change request answered',
    APPOINTMENT_REMINDER: 'Appointment reminder',
    REPORT_AVAILABLE: 'Report available',
});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/** One message of the inbox. The text is set with textContent, so it is never read as HTML. */
function renderMessage(document, message) {
    const item = make(document, 'li');
    item.className = 'message';
    const header = make(document, 'header');
    const type = make(document, 'span', TYPE_LABELS[message.type] || message.type || '');
    type.className = 'type';
    const time = make(document, 'time', new Date(message.createdAt).toLocaleString());
    time.setAttribute('datetime', message.createdAt);
    header.append(type, time);
    const text = make(document, 'p', message.text || '');
    text.className = 'text';
    item.append(header, text);
    return item;
}

/**
 * Starts the inbox page.
 *
 * @param {Document} document
 * @param {Function} request transport from ../js/api.js or a demo/test stub
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate; default uses request
 * @returns {Promise<void>}
 */
export async function startInboxPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles)} = options;
    const status = document.getElementById('cu-02-status');
    const inbox = document.getElementById('cu-02-inbox');
    const summary = document.getElementById('cu-02-summary');
    const messages = document.getElementById('cu-02-messages');
    const refresh = document.getElementById('cu-02-refresh');
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    function showError(error) {
        if (error.status === 401) return; // api.js redirects to login.
        if (error.status === 403) {
            inbox.hidden = true;
            messages.replaceChildren();
            summary.textContent = '';
        }
        show(error.message || 'The request could not be completed.', true);
    }

    async function load() {
        const data = await request(BASE);
        const list = Array.isArray(data) ? data : [];
        messages.replaceChildren(...list.map(message => renderMessage(document, message)));
        summary.textContent = list.length
            ? list.length + (list.length === 1 ? ' notification.' : ' notifications.')
            : 'You have no notifications.';
        show('');
    }

    async function run(action) {
        if (busy) return;
        busy = true;
        refresh.disabled = true;
        try {
            await action();
        } catch (error) {
            showError(error);
        } finally {
            refresh.disabled = false;
            busy = false;
        }
    }

    refresh.addEventListener('click', () => run(load));

    try {
        await requireUser(['PATIENT']);
    } catch (error) {
        showError(error);
        return;
    }
    // The role is checked: the inbox is shown even if it fails to load, so Refresh can try again.
    inbox.hidden = false;
    try {
        await load();
    } catch (error) {
        if (error.status !== 401 && error.status !== 403) {
            summary.textContent = 'Your notifications could not be loaded. Use Refresh to try again.';
        }
        showError(error);
    }
}

/**
 * Fictitious transport for demo/tests. Answers GET /api/notifications as NotificationController does (#146).
 *
 * @param {string} [sessionRole]
 * @returns {Function}
 */
export function createDemoRequest(sessionRole = 'PATIENT') {
    const inbox = [
        {id: 2, type: 'APPOINTMENT_REMINDER', createdAt: '2026-12-04T09:00:00Z',
            text: 'Reminder: Abdominal ultrasound on 05/12/2026 at 10:00, room US-1. Preparation: fast for 6 hours.'},
        {id: 1, type: 'APPOINTMENT_BOOKED', createdAt: '2026-12-03T11:30:00Z',
            text: 'Your appointment for Abdominal ultrasound is booked on 05/12/2026 at 10:00, room US-1.'},
    ];
    const failure = (status, message) => Object.assign(new Error(message), {status});
    return async (path, {method = 'GET'} = {}) => {
        const url = new URL(path, 'https://example.invalid');
        if (url.pathname === '/api/auth/me' && method === 'GET') {
            return {id: 'DEMO-PATIENT-001', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (url.pathname !== BASE) throw failure(404, 'Not found.');
        if (method !== 'GET') throw failure(405, 'Method not allowed.');
        if (sessionRole !== 'PATIENT') throw failure(403, 'You are not allowed to do this.');
        return structuredClone(inbox);
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'patient' || demo === 'physician') {
        startInboxPage(document, createDemoRequest(demo === 'patient' ? 'PATIENT' : 'PHYSICIAN'));
    } else {
        import('../js/api.js').then(api => startInboxPage(document, api.request, {requireUser: api.requireUser}));
    }
}
