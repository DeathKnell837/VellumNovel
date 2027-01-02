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
  number: typeof c.chapterNumber === 'number' && isFinite(c.chapterNumber) ? c.chapterNumber : undefined, page: text(c.page), date: text(c.releaseTime)
});

// ---- Sora / Luna global fetchv2 helper ----
async function fetchv2(url, headers, method, body) {
  const m = String(method || 'GET').toUpperCase();
  const init = { method: m };
  if (headers && typeof headers === 'object') init.headers = headers;
  if (body !== undefined && body !== null && m !== 'GET' && m !== 'HEAD') {
    init.body = typeof body === 'string' ? body : JSON.stringify(body);
  }
  const r = await fetch(url, init);
  const txt = await r.text();
  const hdrObj = {};
  r.headers.forEach((v, k) => { hdrObj[k] = v; });
  Object.defineProperty(hdrObj, 'get', { value: k => r.headers.get(k), enumerable: false });
  return {
    status: r.status,
    ok: r.ok,
    url: r.url,
    headers: hdrObj,
    _data: txt,
    text: async () => txt,
    json: async () => JSON.parse(txt)
  };
}
Object.defineProperty(globalThis, 'fetchv2', { value: fetchv2, writable: true, configurable: true, enumerable: false });

// ---- Miru Extension base class (QuickJS native) ----
function miruEl($, node) {
  const el = $(node);
  return {
    content: el.html() || '',
    text: el.text() || '',
    getAttributeText(attr) { return el.attr(attr) || ''; }
  };
}

class MiruExtension {
  constructor() {
    this.baseUrl = '';
    this.package = '';
    this.name = '';
    this.webSite = '';
    this._settings = new Map();
    this._loaded = false;
  }
  async registerSetting(def) {
    if (def && def.key !== undefined && !this._settings.has(String(def.key))) {
      this._settings.set(String(def.key), def.defaultValue !== undefined ? def.defaultValue : '');
    }
  }
  async getSetting(key) {
    const k = String(key);
    const saved = storage.get('miru_set_' + k);
    if (saved !== undefined) return saved;
    return this._settings.has(k) ? this._settings.get(k) : '';
  }
  async request(url, options = {}) {
    const opts = options && typeof options === 'object' ? options : {};
    const hdrs = { ...(opts.headers || {}) };
    if (opts['User-Agent'] && !hdrs['User-Agent']) hdrs['User-Agent'] = opts['User-Agent'];
    const base = hdrs['Miru-Url'] || this.baseUrl || this.webSite || '';
    delete hdrs['Miru-Url'];
    let target = String(url || '');
    if (target && !/^https?:\/\//i.test(target) && base) {
      target = base.replace(/\/+$/, '') + (target.startsWith('/') ? target : '/' + target);
    }
    const method = String(opts.method || 'GET').toUpperCase();
    const init = { method, headers: hdrs };
    const payload = opts.data !== undefined ? opts.data : opts.body;
    if (payload !== undefined && payload !== null && method !== 'GET' && method !== 'HEAD') {
      init.body = typeof payload === 'string' ? payload : JSON.stringify(payload);
    }
    const r = await fetch(target, init);
    const txt = await r.text();
    const ct = (r.headers.get('content-type') || '').toLowerCase();
    const trimmed = txt.trimStart();
    if (ct.includes('json') || trimmed.startsWith('{') || trimmed.startsWith('[')) {
      try { return JSON.parse(txt); } catch (_) { /* fall back to text */ }
    }
    return txt;
  }
  async querySelector(content, selector) {
    const $ = load(String(content || ''));
    const found = $(selector).first();
    return found.length ? miruEl($, found[0]) : null;
  }
  async querySelectorAll(content, selector) {
    const $ = load(String(content || ''));
    const out = [];
    $(selector).each((_, node) => out.push(miruEl($, node)));
    return out;
  }
  async getAttributeText(content, selector, attr) {
    const $ = load(String(content || ''));
    return $(selector).first().attr(attr) || '';
  }
  async queryXPath() {
    return { attr: '', text: '', allHTML: [] };
  }
}

function parseMiruHeader(code) {
  const m = /\/\/\s*==MiruExtension==([\s\S]*?)\/\/\s*==\/MiruExtension==/.exec(code);
  if (!m) return null;
  const meta = {};
  for (const line of m[1].split(/\r?\n/)) {
    const kv = /\/\/\s*@([A-Za-z0-9_]+)\s+(.+)$/.exec(line.trim());
    if (kv) meta[kv[1]] = kv[2].trim();
  }
  return meta;
}

function parseMaybeJson(v) {
  if (typeof v !== 'string') return v;
  const t = v.trim();
  if (!t) return null;
  if (t.startsWith('{') || t.startsWith('[') || t.startsWith('"')) {
    try { return JSON.parse(t); } catch (_) { return v; }
  }
  return v;
}

function cleanHeaders(raw) {
  if (!raw || typeof raw !== 'object') return undefined;
  const out = {};
  for (const [k, v] of Object.entries(raw)) {
    if (typeof v === 'string' && v.trim()) out[k] = v.trim();
  }
  return Object.keys(out).length ? out : undefined;
}

function normalizeSoraStream(raw) {
  const parsed = parseMaybeJson(raw);
  if (!parsed) return null;
  if (typeof parsed === 'string') {
    const u = parsed.trim();
    return /^https?:\/\//i.test(u) ? { video: u } : null;
  }
  if (Array.isArray(parsed)) {
    const first = parsed.find(x => (typeof x === 'string' && /^https?:\/\//i.test(x)) || (x && typeof x === 'object' && (x.streamUrl || x.url || x.file || x.stream)));
    if (!first) return null;
    if (typeof first === 'string') return { video: first };
    return {
      video: text(first.streamUrl || first.url || first.file || first.stream),
      headers: cleanHeaders(first.headers),
      subtitles: normalizeSubtitles(first.subtitles)
    };
  }
  if (typeof parsed === 'object') {
    let video = text(parsed.stream || parsed.streamUrl || parsed.url || parsed.video);
    let headers = cleanHeaders(parsed.headers);
    const streams = Array.isArray(parsed.streams) ? parsed.streams : (Array.isArray(parsed.sources) ? parsed.sources : null);
    if (!video && streams && streams.length) {
      const scored = streams.map(s => {
        if (typeof s === 'string') return { url: s, score: s.includes('.m3u8') ? 3 : 1 };
        if (!s || typeof s !== 'object') return null;
        const u = text(s.streamUrl || s.url || s.file || s.src) || '';
        const t = (text(s.title || s.quality || s.label) || '').toLowerCase();
        let score = u.includes('.m3u8') ? 4 : u.includes('.mp4') ? 3 : 1;
        if (t.includes('1080')) score += 2;
        else if (t.includes('720')) score += 1;
        return { url: u, headers: cleanHeaders(s.headers), score };
      }).filter(x => x && /^https?:\/\//i.test(x.url)).sort((a, b) => b.score - a.score);
      if (scored.length) {
        video = scored[0].url;
        headers = headers || scored[0].headers;
      }
    }
    const subs = normalizeSubtitles(parsed.subtitles || parsed.tracks);
    if (video && /^https?:\/\//i.test(video)) {
      return { video, headers, subtitles: subs };
    }
  }
  return null;
}

function normalizeSubtitles(raw) {
  if (!raw) return undefined;
  if (typeof raw === 'string' && /^https?:\/\//i.test(raw.trim())) {
    return [{ url: raw.trim(), label: 'English', lang: 'en' }];
  }
  if (!Array.isArray(raw)) return undefined;
  const listOut = raw.map(s => {
    if (typeof s === 'string' && /^https?:\/\//i.test(s.trim())) return { url: s.trim(), label: 'Subtitles', lang: '' };
    if (!s || typeof s !== 'object') return null;
    const u = text(s.url || s.file || s.src);
    if (!u || !/^https?:\/\//i.test(u)) return null;
    return { url: u, label: text(s.label || s.title || s.lang || s.language) || 'Subtitles', lang: text(s.lang || s.language) || '' };
  }).filter(Boolean);
  return listOut.length ? listOut : undefined;
}

function normalizeSoraPages(raw) {
  const parsed = parseMaybeJson(raw);
  if (!parsed) return [];
  const arr = Array.isArray(parsed) ? parsed
    : Array.isArray(parsed.pages) ? parsed.pages
    : Array.isArray(parsed.images) ? parsed.images
    : Array.isArray(parsed.urls) ? parsed.urls
    : [];
  return arr.map(x => typeof x === 'string' ? x.trim() : text(x && (x.url || x.image || x.img || x.src))).filter(u => u && /^https?:\/\//i.test(u));
}

let miruMeta = null;
let pluginFormat = 'vellum';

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
  mediaAbout(meta) {
    const m = meta && typeof meta === 'object' ? meta : {};
    if (pluginFormat === 'miru') {
      const mm = miruMeta || {};
      const t = (mm.type || m.kind || '').toLowerCase();
      const kind = t === 'manga' ? 'manga' : t === 'bangumi' ? (m.kind || 'anime') : (m.kind || 'anime');
      const missing = ['latest', 'detail', 'watch'].filter(fn => typeof plugin[fn] !== 'function');
      return {
        id: text(m.id || mm.package),
        name: text(mm.name || m.name),
        site: text(mm.webSite || plugin.baseUrl || m.site),
        version: text(mm.version || m.version) || '1.0.0',
        kind: text(kind),
        lang: text(mm.lang || m.lang) || 'en',
        format: 'miru',
        missing
      };
    }
    if (pluginFormat === 'sora') {
      const hasSearch = typeof plugin.searchResults === 'function';
      const hasParts = typeof plugin.extractEpisodes === 'function' || typeof plugin.extractChapters === 'function';
      const hasOpen = typeof plugin.extractStreamUrl === 'function' || typeof plugin.extractImages === 'function' || typeof plugin.extractPages === 'function';
      const missing = [];
      if (!hasSearch) missing.push('searchResults');
      if (!hasParts) missing.push('extractEpisodes/extractChapters');
      if (!hasOpen) missing.push('extractStreamUrl/extractImages');
      return {
        id: text(m.id),
        name: text(m.name),
        site: text(m.site),
        version: text(m.version) || '1.0.0',
        kind: text(m.kind),
        lang: text(m.lang) || 'en',
        format: 'sora',
        missing
      };
    }
    const picture = plugin.imageRequestInit && plugin.imageRequestInit.headers;
    const hasParts = typeof plugin.parts === 'function' || typeof plugin.chapters === 'function' || typeof plugin.episodes === 'function';
    const missing = ['list', 'search', 'open'].filter(fn => typeof plugin[fn] !== 'function');
    if (!hasParts) missing.push('parts');
    return {
      id: text(plugin.id),
      name: text(plugin.name),
      site: text(plugin.site),
      version: text(plugin.version),
      kind: text(plugin.kind),
      lang: text(plugin.lang),
      format: 'vellum',
      imageHeaders: picture ? Object.fromEntries(new Headers(picture)) : undefined,
      missing
    };
  },
  async mediaList({ page, sampleQuery, site }) {
    if (pluginFormat === 'miru') {
      if (!plugin._loaded && typeof plugin.load === 'function') { plugin._loaded = true; try { await plugin.load(); } catch (_) {} }
      const raw = await plugin.latest(page || 1);
      return list(raw).map(n => miruItem(n, plugin.baseUrl || (miruMeta && miruMeta.webSite) || site || ''));
    }
    if (pluginFormat === 'sora') {
      if ((page || 1) > 1) return [];
      const q = text(sampleQuery) || 'one';
      const raw = parseMaybeJson(await plugin.searchResults(q, 1));
      return list(raw).map(soraItem);
    }
    return list(await plugin.list(page)).map(mediaItem);
  },
  async mediaSearch({ words, page, site }) {
    if (pluginFormat === 'miru') {
      if (!plugin._loaded && typeof plugin.load === 'function') { plugin._loaded = true; try { await plugin.load(); } catch (_) {} }
      if (typeof plugin.search !== 'function') return [];
      const raw = await plugin.search(String(words || ''), page || 1);
      return list(raw).map(n => miruItem(n, plugin.baseUrl || (miruMeta && miruMeta.webSite) || site || ''));
    }
    if (pluginFormat === 'sora') {
      if ((page || 1) > 1) return [];
      const raw = parseMaybeJson(await plugin.searchResults(String(words || ''), 1));
      return list(raw).map(soraItem);
    }
    return list(await plugin.search(words, page)).map(mediaItem);
  },
  async mediaParts({ item }) {
    if (pluginFormat === 'miru') {
      if (!plugin._loaded && typeof plugin.load === 'function') { plugin._loaded = true; try { await plugin.load(); } catch (_) {} }
      const d = await plugin.detail(item.id || item.pageUrl);
      if (!d || typeof d !== 'object') return [];
      const groups = Array.isArray(d.episodes) ? d.episodes : [];
      const out = [];
      let idx = 0;
      for (const g of groups) {
        const prefix = groups.length > 1 && g && g.title ? String(g.title) + ' · ' : '';
        const urls = g && Array.isArray(g.urls) ? g.urls : [];
        for (const u of urls) {
          if (!u || typeof u !== 'object') continue;
          const id = text(u.url || u.id);
          if (!id) continue;
          out.push({ id, title: (prefix + (text(u.name || u.title) || ('Part ' + (idx + 1)))).trim(), index: idx++, detail: '' });
        }
      }
      return out;
    }
    if (pluginFormat === 'sora') {
      const fn = plugin.extractEpisodes || plugin.extractChapters;
      const target = item.pageUrl || item.id;
      const raw = parseMaybeJson(await fn(target));
      return list(raw).map((p, i) => ({
        id: text(p.href || p.url || p.id),
        title: text(p.title || p.name) || (p.number !== undefined && p.number !== null ? ((plugin.extractChapters ? 'Chapter ' : 'Episode ') + p.number) : ('Part ' + (i + 1))),
        index: typeof p.number === 'number' && isFinite(p.number) ? Math.floor(p.number * 100) : i,
        detail: text(p.detail || p.date)
      })).filter(p => p.id);
    }
    const fn = plugin.parts || plugin.chapters || plugin.episodes;
    return list(await fn.call(plugin, item)).map(mediaPart);
  },
  async mediaOpen({ item, part }) {
    if (pluginFormat === 'miru') {
      if (!plugin._loaded && typeof plugin.load === 'function') { plugin._loaded = true; try { await plugin.load(); } catch (_) {} }
      const out = await plugin.watch(part.id);
      if (!out) return null;
      if (Array.isArray(out)) return { pages: out.map(text).filter(Boolean) };
      if (typeof out === 'string') return /^https?:\/\//i.test(out) ? { video: out } : null;
      if (typeof out !== 'object') return null;
      if (Array.isArray(out.urls) && out.urls.length) {
        return { pages: out.urls.map(text).filter(Boolean), headers: cleanHeaders(out.headers) };
      }
      const video = text(out.url || out.video);
      if (video && /^https?:\/\//i.test(video)) {
        return { video, headers: cleanHeaders(out.headers), subtitles: normalizeSubtitles(out.subtitles) };
      }
      return null;
    }
    if (pluginFormat === 'sora') {
      const target = part.id;
      if (typeof plugin.extractImages === 'function' || typeof plugin.extractPages === 'function') {
        const fn = plugin.extractImages || plugin.extractPages;
        const pages = normalizeSoraPages(await fn(target));
        if (pages.length) return { pages };
      }
      if (typeof plugin.extractStreamUrl === 'function') {
        const stream = normalizeSoraStream(await plugin.extractStreamUrl(target));
        if (stream) return stream;
      }
      return null;
    }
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
      headers: cleanHeaders(out.headers),
      subtitles: normalizeSubtitles(out.subtitles),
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
const miruItem = (n, base) => {
  const id = text(n.url || n.id || n.path);
  const cover = text(n.cover || n.image);
  const fullCover = cover && !/^https?:\/\//i.test(cover) && base ? base.replace(/\/+$/, '') + (cover.startsWith('/') ? cover : '/' + cover) : cover;
  const pageUrl = id && /^https?:\/\//i.test(id) ? id : (id && base ? base.replace(/\/+$/, '') + (id.startsWith('/') ? id : '/' + id) : '');
  return {
    id,
    title: text(n.title || n.name),
    cover: fullCover,
    summary: text(n.desc || n.description),
    year: text(n.update),
    licence: '',
    pageUrl
  };
};
const soraItem = n => {
  const href = text(n.href || n.url || n.id);
  return {
    id: href,
    title: text(n.title || n.name),
    cover: text(n.image || n.cover || n.poster),
    summary: text(n.description || n.summary),
    year: text(n.year || n.airdate),
    licence: '',
    pageUrl: /^https?:\/\//i.test(href || '') ? href : ''
  };
};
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
    miruMeta = null;
    pluginFormat = 'vellum';
    const rawCode = String(host('code') || '');
    const mm = parseMiruHeader(rawCode);
    const isMiru = !!(mm || /export\s+default\s+class\b/.test(rawCode));
    if (isMiru) {
      miruMeta = mm || {};
      const transformed = rawCode
        .replace(/export\s+default\s+class\s+([A-Za-z0-9_$]*)\s*extends\s+Extension\b/, 'class __MiruPlugin extends Extension')
        .replace(/export\s+default\s+class\s*extends\s+Extension\b/, 'class __MiruPlugin extends Extension')
        .replace(/export\s+default\s+class\s+([A-Za-z0-9_$]*)\b/, 'class __MiruPlugin')
        .replace(/export\s+default\s+class\b/, 'class __MiruPlugin');
      const run = new Function('require', 'module', 'Extension', 'const exports = module.exports = {};\n' + transformed + '\n;return typeof __MiruPlugin === "function" ? new __MiruPlugin() : exports.default;');
      plugin = run.call(globalThis, require, {}, MiruExtension);
      if (plugin && typeof plugin === 'object') {
        if (miruMeta.webSite && !plugin.baseUrl) plugin.baseUrl = miruMeta.webSite;
        if (miruMeta.webSite && !plugin.webSite) plugin.webSite = miruMeta.webSite;
        if (miruMeta.name && !plugin.name) plugin.name = miruMeta.name;
        if (miruMeta.package && !plugin.package) plugin.package = miruMeta.package;
        pluginFormat = 'miru';
        return;
      }
    }
    const soraTail = `
;if (!exports.default && typeof searchResults === 'function') {
  return {
    __sora: true,
    searchResults,
    extractDetails: typeof extractDetails === 'function' ? extractDetails : undefined,
    extractEpisodes: typeof extractEpisodes === 'function' ? extractEpisodes : undefined,
    extractChapters: typeof extractChapters === 'function' ? extractChapters : undefined,
    extractStreamUrl: typeof extractStreamUrl === 'function' ? extractStreamUrl : undefined,
    extractImages: typeof extractImages === 'function' ? extractImages : undefined,
    extractPages: typeof extractPages === 'function' ? extractPages : undefined
  };
}
return exports.default;`;
    const run = new Function('require', 'module', 'const exports = module.exports = {};\n' + rawCode + soraTail);
    plugin = run.call(globalThis, require, {});
    if (!plugin || typeof plugin !== 'object') throw new Error('No plugin in this file');
    if (plugin.__sora) pluginFormat = 'sora';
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
