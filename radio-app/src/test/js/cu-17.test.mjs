import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const file = new URL('../../main/resources/static/cu-17/cu-17.js', import.meta.url);
const source = await readFile(file, 'utf8');
const { startConfigurationPage, parameterValue } = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);
const today = '2026-11-28';
const schedule = [{ weekday: 'MONDAY', opening: '08:00', closing: '15:00' }];

class Element {
    children = [];
    events = {};
    hidden = false;
    disabled = false;
    value = '';
    textContent = '';

    constructor(tag) { this.tag = tag; }
    append(...children) {
        for (const child of children) child.parentNode = this;
        this.children.push(...children);
    }
    remove() {
        this.parentNode.children = this.parentNode.children.filter(node => node !== this);
        this.parentNode = null;
    }
    replaceChildren() { this.children = []; }
    setAttribute(name, value) { this[name] = value; }
    addEventListener(name, handler) { this.events[name] = handler; }
    querySelectorAll(tags) {
        const all = this.children.flatMap(node => [node, ...node.querySelectorAll(tags)]);
        return all.filter(node => tags.split(', ').includes(node.tag));
    }
}

async function fixture({ userRole = 'ADMINISTRATOR', rejectUpdate } = {}) {
    const names = ['status', 'lookup', 'editor', 'group', 'room', 'date', 'fields', 'valid-from',
        'add', 'room-fields', 'heading', 'cancel', 'admin', 'save-error'];
    const el = Object.fromEntries(names.map(name => [name, new Element('div')]));
    el.admin.hidden = el.editor.hidden = true;
    el.group.value = 'room-schedules';
    el.room.value = 'RX-1';
    el.lookup.append(el.group, el.room, el.date);
    el.editor.append(el.fields, el['valid-from'], el.add, el.cancel);

    const state = {
        '/api/config/room-schedules/RX-1': schedule,
        '/api/config/appointment-policy': { minNoticeHours: 24, maxHorizonDays: 90, cancellationDeadlineHours: 24 },
        '/api/config/priority-levels': [{ code: 'URGENT', name: 'Urgent', rank: 1 }],
        '/api/config/reminder-lead-time': { value: 'PT24H' },
    };
    const calls = [];
    const request = async (path, options = {}) => {
        calls.push([path, options]);
        if (options.method === 'PUT') {
            if (rejectUpdate) throw rejectUpdate;
            state[path] = path.endsWith('reminder-lead-time') ? { value: options.body.value } : options.body.value;
            return;
        }
        return state[path.split('?')[0]];
    };
    const document = {
        getElementById: id => el[id.slice('cu-17-'.length)],
        createElement: tag => new Element(tag),
    };
    await startConfigurationPage(document, request, async roles => {
        if (!roles.includes(userRole)) throw new Error('You are not allowed to do this.');
    }, today);

    const submit = name => el[name].events.submit({ preventDefault() {} });
    return { el, calls, submit, inputs: () => el.fields.querySelectorAll('input') };
}

test('loads the schedule on the requested date and saves a dated update', async () => {
    const page = await fixture();
    await page.submit('lookup');
    assert.equal(page.inputs()[0].value, '08:00');
    page.inputs()[0].value = '09:00';
    page.el['valid-from'].value = '2026-12-01';
    await page.submit('editor');
    assert.deepEqual(page.calls, [
        ['/api/config/room-schedules/RX-1?date=2026-11-28', {}],
        ['/api/config/room-schedules/RX-1', {
            method: 'PUT', body: { value: [{ ...schedule[0], opening: '09:00' }], validFrom: '2026-12-01' },
        }],
    ]);
    assert.match(page.el.status.textContent, /Effective from 2026-12-01/);
    assert.equal(page.el.editor.hidden, true);
});

test('rejects invalid opening hours and a past effective date without writing', async () => {
    const page = await fixture();
    await page.submit('lookup');
    page.inputs()[1].value = '07:59';
    await page.submit('editor');
    assert.match(page.el.status.textContent, /Closing time must be after opening time/);
    page.inputs()[1].value = '15:00';
    page.el['valid-from'].value = '2026-11-27';
    await page.submit('editor');
    assert.match(page.el.status.textContent, /today or later/);
    assert.equal(page.calls.length, 1);
});

test('cancelling restores the loaded value without a request', async () => {
    const page = await fixture();
    await page.submit('lookup');
    page.inputs()[0].value = '10:00';
    page.el.cancel.events.click();
    assert.equal(page.inputs()[0].value, '08:00');
    assert.equal(page.calls.length, 1);
});

test('the editor stays hidden for a user without the administrator role', async () => {
    const page = await fixture({ userRole: 'PHYSICIAN' });
    assert.equal(page.el.admin.hidden, true);
    assert.match(page.el.status.textContent, /not allowed/);
    assert.equal(page.calls.length, 0);
});

test('keeps the attempted value available after a server error', async () => {
    const page = await fixture({ rejectUpdate: Object.assign(new Error('You are not allowed to do this.'), {
        status: 403,
    }) });
    page.el.group.value = 'reminder-lead-time';
    page.el.group.events.change();
    await page.submit('lookup');
    page.inputs()[0].value = 'PT12H';
    await page.submit('editor');
    assert.match(page.el.status.textContent, /not allowed/);
    assert.equal(page.inputs()[0].value, 'PT12H');
    assert.equal(page.el.editor.hidden, false);
});

test('converts the policy and priorities and validates the reminder format', () => {
    assert.deepEqual(parameterValue('appointment-policy', {
        minNoticeHours: '24', maxHorizonDays: '90', cancellationDeadlineHours: '24',
    }), { minNoticeHours: 24, maxHorizonDays: 90, cancellationDeadlineHours: 24 });
    assert.deepEqual(parameterValue('priority-levels', [{ code: 'URGENT', name: 'Urgent', rank: '1' }]),
        [{ code: 'URGENT', name: 'Urgent', rank: 1 }]);
    assert.throws(() => parameterValue('reminder-lead-time', '-PT1H'), /positive duration/);
});

for (const [entered, expected] of [['48', 'PT48H'], ['PT30M', 'PT30M']]) {
    test('saves reminder lead time ' + entered + ' as ' + expected, async () => {
        const page = await fixture();
        page.el.group.value = 'reminder-lead-time';
        page.el.group.events.change();
        await page.submit('lookup');
        assert.match(page.inputs()[0].parentNode.textContent, /48.*PT48H/);
        page.inputs()[0].value = entered;
        await page.submit('editor');
        assert.deepEqual(page.calls[1], ['/api/config/reminder-lead-time', {
            method: 'PUT', body: { value: expected, validFrom: today },
        }]);
    });
}

test('invalid reminders show an error by Save without sending a request and allow correction', async () => {
    const html = await readFile(new URL('index.html', file), 'utf8');
    assert.match(html, /id="cu-17-save-error"[^>]*><\/p>\s*<div class="actions">\s*<button type="submit">Save/);
    const page = await fixture();
    page.el.group.value = 'reminder-lead-time';
    page.el.group.events.change();
    await page.submit('lookup');
    for (const invalid of ['0', 'invalid', 'PT0H', '1.5', '-2', '']) {
        page.inputs()[0].value = invalid;
        await page.submit('editor');
        assert.equal(page.calls.length, 1);
        assert.equal(page.el.editor.hidden, false);
        assert.match(page.el['save-error'].textContent, /positive duration/);
    }
    page.inputs()[0].value = '48';
    await page.submit('editor');
    assert.equal(page.el['save-error'].textContent, '');
    assert.equal(page.calls.length, 2);
});

test('a rejected reminder shows the server message by Save until the user edits the field', async () => {
    const rejectUpdate = Object.assign(new Error('Invalid reminder duration.'), { status: 400 });
    const page = await fixture({ rejectUpdate });
    page.el.group.value = 'reminder-lead-time';
    page.el.group.events.change();
    await page.submit('lookup');
    page.inputs()[0].value = '48';
    await page.submit('editor');
    assert.equal(page.el['save-error'].textContent, rejectUpdate.message);
    assert.equal(page.inputs()[0].value, '48');
    page.inputs()[0].events.input();
    assert.equal(page.el['save-error'].textContent, '');
});
