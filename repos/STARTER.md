# Make your own VellumNovel repo

A repo is one JSON file that lists sources for Comics and Watch. The app reads it; it never runs code from it.

## Start from the starter repo

1. Open `repos/starter.json` in this project and copy all of it.
2. On GitHub, make a new public repository (or use one you have) and add a file, for example `my-repo.json`. Paste the text and save.
3. Open the file on GitHub and press **Raw**. Copy that address. It starts with `https://raw.githubusercontent.com/`.
4. In the app: Comics or Watch, **Browse**, then **+ Add by repo link** (or More, Comics and Watch sources). Paste the link and tap **Add repo**.

To change it later, edit the file on GitHub, then in the app take the repo out and add it again.

## What each source needs

Every source has:

- `id`: a short name only you use, like `my-films`. No two the same.
- `name`: what the app shows.
- `kind`: `manga`, `manhwa`, `anime` or `movie`. Manga and manhwa show in Comics, anime and movie in Watch.
- `type`: one of the five below.
- `url`: the source's home page, starting with `https://`.
- `note` (optional): one line the app shows under the source.
- `mature` (optional): `true` for 18+ titles. They stay hidden until 18+ is switched on.
- `onByDefault` (optional): `false` to add it switched off.

The five types:

| type | What it does | Extra field |
|---|---|---|
| `site` | Opens the site inside the app, in its own reader or player. The app doesn't list its titles. | `searchUrl` (optional), the site's search address with `{q}` where the words go |
| `archive` | Lists Internet Archive items and plays or reads them in the app. Only items marked public domain or Creative Commons show. | `query`, an Internet Archive search such as `collection:(feature_films) AND year:[1920 TO 1929]` |
| `youtube` | Lists a YouTube channel's newest videos and plays them in YouTube's own player. | `channelId`, the channel's id, starting with `UC` |
| `commons` | Lists the films in one Wikimedia Commons category and plays them in the app. | `query`, the category name, such as `Blender movies` |
| `peppercarrot` | The Pepper&Carrot webcomic, read in the app. | none |

If a link can't be added, the app says why: not JSON, a web page instead of the Raw file, a missing `name` or `sources`, or which source has a wrong field.

Tachiyomi, Mihon and Aniyomi extension lists can't be added. They list add-on apps made for those readers, not sources.
