# VellumNovel Extension Repositories

VellumNovel uses **safe, declarative JSON extension repos** inspired by Tachiyomi/Mihon — no APK installs and no arbitrary remote code execution.

## Add a Repository (Tachiyomi-style)

1. Open **VellumNovel → Discover → Extensions**.
2. Tap **+ Repo** and paste a repository `index.json` URL.
3. Tap **Install** (or **Update** when a source bumps `version`) on any source in the repo.

**Official Example Repo URL:**
```
https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/docs/extensions/index.json
```

**One-Tap Deep Links (from any browser or README):**
- Add a repo: `vellumnovel://add-repo?url=https://example.com/index.json`
- Import a single source JSON: `vellumnovel://add-source?url=https://example.com/source.json`

## Create Your Own Custom Source In-App

No coding needed:
1. Open **Discover → Extensions → + Custom**.
2. Paste the site URL and tap **Detect** (auto-detects **Madara / WordPress**, **Novel Catalog**, or **Blog / Web Serial** layouts).
3. Tap **Test Live** to verify item count, latency, and chapters.
4. Tap **Save & Install** — it immediately appears in Discover, search, updates, and migration.
5. Tap **JSON** on any installed extension to copy and share its spec with friends or publish it in your own GitHub repo.

## JSON Schema (`index.json`)

```json
{
  "name": "My Novel Repo",
  "description": "Short description",
  "sources": [
    {
      "id": "my_source",
      "name": "My Source",
      "shortName": "MySrc",
      "iconLabel": "MS",
      "accentColor": "#8B5CF6",
      "version": 1,
      "lang": "en",
      "baseUrl": "https://example.com",
      "browseUrl": "{baseUrl}/novels?page={page}&sort={sort}",
      "searchUrl": "{baseUrl}/search?q={query}&page={page}",
      "searchMethod": "GET",
      "listItemSelector": ".novel-card",
      "listTitleSelector": "a.title",
      "listUrlSelector": "a.title",
      "listCoverSelector": "img",
      "detailTitleSelector": "h1",
      "detailSynopsisSelector": ".synopsis",
      "chapterItemSelector": ".chapters li a",
      "skipChapterSelector": ".locked, .vip",
      "reverseChapters": false,
      "contentSelector": ".chapter-content",
      "removeSelectors": [".ads", ".sharedaddy"],
      "supportsPagination": true
    }
  ]
}
```

### Supported URL Placeholders
`{baseUrl}`, `{page}`, `{query}` (URL-encoded), `{rawQuery}`, `{sort}`, `{tag}`, `{novelUrl}`, `{novelId}`, `{slug}`.

### Notes
- Extension IDs are automatically prefixed with `ext_` so they never collide with built-in sources.
- Leave `contentSelector` empty to automatically use VellumNovel's built-in readability article extractor (`WebArticleExtractor`).
- `VellumNovel` intentionally rejects Tachiyomi APK repos and LNReader JS plugin repos for security, and shows clear guidance when those URLs are pasted.
