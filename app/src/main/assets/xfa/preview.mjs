import { getDocument, GlobalWorkerOptions, XfaLayer } from './vendor/pdf.min.mjs';

const vendor = new URL('./vendor/', import.meta.url);
const q = id => document.getElementById(id);
const paper = q('paper'), status = q('status');
const tags = new Set('div span p br b i u s em strong sup sub a ul ol li table thead tbody tr th td label input textarea select option button svg g rect line circle ellipse polygon polyline path img'.split(' '));
const blockedAttr = /^(on|action$|form|srcdoc$|srcset$|ping$|xlink:href$|poster$|background$|data$|codebase$|autofocus$|accesskey$|popover)/i;
const localImage = /^data:image\/(?:png|jpeg|gif|webp);base64,[a-z0-9+/=]+$/i;
function readOnlyTree(tree, budget = { nodes: 50_000 }, depth = 0) {
  if (!tree || (!tags.has(tree.name) && tree.name !== '#text')) return null;
  if (depth >= 96 || --budget.nodes < 0) throw Error('Form page exceeds preview layout limits');
  const out = { name: tree.name, value: tree.value, children: (tree.children || []).map(child => readOnlyTree(child, budget, depth + 1)).filter(Boolean) };
  if (!tree.attributes) return out;
  const attributes = Object.create(null);
  for (const [key, value] of Object.entries(tree.attributes)) {
    const lower = key.toLowerCase();
    if (blockedAttr.test(key) || lower === 'href' || lower === 'newwindow' ||
        (lower === 'xmlns' && value !== 'http://www.w3.org/2000/svg')) continue;
    if (lower === 'src' && (tree.name !== 'img' || !localImage.test(value))) continue;
    if (lower === 'style') {
      attributes.style = Object.fromEntries(Object.entries(value || {}).filter(([prop, css]) =>
        /^[a-zA-Z][a-zA-Z0-9]*$/.test(prop) && typeof css === 'string' &&
        !/[\\@]|url\s*\(|(?:image-set|expression)\s*\(/i.test(css)));
      continue;
    }
    if (['fill','stroke','filter','mask','clip-path'].includes(lower) && /[\\@]|url\s*\(/i.test(value)) continue;
    attributes[key] = value;
  }
  out.attributes = attributes;
  return out;
}

let doc, loadingTask, workerObjectUrl, current = 1, zoom = 1, generation = 0;
const maxBytes = 32 * 1024 * 1024;
const workerModule = new URL('pdf.worker.min.mjs', vendor).href;

function installPromiseCompatibility(scope) {
  if (typeof scope.Promise.withResolvers === 'function') return;
  Object.defineProperty(scope.Promise, 'withResolvers', {
    configurable: true, writable: true,
    value: function () {
      let resolve, reject;
      const promise = new this((yes, no) => { resolve = yes; reject = no; });
      return { promise, resolve, reject };
    }
  });
}
installPromiseCompatibility(globalThis);

// Fetch bundled sources in the owning WebView. Dedicated Worker network and URL
// interception semantics differ between WebView versions. The worker starts
// directly from already-verified APK bytes; it never has to reach a local host.
async function bootBundledWorker() {
  const response = await fetch(workerModule);
  if (!response.ok) throw Error('Bundled worker unavailable');
  const workerSource = await response.text();
  workerObjectUrl = URL.createObjectURL(new Blob([
    '(' + installPromiseCompatibility.toString() + ')(globalThis);\n',
    workerSource
  ], { type: 'text/javascript' }));
  GlobalWorkerOptions.workerSrc = workerObjectUrl;
}

async function readOriginal(source) {
  const response = await fetch(source);
  if (!response.ok) throw Error('Original file unavailable');
  const reader = response.body?.getReader();
  if (!reader) throw Error('This Android System WebView cannot stream the original');
  const parts = [];
  let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > maxBytes) throw new RangeError('Form exceeds the 32 MB offline preview limit');
      parts.push(value);
    }
  } catch (failure) {
    await reader.cancel().catch(() => {});
    throw failure;
  }
  const data = new Uint8Array(size);
  let start = 0;
  for (const part of parts) { data.set(part, start); start += part.byteLength; }
  return data;
}
function controls() {
  q('prev').disabled = !doc || current <= 1;
  q('next').disabled = !doc || current >= doc.numPages;
  q('out').disabled = !doc || zoom <= .75;
  q('in').disabled = !doc || zoom >= 2.5;
  q('fit').disabled = !doc;
  q('count').textContent = doc ? current + ' / ' + doc.numPages : '';
}
function note(message) {
  status.textContent = message;
  status.hidden = !message;
}
async function renderPage() {
  if (!doc) return;
  const ticket = ++generation;
  delete paper.dataset.renderedPage;
  controls();
  try {
    const page = await doc.getPage(current);
    const tree = readOnlyTree(await page.getXfa());
    if (ticket !== generation) return;
    if (!tree) throw Error('No visual form page');
    const base = page.getViewport({ scale: 1 });
    // Measure the viewport, not the paper or a nested scroll area, so rotation
    // and Fit cannot inherit a zero/previous page size.
    const viewportWidth = document.documentElement.clientWidth || window.innerWidth;
    const scale = Math.max(1, viewportWidth - 24) / base.width * zoom;
    const vp = page.getViewport({ scale }).clone({ dontFlip: true });
    const layer = document.createElement('div');
    XfaLayer.render({ div: layer, xfaHtml: tree, viewport: vp, linkService: { addLinkAttributes() {} } });
    for (const element of layer.querySelectorAll('input, textarea, select, button')) {
      if (element.matches('textarea,input:not([type]),input[type="text"],input[type="email"],input[type="number"]')) {
        element.readOnly = true;
      } else {
        element.disabled = true;
      }
    }
    paper.style.width = vp.width + 'px';
    paper.style.height = vp.height + 'px';
    paper.replaceChildren(layer);
    note('');
    // Wait through layout and at least one paint before marking this page ready.
    requestAnimationFrame(() => requestAnimationFrame(() => {
      if (ticket === generation) paper.dataset.renderedPage = String(current);
    }));
  } catch {
    if (ticket !== generation) return;
    paper.replaceChildren();
    note('This form page could not be displayed. Share the original to open it in a compatible desktop reader.');
  }
}
q('prev').onclick = () => { current--; window.scrollTo(0, 0); renderPage(); };
q('next').onclick = () => { current++; window.scrollTo(0, 0); renderPage(); };
q('out').onclick = () => { zoom = Math.max(.75, zoom - .25); renderPage(); };
q('in').onclick = () => { zoom = Math.min(2.5, zoom + .25); renderPage(); };
q('fit').onclick = () => { zoom = 1; window.scrollTo(0, window.scrollY); renderPage(); };
window.addEventListener('resize', renderPage);
window.addEventListener('pagehide', () => {
  generation++;
  if (loadingTask) loadingTask.destroy().catch(() => {});
  if (workerObjectUrl) URL.revokeObjectURL(workerObjectUrl);
});
try {
  const source = new URLSearchParams(location.search).get('source');
  if (!/^\/document\/[0-9a-f-]{36}$/.test(source || '')) throw Error('Invalid local source');
  status.dataset.stage = 'loading';
  await bootBundledWorker();
  const data = await readOriginal(source);
  note('Preparing the form layout offline…');
  loadingTask = getDocument({
    data, enableXfa: true, isEvalSupported: false, useWorkerFetch: false,
    isOffscreenCanvasSupported: false, isImageDecoderSupported: false,
    cMapUrl: new URL('cmaps/', vendor).href, cMapPacked: true,
    standardFontDataUrl: new URL('standard_fonts/', vendor).href
  });
  doc = await loadingTask.promise;
  if (!doc.isPureXfa) {
    await doc.destroy();
    doc = null;
    note('Swiffle could not display the interactive form. You can still open the standard PDF pages if present, or share the original.');
  } else {
    await renderPage();
  }
} catch (failure) {
  note(failure instanceof RangeError
    ? 'This form is too large for the 32 MB offline preview. Share the original to open it in a compatible desktop reader.'
    : 'This form could not be opened offline. Update Android System WebView or share the original to open it in a compatible desktop reader.');
}
