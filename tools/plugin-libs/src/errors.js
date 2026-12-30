// The error helpers of LNReader (MIT licence, see LICENSES.txt), kept to the same names and results,
// because plugins compare the codes.
export const PluginError = {
  Captcha: 'Captcha error, please open in webview',
  Cloudflare: 'Cloudflare is blocking requests. Try again later.',
  RateLimited: 'Too many requests (429). Please try again later.',
  NotFound: 'Content not found (404), it may have been removed from this source.',
  NovelNotFound: 'Novel not found (404), it may have been removed from this source.',
  ChapterNotFound: 'Chapter not found (404), it may have been removed from this source.',
  AuthRequired: 'Authentication required. Please log in via WebView.',
  EmptyContent: 'No readable content was found.',
  InvalidResponse: 'Invalid response from source.',
  NetworkError: 'Could not reach site, please try to open in webview.'
};
const CODES = Object.values(PluginError);
const BY_STATUS = {
  401: PluginError.AuthRequired, 403: PluginError.Cloudflare, 404: PluginError.NotFound,
  429: PluginError.RateLimited, 503: PluginError.Cloudflare
};
const CHECK_TITLES = [
  'bot verification', 'you are being redirected...', 'un instant...', 'one moment...', 'just a moment...',
  'redirecting...', 'attention required! | cloudflare'
];

function hostBase(url) {
  const match = String(url).match(/^https?:\/\/([^/?#]+)/i);
  const parts = (match ? match[1] : '').toLowerCase().replace(/^www\./, '').split('.');
  if (parts.length > 1) parts.pop();
  return parts.join('.');
}

export function createPluginError(code, options) {
  const error = new Error((options && options.message) || code);
  error.name = 'PluginError';
  error.code = code;
  if (options && options.status !== undefined) error.status = options.status;
  if (options && options.url) error.url = options.url;
  return error;
}

export function httpError(status, message, url) {
  const code = BY_STATUS[status] || PluginError.NetworkError;
  return createPluginError(code, { status, message: message || code, url });
}

export function checkResponse(response, options) {
  if (response.ok || (options && options.search && response.status === 404)) return response;
  if (response.status === 404 && options && options.notFoundCode) {
    throw createPluginError(options.notFoundCode, { status: 404, message: options.message, url: response.url });
  }
  throw httpError(response.status, options && options.message, response.url);
}

export function isChallengeHtml(html, asked, got) {
  if (asked && got) {
    const a = hostBase(asked), b = hostBase(got);
    if (a && b && a !== b) return true;
  }
  const match = String(html).match(/<title[^>]*>([^<]*)<\/title>/i);
  const title = match ? match[1].trim().toLowerCase() : '';
  return !!title && (CHECK_TITLES.includes(title) || /\bcloudflare\b/i.test(title));
}

export function assertNoChallenge(html, asked, got, message) {
  if (isChallengeHtml(html, asked, got)) throw createPluginError(PluginError.Captcha, { status: 403, message, url: got || asked });
}

export const isPluginError = e => e instanceof Error && typeof e.code === 'string' && CODES.includes(e.code);
