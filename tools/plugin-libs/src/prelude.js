// Runs before every other helper. It takes the one door to the app out of the global scope and adds the
// small part of a browser that plugins count on. Nothing here is trusted by the app: every limit is
// checked again on the other side of the door.
import 'core-js/actual/url';
import 'core-js/actual/url-search-params';
import 'core-js/actual/atob';
import 'core-js/actual/btoa';

const door = globalThis.__host;
delete globalThis.__host;

/** Asks the app for something. An answer that starts with "!" is a refusal, with the reason after it. */
export function host(op, arg) {
  const answer = door(String(op), arg === undefined ? '' : String(arg));
  if (typeof answer !== 'string') return undefined;
  if (answer[0] === '!') throw new Error(answer.slice(1));
  return answer[0] === '=' ? answer.slice(1) : undefined;
}

export const send = (op, value) => host(op, JSON.stringify(value));

const define = (name, value) =>
  Object.defineProperty(globalThis, name, { value, writable: true, configurable: true, enumerable: false });

define('global', globalThis);
define('self', globalThis);
const quiet = () => undefined;
define('console', { log: quiet, info: quiet, warn: quiet, error: quiet, debug: quiet, trace: quiet });

// ---- bytes ----

const ABC = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
const REV = new Uint8Array(128);
for (let i = 0; i < 64; i++) REV[ABC.charCodeAt(i)] = i;

export function toBase64(bytes) {
  const parts = [];
  let out = '';
  for (let i = 0; i < bytes.length; i += 3) {
    const a = bytes[i], b = bytes[i + 1], c = bytes[i + 2];
    out += ABC[a >> 2] + ABC[((a & 3) << 4) | (b >> 4)] +
      (i + 1 < bytes.length ? ABC[((b & 15) << 2) | (c >> 6)] : '=') +
      (i + 2 < bytes.length ? ABC[c & 63] : '=');
    if (out.length > 8192) { parts.push(out); out = ''; }
  }
  parts.push(out);
  return parts.join('');
}

export function fromBase64(text) {
  let end = text.length;
  while (end > 0 && text[end - 1] === '=') end--;
  const out = new Uint8Array((end * 3) >> 2);
  let at = 0;
  for (let i = 0; i < end; i += 4) {
    const n = (REV[text.charCodeAt(i)] << 18) | (REV[text.charCodeAt(i + 1)] << 12) |
      ((i + 2 < end ? REV[text.charCodeAt(i + 2)] : 0) << 6) | (i + 3 < end ? REV[text.charCodeAt(i + 3)] : 0);
    if (at < out.length) out[at++] = n >> 16;
    if (at < out.length) out[at++] = (n >> 8) & 255;
    if (at < out.length) out[at++] = n & 255;
  }
  return out;
}

export function viewOf(data) {
  if (data instanceof ArrayBuffer) return new Uint8Array(data);
  if (ArrayBuffer.isView(data)) return new Uint8Array(data.buffer, data.byteOffset, data.byteLength);
  return Uint8Array.from(data || []);
}

export const encodeText = (text, charset) => fromBase64(send('enc', { charset: charset || 'utf-8', text: String(text) }) || '');
export const decodeBytes = (bytes, charset) => send('dec', { charset: charset || 'utf-8', data: toBase64(viewOf(bytes)) }) || '';

define('TextEncoder', class TextEncoder {
  get encoding() { return 'utf-8'; }
  encode(text = '') { return encodeText(text); }
});
define('TextDecoder', class TextDecoder {
  constructor(charset = 'utf-8') { this.encoding = String(charset).toLowerCase(); }
  decode(data) { return data === undefined ? '' : decodeBytes(data, this.encoding); }
});

// ---- waiting ----

const timers = new Map();
let nextTimer = 1;
function later(run, ms, args, again) {
  const id = nextTimer++;
  timers.set(id, { run, args, again, ms: Math.max(0, Number(ms) || 0) });
  send('timer', { id, ms: timers.get(id).ms });
  return id;
}
const forget = id => { if (timers.delete(id)) host('untimer', id); };
define('setTimeout', (run, ms, ...args) => later(run, ms, args, false));
define('setInterval', (run, ms, ...args) => later(run, Math.max(10, Number(ms) || 0), args, true));
define('setImmediate', (run, ...args) => later(run, 0, args, false));
define('clearTimeout', forget);
define('clearInterval', forget);
define('clearImmediate', forget);
if (typeof globalThis.queueMicrotask !== 'function') define('queueMicrotask', run => { Promise.resolve().then(run); });
export function ring(id) {
  const timer = timers.get(id);
  if (!timer) return;
  if (timer.again) send('timer', { id, ms: timer.ms }); else timers.delete(id);
  if (typeof timer.run === 'function') timer.run(...timer.args);
}
