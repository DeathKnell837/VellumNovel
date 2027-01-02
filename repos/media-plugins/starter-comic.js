// Starter Comics plugin for VellumNovel (CC BY 4.0 Pepper&Carrot).
// Runs closed-in inside VellumNovel's QuickJS sandbox.

const { fetchText } = require('@libs/fetch');

const BASE = 'https://www.peppercarrot.com/0_sources/';
const SERIES = {
  id: 'peppercarrot',
  title: 'Pepper&Carrot',
  cover: BASE + 'ep01_Potion-of-Flight/low-res/en_Pepper-and-Carrot_by-David-Revoy_E01P01.jpg',
  summary: 'Pepper, a young witch, and her cat Carrot, in a world of magic and potions. By David Revoy.',
  licence: 'CC BY 4.0',
  pageUrl: 'https://www.peppercarrot.com/en/'
};

async function loadEpisodes() {
  const raw = await fetchText(BASE + 'episodes-v1.json');
  if (!raw) throw new Error('Could not load episode list');
  return JSON.parse(raw);
}

exports.default = {
  id: 'starter-peppercarrot',
  name: 'Pepper&Carrot (starter)',
  kind: 'manga', // manga, manhwa, anime or movie
  site: 'https://www.peppercarrot.com',
  lang: 'en',
  version: '1.0.0',

  // Optional headers sent only for images from this plugin's site.
  imageRequestInit: {
    headers: {
      Referer: 'https://www.peppercarrot.com/'
    }
  },

  async list(page) {
    return page === 1 ? [SERIES] : [];
  },

  async search(words, page) {
    if (page !== 1) return [];
    const q = String(words || '').toLowerCase();
    return ('pepper&carrot'.includes(q) || q.includes('pepper') || q.includes('carrot')) ? [SERIES] : [];
  },

  async parts(item) {
    const episodes = await loadEpisodes();
    return episodes.map((e, i) => {
      const name = String(e.name || '');
      const label = name.includes('_') ? name.split('_').slice(1).join(' ').replace(/-/g, ' ') : name;
      return {
        id: name,
        title: `Episode ${i + 1}: ${label}`,
        index: i
      };
    });
  },

  async open(item, part) {
    const episodes = await loadEpisodes();
    const ep = episodes.find(e => e.name === part.id);
    if (!ep || !ep.pages) throw new Error('Episode not found');
    const numeric = Object.keys(ep.pages).filter(k => /^\d+$/.test(k)).sort((a, b) => Number(a) - Number(b));
    const order = ['title', ...numeric, 'credits'];
    const pages = order
      .map(k => ep.pages[k])
      .filter(Boolean)
      .map(file => `${BASE}${part.id}/low-res/en_${file}`);
    return { pages };
  }
};
