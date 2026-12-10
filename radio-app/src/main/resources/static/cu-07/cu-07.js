/**
 * Client of CU-07 – Order periodic follow-up tests.
 *
 * The physician orders a test for a patient with a recurrence (every N weeks or months, from a first date, a number of
 * times or until an end date). The server stores the series, creates at once the requests already due and the timer
 * the later ones (CU-07-S, D-51). The physician also lists their series (A3), suspends one (A1) and changes its
 * recurrence (A2). Every call goes through `../js/api.js` (injected here, so the demo and the tests share the page
 * code). The page checks the fields to help the user; the rules live on the server.
 */

const SERIES = '/api/requests/series';
const TEST_TYPES = '/api/catalogue/test-types';
const PRIORITY_LEVELS = '/api/config/priority-levels';

/** The mandatory text fields of an order, with the name shown to the user. */
const FIELDS = Object.freeze([
    ['patientId', 'patient'],
    ['testTypeCode', 'test type'],
    ['clinicalIndication', 'clinical indication'],
    ['justification', 'justification'],
    ['priority', 'priority'],
]);

const UNITS = Object.freeze({W: ['week', 'weeks'], M: ['month', 'months']});

const STATUS_LABELS = Object.freeze({ACTIVE: 'Active', SUSPENDED: 'Suspended', FINISHED: 'Finished'});

function make(document, tag, text) {
    const node = document.createElement(tag);
    if (text !== undefined) node.textContent = text;
    return node;
}

function isWholeNumber(text, minimum) {
    return /^\d+$/.test(String(text ?? '').trim()) && Number(text) >= minimum;
}

/**
 * The ISO-8601 period of an interval, as the server expects it.
 *
 * @param {string|number} amount how many units, a whole number from 1
 * @param {string} unit `W` (weeks) or `M` (months)
 * @returns {string} for example `P3M`
 */
export function toPeriod(amount, unit) {
    return 'P' + Number(amount) + (unit === 'W' ? 'W' : 'M');
}

/**
 * The interval of a series in words. Java writes weeks as days (`P14D`), so days that make whole weeks are shown as
 * weeks.
 *
 * @param {string} period an ISO-8601 period such as `P3M`, `P2W`, `P14D` or `P1Y`
 * @returns {string} for example `every 3 months`
 */
export function describePeriod(period) {
    const match = /^P(?:(\d+)Y)?(?:(\d+)M)?(?:(\d+)W)?(?:(\d+)D)?$/.exec(String(period ?? ''));
    if (!match) return String(period ?? '');
    const [, years, months, weeks, days] = match.map(part => (part === undefined ? 0 : Number(part)));
    const totalMonths = years * 12 + months;
    const totalDays = weeks * 7 + days;
    const words = (amount, [one, many]) => (amount === 1 ? 'every ' + one : 'every ' + amount + ' ' + many);
    if (totalMonths && !totalDays) return words(totalMonths, UNITS.M);
    if (!totalMonths && totalDays % 7 === 0 && totalDays) return words(totalDays / 7, UNITS.W);
    if (!totalMonths && totalDays) return words(totalDays, ['day', 'days']);
    return String(period);
}

/**
 * The problems of the recurrence of an order or a change, for the user to fix. The server repeats every check.
 *
 * @param {object} data `every`, `endKind` (`repetitions` or `endDate`), `repetitions`, `endDate` and, for an order,
 *                      `firstDate`
 * @param {string} today the date of today, `yyyy-MM-dd`
 * @param {boolean} [isOrder] whether the first date is part of the form
 * @returns {string[]} the problems; empty when it can be sent
 */
export function validateRecurrence(data, today, isOrder = true) {
    const problems = [];
    if (!isWholeNumber(data.every, 1)) problems.push('The interval must be a whole number from 1.');
    if (isOrder && !data.firstDate) problems.push('The first date is required.');
    if (isOrder && data.firstDate && data.firstDate < today) problems.push('The first date cannot be in the past.');
    if (data.endKind === 'endDate') {
        if (!data.endDate) problems.push('The end date is required.');
        else if (isOrder && data.firstDate && data.endDate < data.firstDate) {
            problems.push('The end date cannot be before the first date.');
        }
    } else if (!isWholeNumber(data.repetitions, 1)) {
        problems.push('The number of repetitions must be a whole number from 1.');
    }
    return problems;
}

/**
 * The problems of a new order: the mandatory fields, then the recurrence.
 *
 * @param {object} data the fields of the form, already trimmed
 * @param {string} today the date of today, `yyyy-MM-dd`
 * @returns {string[]} the problems; empty when it can be sent
 */
export function validateOrder(data, today) {
    const missing = FIELDS.filter(([field]) => !data[field]).map(([, label]) => label);
    const problems = missing.length ? ['Mandatory field missing: ' + missing.join(', ') + '.'] : [];
    return [...problems, ...validateRecurrence(data, today)];
}

/** The recurrence of a form as the server expects it: exactly one of repetitions and end date. */
function recurrenceBody(data) {
    return {
        interval: toPeriod(data.every, data.unit),
        repetitions: data.endKind === 'endDate' ? null : Number(data.repetitions),
        endDate: data.endKind === 'endDate' ? data.endDate : null,
    };
}

/** The date of today in the time zone of the browser, `yyyy-MM-dd`. */
function localToday() {
    const now = new Date();
    return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
}

/**
 * The session of the page checked against its roles, with the contract of `requireUser` from `../js/api.js`. The
 * browser passes that function; this default works on the injected `request`, so the demo and the tests run the same
 * page code without a server.
 */
async function requireRoles(request, roles) {
    const user = await request('/api/auth/me');
    if (!user.roles.some(role => roles.includes(role))) {
        throw Object.assign(new Error('You are not allowed to do this.'), {status: 403, error: 'forbidden'});
    }
    return user;
}

/**
 * Starts the page for physicians.
 *
 * @param {Document} document
 * @param {Function} request the transport of `../js/api.js`, or the demo one
 * @param {object} [options]
 * @param {Function} [options.requireUser] role gate of the page; the default uses `request`
 * @param {string} [options.today] the date of today, `yyyy-MM-dd`; the browser date by default
 * @returns {Promise<void>} resolved once the page is loaded or the error is shown
 */
export async function startFollowUpPage(document, request, options = {}) {
    const {requireUser = roles => requireRoles(request, roles), today = localToday()} = options;
    const byId = id => document.getElementById(id);
    const status = byId('cu-07-status');
    const form = byId('cu-07-form');
    const list = byId('cu-07-series');
    const listSection = byId('cu-07-list');
    const edit = byId('cu-07-edit');
    const editTitle = byId('cu-07-edit-title');
    const fields = {
        patientId: byId('cu-07-patient'),
        testTypeCode: byId('cu-07-test-type'),
        priority: byId('cu-07-priority'),
        clinicalIndication: byId('cu-07-indication'),
        justification: byId('cu-07-justification'),
        every: byId('cu-07-every'),
        unit: byId('cu-07-unit'),
        firstDate: byId('cu-07-first-date'),
        endKind: byId('cu-07-end-kind'),
        repetitions: byId('cu-07-repetitions'),
        endDate: byId('cu-07-end-date'),
    };
    const editFields = {
        every: byId('cu-07-edit-every'),
        unit: byId('cu-07-edit-unit'),
        endKind: byId('cu-07-edit-end-kind'),
        repetitions: byId('cu-07-edit-repetitions'),
        endDate: byId('cu-07-edit-end-date'),
    };
    let testTypes = [];
    let editing;
    let busy = false;

    function show(message, isError = false) {
        status.setAttribute('role', isError ? 'alert' : 'status');
        status.textContent = message;
    }

    /**
     * Shows an error of the server. A 403 of the page (loading it or ordering) means the session is no longer a
     * physician's, so nothing stays on screen; a 403 of an operation on one series (suspend, change) only refuses that
     * operation, so the list stays (E3).
     */
    function showError(error, onOneSeries = false) {
        if (error.status === 401) return;   // api.js has already sent the browser to the login page.
        if (error.status === 403 && !onOneSeries) {
            form.hidden = true;
            listSection.hidden = true;
            edit.hidden = true;
            list.replaceChildren();
        }
        show(error.message || 'The request could not be completed.', true);
    }

    function setDisabled(container, disabled) {
        for (const control of container.querySelectorAll('input, button, select, textarea')) {
            control.disabled = disabled;
        }
    }

    function fillSelect(select, items, valueOf, labelOf) {
        const empty = make(document, 'option', 'Choose…');
        empty.value = '';
        select.replaceChildren(empty, ...items.map(item => {
            const option = make(document, 'option', labelOf(item));
            option.value = valueOf(item);
            return option;
        }));
        select.value = '';
    }

    function read(inputs) {
        return Object.fromEntries(Object.entries(inputs).map(([name, field]) => [name, String(field.value).trim()]));
    }

    function clearForm() {
        for (const [name, field] of Object.entries(fields)) field.value = '';
        fields.unit.value = 'M';
        fields.endKind.value = 'repetitions';
        fields.firstDate.value = today;
    }

    function testTypeName(code) {
        const type = testTypes.find(item => item.code === code);
        return type ? type.name : code;
    }

    function plannedText(planned) {
        return planned.requestId == null ? planned.date : planned.date + ' (request ' + planned.requestId + ')';
    }

    async function act(work, done) {
        if (busy) return;
        busy = true;
        setDisabled(listSection, true);
        try {
            const series = await work();
            show(done(series));
            await loadSeries();
        } catch (error) {
            showError(error, true);
        } finally {
            setDisabled(listSection, false);
            busy = false;
        }
    }

    function openEdit(series) {
        editing = series;
        const weeks = /^P(\d+)D$/.exec(series.interval);
        const months = /^P(?:(\d+)Y)?(?:(\d+)M)?$/.exec(series.interval);
        editFields.unit.value = weeks ? 'W' : 'M';
        editFields.every.value = weeks ? String(Number(weeks[1]) / 7)
            : months ? String(Number(months[1] || 0) * 12 + Number(months[2] || 0)) : '';
        editFields.endKind.value = series.endDate == null ? 'repetitions' : 'endDate';
        editFields.repetitions.value = series.repetitions == null ? '' : String(series.repetitions);
        editFields.endDate.value = series.endDate == null ? '' : series.endDate;
        editTitle.textContent = 'Change series ' + series.id;
        edit.hidden = false;
    }

    function closeEdit() {
        editing = undefined;
        edit.hidden = true;
    }

    function seriesItem(series) {
        const item = make(document, 'li');
        const summary = make(document, 'p', [
            'Series ' + series.id,
            testTypeName(series.testTypeCode),
            'patient ' + series.patientId,
            describePeriod(series.interval),
            STATUS_LABELS[series.status] || series.status,
        ].join(' · '));
        const dates = make(document, 'ul');
        dates.replaceChildren(...series.plannedDates.map(planned => make(document, 'li', plannedText(planned))));
        const actions = make(document, 'div');
        if (series.status === 'ACTIVE') {
            const suspend = make(document, 'button', 'Suspend');
            suspend.setAttribute('type', 'button');
            suspend.addEventListener('click', () => act(
                () => request(SERIES + '/' + series.id + '/suspend', {method: 'POST'}),
                () => 'Series ' + series.id + ' suspended. No more requests will be created; the created ones are kept.'));
            actions.append(suspend);
        }
        if (series.status !== 'SUSPENDED') {
            const change = make(document, 'button', 'Change recurrence');
            change.setAttribute('type', 'button');
            change.addEventListener('click', () => openEdit(series));
            actions.append(change);
        }
        item.replaceChildren(summary, dates, actions);
        return item;
    }

    async function loadSeries() {
        const mine = await request(SERIES);
        list.replaceChildren(...mine.map(seriesItem));
        if (!mine.length) list.replaceChildren(make(document, 'li', 'You have no follow-up series.'));
        listSection.hidden = false;
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        if (busy) return;
        const data = read(fields);
        const problems = validateOrder(data, today);
        if (problems.length) {   // nothing is sent: the user fixes the form first.
            show(problems.join(' '), true);
            return;
        }
        busy = true;
        setDisabled(form, true);
        const body = {
            patientId: data.patientId,
            testTypeCode: data.testTypeCode,
            clinicalIndication: data.clinicalIndication,
            justification: data.justification,
            priority: data.priority,
            firstDate: data.firstDate,
            ...recurrenceBody(data),
        };
        return request(SERIES, {method: 'POST', body})
                .then(async created => {
                    clearForm();
                    const now = created.plannedDates.filter(planned => planned.requestId != null).length;
                    show('Series ' + created.id + ' ordered with ' + created.plannedDates.length + ' dates'
                            + (now ? '; ' + now + ' request created today.' : '.'));
                    await loadSeries();
                })
                .catch(showError)   // the form keeps what the physician typed, to fix it and send again (E1, E2).
                .finally(() => {
                    setDisabled(form, false);
                    busy = false;
                });
    });

    byId('cu-07-cancel').addEventListener('click', () => {
        if (busy) return;
        clearForm();
        show('Order cancelled. Nothing was saved.');
    });

    edit.addEventListener('submit', event => {
        event.preventDefault();
        if (busy || !editing) return;
        const data = read(editFields);
        const problems = validateRecurrence(data, today, false);
        if (problems.length) {
            show(problems.join(' '), true);
            return;
        }
        const target = editing;
        return act(() => request(SERIES + '/' + target.id, {method: 'PUT', body: recurrenceBody(data)}).then(changed => {
            closeEdit();
            return changed;
        }), changed => 'Series ' + changed.id + ' changed: ' + describePeriod(changed.interval) + ', '
                + STATUS_LABELS[changed.status].toLowerCase() + '.');
    });

    byId('cu-07-edit-cancel').addEventListener('click', () => {
        if (busy) return;
        closeEdit();
        show('Change cancelled. Nothing was saved.');
    });

    try {
        await requireUser(['PHYSICIAN']);
        let priorityLevels;
        [testTypes, priorityLevels] = await Promise.all([request(TEST_TYPES), request(PRIORITY_LEVELS)]);
        // Step 1: only the test types suitable for follow-up (CU-23).
        fillSelect(fields.testTypeCode, testTypes.filter(type => type.active !== false && type.suitableForFollowUp),
                type => type.code, type => type.name);
        fillSelect(fields.priority, [...priorityLevels].sort((a, b) => a.rank - b.rank),
                level => level.code, level => level.name);
        clearForm();
        form.hidden = false;
        await loadSeries();
        show('');
        fields.patientId.focus();
    } catch (error) {
        showError(error);   // without the catalogue, the priority levels or the series the page stays hidden.
    }
}

/** A date `yyyy-MM-dd` plus months and days, with the day kept within the month like `java.time.LocalDate`. */
function plus(date, months, days) {
    const [year, month, day] = date.split('-').map(Number);
    const monthIndex = year * 12 + (month - 1) + months;
    const targetYear = Math.floor(monthIndex / 12);
    const targetMonth = monthIndex % 12;
    const lastDay = new Date(Date.UTC(targetYear, targetMonth + 1, 0)).getUTCDate();
    const shifted = new Date(Date.UTC(targetYear, targetMonth, Math.min(day, lastDay)) + days * 86400000);
    return shifted.toISOString().slice(0, 10);
}

/**
 * Fictitious transport to try the page without a server (`?demo=physician` or `?demo=admissions`) and the server stub
 * of the tests. It answers like the catalogue (CU-23), the priority levels (CU-17) and the follow-up endpoints of
 * CU-07-S (#197), with the same checks and messages, fictitious patients only, and today fixed at 2026-12-02.
 *
 * @param {string} [sessionRole] role of the simulated session
 * @returns {Function} a `request(path, {method, body})` like the one of `../js/api.js`
 */
export function createDemoRequest(sessionRole = 'PHYSICIAN') {
    const today = '2026-12-02';
    const testTypes = [
        {code: 'CT-HEAD', name: 'Head CT', suitableForFollowUp: false, active: true},
        {code: 'CT-ABD-C', name: 'Abdominal CT with contrast', suitableForFollowUp: true, active: true},
        {code: 'RX-THORAX', name: 'Chest X-ray', suitableForFollowUp: true, active: true},
    ];
    const priorityLevels = [
        {code: 'ROUTINE', name: 'Routine', rank: 3},
        {code: 'URGENT', name: 'Urgent', rank: 1},
        {code: 'PREFERENTIAL', name: 'Preferential', rank: 2},
    ];
    const patients = {'DEMO-PATIENT-001': true, 'DEMO-PATIENT-002': false, 'DEMO-PATIENT-003': true};
    const series = [];
    let requestIds = 100;
    const failure = (status, message, field) => Object.assign(new Error(message), {status, field});

    function parse(period) {
        const match = /^P(?:(\d+)M)?(?:(\d+)W)?(?:(\d+)D)?$/.exec(String(period ?? ''));
        if (!match) throw failure(400, 'The interval is required', 'interval');
        const months = Number(match[1] || 0);
        const days = Number(match[2] || 0) * 7 + Number(match[3] || 0);
        if (!months && !days) throw failure(400, 'The interval must be positive', 'interval');
        return {months, days, iso: months ? 'P' + months + 'M' : 'P' + days + 'D'};
    }

    function dateAt(one, index) {
        const steps = index - one.anchorIndex;
        return plus(one.anchorDate, one.step.months * steps, one.step.days * steps);
    }

    function hasDate(one, index) {
        return one.repetitions != null ? index < one.repetitions : dateAt(one, index) <= one.endDate;
    }

    function checkEnd(repetitions, endDate, minimum, firstDate) {
        if ((repetitions == null) === (endDate == null)) {
            throw failure(400, 'Give either the number of repetitions or the end date, not both', 'repetitions');
        }
        if (repetitions != null && repetitions < minimum) {
            throw failure(400, 'The number of repetitions must be at least ' + minimum, 'repetitions');
        }
        if (endDate != null && endDate < firstDate) {
            throw failure(400, 'The end date cannot be before the first date', 'endDate');
        }
    }

    function generate(one) {   // the requests already due are created at once (D-51).
        while (one.status === 'ACTIVE' && hasDate(one, one.generated.length)
                && dateAt(one, one.generated.length) <= today) {
            one.generated.push({date: dateAt(one, one.generated.length), requestId: ++requestIds});
            if (!hasDate(one, one.generated.length)) one.status = 'FINISHED';
        }
    }

    function toDto(one) {
        const planned = one.generated.map(item => ({...item}));
        for (let index = one.generated.length; one.status === 'ACTIVE' && hasDate(one, index) && index < 52; index++) {
            planned.push({date: dateAt(one, index), requestId: null});
        }
        return structuredClone({
            id: one.id, patientId: one.patientId, testTypeCode: one.testTypeCode,
            clinicalIndication: one.clinicalIndication, justification: one.justification, priority: one.priority,
            interval: one.step.iso, firstDate: one.firstDate, repetitions: one.repetitions, endDate: one.endDate,
            status: one.status, physicianId: 'demo-user', createdAt: '2026-12-02T09:00:00Z', plannedDates: planned,
        });
    }

    function create(body) {   // the checks of FollowUpService.create, in its order.
        const data = Object.fromEntries(FIELDS.map(([field]) => [field, String(body?.[field] ?? '').trim()]));
        for (const [field, label] of FIELDS) {
            if (!data[field]) throw failure(400, 'The ' + label + ' is required', field);
        }
        if (!(data.patientId in patients)) throw failure(404, 'No patient with identifier ' + data.patientId);
        if (!patients[data.patientId]) throw failure(400, 'The patient ' + data.patientId + ' is not active', 'patientId');
        data.testTypeCode = data.testTypeCode.toUpperCase();
        if (!testTypes.some(type => type.code === data.testTypeCode && type.suitableForFollowUp)) {
            throw failure(400, 'The test type ' + data.testTypeCode + ' cannot be requested for follow-up',
                    'testTypeCode');
        }
        const level = priorityLevels.find(item => item.code.toUpperCase() === data.priority.toUpperCase());
        if (!level) throw failure(400, 'The priority ' + data.priority + ' is not a configured level', 'priority');
        const step = parse(body.interval);
        if (!body.firstDate) throw failure(400, 'The first date is required', 'firstDate');
        if (body.firstDate < today) throw failure(400, 'The first date cannot be in the past', 'firstDate');
        checkEnd(body.repetitions ?? null, body.endDate ?? null, 1, body.firstDate);
        const one = {id: series.length + 1, ...data, priority: level.code, step, firstDate: body.firstDate,
            repetitions: body.repetitions ?? null, endDate: body.endDate ?? null, anchorDate: body.firstDate,
            anchorIndex: 0, generated: [], status: 'ACTIVE'};
        if (hasDate(one, 52)) {
            throw failure(400, 'A series cannot have more than 52 dates', one.repetitions != null ? 'repetitions' : 'endDate');
        }
        series.unshift(one);
        generate(one);
        return toDto(one);
    }

    function find(id) {
        const one = series.find(item => item.id === id);
        if (!one) throw failure(404, 'No follow-up series with id ' + id);
        return one;
    }

    function modify(one, body) {
        if (one.status === 'SUSPENDED') throw failure(400, 'A suspended series cannot be modified', 'status');
        const step = parse(body?.interval);
        checkEnd(body.repetitions ?? null, body.endDate ?? null, Math.max(1, one.generated.length), one.firstDate);
        Object.assign(one, {step, repetitions: body.repetitions ?? null, endDate: body.endDate ?? null});
        const last = one.generated.at(-1);
        Object.assign(one, last ? {anchorDate: last.date, anchorIndex: one.generated.length - 1}
            : {anchorDate: one.firstDate, anchorIndex: 0});
        one.status = hasDate(one, one.generated.length) ? 'ACTIVE' : 'FINISHED';
        generate(one);
        return toDto(one);
    }

    function suspend(one) {
        if (one.status === 'FINISHED') throw failure(400, 'A finished series cannot be suspended', 'status');
        one.status = 'SUSPENDED';
        return toDto(one);
    }

    return async (path, {method = 'GET', body} = {}) => {
        if (path === '/api/auth/me' && method === 'GET') {
            return {id: 'demo-user', displayName: 'Demo ' + sessionRole, roles: [sessionRole]};
        }
        if (path === TEST_TYPES && method === 'GET') return structuredClone(testTypes);
        if (path === PRIORITY_LEVELS && method === 'GET') return structuredClone(priorityLevels);
        if (path.startsWith(SERIES) && sessionRole !== 'PHYSICIAN') throw failure(403, 'You are not allowed to do this.');
        if (path === SERIES && method === 'GET') return series.map(toDto);
        if (path === SERIES && method === 'POST') return create(body);
        const match = /^\/api\/requests\/series\/(\d+)(\/suspend)?$/.exec(path);
        if (match && method === 'PUT' && !match[2]) return modify(find(Number(match[1])), body);
        if (match && method === 'POST' && match[2]) return suspend(find(Number(match[1])));
        throw failure(400, 'Invalid request.');
    };
}

if (typeof document !== 'undefined') {
    const demo = new URLSearchParams(window.location.search).get('demo');
    if (demo === 'physician' || demo === 'admissions') {
        startFollowUpPage(document, createDemoRequest(demo === 'physician' ? 'PHYSICIAN' : 'ADMISSIONS'),
                {today: '2026-12-02'});
    } else {
        // Dynamic import, so the unit test (which loads this file alone) does not need api.js.
        import('../js/api.js').then(api => startFollowUpPage(document, api.request, {requireUser: api.requireUser}));
    }
}
