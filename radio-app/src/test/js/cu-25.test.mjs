import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';

const source = await readFile(new URL('../../main/resources/static/cu-25/cu-25.js', import.meta.url), 'utf8');
const {createImageViewer, safeViewerUrl, viewerErrorMessage} = await import(
    'data:text/javascript;base64,' + Buffer.from(source).toString('base64')
);

const BASE = 'https://example.invalid/cu-09/';
const OLD = {studyUid: '1.2.3.1', modality: 'CR', studyDate: '2026-12-05', description: 'Chest X-ray',
    viewerUrl: 'https://viewer.example/study/1.2.3.1'};
const NEW = {studyUid: '1.2.3.2', modality: 'CT', studyDate: '2026-12-06', description: 'Chest CT',
    viewerUrl: 'https://viewer.example/study/1.2.3.2'};

class Element {
    children = [];
    attributes = {};
    hidden = false;
    disabled = false;
    textContent = '';

    replaceChildren(...children) { this.children = children; }
    setAttribute(name, value) { this.attributes[name] = value; }
    removeAttribute(name) { delete this.attributes[name]; }
}

function setup(getViewer) {
    const elements = {button: new Element(), link: new Element(), status: new Element(), list: new Element()};
    elements.link.hidden = true;
    elements.list.hidden = true;
    const calls = [];
    const document = {baseURI: BASE, createElement: () => new Element()};
    const viewer = createImageViewer(document, {
        getViewer: async id => {
            calls.push(id);
            return getViewer(id);
        },
    }, elements);
    return {elements, calls, viewer};
}

const linkOf = item => item.children[0];

test('C-01 one study: the link opens its viewer, with no list and no message', async () => {
    const {elements, viewer} = setup(() => ({status: 'AVAILABLE', viewerUrl: NEW.viewerUrl, studies: [NEW]}));

    await viewer.open(7);

    assert.equal(elements.link.hidden, false);
    assert.equal(elements.link.attributes.href, NEW.viewerUrl);
    assert.equal(elements.list.hidden, true);
    assert.equal(elements.list.children.length, 0);
    assert.equal(elements.status.textContent, '');
});

test('C-02 several studies (A2): the physician chooses one from the list, newest first', async () => {
    const {elements, viewer} = setup(() => ({status: 'AVAILABLE', viewerUrl: NEW.viewerUrl, studies: [NEW, OLD]}));

    await viewer.open(7);

    assert.equal(elements.link.hidden, true);
    assert.equal(elements.list.hidden, false);
    assert.deepEqual(elements.list.children.map(item => linkOf(item).textContent),
        ['2026-12-06 · CT · Chest CT', '2026-12-05 · CR · Chest X-ray']);
    assert.deepEqual(elements.list.children.map(item => linkOf(item).attributes.href),
        [NEW.viewerUrl, OLD.viewerUrl]);
    for (const item of elements.list.children) {
        assert.equal(linkOf(item).attributes.target, '_blank');
        assert.equal(linkOf(item).attributes.rel, 'noopener noreferrer');
    }
    assert.match(elements.status.textContent, /Choose one/);
});

test('C-02b a result with only a viewer URL (no studies) still opens that viewer', async () => {
    const {elements, viewer} = setup(() => ({status: 'AVAILABLE', viewerUrl: NEW.viewerUrl}));

    await viewer.open(7);

    assert.equal(elements.link.attributes.href, NEW.viewerUrl);
    assert.equal(elements.link.hidden, false);
});

test('C-03 no images: a message and no link', async () => {
    const {elements, viewer} = setup(() => ({status: 'NO_IMAGES', studies: []}));

    await viewer.open(7);

    assert.equal(elements.status.textContent, 'No images are available for this request.');
    assert.equal(elements.link.hidden, true);
    assert.equal(elements.list.hidden, true);
});

test('C-04 PACS unavailable: a message that says the report can still be written, and no link', async () => {
    const {elements, viewer} = setup(() => ({status: 'PACS_UNAVAILABLE', studies: []}));

    await viewer.open(7);

    assert.match(elements.status.textContent, /PACS is unavailable\. You can continue editing/);
    assert.equal(elements.link.hidden, true);
});

for (const [code, message] of [[403, /Only the physician who prescribed/], [404, /not found/],
    [500, /could not be opened/], [undefined, /could not be opened/]]) {
    test(`C-05 an error ${code ?? 'without status'} from the server is a message, not a failure of the page`, async () => {
        const {elements, viewer} = setup(() => { throw Object.assign(new Error('boom'), {status: code}); });

        await viewer.open(7);

        assert.match(elements.status.textContent, message);
        assert.equal(elements.link.hidden, true);
        assert.equal(elements.button.disabled, false);
    });
}

test('C-05b a 401 is passed on, so the page ends the session', async () => {
    const {elements, viewer} = setup(() => { throw Object.assign(new Error('Unauthorized'), {status: 401}); });

    await assert.rejects(viewer.open(7), {status: 401});

    assert.equal(elements.button.disabled, false);
});

test('C-06 an address that is not http(s) is never put in a link, in the list or alone', async () => {
    const evil = {...NEW, viewerUrl: 'javascript:alert(1)'};
    const data = {...OLD, viewerUrl: 'data:text/html;base64,AAAA'};

    const one = setup(() => ({status: 'AVAILABLE', viewerUrl: 'javascript:alert(1)', studies: [evil]}));
    await one.viewer.open(7);
    assert.equal(one.elements.link.hidden, true);
    assert.equal(one.elements.link.attributes.href, undefined);
    assert.equal(one.elements.status.textContent, 'The address of the viewer is not valid.');

    const noStudies = setup(() => ({status: 'AVAILABLE', viewerUrl: 'data:text/html;base64,AAAA'}));
    await noStudies.viewer.open(7);
    assert.equal(noStudies.elements.link.hidden, true);
    assert.equal(noStudies.elements.status.textContent, 'The address of the viewer is not valid.');

    const mixed = setup(() => ({status: 'AVAILABLE', viewerUrl: evil.viewerUrl, studies: [evil, OLD, data]}));
    await mixed.viewer.open(7);
    assert.equal(mixed.elements.list.hidden, true, 'one safe study is left: it opens alone');
    assert.equal(mixed.elements.link.attributes.href, OLD.viewerUrl);
});

test('C-07 a relative viewer address is resolved against the page', async () => {
    const {elements, viewer} = setup(() => ({status: 'AVAILABLE', viewerUrl: '/viewer/42', studies: []}));

    await viewer.open(7);

    assert.equal(elements.link.attributes.href, 'https://example.invalid/viewer/42');
});

test('C-08 clearing (another request is selected) hides the previous result and ignores a late answer', async () => {
    let answer;
    const {elements, viewer} = setup(() => new Promise(resolve => { answer = resolve; }));

    const pending = viewer.open(7);
    assert.equal(elements.button.disabled, true);
    viewer.clear();
    answer({status: 'AVAILABLE', viewerUrl: NEW.viewerUrl, studies: [NEW]});
    await pending;

    assert.equal(elements.link.hidden, true);
    assert.equal(elements.status.textContent, '');
    assert.equal(elements.button.disabled, false);
});

test('C-08b a new request clears the studies and the message of the previous one', async () => {
    let first = true;
    const {elements, viewer} = setup(() => first ? {status: 'AVAILABLE', studies: [NEW, OLD]}
        : {status: 'NO_IMAGES', studies: []});

    await viewer.open(7);
    assert.equal(elements.list.children.length, 2);
    first = false;
    await viewer.open(8);

    assert.equal(elements.list.children.length, 0);
    assert.equal(elements.list.hidden, true);
    assert.equal(elements.status.textContent, 'No images are available for this request.');
});

test('C-09 the button is busy while waiting and a second click sends no second request', async () => {
    let answer;
    const {elements, calls, viewer} = setup(() => new Promise(resolve => { answer = resolve; }));

    const first = viewer.open(7);
    await viewer.open(7);
    assert.equal(elements.button.disabled, true);
    answer({status: 'NO_IMAGES', studies: []});
    await first;

    assert.deepEqual(calls, [7]);
    assert.equal(elements.button.disabled, false);
});

test('C-10 the description of a study is text, never markup', async () => {
    const tricky = {...NEW, description: '<img src=x onerror=alert(1)>'};
    const {elements, viewer} = setup(() => ({status: 'AVAILABLE', studies: [tricky, OLD]}));

    await viewer.open(7);

    assert.equal(linkOf(elements.list.children[0]).textContent, '2026-12-06 · CT · <img src=x onerror=alert(1)>');
    assert.equal(linkOf(elements.list.children[0]).children.length, 0);
});

test('C-11 helpers: only http(s) addresses, and one message per error', () => {
    assert.equal(safeViewerUrl('https://viewer.example/a', BASE), 'https://viewer.example/a');
    assert.equal(safeViewerUrl('http://viewer.example/a', BASE), 'http://viewer.example/a');
    for (const value of ['javascript:alert(1)', 'data:text/html,x', 'file:///etc/passwd', 'ftp://x/y', '', '  ',
        null, undefined, 42]) {
        assert.equal(safeViewerUrl(value, BASE), undefined, String(value));
    }
    assert.match(viewerErrorMessage({status: 403}), /prescribed/);
    assert.match(viewerErrorMessage({status: 404}), /not found/);
    assert.match(viewerErrorMessage(undefined), /could not be opened/);
});
