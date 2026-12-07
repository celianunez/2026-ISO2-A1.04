// CU-25-C: opens the DICOM web viewer of a request from the report page of CU-09.
//
// The page of CU-09 owns the button and the selected request; this module owns everything about the viewer:
// the result of `GET /api/images/viewer/{requestId}` (CU-25-S), the choice among several studies (A2), the messages
// for "no images" and "PACS unavailable" (A1, E1) and the errors of the server (E2 to E4). The images stay in the
// PACS (D-12): the page only links to the viewer, which opens in a new tab.

const MESSAGES = {
    NO_IMAGES: 'No images are available for this request.',
    PACS_UNAVAILABLE: 'The PACS is unavailable. You can continue editing.',
    SEVERAL: 'Several studies were found, newest first. Choose one to open it in the viewer.',
    INVALID_URL: 'The address of the viewer is not valid.',
};

/**
 * What to tell the physician when the server refuses or fails. The 401 is not here: it ends the session and the
 * page that owns the session handles it.
 *
 * @param {{status?: number}} error the error of the request
 * @returns {string} the message to show
 */
export function viewerErrorMessage(error) {
    switch (error?.status) {
        case 403: return 'Only the physician who prescribed this request can open its images.';
        case 404: return 'The request was not found.';
        default: return 'The images could not be opened. Try again.';
    }
}

/**
 * Resolves a viewer URL against the page and accepts only http and https: anything else (for example
 * `javascript:`) is never put in a link.
 *
 * @param {string} value the URL given by the server
 * @param {string} base the base URI of the page
 * @returns {string|undefined} the absolute URL, or undefined if it is not a valid http(s) URL
 */
export function safeViewerUrl(value, base) {
    if (typeof value !== 'string' || !value.trim()) return undefined;
    try {
        const url = new URL(value, base);
        return ['http:', 'https:'].includes(url.protocol) ? url.href : undefined;
    } catch {
        return undefined;
    }
}

function studyLabel(study) {
    return [study.studyDate, study.modality, study.description].filter(Boolean).join(' · ');
}

/**
 * Creates the viewer of a page.
 *
 * @param document the document, to create the list items
 * @param api object with `getViewer(requestId)`
 * @param elements `button` that opens the viewer, `link` to the viewer of the only (or the chosen) study, `status`
 *                 for the messages and `list` for the studies when there is more than one
 * @returns {{open: function(number): Promise<void>, clear: function(): void}}
 */
export function createImageViewer(document, api, {button, link, status, list}) {
    let ticket = 0;
    let busy = false;

    function show(message) {
        status.textContent = message;
    }

    function clear() {
        ticket += 1;
        busy = false;
        button.disabled = false;
        link.hidden = true;
        link.removeAttribute('href');
        list.replaceChildren();
        list.hidden = true;
        show('');
    }

    function studyItem(study) {
        const item = document.createElement('li');
        const anchor = document.createElement('a');
        anchor.textContent = studyLabel(study);
        anchor.setAttribute('href', study.url);
        anchor.setAttribute('target', '_blank');
        anchor.setAttribute('rel', 'noopener noreferrer');
        item.replaceChildren(anchor);
        return item;
    }

    function render(result) {
        if (result.status === 'NO_IMAGES' || result.status === 'PACS_UNAVAILABLE') {
            show(MESSAGES[result.status]);
            return;
        }
        const base = document.baseURI;
        const studies = (Array.isArray(result.studies) ? result.studies : [])
            .map(study => ({...study, url: safeViewerUrl(study.viewerUrl, base)}))
            .filter(study => study.url);
        if (studies.length > 1) {
            list.replaceChildren(...studies.map(studyItem));
            list.hidden = false;
            show(MESSAGES.SEVERAL);
            return;
        }
        const url = studies.length === 1 ? studies[0].url : safeViewerUrl(result.viewerUrl, base);
        if (!url) {
            show(MESSAGES.INVALID_URL);
            return;
        }
        link.setAttribute('href', url);
        link.hidden = false;
    }

    async function open(requestId) {
        if (busy) return;
        clear();
        const mine = ticket;
        busy = true;
        button.disabled = true;
        try {
            const result = await api.getViewer(requestId);
            if (mine === ticket) render(result);
        } catch (error) {
            if (error?.status === 401) throw error;
            if (mine === ticket) show(viewerErrorMessage(error));
        } finally {
            if (mine === ticket) {
                busy = false;
                button.disabled = false;
            }
        }
    }

    return {open, clear};
}
