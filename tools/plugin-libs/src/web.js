// The part of fetch and its friends that plugins use. Every request goes through the app.
import { host, send, toBase64, fromBase64, viewOf, encodeText, decodeBytes } from './prelude.js';

const define = (name, value) =>
  Object.defineProperty(globalThis, name, { value, writable: true, configurable: true, enumerable: false });

export class Headers {
  constructor(init) {
    this._map = new Map();
    if (!init) return;
    if (init instanceof Headers) init.forEach((v, k) => this.append(k, v));
    else if (typeof init[Symbol.iterator] === 'function') for (const [k, v] of init) this.append(k, v);
    else for (const k of Object.keys(init)) this.append(k, init[k]);
  }
  append(k, v) { const n = String(k).toLowerCase(); this._map.set(n, this._map.has(n) ? this._map.get(n) + ', ' + v : String(v)); }
  set(k, v) { this._map.set(String(k).toLowerCase(), String(v)); }
  get(k) { const v = this._map.get(String(k).toLowerCase()); return v === undefined ? null : v; }
  has(k) { return this._map.has(String(k).toLowerCase()); }
  delete(k) { this._map.delete(String(k).toLowerCase()); }
  forEach(f, self) { this._map.forEach((v, k) => f.call(self, v, k, this)); }
  keys() { return this._map.keys(); }
  values() { return this._map.values(); }
  entries() { return this._map.entries(); }
  [Symbol.iterator]() { return this._map.entries(); }
}

export class Blob {
  constructor(parts = [], options = {}) {
    const views = parts.map(p => (p instanceof Blob ? p._bytes : typeof p === 'string' ? encodeText(p) : viewOf(p)));
    this._bytes = new Uint8Array(views.reduce((n, v) => n + v.length, 0));
    let at = 0;
    for (const v of views) { this._bytes.set(v, at); at += v.length; }
    this.type = String(options.type || '');
  }
  get size() { return this._bytes.length; }
  async arrayBuffer() { return this._bytes.slice().buffer; }
  async text() { return decodeBytes(this._bytes); }
  slice(from, to, type) { return new Blob([this._bytes.slice(from, to)], { type }); }
}

class FileReader {
  constructor() { this.readyState = 0; this.result = null; this.error = null; }
  _read(work) {
    this.readyState = 1;
    Promise.resolve().then(() => {
      let event = 'onload';
      try { this.result = work(); } catch (e) { this.error = e; event = 'onerror'; }
      this.readyState = 2;
      if (typeof this[event] === 'function') this[event]({ target: this });
      if (typeof this.onloadend === 'function') this.onloadend({ target: this });
    });
  }
  readAsText(blob, charset) { this._read(() => decodeBytes(blob._bytes, charset)); }
  readAsArrayBuffer(blob) { this._read(() => blob._bytes.slice().buffer); }
  readAsDataURL(blob) { this._read(() => `data:${blob.type || 'application/octet-stream'};base64,${toBase64(blob._bytes)}`); }
  readAsBinaryString(blob) { this._read(() => atob(toBase64(blob._bytes))); }
  abort() {}
}

export class FormData {
  constructor() { this._list = []; }
  append(k, v) { this._list.push([String(k), v instanceof Blob ? v : String(v)]); }
  set(k, v) { this.delete(k); this.append(k, v); }
  get(k) { const f = this._list.find(e => e[0] === k); return f ? f[1] : null; }
  getAll(k) { return this._list.filter(e => e[0] === k).map(e => e[1]); }
  has(k) { return this._list.some(e => e[0] === k); }
  delete(k) { this._list = this._list.filter(e => e[0] !== k); }
  forEach(f) { this._list.forEach(([k, v]) => f(v, k, this)); }
  entries() { return this._list[Symbol.iterator](); }
  [Symbol.iterator]() { return this.entries(); }
}

const stopError = () => Object.assign(new Error('Aborted'), { name: 'AbortError' });
class AbortSignal {
  constructor() { this.aborted = false; this.reason = undefined; this.onabort = null; this._on = []; }
  addEventListener(kind, run) { if (kind === 'abort') this._on.push(run); }
  removeEventListener(kind, run) { this._on = this._on.filter(r => r !== run); }
  throwIfAborted() { if (this.aborted) throw this.reason; }
  static timeout(ms) { const c = new AbortController(); setTimeout(() => c.abort(), ms); return c.signal; }
}
class AbortController {
  constructor() { this.signal = new AbortSignal(); }
  abort(reason) {
    const s = this.signal;
    if (s.aborted) return;
    s.aborted = true;
    s.reason = reason === undefined ? stopError() : reason;
    if (typeof s.onabort === 'function') s.onabort({ target: s });
    s._on.slice().forEach(run => run({ target: s }));
  }
}

export class Response {
  constructor(id, head) {
    this._id = id;
    this._head = head;
    this.status = head.status;
    this.ok = head.status >= 200 && head.status < 300;
    this.statusText = head.statusText || '';
    this.url = head.url;
    this.redirected = !!head.redirected;
    this.type = 'basic';
    this.bodyUsed = false;
    this.headers = new Headers(head.headers);
  }
  async text() { return send('body', { id: this._id, as: 'text' }) || ''; }
  async json() { return JSON.parse(await this.text()); }
  async arrayBuffer() { return this._bytes().buffer; }
  async blob() { return new Blob([this._bytes()], { type: this.headers.get('content-type') || '' }); }
  clone() { return new Response(this._id, this._head); }
  _bytes() { return fromBase64(send('body', { id: this._id, as: 'base64' }) || ''); }
}

const waiting = new Map();
let nextRequest = 1;

function bodyOf(body, headers) {
  if (body === undefined || body === null) return null;
  if (body instanceof FormData) {
    const mark = '----vellum' + Math.random().toString(16).slice(2) + Date.now().toString(16);
    const parts = [];
    for (const [k, v] of body._list) {
      const name = k.replace(/"/g, '%22').replace(/[\r\n]+/g, ' ');
      if (v instanceof Blob) {
        parts.push(`--${mark}\r\nContent-Disposition: form-data; name="${name}"; filename="blob"\r\nContent-Type: ${v.type || 'application/octet-stream'}\r\n\r\n`, v, '\r\n');
      } else parts.push(`--${mark}\r\nContent-Disposition: form-data; name="${name}"\r\n\r\n${v}\r\n`);
    }
    parts.push(`--${mark}--\r\n`);
    headers.set('content-type', 'multipart/form-data; boundary=' + mark);
    return { base64: toBase64(new Blob(parts)._bytes) };
  }
  if (body instanceof URLSearchParams) {
    if (!headers.has('content-type')) headers.set('content-type', 'application/x-www-form-urlencoded;charset=UTF-8');
    return { text: body.toString() };
  }
  if (body instanceof Blob) return { base64: toBase64(body._bytes) };
  if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) return { base64: toBase64(viewOf(body)) };
  if (!headers.has('content-type')) headers.set('content-type', 'text/plain;charset=UTF-8');
  return { text: String(body) };
}

export function fetch(input, init) {
  return new Promise((resolve, reject) => {
    const options = init || {};
    const signal = options.signal;
    if (signal && signal.aborted) throw signal.reason;
    const headers = new Headers(options.headers);
    const body = bodyOf(options.body, headers);
    const id = nextRequest++;
    waiting.set(id, { resolve, reject });
    if (signal) signal.addEventListener('abort', () => { if (waiting.delete(id)) { host('stop', id); reject(signal.reason); } });
    try {
      send('fetch', {
        id, url: String(input && input.url ? input.url : input), method: String(options.method || 'GET').toUpperCase(),
        headers: [...headers], body, manual: options.redirect === 'manual'
      });
    } catch (e) { waiting.delete(id); throw e; }
  });
}

export function arrived(id) {
  const one = waiting.get(id);
  if (!one) return;
  waiting.delete(id);
  const head = JSON.parse(send('head', { id }));
  if (head.error) one.reject(new TypeError(head.error)); else one.resolve(new Response(id, head));
}

export const forgetRequests = () => waiting.clear();

for (const [name, value] of Object.entries({ Headers, Blob, FileReader, FormData, AbortSignal, AbortController, Response, fetch })) define(name, value);
