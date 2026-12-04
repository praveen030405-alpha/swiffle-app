import { getDocument, GlobalWorkerOptions, XfaLayer } from './vendor/pdf.min.mjs';

const vendor = new URL('./vendor/', import.meta.url);
GlobalWorkerOptions.workerSrc = new URL('pdf.worker.min.mjs', vendor).href;
const q = id => document.getElementById(id);
const paper = q('paper'), scroller = q('scroll'), status = q('status');
const tags = new Set('div span p br b i u s em strong sup sub a ul ol li table thead tbody tr th td label input textarea select option button svg g rect line circle ellipse polygon polyline path img'.split(' '));
const blockedAttr = /^(on|action$|formaction$|srcdoc$|srcset$|ping$|xlink:href$|poster$|background$|data$|codebase$)/i;
const localImage = /^data:image\/(?:png|jpeg|gif|webp);base64,[a-z0-9+/=]+$/i;
function readOnlyTree(tree) {
  if (!tree || (!tags.has(tree.name) && tree.name !== '#text')) return null;
  const out = { name: tree.name, value: tree.value, children: (tree.children || []).map(readOnlyTree).filter(Boolean) };
  if (!tree.attributes) return out;
  const attributes = Object.create(null);
  for (const [key, value] of Object.entries(tree.attributes)) {
    if (blockedAttr.test(key) || key === 'href' || key === 'newWindow' ||
        (key === 'xmlns' && value !== 'http://www.w3.org/2000/svg')) continue;
    if (key === 'src' && (tree.name !== 'img' || !localImage.test(value))) continue;
    if (key === 'style') {
      attributes.style = Object.fromEntries(Object.entries(value || {}).filter(([prop, css]) =>
        /^[a-zA-Z][a-zA-Z0-9]*$/.test(prop) && typeof css === 'string' &&
        !/[\\@]|url\s*\(|(?:image-set|expression)\s*\(/i.test(css)));
      continue;
    }
    if (['fill','stroke','filter','mask','clip-path'].includes(key) && /url\s*\(/i.test(value)) continue;
    attributes[key] = value;
  }
  out.attributes = attributes;
  return out;
}

let doc, current = 1, zoom = 1, generation = 0;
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
  controls();
  try {
    const page = await doc.getPage(current);
    const tree = readOnlyTree(await page.getXfa());
    if (ticket !== generation) return;
    if (!tree) throw Error('No visual form page');
    const base = page.getViewport({ scale: 1 });
    const scale = Math.max(1, scroller.clientWidth - 24) / base.width * zoom;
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
  } catch {
    if (ticket !== generation) return;
    paper.replaceChildren();
    note('This form page could not be displayed. Share the original to open it in a compatible desktop reader.');
  }
}
q('prev').onclick = () => { current--; scroller.scrollTop = 0; renderPage(); };
q('next').onclick = () => { current++; scroller.scrollTop = 0; renderPage(); };
q('out').onclick = () => { zoom = Math.max(.75, zoom - .25); renderPage(); };
q('in').onclick = () => { zoom = Math.min(2.5, zoom + .25); renderPage(); };
q('fit').onclick = () => { zoom = 1; scroller.scrollLeft = 0; renderPage(); };
window.addEventListener('resize', renderPage);
window.addEventListener('pagehide', () => { generation++; doc?.destroy().catch(() => {}); });
try {
  const source = new URLSearchParams(location.search).get('source');
  if (!/^\/document\/[0-9a-f-]{36}$/.test(source || '')) throw Error('Invalid local source');
  doc = await getDocument({
    url: source, enableXfa: true, isEvalSupported: false, disableRange: true,
    disableAutoFetch: true, cMapUrl: new URL('cmaps/', vendor).href, cMapPacked: true,
    standardFontDataUrl: new URL('standard_fonts/', vendor).href
  }).promise;
  if (!doc.isPureXfa) {
    await doc.destroy();
    doc = null;
    note('Swiffle could not display the interactive form. You can still open the standard PDF pages if present, or share the original.');
  } else {
    await renderPage();
  }
} catch {
  note('This form format could not be opened offline. Share the original to open it in a compatible desktop reader.');
}
