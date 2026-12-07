const REPORTS = '/api/reports';
const encode = encodeURIComponent;

// CU-09 report endpoints and the CU-25 viewer endpoint.
export function createReportsApi(request) {
    const byRequest = id => REPORTS + '/by-request/' + encode(id);
    return {
        listRequests: () => request(REPORTS + '/requests'),
        getReport: requestId => request(byRequest(requestId)),
        getVersions: requestId => request(byRequest(requestId) + '/versions'),
        saveDraft: (requestId, body) => request(byRequest(requestId) + '/draft', {method: 'PUT', body}),
        sign: (reportId, body) => request(REPORTS + '/' + encode(reportId) + '/sign', {method: 'POST', body}),
        getViewer: requestId => request('/api/images/viewer/' + encode(requestId)),
    };
}

function reportLabel(report) {
    if (report?.status === 'DRAFT') return 'Draft v' + report.version;
    if (report?.status === 'SIGNED') return 'Signed v' + report.version;
    return 'No report';
}

function textItem(document, value) {
    const item = document.createElement('li');
    item.textContent = value;
    return item;
}

export async function startReportsPage(document, api, {
    requireUser, confirm = message => globalThis.confirm(message),
} = {}) {
    const field = name => document.getElementById('cu-09-' + name);
    const panel = field('panel');
    const picker = field('requests');
    const detail = field('detail');
    const findings = field('findings');
    const conclusion = field('conclusion');
    const sign = field('sign');
    const viewer = field('viewer');
    let requests = [];
    let selected;
    let report;
    let busy = false;

    function announce(message, failed = false) {
        field('status').textContent = message;
        field('status').setAttribute('role', failed ? 'alert' : 'status');
    }

    function renderQueue() {
        const option = (value, label) => {
            const node = document.createElement('option');
            node.value = value;
            node.textContent = label;
            return node;
        };
        picker.replaceChildren(option('', 'Choose a request'), ...requests.map(item => option(String(item.requestId),
            '#' + item.requestId + ' · ' + item.testTypeCode + ' · ' + reportLabel(item))));
        picker.value = selected ? String(selected.requestId) : '';
    }

    function dirty() {
        return findings.value !== (report?.findings ?? '') || conclusion.value !== (report?.conclusion ?? '');
    }

    function updateSign() {
        sign.disabled = report?.status !== 'DRAFT' || report.draftId == null || report.revision == null
            || dirty() || ![findings.value, conclusion.value].some(text => text.trim());
    }

    function renderReport(value) {
        report = value;
        findings.value = value?.findings ?? '';
        conclusion.value = value?.conclusion ?? '';
        field('report-state').textContent = reportLabel(value);
        field('versions').replaceChildren();
        updateSign();
    }

    function clearViewer() {
        viewer.hidden = true;
        viewer.removeAttribute('href');
        field('images-status').textContent = '';
    }

    function clearDetails() {
        selected = undefined;
        detail.hidden = true;
        field('title').textContent = '';
        field('execution').textContent = '';
        field('incidents').replaceChildren();
        renderReport(null);
        clearViewer();
    }

    async function run(task) {
        if (busy) return;
        busy = true;
        panel.disabled = true;
        try {
            await task();
        } catch (error) {
            if (error.status === 401) {
                panel.hidden = true;
                requests = [];
                clearDetails();
                renderQueue();
            }
            if (error.status !== 401) announce(error.message || 'The request could not be completed.', true);
        } finally {
            busy = false;
            panel.disabled = false;
        }
    }

    async function refreshRequests() {
        requests = await api.listRequests();
        if (selected) {
            selected = requests.find(item => item.requestId === selected.requestId);
            if (!selected) clearDetails();
        }
        renderQueue();
        announce(requests.length ? '' : 'No performed or reported requests.');
    }

    function rememberReport(value) {
        selected.status = value.status;
        selected.version = value.version;
        renderQueue();
        renderReport(value);
    }

    picker.addEventListener('change', () => run(async () => {
        const next = requests.find(item => String(item.requestId) === picker.value);
        if (dirty() && !confirm('Discard unsaved changes to this report?')) {
            picker.value = String(selected.requestId);
            return;
        }
        if (!next) {
            clearDetails();
            renderQueue();
            return;
        }
        picker.value = selected ? String(selected.requestId) : '';
        const data = await api.getReport(next.requestId);
        clearDetails();
        selected = next;
        renderQueue();
        field('title').textContent = '#' + next.requestId + ' · ' + next.testTypeCode;
        const execution = data.execution;
        field('execution').textContent = execution
            ? [execution.actualStart, execution.actualEnd, execution.roomOrEquipment, execution.observations]
                .filter(Boolean).join(' · ')
            : 'Execution details are unavailable.';
        field('incidents').replaceChildren(...(execution?.incidents ?? []).map(incident =>
            textItem(document, [incident.type, incident.occurredAt, incident.description].filter(Boolean).join(' · '))));
        renderReport(data.report);
        detail.hidden = false;
        announce('');
    }));
    field('refresh').addEventListener('click', () => run(refreshRequests));
    findings.addEventListener('input', updateSign);
    conclusion.addEventListener('input', updateSign);
    field('editor').addEventListener('submit', event => {
        event.preventDefault();
        return run(async () => {
            if (!selected) return;
            const saved = await api.saveDraft(selected.requestId, {findings: findings.value, conclusion: conclusion.value});
            rememberReport(saved);
            announce('Draft saved.');
        });
    });

    sign.addEventListener('click', () => run(async () => {
        updateSign();
        if (sign.disabled || !confirm('Sign the saved revision of draft v' + report.version + '?')) return;
        const signed = await api.sign(report.reportId, {draftId: report.draftId, expectedRevision: report.revision});
        rememberReport(signed);
        announce('Version ' + signed.version + ' signed.');
    }));

    field('history').addEventListener('click', () => run(async () => {
        if (!selected) return;
        const versions = await api.getVersions(selected.requestId);
        field('versions').replaceChildren(...versions.map(version => textItem(document,
            [reportLabel(version), version.signedAt, version.signerId, version.findings, version.conclusion]
                .filter(Boolean).join(' · '))));
        announce(versions.length ? '' : 'No report versions.');
    }));

    field('view-images').addEventListener('click', () => run(async () => {
        if (!selected) return;
        clearViewer();
        const result = await api.getViewer(selected.requestId);
        if (result.status === 'NO_IMAGES' || result.status === 'PACS_UNAVAILABLE') {
            field('images-status').textContent = result.status === 'NO_IMAGES'
                ? 'No images are available for this request.' : 'The PACS is unavailable. You can continue editing.';
            return;
        }
        const url = new URL(result.viewerUrl, document.baseURI);
        if (!['http:', 'https:'].includes(url.protocol)) throw new Error('The viewer URL is invalid.');
        viewer.href = url.href;
        viewer.hidden = false;
    }));

    await run(async () => {
        await requireUser(['PHYSICIAN']);
        panel.hidden = false;
        await refreshRequests();
    });
}

if (typeof document !== 'undefined') {
    import('../js/api.js').then(({request, requireUser}) =>
        startReportsPage(document, createReportsApi(request), {requireUser}));
}
