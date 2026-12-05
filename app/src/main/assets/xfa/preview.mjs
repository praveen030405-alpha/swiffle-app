import { getDocument, GlobalWorkerOptions, XfaLayer } from './vendor/pdf.min.mjs';

const vendor = new URL('./vendor/', import.meta.url);
const q = id => document.getElementById(id);
const scroll = q('scroll'), stack = q('page-stack'), status = q('status');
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

let doc, loadingTask, workerObjectUrl, current = 1, zoom = 1, frame = 0, maxPageWidth = 1;
let closed = false;
const pages = [], mounted = new Set();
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
  q('prev').disabled = !pages.length || current <= 1;
  q('next').disabled = !pages.length || current >= pages.length;
  q('out').disabled = !pages.length || zoom <= .75;
  q('in').disabled = !pages.length || zoom >= 3;
  q('fit').disabled = !pages.length;
  const label = pages.length ? current + ' / ' + pages.length : '';
  if (q('count').textContent !== label) q('count').textContent = label;
}
function note(message) {
  status.textContent = message;
  status.hidden = !message;
}
const bar = document.querySelector('.bar');
const width = () => scroll.clientWidth || document.documentElement.clientWidth || window.innerWidth;
const pageTop = node => window.scrollY + node.getBoundingClientRect().top;
const zoomLevel = next => Math.max(.75, Math.min(3, next));
function currentPage() {
  // Track the upper third of the readable viewport. Zooming a long page
  // therefore won't make the counter switch just because its top moved away.
  const hotSpot = bar.offsetHeight + (window.innerHeight - bar.offsetHeight) / 3;
  let lo = 0, hi = pages.length - 1;
  while (lo < hi) {
    const mid = (lo + hi) >>> 1;
    if (pages[mid].node.getBoundingClientRect().bottom < hotSpot) lo = mid + 1;
    else hi = mid;
  }
  return lo + 1;
}
function refreshVisible() {
  frame = 0;
  if (!pages.length || closed) return;
  current = currentPage();
  controls();
  const extra = window.innerHeight;
  for (const slot of mounted) {
    const rect = slot.node.getBoundingClientRect();
    if (rect.bottom < -extra * 2 || rect.top > extra * 3) {
      slot.node.replaceChildren();
      delete slot.node.dataset.renderedPage;
      mounted.delete(slot);
    }
  }
  // Render the current page first, then prefill up to one screen beyond each
  // edge. Keep far-away pages as lightweight, correctly sized placeholders.
  render(pages[current - 1]);
  for (let i = current - 2; i >= 0; i--) {
    if (pages[i].node.getBoundingClientRect().bottom < -extra) break;
    render(pages[i]);
  }
  for (let i = current; i < pages.length; i++) {
    if (pages[i].node.getBoundingClientRect().top > extra * 2) break;
    render(pages[i]);
  }
}
function queueRefresh() {
  if (!frame && !closed) frame = requestAnimationFrame(refreshVisible);
}
async function render(slot) {
  if (slot.loading || mounted.has(slot)) return;
  slot.loading = true;
  try {
    const tree = readOnlyTree(await slot.page.getXfa());
    if (closed) return;
    if (!tree) throw Error('No visual form page');
    const vp = slot.page.getViewport({ scale: 1 }).clone({ dontFlip: true });
    const wrapper = document.createElement('div');
    const layer = document.createElement('div');
    // Keep vector form controls/text live and crisp at any zoom. No repeated
    // parsing or DOM construction is needed when the pinch/buttons scale them.
    wrapper.className = 'paper-layer';
    wrapper.style.width = vp.width + 'px';
    wrapper.style.height = vp.height + 'px';
    XfaLayer.render({ div: layer, xfaHtml: tree, viewport: vp, linkService: { addLinkAttributes() {} } });
    for (const element of layer.querySelectorAll('input, textarea, select, button')) {
      if (element.matches('textarea,input:not([type]),input[type="text"],input[type="email"],input[type="number"]')) {
        element.readOnly = true;
      } else {
        element.disabled = true;
      }
    }
    wrapper.append(layer);
    slot.node.replaceChildren(wrapper);
    mounted.add(slot);
    requestAnimationFrame(() => requestAnimationFrame(() => {
      if (!closed && wrapper.parentNode === slot.node) slot.node.dataset.renderedPage = String(slot.number);
    }));
  } catch {
    if (closed) return;
    const message = document.createElement('p');
    message.className = 'paper-error';
    message.textContent = 'This page could not be displayed. Share the original to open it in a compatible desktop reader.';
    slot.node.replaceChildren(message);
    mounted.add(slot);
  } finally {
    slot.loading = false;
  }
}
function applySize() {
  const available = Math.max(1, width() - 16);
  const largest = maxPageWidth;
  const scale = available / largest * zoom;
  // A single CSS scale variable avoids a full loop and rerender per pinch frame.
  scroll.style.setProperty('--page-scale', String(scale));
  scroll.style.setProperty('--document-width', available * zoom + 'px');
}
function anchorAt(x, y) {
  const kids = pages[currentPage() - 1].node;
  const target = document.elementFromPoint(x, y)?.closest('.paper') || kids;
  const r = target.getBoundingClientRect();
  return { target, x: (x - r.left) / r.width, y: (y - r.top) / r.height };
}
function applyZoom(next, x, y, anchor = anchorAt(x, y)) {
  zoom = zoomLevel(next);
  applySize();
  const rect = anchor.target.getBoundingClientRect();
  scroll.scrollLeft += rect.left + rect.width * anchor.x - x;
  window.scrollBy(0, rect.top + rect.height * anchor.y - y);
  queueRefresh();
}
function buttonZoom(next) {
  if (pages.length) applyZoom(next, width() / 2, bar.offsetHeight + (window.innerHeight - bar.offsetHeight) / 3);
}
function jump(number) {
  const slot = pages[number - 1];
  if (!slot) return;
  render(slot);
  window.scrollTo(0, pageTop(slot.node) - bar.offsetHeight - 4);
  queueRefresh();
}
async function setupPages() {
  const fragment = document.createDocumentFragment();
  for (let start = 1; start <= doc.numPages; start += 8) {
    const batch = Array.from({ length: Math.min(8, doc.numPages - start + 1) },
      (_, i) => doc.getPage(start + i));
    for (const page of await Promise.all(batch)) {
      if (closed) return;
      const { width, height } = page.getViewport({ scale: 1 });
      if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) {
        throw Error('Invalid form page size');
      }
      maxPageWidth = Math.max(maxPageWidth, width);
      const node = document.createElement('section');
      const number = page.pageNumber;
      node.className = 'paper';
      node.setAttribute('aria-label', 'Page ' + number);
      node.dataset.page = String(number);
      node.style.setProperty('--base-width', width + 'px');
      node.style.setProperty('--base-height', height + 'px');
      pages.push({ node, number, page, loading: false });
      fragment.append(node);
    }
  }
  applySize();
  stack.append(fragment);
  note('');
  refreshVisible();
}
q('prev').onclick = () => jump(current - 1);
q('next').onclick = () => jump(current + 1);
q('out').onclick = () => buttonZoom(zoom - .25);
q('in').onclick = () => buttonZoom(zoom + .25);
q('fit').onclick = () => buttonZoom(1);
window.addEventListener('scroll', queueRefresh, { passive: true });
window.addEventListener('resize', () => {
  if (!pages.length) return;
  const page = current;
  applySize();
  jump(page);
});

let pinch, pinchFrame, pendingPinch;
function metric(touches) {
  const [a, b] = [touches[0], touches[1]];
  return {
    x: (a.clientX + b.clientX) / 2, y: (a.clientY + b.clientY) / 2,
    distance: Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY)
  };
}
scroll.addEventListener('touchstart', event => {
  if (event.touches.length !== 2 || !pages.length) return;
  const m = metric(event.touches);
  pinch = { zoom, distance: Math.max(m.distance, 1), anchor: anchorAt(m.x, m.y) };
  if (event.cancelable) event.preventDefault();
}, { passive: false });
scroll.addEventListener('touchmove', event => {
  if (!pinch || event.touches.length !== 2) return;
  if (event.cancelable) event.preventDefault();
  pendingPinch = metric(event.touches);
  if (!pinchFrame) pinchFrame = requestAnimationFrame(updatePinch);
}, { passive: false });
function updatePinch() {
  pinchFrame = 0;
  if (!pendingPinch || !pinch) return;
  const { x, y, distance } = pendingPinch;
  pendingPinch = null;
  applyZoom(pinch.zoom * distance / pinch.distance, x, y, pinch.anchor);
}
function endPinch(event) {
  if (event.touches.length >= 2) return;
  if (pinchFrame) cancelAnimationFrame(pinchFrame);
  updatePinch();
  pinch = null;
}
scroll.addEventListener('touchend', endPinch, { passive: true });
scroll.addEventListener('touchcancel', endPinch, { passive: true });
window.addEventListener('pagehide', () => {
  closed = true;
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
    await setupPages();
  }
} catch (failure) {
  note(failure instanceof RangeError
    ? 'This form is too large for the 32 MB offline preview. Share the original to open it in a compatible desktop reader.'
    : 'This form could not be opened offline. Update Android System WebView or share the original to open it in a compatible desktop reader.');
}
