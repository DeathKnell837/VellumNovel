# Source files

A source file tells VellumNovel how to read one more novel site. It is plain text and can't run any code.
Only make or share files for sites that have the right to show their novels.

## Add one

1. Open **More > Sources > Add a source**.
2. Paste the web address of a source file, or pick a file on the phone. A file with several sources becomes a list to pick from.

Example list: `https://raw.githubusercontent.com/DeathKnell837/VellumNovel/main/docs/extensions/index.json`

Links that open the app with the address filled in:
- `vellumnovel://add-repo?url=https://example.com/index.json`
- `vellumnovel://add-source?url=https://example.com/source.json`

The address of a novel site itself often works too: the app looks at the page and keeps the source when it finds novels.
To pass a source on, open it in **More > Sources** and tap **Copy for a friend**.

## What is in the file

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
