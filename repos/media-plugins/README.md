# Comics & Watch plugins for VellumNovel

VellumNovel uses the same sandboxed JavaScript plugin engine for **Comics** (`manga`, `manhwa`) and **Watch** (`anime`, `movie`) as it does for Novels.

Plugins run inside an isolated QuickJS runtime with:
- **No access** to your novel library, phone files, or other sites' logins.
- **Public internet only** (private/LAN/`file://` addresses are blocked on every request, redirect, image, video, and web page).
- **Cookie-free images** (`cover` and comic `pages` load without app cookies).
- **Memory and time caps** (96 MB RAM, 1 MB stack, strict per-call timeouts).

## 1. Host a plugin repo on GitHub

1. Create a public repository on GitHub.
2. Add `plugins.json` and your `.js` plugin files (see `plugins.json`, `starter-comic.js`, and `starter-watch.js` in this folder).
3. In VellumNovel: **More → Sources → Comics** or **Watch → Add another repo**, paste your repo link (or the **Raw** link to `plugins.json`), and tap **Show its plugins**.
4. Open any plugin and tap **Try it** to verify it lists titles, chapters/episodes, covers, and pages/video before installing.

## 2. `plugins.json` format

```json
{
  "name": "My Comics & Watch plugins",
  "version": 1,
  "plugins": [
    {
      "id": "my-comic-plugin",
      "name": "My Comic Site",
      "kind": "manga",
      "site": "https://example.com",
      "lang": "en",
      "version": "1.0.0",
      "url": "my-comic.js"
    }
  ]
}
```

- `id`: unique letters/numbers/`-`/`_` (no spaces or `..`).
- `kind`: `manga`, `manhwa`, `anime`, or `movie`.
- `site`: the single origin whose cookies may be shared with this plugin. Must match `exports.default.site` inside the `.js` file.
- `url`: relative to `plugins.json` or a full `https://` URL.

## 3. Plugin API (`.js`)

Export an object on `exports.default`:

```js
const { fetchText } = require('@libs/fetch');

exports.default = {
  id: 'my-comic-plugin',
  name: 'My Comic Site',
  kind: 'manga',
  site: 'https://example.com',
  lang: 'en',
  version: '1.0.0',

  // Optional headers for cover/page images (only sent to this plugin's site, except Referer).
  imageRequestInit: { headers: { Referer: 'https://example.com/' } },

  async list(page) {
    return [{ id: '1', title: 'Example', cover: 'https://example.com/cover.jpg', summary: '', year: '2026', pageUrl: 'https://example.com/1' }];
  },

  async search(words, page) {
    return [];
  },

  // You may also name this `chapters` or `episodes`.
  async parts(item) {
    return [{ id: 'ch1', title: 'Chapter 1', index: 0, detail: '' }];
  },

  async open(item, part) {
    // Return ONE of:
    return { pages: ['https://example.com/p1.jpg', 'https://example.com/p2.jpg'], downloadable: false };
    // return { video: 'https://example.com/ep1.mp4', subtitles: [{ url: '...', label: 'English', lang: 'en' }], downloadable: false };
    // return { youtube: 'dQw4w9WgXcQ' };
    // return { web: 'https://example.com/watch/1' };
  }
};
```

### Downloads

The app shows a Download button only when copies are allowed. Give the title a `licence` in `list` and `search` (for example `'CC BY 4.0'`), and return `downloadable: true` from `open`. This works for `pages` and for a direct `video` file. Leave both out when the makers did not allow copies.

## 4. Available `require()` helpers

- `cheerio` (`load`) — HTML parsing
- `htmlparser2` (`Parser`)
- `dayjs`
- `urlencode` (`encode`, `decode`)
- `@libs/fetch` (`fetchApi`, `fetchText`, `fetchFile`)
- `@libs/storage` (`storage` — private per-plugin key-value store)
- `@libs/isAbsoluteUrl` (`isUrlAbsolute`)
- `@libs/utils` (`utf8ToBytes`, `bytesToUtf8`)

When you update a plugin on GitHub, raise `version` in both `plugins.json` and the `.js` file, then tap **Refresh** on the repo inside VellumNovel.
