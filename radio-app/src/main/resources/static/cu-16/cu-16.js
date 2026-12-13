const BASE = '/api/metrics/operational';

export function lastDays(now = new Date()) {
    const to = new Intl.DateTimeFormat('sv-SE', {timeZone: 'Europe/Madrid'}).format(now);
    const first = new Date(to + 'T00:00:00Z');
    first.setUTCDate(first.getUTCDate() - 29);
    return {from: first.toISOString().slice(0, 10), to};
}

function figure(value, suffix = '') {
    return value == null ? '—' : value.toFixed(2) + suffix;
}

export async function startOperationalReportPage(document, api, now = new Date()) {
    const el = id => document.getElementById(id);
    const form = el('filters');
    const status = el('status');
    const download = el('download');
    let revision = 0;

    function clear() {
        revision++;
        el('results').hidden = true;
        download.hidden = true;
        download.removeAttribute('href');
        status.textContent = '';
        el('generate').disabled = false;
    }

    function show(report, query) {
        el('wait').textContent = figure(report.averageWaitDays);
        el('rate').textContent = figure(report.cancellationRate, '%');
        el('appointments').textContent = String(report.appointments);
        el('cancelled').textContent = String(report.cancelled);
        const rows = report.occupancy.map(room => {
            const row = document.createElement('tr');
            for (const value of [room.roomCode, room.bookedMinutes, room.openMinutes,
                figure(room.occupancyPercentage, '%')]) {
                const cell = document.createElement('td');
                cell.textContent = String(value);
                row.append(cell);
            }
            return row;
        });
        el('rooms').replaceChildren(...rows);
        status.textContent = report.appointments === 0 && report.averageWaitDays == null
            ? 'No matching appointments or performed tests.' : 'Report ready.';
        el('results').hidden = false;
        download.href = BASE + '/export?' + query + '&format=CSV';
        download.hidden = false;
    }

    async function generate(event) {
        event?.preventDefault();
        clear();
        const current = revision;
        const from = el('from').value;
        const to = el('to').value;
        const days = (Date.parse(to) - Date.parse(from)) / 86400000 + 1;
        if (!(days >= 1 && days <= 366)) {
            status.textContent = 'Choose a period of 1 to 366 days, with the start on or before the end.';
            return;
        }
        const query = new URLSearchParams({from, to});
        for (const field of ['testTypeCode', 'priority']) {
            const value = el(field).value.trim();
            if (value) query.set(field, value);
        }
        status.textContent = 'Generating report…';
        el('generate').disabled = true;
        try {
            const report = await api.request(BASE + '?' + query);
            if (current === revision) show(report, query);
        } catch (error) {
            if (current === revision) status.textContent = error.message;
        } finally {
            if (current === revision) el('generate').disabled = false;
        }
    }

    try {
        await api.requireUser(['ADMISSIONS']);
    } catch (error) {
        status.textContent = error.message;
        return;
    }
    const period = lastDays(now);
    el('from').value = period.from;
    el('to').value = period.to;
    form.addEventListener('input', clear);
    form.addEventListener('submit', generate);
    form.hidden = false;
    await generate();
}
