import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';

const source = await readFile(new URL('../../main/resources/static/cu-16/cu-16.js', import.meta.url));
const {startOperationalReportPage, lastDays} = await import('data:text/javascript;base64,' + source.toString('base64'));
const now = new Date('2026-12-12T23:15:00Z');
const sample = {
    appointments: 3, cancelled: 1, averageWaitDays: 1.5, cancellationRate: 33.33,
    occupancy: ['ROOM-1', 'ROOM-2'].map(roomCode =>
        ({roomCode, bookedMinutes: 15, openMinutes: 60, occupancyPercentage: 25})),
};

function element() {
    return {
        value: '', hidden: true, children: [],
        addEventListener(name, fn) { this[name] = fn; },
        append(child) { this.children.push(child); },
        replaceChildren(...children) { this.children = children; },
        removeAttribute(name) { delete this[name]; },
    };
}

async function setup(request, requireUser = async roles => assert.deepEqual(roles, ['ADMISSIONS'])) {
    const nodes = {};
    const document = {getElementById: id => nodes[id] ??= element(), createElement: element};
    await startOperationalReportPage(document, {requireUser, request}, now);
    return nodes;
}

test('CU-16 opens on Madrid dates and downloads the filters behind the displayed data', async () => {
    assert.deepEqual(lastDays(now), {from: '2026-11-14', to: '2026-12-13'});
    let url;
    const page = await setup(async path => { url = path; return sample; });
    assert.equal(page.wait.textContent, '1.50');
    assert.equal(page.rate.textContent, '33.33%');
    assert.equal(page.rooms.children.length, 2);
    assert.deepEqual(page.rooms.children[1].children.map(c => c.textContent), ['ROOM-2', '15', '60', '25.00%']);
    page.priority.value = 'URGENT';
    page.testTypeCode.value = 'RX & CT';
    page.filters.input();
    assert.equal(page.download.href, undefined);
    await page.filters.submit();
    assert.equal(url, '/api/metrics/operational?from=2026-11-14&to=2026-12-13&testTypeCode=RX+%26+CT&priority=URGENT');
    assert.equal(page.download.href, url.replace('?', '/export?') + '&format=CSV');
});

test('CU-16 keeps configured rooms, zeroes and undefined values on empty results', async () => {
    const page = await setup(async () => ({appointments: 0, cancelled: 0, averageWaitDays: null,
        cancellationRate: null, occupancy: [{roomCode: 'A', bookedMinutes: 0, openMinutes: 60, occupancyPercentage: 0}]}));
    assert.match(page.status.textContent, /No matching/);
    assert.equal(page.rate.textContent, '—');
    assert.equal(page.rooms.children[0].children[3].textContent, '0.00%');
});

test('CU-16 retries a failed first load, reports server validation and blocks invalid dates', async () => {
    let calls = 0;
    const page = await setup(async () => {
        if (++calls === 1) throw Object.assign(new Error('Retry'), {status: 500});
        if (calls === 2) throw Object.assign(new Error('Unknown priority'), {status: 400});
        return sample;
    });
    assert.equal(page.filters.hidden, false);
    assert.equal(page.generate.disabled, false);
    assert.equal(page.status.textContent, 'Retry');
    await page.filters.submit();
    assert.equal(page.status.textContent, 'Unknown priority');
    await page.filters.submit();
    assert.equal(page.download.hidden, false);
    for (const date of ['2026-12-14', '2024-01-01']) {
        page.from.value = date;
        await page.filters.submit();
        assert.equal(page.download.hidden, true);
    }
    assert.equal(calls, 3);
});

test('CU-16 ignores a late response after changing the filters', async () => {
    let finish;
    const page = await setup(async path => path.includes('priority=OLD')
        ? new Promise(resolve => { finish = resolve; }) : sample);
    page.priority.value = 'OLD';
    const old = page.filters.submit();
    page.priority.value = 'NEW';
    page.filters.input();
    await page.filters.submit();
    finish({...sample, appointments: 999});
    await old;
    assert.equal(page.appointments.textContent, '3');
    assert.match(page.download.href, /priority=NEW/);
});

test('CU-16 never requests metrics after denied session checks', async () => {
    for (const status of [401, 403]) {
        let called = false;
        const page = await setup(async () => { called = true; }, async () => {
            throw Object.assign(new Error('Denied'), {status});
        });
        assert.equal(called, false);
        assert.equal(page.filters.hidden, true);
        assert.equal(page.status.textContent, 'Denied');
    }
});
