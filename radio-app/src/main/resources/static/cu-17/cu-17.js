const BASE = '/api/config';
const ROOM = 'room-schedules';
const POLICY = 'appointment-policy';
const PRIORITIES = 'priority-levels';
const REMINDER = 'reminder-lead-time';
const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
const POLICY_FIELDS = [
    ['minNoticeHours', 'Minimum notice (hours)'],
    ['maxHorizonDays', 'Booking horizon (days)'],
    ['cancellationDeadlineHours', 'Cancellation deadline (hours)'],
];
const TIME = /^(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d{1,9})?)?$/;
const DURATION = /^PT(?=\d)(?:\d+H)?(?:\d+M)?(?:\d+(?:\.\d{1,9})?S)?$/;

function todayInMadrid() {
    const parts = new Intl.DateTimeFormat('en-GB', {
        timeZone: 'Europe/Madrid', year: 'numeric', month: '2-digit', day: '2-digit',
    }).formatToParts();
    const date = Object.fromEntries(parts.map(({ type, value }) => [type, value]));
    return [date.year, date.month, date.day].join('-');
}

function wholeNumber(value, minimum) {
    return /^\d+$/.test(value) && Number(value) >= minimum && Number(value) <= 2147483647;
}

function timeKey(value) {
    const [hours, minutes, seconds = '00'] = value.split(':');
    const [wholeSeconds, fraction = ''] = seconds.split('.');
    return hours + minutes + wholeSeconds + fraction.padEnd(9, '0');
}

/** Converts the form values to the API representation, reporting errors before any write. */
export function parameterValue(group, fields) {
    if (group === ROOM) {
        return fields.filter(({ opening, closing }) => opening || closing).map(slot => {
            if (!TIME.test(slot.opening) || !TIME.test(slot.closing)) {
                throw new Error('Enter both times for ' + slot.weekday.toLowerCase() + ' in HH:mm format.');
            }
            if (timeKey(slot.opening) >= timeKey(slot.closing)) {
                throw new Error('Closing time must be after opening time for ' + slot.weekday.toLowerCase() + '.');
            }
            return slot;
        });
    }
    if (group === POLICY) {
        if (Object.values(fields).some(value => !wholeNumber(value, 0))) {
            throw new Error('Appointment policy values must be non-negative whole numbers.');
        }
        const policy = Object.fromEntries(Object.entries(fields).map(([key, value]) => [key, Number(value)]));
        if (policy.minNoticeHours > policy.maxHorizonDays * 24) {
            throw new Error('Minimum notice must fit within the booking horizon.');
        }
        return policy;
    }
    if (group === PRIORITIES) {
        if (!fields.length || fields.some(level => !level.code || !level.name || !wholeNumber(level.rank, 1))) {
            throw new Error('Enter a code, name and positive whole-number rank for each priority level.');
        }
        const levels = fields.map(level => ({ ...level, rank: Number(level.rank) }));
        if (new Set(levels.map(level => level.code)).size !== levels.length
                || new Set(levels.map(level => level.rank)).size !== levels.length) {
            throw new Error('Priority level codes and ranks must be unique.');
        }
        return levels;
    }
    const duration = /^\d+$/.test(fields) ? 'PT' + fields + 'H' : fields;
    if (!DURATION.test(duration) || !/[1-9]/.test(duration)) {
        throw new Error('Enter a positive duration in whole hours (48) or ISO 8601 format (PT48H or PT30M).');
    }
    return duration;
}

export async function startConfigurationPage(document, request, requireUser, today = todayInMadrid()) {
    const get = name => document.getElementById('cu-17-' + name);
    const status = get('status');
    const saveError = get('save-error');
    const lookup = get('lookup');
    const editor = get('editor');
    const group = get('group');
    const room = get('room');
    const date = get('date');
    const fields = get('fields');
    const validFrom = get('valid-from');
    const add = get('add');
    let selection;
    let readFields;
    let busy = false;

    function show(message, error = false) {
        saveError.textContent = '';
        status.setAttribute('role', error ? 'alert' : 'status');
        status.textContent = message;
    }

    function setBusy(value) {
        busy = value;
        for (const form of [lookup, editor]) {
            for (const control of form.querySelectorAll('button, input, select')) control.disabled = value;
        }
        room.disabled = date.disabled = value || group.value !== ROOM;
    }

    function reset() {
        editor.hidden = true;
        selection = undefined;
    }

    function input(parent, label, value = '', type = 'text') {
        const wrapper = document.createElement('label');
        wrapper.textContent = label;
        const control = document.createElement('input');
        control.type = type;
        control.value = value;
        wrapper.append(control);
        parent.append(wrapper);
        return control;
    }

    function priorityRow(level = {}) {
        const row = document.createElement('fieldset');
        const legend = document.createElement('legend');
        legend.textContent = 'Priority level';
        row.append(legend);
        const code = input(row, 'Code', level.code);
        const name = input(row, 'Name', level.name);
        const rank = input(row, 'Rank', level.rank, 'number');
        const remove = document.createElement('button');
        remove.type = 'button';
        remove.className = 'secondary';
        remove.textContent = 'Remove priority level';
        remove.addEventListener('click', () => row.remove());
        row.append(remove);
        fields.append(row);
        return { row, read: () => ({ code: code.value.trim(), name: name.value.trim(), rank: rank.value }) };
    }

    function render(value) {
        fields.replaceChildren();
        add.hidden = selection.group !== PRIORITIES;
        add.onclick = null;
        if (selection.group === ROOM) {
            const slots = DAYS.map(weekday => {
                const slot = value.find(item => item.weekday === weekday);
                const container = document.createElement('fieldset');
                const legend = document.createElement('legend');
                legend.textContent = weekday[0] + weekday.slice(1).toLowerCase();
                container.append(legend);
                const start = input(container, 'Opens', slot?.opening);
                const end = input(container, 'Closes', slot?.closing);
                fields.append(container);
                return () => ({ weekday, opening: start.value.trim(), closing: end.value.trim() });
            });
            readFields = () => slots.map(read => read());
        } else if (selection.group === POLICY) {
            const controls = POLICY_FIELDS.map(([key, label]) => [key, input(fields, label, value[key], 'number')]);
            readFields = () => Object.fromEntries(controls.map(([key, control]) => [key, control.value]));
        } else if (selection.group === PRIORITIES) {
            const rows = value.map(level => priorityRow(level));
            add.onclick = () => {
                if (!busy) rows.push(priorityRow());
            };
            readFields = () => rows.filter(({ row }) => row.parentNode === fields).map(({ read }) => read());
        } else {
            const duration = input(fields, 'Whole hours (48) or ISO 8601 duration (PT48H or PT30M)', value.value);
            duration.setAttribute('aria-describedby', 'cu-17-save-error');
            duration.addEventListener('input', () => { saveError.textContent = ''; });
            readFields = () => duration.value.trim();
        }
        const labels = {
            [ROOM]: 'Room schedule for ' + selection.room + ' on ' + selection.date,
            [POLICY]: 'Appointment policy',
            [PRIORITIES]: 'Priority levels',
            [REMINDER]: 'Reminder lead time',
        };
        get('heading').textContent = labels[selection.group];
        validFrom.min = today;
        validFrom.value = today;
        editor.hidden = false;
    }

    group.addEventListener('change', () => {
        reset();
        get('room-fields').hidden = group.value !== ROOM;
        setBusy(false);
        show('');
    });
    for (const control of [room, date]) {
        control.addEventListener('change', reset);
    }
    date.value = today;

    lookup.addEventListener('submit', async event => {
        event.preventDefault();
        if (busy) return;
        const roomCode = room.value.trim();
        if (group.value === ROOM && (!roomCode || !date.value)) {
            show('Enter a room code and a schedule date.', true);
            return;
        }
        reset();
        const path = BASE + '/' + group.value + (group.value === ROOM ? '/' + encodeURIComponent(roomCode) : '');
        const query = group.value === ROOM ? '?date=' + encodeURIComponent(date.value) : '';
        setBusy(true);
        show('Loading…');
        try {
            const value = await request(path + query);
            selection = { group: group.value, room: roomCode, date: date.value, path, value };
            render(value);
            show('');
        } catch (error) {
            show(error.message, true);
        } finally {
            setBusy(false);
        }
    });

    get('cancel').addEventListener('click', () => {
        if (!selection || busy) return;
        render(selection.value);
        show('Edits discarded.');
    });

    editor.addEventListener('submit', async event => {
        event.preventDefault();
        if (!selection || busy) return;
        if (!validFrom.value || validFrom.value < today) {
            show('Choose an effective date of today or later.', true);
            return;
        }
        try {
            show('');
            const value = parameterValue(selection.group, readFields());
            const date = validFrom.value;
            setBusy(true);
            await request(selection.path, { method: 'PUT', body: { value, validFrom: date } });
            reset();
            show('Parameter saved. Effective from ' + date + '.');
        } catch (error) {
            if (selection.group === REMINDER && (error.status === undefined || error.status === 400)) {
                saveError.textContent = error.message;
            } else {
                show(error.message, true);
            }
        } finally {
            setBusy(false);
        }
    });

    try {
        await requireUser(['ADMINISTRATOR']);
        get('admin').hidden = false;
        show('');
    } catch (error) {
        show(error.message, true);
    }
}

if (typeof document !== 'undefined') {
    const { request, requireUser } = await import('../js/api.js');
    await startConfigurationPage(document, request, requireUser);
}
