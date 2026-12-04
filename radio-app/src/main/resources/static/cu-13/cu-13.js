const PENDING = '/api/requests/pending';
const APPOINTMENTS = '/api/appointments';

export async function startSchedulingPage(document, {request, requireUser}) {
    const field = name => document.getElementById('booking-' + name);
    const form = field('form');
    const fields = field('fields');
    const requestChoice = field('request');
    const from = field('from');
    const to = field('to');
    const status = field('status');
    const results = field('results');
    const slotChoice = field('slot');
    const confirm = field('confirm');
    let pending = [];
    let slots = [];

    function show(message, error = false) {
        status.textContent = message;
        status.setAttribute('role', error ? 'alert' : 'status');
    }

    function option(value, label) {
        const node = document.createElement('option');
        node.value = value;
        node.textContent = label;
        return node;
    }

    function renderRequests(selected = '') {
        requestChoice.replaceChildren(option('', 'Choose a pending request'), ...pending.map(item =>
            option(String(item.id), '#' + item.id + ' · ' + item.testTypeCode + ' · ' + item.priority)
        ));
        requestChoice.value = pending.some(item => String(item.id) === selected) ? selected : '';
        field('search').disabled = pending.length === 0;
    }

    function clearSlots() {
        slots = [];
        slotChoice.replaceChildren();
        results.hidden = true;
        confirm.disabled = true;
    }

    async function findSlots(selected) {
        const params = new URLSearchParams({testTypeCode: selected.testTypeCode, from: from.value, to: to.value});
        slots = await request(APPOINTMENTS + '/slots?' + params);
        slotChoice.replaceChildren(option('', 'Choose a slot'), ...slots.map((slot, index) =>
            option(String(index), slot.startsAt.slice(0, 16).replace('T', ' ') + ' · ' + slot.roomCode)
        ));
        slotChoice.value = '';
        results.hidden = slots.length === 0;
        confirm.disabled = true;
    }

    for (const input of [requestChoice, from, to]) {
        input.addEventListener('change', () => {
            clearSlots();
            show('');
        });
    }

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (fields.disabled) return;
        clearSlots();
        const selected = pending.find(item => String(item.id) === requestChoice.value);
        if (!selected || !from.value || !to.value || from.value > to.value) {
            show('Choose a pending request and a valid date range.', true);
            return;
        }
        fields.disabled = true;
        show('Searching for free slots…');
        try {
            await findSlots(selected);
            show(slots.length ? 'Select one of the available slots.' : 'No free slots. Choose another period.');
        } catch (failure) {
            if (failure.status === 401) return;
            show(failure.message, true);
        } finally {
            fields.disabled = false;
        }
    });

    slotChoice.addEventListener('change', () => {
        confirm.disabled = slotChoice.value === '';
    });

    field('cancel').addEventListener('click', () => {
        clearSlots();
        show('Selection cancelled. No appointment was booked.');
    });

    confirm.addEventListener('click', async () => {
        const selected = pending.find(item => String(item.id) === requestChoice.value);
        const slot = slotChoice.value === '' ? undefined : slots[Number(slotChoice.value)];
        if (fields.disabled || !selected || !slot) return;

        fields.disabled = true;
        show('Booking the appointment…');
        let booked;
        try {
            booked = await request(APPOINTMENTS, {method: 'POST', body: {
                requestId: selected.id, roomCode: slot.roomCode, startsAt: slot.startsAt,
            }});
        } catch (failure) {
            clearSlots();
            if (failure.status === 401) return;
            let message = failure.message;
            if (failure.status === 400 || failure.status === 404) {
                try {
                    pending = await request(PENDING);
                    renderRequests(String(selected.id));
                    if (requestChoice.value) await findSlots(selected);
                } catch (refreshFailure) {
                    if (refreshFailure.status === 401) return;
                    message += ' The available options could not be refreshed. Search again to retry.';
                }
            }
            show(message, true);
            return;
        } finally {
            fields.disabled = false;
        }

        pending = pending.filter(item => item.id !== selected.id);
        renderRequests();
        clearSlots();
        const appointment = booked?.id == null ? 'Appointment' : 'Appointment #' + booked.id;
        show(appointment + ' booked for ' + slot.startsAt.slice(0, 16).replace('T', ' ')
            + ' in room ' + slot.roomCode + '.');
    });

    try {
        await requireUser(['ADMISSIONS']);
        pending = await request(PENDING);
        renderRequests();
        form.hidden = false;
        show(pending.length ? 'Choose a request and search for free slots.' : 'No pending requests.');
    } catch (failure) {
        if (failure.status === 401) return;
        show(failure.message, true);
    }
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(api => startSchedulingPage(document, api));
}
