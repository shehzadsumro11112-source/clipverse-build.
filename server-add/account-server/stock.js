// Stock photos + videos for the ClipVerse editor (moved here from the website, where /api/stock was never switched on).
//   GET /stock?type=photo|video&q=<words>   -> { items: [{ id, thumb, url, user, page, w, h, sec, source }] }
// With PIXABAY_API_KEY in .env: Pixabay photos + videos (free to use, no credit needed).
// Without it: photos from Openverse (CC0 / CC BY / Public Domain), and videos say that the key is missing.

const OV = 'https://api.openverse.org/v1/images/';

export function createStock({ env = process.env, doFetch = fetch, now = () => Date.now() } = {}) {
  const cache = new Map();
  const keep = (k, v) => { cache.set(k, { at: now() + 6 * 3600_000, v }); if (cache.size > 300) cache.delete(cache.keys().next().value); return v; };
  const fresh = k => { const c = cache.get(k); return c && c.at > now() ? c.v : undefined; };
  const key = () => String(env.PIXABAY_API_KEY || '').replace(/^[\s"']+|[\s"']+$/g, '');

  async function pixabay(type, q) {
    const base = type === 'video' ? 'https://pixabay.com/api/videos/' : 'https://pixabay.com/api/';
    const url = `${base}?key=${encodeURIComponent(key())}&q=${encodeURIComponent(q)}&per_page=30&safesearch=true&order=popular` + (type === 'photo' ? '&image_type=photo' : '');
    const r = await doFetch(url, { signal: AbortSignal.timeout(15000) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw Object.assign(new Error(r.status === 400 || r.status === 401 ? 'The Pixabay key on the server is wrong.' : `Stock service error (${r.status})`), { status: 502 });
    return (j.hits || []).map(h => {
      if (type === 'photo') {
        const thumb = h.previewURL || h.webformatURL, file = h.largeImageURL || h.webformatURL;
        return thumb && file ? { id: 'px' + h.id, thumb, url: file, user: h.user || '', page: h.pageURL || '', w: h.imageWidth || 0, h: h.imageHeight || 0, sec: 0, source: 'Pixabay' } : null;
      }
      const v = h.videos || {};
      const pick = (v.medium && v.medium.url && (v.medium.size || 0) <= 80 * 1024 * 1024) ? v.medium : (v.small && v.small.url ? v.small : v.tiny);
      const th = (v.medium && v.medium.thumbnail) || (v.small && v.small.thumbnail) || (v.tiny && v.tiny.thumbnail);
      return pick && pick.url && th ? { id: 'px' + h.id, thumb: th, url: pick.url, user: h.user || '', page: h.pageURL || '', w: pick.width || 0, h: pick.height || 0, sec: h.duration || 0, source: 'Pixabay' } : null;
    }).filter(Boolean);
  }

  async function openverse(q) {
    const url = `${OV}?q=${encodeURIComponent(q || 'nature')}&license=cc0,by,pdm&page_size=30&mature=false`;
    const r = await doFetch(url, { headers: { 'user-agent': 'ClipVerse/1.0 (policy.clipverse.click)' }, signal: AbortSignal.timeout(15000) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw Object.assign(new Error(r.status === 429 ? 'Too many searches. Wait a minute.' : `Stock service error (${r.status})`), { status: r.status === 429 ? 429 : 502 });
    return (j.results || []).map(o => o.url && (o.thumbnail || o.url) ? {
      id: 'ov' + o.id, thumb: o.thumbnail || o.url, url: o.url, user: o.creator || '', page: o.foreign_landing_url || '',
      w: o.width || 0, h: o.height || 0, sec: 0, source: 'Openverse',
    } : null).filter(Boolean);
  }

  return {
    hasKey: () => !!key(),
    async search(type, q) {
      type = type === 'video' ? 'video' : 'photo';
      q = String(q || '').trim().slice(0, 100);
      const k = `${type}:${key() ? 'p' : 'o'}:${q.toLowerCase()}`;
      const hit = fresh(k);
      if (hit) return hit;
      if (key()) return keep(k, { items: await pixabay(type, q) });
      if (type === 'video') throw Object.assign(new Error('Stock videos are not switched on yet (the server needs its free Pixabay key).'), { status: 503 });
      return keep(k, { items: await openverse(q) });
    },
  };
}
