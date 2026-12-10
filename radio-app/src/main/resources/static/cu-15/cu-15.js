const APPOINTMENTS = '/api/appointments';
const WAITING_LIST = APPOINTMENTS + '/admissions/waiting-list';
const PRIORITY_LEVELS = '/api/config/priority-levels';

export async function startWaitingListPage(document, {request, requireUser}) {
    const field = name => document.getElementById('waiting-' + name);
    const controls = field('controls');
    const status = field('status');
    const priorityForm = field('priority-form');
    const requestChoice = field('request');
    const priorityChoice = field('priority');
    const justification = field('justification');
    let waitingRequests = [];
    let priorityLevels = [];
    let proposals = [];
    let busy = false;

    function node(tag, label) {
        const element = document.createElement(tag);
        element.textContent = label;
        return element;
    }

    function option(value, label) {
        const element = node('option', label);
        element.value = value;
        return element;
    }

    function show(message, error = false) {
        status.textContent = message;
        status.setAttribute('role', error ? 'alert' : 'status');
    }

    function renderRequests() {
        const selectedRequest = requestChoice.value;
        const selectedPriority = priorityChoice.value;
        const labels = new Map(priorityLevels.map(level => [level.code, level.name]));
        const rows = waitingRequests.map(({request: item, waitingDays}) => {
            const row = document.createElement('tr');
            const values = ['#' + item.id, item.patientId, item.testTypeCode, labels.get(item.priority) ?? item.priority,
                String(waitingDays)];
            row.append(...values.map(value => node('td', value)));
            return row;
        });
        field('rows').replaceChildren(...rows);
        field('table').hidden = rows.length === 0;
        field('empty').hidden = rows.length !== 0;
        priorityForm.hidden = rows.length === 0 || priorityLevels.length === 0;
        requestChoice.replaceChildren(option('', 'Choose a request'), ...waitingRequests.map(({request: item}) =>
            option(String(item.id), '#' + item.id + ' · ' + item.testTypeCode)));
        priorityChoice.replaceChildren(option('', 'Choose a priority'), ...priorityLevels.map(level =>
            option(level.code, level.name)));
        requestChoice.value = waitingRequests.some(({request: item}) => String(item.id) === selectedRequest)
            ? selectedRequest : '';
        priorityChoice.value = priorityLevels.some(level => level.code === selectedPriority) ? selectedPriority : '';
    }

    function renderProposals() {
        const entries = proposals.map(proposal => {
            const {slot, testTypeCode, proposedRequest} = proposal;
            const start = slot.startsAt.slice(0, 16).replace('T', ' ');
            const entry = node('li', start + ' (hospital time) · Room ' + slot.roomCode
                + ' · ' + testTypeCode + ' · Request #' + proposedRequest.id + ' ');
            const book = node('button', 'Book');
            const discard = node('button', 'Discard');
            book.type = discard.type = 'button';
            discard.className = 'secondary';
            book.addEventListener('click', () => bookProposal(proposal));
            discard.addEventListener('click', () => {
                if (busy) return;
                proposals = proposals.filter(item => item !== proposal);
                renderProposals();
            });
            entry.append(book, discard);
            return entry;
        });
        field('proposals').replaceChildren(...entries);
        field('no-proposals').hidden = entries.length !== 0;
    }

    async function reload() {
        [waitingRequests, priorityLevels, proposals] = await Promise.all([
            request(WAITING_LIST),
            request(PRIORITY_LEVELS),
            request(WAITING_LIST + '/proposals'),
        ]);
        renderRequests();
        renderProposals();
    }

    async function run(action) {
        if (busy) return;
        busy = controls.disabled = true;
        try {
            await action();
        } catch (failure) {
            if (failure.status !== 401) show(failure.message, true);
        } finally {
            busy = controls.disabled = false;
        }
    }

    async function refreshAfter(message, error = false) {
        try {
            await reload();
            show(message, error);
        } catch (failure) {
            if (failure.status === 401) return;
            show(message + ' The list could not be refreshed. Select Refresh to try again.', true);
        }
    }

    function bookProposal(proposal) {
        return run(async () => {
            const {slot, proposedRequest} = proposal;
            show('Booking the appointment…');
            try {
                await request(APPOINTMENTS, {method: 'POST', body: {
                    requestId: proposedRequest.id, roomCode: slot.roomCode, startsAt: slot.startsAt,
                }});
            } catch (failure) {
                if (failure.status !== 400 && failure.status !== 404) throw failure;
                proposals = proposals.filter(item => item !== proposal);
                renderProposals();
                await refreshAfter(failure.message, true);
                return;
            }
            proposals = [];
            waitingRequests = waitingRequests.filter(({request: item}) => item.id !== proposedRequest.id);
            renderProposals();
            renderRequests();
            await refreshAfter('Appointment booked.');
        });
    }

    field('refresh').addEventListener('click', () => run(async () => {
        show('Loading the waiting list…');
        await reload();
        show('');
    }));

    priorityForm.addEventListener('submit', event => {
        event.preventDefault();
        return run(async () => {
            const selected = waitingRequests.find(({request: item}) => String(item.id) === requestChoice.value);
            const priority = priorityChoice.value;
            const reason = justification.value.trim();
            if (!selected || !priorityLevels.some(level => level.code === priority) || !reason) {
                show('Choose a request and a configured priority, and enter a justification.', true);
                return;
            }
            show('Saving priority…');
            try {
                await request(WAITING_LIST + '/' + selected.request.id + '/priority', {method: 'PUT', body: {
                    priority, justification: reason,
                }});
            } catch (failure) {
                if (failure.status !== 400 && failure.status !== 409) throw failure;
                const message = failure.status === 409
                    ? 'The request has changed. Check the latest waiting list before trying again.'
                    : failure.message;
                await refreshAfter(message, true);
                return;
            }
            justification.value = '';
            await refreshAfter('Priority updated.');
        });
    });

    try {
        await requireUser(['ADMISSIONS']);
        controls.hidden = false;
    } catch (failure) {
        if (failure.status !== 401) show(failure.message, true);
        return;
    }
    await run(async () => {
        await reload();
        show('');
    });
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(api => startWaitingListPage(document, api));
}
