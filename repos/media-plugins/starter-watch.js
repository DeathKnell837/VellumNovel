// Starter Watch plugin for VellumNovel (Blender open movies on Wikimedia Commons, CC BY).
// Runs closed-in inside VellumNovel's QuickJS sandbox.

const { fetchText } = require('@libs/fetch');

const API = 'https://commons.wikimedia.org/w/api.php';
const UA = { 'User-Agent': 'VellumNovel/2.5.1 (Android app; https://github.com/DeathKnell837/VellumNovel)' };

function cleanText(raw, max) {
  return String(raw || '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim().slice(0, max || 400);
}

function parseVideos(json) {
  const pages = (json && json.query && json.query.pages) || {};
  return Object.values(pages)
    .map(p => {
      const ii = Array.isArray(p.imageinfo) ? p.imageinfo[0] : null;
      if (!ii || ii.mediatype !== 'VIDEO') return null;
      const meta = ii.extmetadata || {};
      const fileName = String(p.title || '').replace(/^File:/, '');
      const title = cleanText(meta.ObjectName && meta.ObjectName.value, 120) || fileName.replace(/\.[^.]+$/, '');
      return {
        id: fileName,
        title,
        cover: ii.thumburl || '',
        summary: cleanText(meta.ImageDescription && meta.ImageDescription.value, 400),
        licence: cleanText(meta.LicenseShortName && meta.LicenseShortName.value, 40),
        year: cleanText(meta.DateTimeOriginal && meta.DateTimeOriginal.value, 20).slice(0, 4),
        pageUrl: ii.descriptionurl || ''
      };
    })
    .filter(Boolean)
    .sort((a, b) => a.title.localeCompare(b.title));
}

exports.default = {
  id: 'starter-blender',
  name: 'Blender open movies (starter)',
  kind: 'movie', // manga, manhwa, anime or movie
  site: 'https://commons.wikimedia.org',
  lang: 'en',
  version: '1.0.0',

  imageRequestInit: {
    headers: UA
  },

  async list(page) {
    if (page !== 1) return [];
    const url = `${API}?action=query&format=json&prop=imageinfo&iiprop=url|extmetadata|mediatype&iiurlwidth=480&generator=categorymembers&gcmtitle=Category:Blender%20movies&gcmtype=file&gcmlimit=20`;
    const raw = await fetchText(url, { headers: UA });
    return raw ? parseVideos(JSON.parse(raw)) : [];
  },

  async search(words, page) {
    if (page !== 1) return [];
    const q = encodeURIComponent(`${words} incategory:"Blender movies"`);
    const url = `${API}?action=query&format=json&prop=imageinfo&iiprop=url|extmetadata|mediatype&iiurlwidth=480&generator=search&gsrsearch=${q}&gsrnamespace=6&gsrlimit=15`;
    const raw = await fetchText(url, { headers: UA });
    return raw ? parseVideos(JSON.parse(raw)) : [];
  },

  async parts(item) {
    return [{ id: item.id, title: 'Play', index: 0 }];
  },

  async open(item) {
    const title = encodeURIComponent(`File:${item.id}`);
    const url = `${API}?action=query&format=json&titles=${title}&prop=videoinfo&viprop=derivatives|url`;
    const raw = await fetchText(url, { headers: UA });
    if (!raw) throw new Error('Could not load video details');
    const pages = (JSON.parse(raw).query || {}).pages || {};
    const first = Object.values(pages)[0];
    const vi = first && Array.isArray(first.videoinfo) ? first.videoinfo[0] : null;
    if (!vi) throw new Error('Video not found');
    const copies = (vi.derivatives || []).filter(d => String(d.src || '').startsWith('https://') && String(d.type || '').startsWith('video/webm'));
    const under720 = copies.filter(d => d.height > 0 && d.height <= 720).sort((a, b) => b.height - a.height);
    const pick = under720[0] || copies[0];
    const src = (pick && pick.src) || String(vi.url || '').split('?')[0];
    return {
      video: src,
      downloadable: true,
      fileName: src.split('/').pop() || 'movie.webm'
    };
  }
};
