// Provisional REST paths for CU-03-S (#209). Keep the transport replaceable until the server PR confirms them.
const HISTORY = '/api/reports/patient/history';

function element(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function time(document, value, label = value) {
    const node = element(document, 'time', label);
    node.dateTime = value;
    return node;
}

function renderReport(document, report) {
    const fields = element(document, 'dl');
    for (const [label, value] of [
        ['Version', String(report.version)],
        ['Findings', report.findings || '—'],
        ['Conclusion', report.conclusion || '—'],
        ['Signed by', report.signerId || '—'],
    ]) {
        const description = element(document, 'dd', value);
        description.className = 'report-text';
        fields.append(element(document, 'dt', label), description);
    }
    const signed = element(document, 'dd');
    signed.append(time(document, report.signedAt, new Intl.DateTimeFormat('en-GB', {
        dateStyle: 'medium', timeStyle: 'short', timeZone: 'Europe/Madrid',
    }).format(new Date(report.signedAt))));
    fields.append(element(document, 'dt', 'Signed at (hospital time)'), signed);
    return fields;
}

/** Opens the session patient's history with the shared API or an injected test transport. */
export async function startPatientHistoryPage(document, {request, requireUser}) {
    const field = name => document.getElementById('history-' + name);
    const panel = field('panel');
    const status = field('status');
    const table = field('table');
    const rows = field('rows');
    const empty = field('empty');
    const detail = field('detail');
    const detailStatus = field('detail-status');
    const reportBody = field('report');
    let historyVersion = 0;
    let detailVersion = 0;

    function announce(target, message, error = false) {
        target.setAttribute('role', error ? 'alert' : 'status');
        target.textContent = message;
    }

    async function openReport(test) {
        const version = ++detailVersion;
        detail.hidden = false;
        reportBody.replaceChildren();
        announce(detailStatus, 'Loading signed report…');
        try {
            const report = await request(HISTORY + '/' + encodeURIComponent(test.requestId));
            if (version !== detailVersion) return;
            if (report == null) {
                announce(detailStatus, 'This report is still pending.');
                return;
            }
            reportBody.replaceChildren(renderReport(document, report));
            announce(detailStatus, '');
        } catch (error) {
            if (version !== detailVersion || error.status === 401) return;
            const message = error.status === 403 ? 'You are not allowed to open this report.'
                : error.status === 404 ? 'This test was not found or has not been performed.'
                    : error.message || 'The report could not be loaded.';
            announce(detailStatus, message, true);
        }
    }

    function renderTest(test) {
        const row = element(document, 'tr');
        const date = element(document, 'td');
        date.append(time(document, test.performedOn));
        const report = element(document, 'td');
        if (test.report === 'AVAILABLE') {
            const button = element(document, 'button', 'Open report');
            button.type = 'button';
            button.setAttribute('aria-label', 'Open report for ' + test.testTypeCode + ' on ' + test.performedOn);
            button.addEventListener('click', () => openReport(test));
            report.append(element(document, 'span', 'Available '), button);
        } else {
            report.textContent = 'Pending';
        }
        row.append(date, element(document, 'td', test.testTypeCode), report);
        return row;
    }

    async function loadHistory() {
        const version = ++historyVersion;
        const from = field('from').value;
        const to = field('to').value;
        if (from && to && to < from) {
            announce(status, 'The end date must be on or after the start date.', true);
            return;
        }

        detailVersion++;
        reportBody.replaceChildren();
        detail.hidden = true;
        rows.replaceChildren();
        table.hidden = empty.hidden = true;
        announce(status, 'Loading tests…');
        const filters = new URLSearchParams();
        if (from) filters.set('from', from);
        if (to) filters.set('to', to);
        const type = field('type').value.trim();
        if (type) filters.set('testTypeCode', type);
        try {
            const tests = await request(HISTORY + (filters.size ? '?' + filters : ''));
            if (version !== historyVersion) return;
            rows.replaceChildren(...tests.map(renderTest));
            table.hidden = tests.length === 0;
            empty.hidden = tests.length > 0;
            announce(status, tests.length ? tests.length + (tests.length === 1 ? ' test.' : ' tests.') : '');
        } catch (error) {
            if (version !== historyVersion || error.status === 401) return;
            if (error.status === 403) panel.hidden = true;
            announce(status, error.message || 'Your test history could not be loaded.', true);
        }
    }

    try {
        await requireUser(['PATIENT']);
    } catch (error) {
        if (error.status !== 401) announce(status, error.message || 'Your session could not be checked.', true);
        return;
    }
    field('filters').addEventListener('submit', event => {
        event.preventDefault();
        return loadHistory();
    });
    field('clear').addEventListener('click', () => {
        field('filters').reset();
        return loadHistory();
    });
    panel.hidden = false;
    await loadHistory();
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(api => startPatientHistoryPage(document, api));
}
