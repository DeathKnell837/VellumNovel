// What a plugin gets when it calls require(), and the few calls the app makes into a plugin.
// The names are those of github.com/lnreader/lnreader, src/plugins/pluginManager.ts.
import { host, send, toBase64, fromBase64, encodeText, decodeBytes, viewOf, ring } from './prelude.js';
import { fetch, arrived, Response } from './web.js';
import * as errors from './errors.js';
import { load } from 'cheerio';
import { Parser } from 'htmlparser2';
import dayjs from 'dayjs';
import { encode, decode } from 'urlencode';
import { gcm } from '@noble/ciphers/aes.js';

const NovelStatus = {
  Unknown: 'Unknown', Ongoing: 'Ongoing', Completed: 'Completed', Licensed: 'Licensed',
  PublishingFinished: 'Publishing Finished', Cancelled: 'Cancelled', OnHiatus: 'On Hiatus', STUB: 'STUB', Inactive: 'Inactive'
};
const FilterTypes = {
  TextInput: 'Text', Picker: 'Picker', CheckboxGroup: 'Checkbox', Switch: 'Switch',
  ExcludableCheckboxGroup: 'XCheckbox', MultiText: 'MultiText'
};

function isUrlAbsolute(url) {
  if (!url) return false;
  if (url.indexOf('//') === 0) return true;
  if (url.indexOf('://') === -1 || url.indexOf('.') === -1 || url.indexOf(':') > url.indexOf('/')) return false;
  return url.indexOf('://') < url.indexOf('.');
}

const fetchApi = (url, init) => fetch(url, init);

/** Like LNReader's: never throws, an empty text means it failed. The app still remembers why. */
async function fetchText(url, init, charset) {
  try {
    const answer = await fetch(url, init);
    if (!answer.ok) return '';
    return charset ? decodeBytes(answer._bytes(), charset) : await answer.text();
  } catch (e) {
    return '';
  }
}

async function fetchFile(url, init) {
  try {
    const answer = await fetch(url, init);
    return answer.ok ? toBase64(answer._bytes()) : '';
  } catch (e) {
    return '';
  }
}

async function fetchProto(ask, url, init) {
  if (!globalThis.__proto) (0, eval)(host('lib', 'proto'));
  const root = globalThis.__proto(ask.proto);
  const Request = root.lookupType(ask.requestType);
  if (Request.verify(ask.requestData)) throw new Error('Invalid Proto');
  const data = Request.encode(ask.requestData).finish();
  const body = new Uint8Array(5 + data.length);
  new DataView(body.buffer).setUint32(1, data.length);
  body.set(data, 5);
  const answer = await fetch(url, { method: 'POST', ...init, body });
  const bytes = answer._bytes();
  const length = new DataView(bytes.buffer).getUint32(1);
  return root.lookupType(ask.responseType).decode(bytes.slice(5, 5 + length));
}

const fetchViaWebview = async () => {
  host('needsBrowser');
  throw new Error('fetchViaWebview is not available');
};

const storage = {
  set(key, value, expires) {
    send('put', { key: String(key), value: JSON.stringify({ created: new Date(), value, expires: expires instanceof Date ? expires.getTime() : expires }) });
  },
  get(key, raw) {
    const text = host('get', String(key));
    if (!text) return undefined;
    const item = JSON.parse(text);
    if (item.expires && Date.now() > item.expires) { this.delete(key); return undefined; }
    return raw ? item : item.value;
  },
  delete(key) { host('del', String(key)); },
  clearAll() { this.getAllKeys().forEach(key => this.delete(key)); },
  getAllKeys() { return JSON.parse(host('keys') || '[]'); }
};
const nothingStored = { get: () => undefined };

const modules = {
  'cheerio': { load },
  'htmlparser2': { Parser },
  'dayjs': dayjs,
  'urlencode': { encode, decode },
  '@libs/novelStatus': { NovelStatus },
  '@libs/filterInputs': { FilterTypes },
  '@libs/pluginError': errors,
  '@libs/fetch': { fetchApi, fetchText, fetchFile, fetchProto, fetchViaWebview },
  '@libs/isAbsoluteUrl': { isUrlAbsolute },
  '@libs/defaultCover': { defaultCover: '' },
  '@libs/storage': { storage, localStorage: nothingStored, sessionStorage: nothingStored },
  '@libs/aes': { gcm },
  '@libs/utils': { utf8ToBytes: text => encodeText(text), bytesToUtf8: bytes => decodeBytes(viewOf(bytes)) }
};

const require = name => {
  if (!Object.prototype.hasOwnProperty.call(modules, name)) {
    host('missing', name);
    throw new Error('This plugin asks for "' + name + '", which the app does not have');
  }
  return modules[name];
};

let plugin;

const text = v => (typeof v === 'string' ? v : v === undefined || v === null ? undefined : String(v));
const list = v => (Array.isArray(v) ? v.filter(e => e && typeof e === 'object') : []);
const address = (path, isNovel) => {
  try {
    if (typeof plugin.resolveUrl === 'function') return text(plugin.resolveUrl(path, isNovel));
  } catch (e) { /* the plain rule below */ }
  return isUrlAbsolute(path) ? path : text(plugin.site) + path;
};
const novelItem = n => ({ name: text(n.name), path: text(n.path), cover: text(n.cover), url: n.path ? address(text(n.path), true) : undefined });
const chapterItem = c => ({
  name: text(c.name), path: text(c.path), url: c.path ? address(text(c.path), false) : undefined,
  number: typeof c.chapterNumber === 'number' && isFinite(c.chapterNumber) ? c.chapterNumber : undefined, page: text(c.page)
});

const calls = {
  about() {
    const picture = plugin.imageRequestInit && plugin.imageRequestInit.headers;
    return {
      id: text(plugin.id), name: text(plugin.name), site: text(plugin.site), version: text(plugin.version),
      filters: plugin.filters, settings: plugin.pluginSettings, imageHeaders: picture ? Object.fromEntries(new Headers(picture)) : undefined,
      missing: ['popularNovels', 'searchNovels', 'parseNovel', 'parseChapter'].filter(m => typeof plugin[m] !== 'function'),
      pages: typeof plugin.parsePage === 'function', suggests: typeof plugin.getFilterSuggestions === 'function'
    };
  },
  async popular({ page, latest, filters }) {
    const all = {};
    for (const [key, f] of Object.entries(plugin.filters || {})) {
      all[key] = { ...f, value: filters && key in filters ? filters[key] : f.value };
    }
    return list(await plugin.popularNovels(page, { showLatestNovels: !!latest, filters: plugin.filters ? all : undefined })).map(novelItem);
  },
  async search({ words, page }) { return list(await plugin.searchNovels(words, page)).map(novelItem); },
  async novel({ path }) {
    const n = await plugin.parseNovel(path);
    if (!n) return null;
    return {
      name: text(n.name), path: text(n.path), cover: text(n.cover), genres: Array.isArray(n.genres) ? n.genres.join(',') : text(n.genres),
      summary: text(n.summary), author: text(n.author), status: text(n.status),
      totalPages: Number(n.totalPages) || 0, chapters: list(n.chapters).map(chapterItem), pages: typeof plugin.parsePage === 'function'
    };
  },
  async page({ path, page }) { const p = await plugin.parsePage(path, page); return list(p && p.chapters).map(chapterItem); },
  async chapter({ path }) { return text(await plugin.parseChapter(path)) || ''; },
  async suggest({ key, words }) {
    if (typeof plugin.getFilterSuggestions !== 'function') return [];
    return list(await plugin.getFilterSuggestions(key, words)).map(o => ({ label: text(o.label), value: text(o.value) }));
  },
  mediaAbout() {
    const picture = plugin.imageRequestInit && plugin.imageRequestInit.headers;
    const hasParts = typeof plugin.parts === 'function' || typeof plugin.chapters === 'function' || typeof plugin.episodes === 'function';
    const missing = ['list', 'search', 'open'].filter(m => typeof plugin[m] !== 'function');
    if (!hasParts) missing.push('parts');
    return {
      id: text(plugin.id),
      name: text(plugin.name),
      site: text(plugin.site),
      version: text(plugin.version),
      kind: text(plugin.kind),
      lang: text(plugin.lang),
      imageHeaders: picture ? Object.fromEntries(new Headers(picture)) : undefined,
      missing
    };
  },
  async mediaList({ page }) {
    return list(await plugin.list(page)).map(mediaItem);
  },
  async mediaSearch({ words, page }) {
    return list(await plugin.search(words, page)).map(mediaItem);
  },
  async mediaParts({ item }) {
    const fn = plugin.parts || plugin.chapters || plugin.episodes;
    return list(await fn.call(plugin, item)).map(mediaPart);
  },
  async mediaOpen({ item, part }) {
    const out = await plugin.open(item, part);
    if (!out) return null;
    if (Array.isArray(out)) return { pages: out.map(text).filter(Boolean) };
    if (typeof out === 'string') {
      if (out.startsWith('http://') || out.startsWith('https://')) return { video: out };
      return null;
    }
    if (typeof out !== 'object') return null;
    return {
      pages: Array.isArray(out.pages) ? out.pages.map(text).filter(Boolean) : undefined,
      video: text(out.video || out.url),
      subtitles: Array.isArray(out.subtitles)
        ? out.subtitles.filter(s => s && typeof s === 'object').map(s => ({ url: text(s.url) || '', label: text(s.label) || 'Subtitles', lang: text(s.lang) || '' }))
        : undefined,
      downloadable: !!out.downloadable,
      fileName: text(out.fileName),
      youtube: text(out.youtube || out.videoId),
      web: text(out.web)
    };
  }
};

const mediaItem = n => ({
  id: text(n.id || n.path),
  title: text(n.title || n.name),
  cover: text(n.cover || n.image),
  summary: text(n.summary || n.description),
  year: text(n.year),
  licence: text(n.licence || n.license),
  pageUrl: text(n.pageUrl || n.url)
});
const mediaPart = (p, i) => ({
  id: text(p.id || p.path),
  title: text(p.title || p.name),
  index: typeof p.index === 'number' && isFinite(p.index) ? Math.floor(p.index) : i,
  detail: text(p.detail || p.date || p.size)
});

const told = e => {
  const x = e && typeof e === 'object' ? e : { message: String(e) };
  const get = k => { try { return x[k]; } catch (_) { return undefined; } };
  return { name: text(get('name')), message: text(get('message')), code: text(get('code')), status: Number(get('status')) || 0 };
};

const door = Object.freeze({
  open() {
    plugin = undefined;
    const run = new Function('require', 'module', 'const exports = module.exports = {};\n' + host('code') + ';\nreturn exports.default;');
    plugin = run.call(globalThis, require, {});
    if (!plugin || typeof plugin !== 'object') throw new Error('No plugin in this file');
  },
  call() {
    const { method, args } = JSON.parse(host('args'));
    let job;
    try { job = Promise.resolve(calls[method](args)); } catch (e) { job = Promise.reject(e); }
    job.then(value => send('done', { value }), e => send('done', { error: told(e) }))
      .catch(e => send('done', { error: told(e) }));
  },
  arrived,
  ring
});
Object.defineProperty(globalThis, '__vellum', { value: door, writable: false, configurable: false, enumerable: false });
