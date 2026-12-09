// ClipVerse stock photos + videos for the editor: /api/stock   (Vercel serverless function: put this file in the website repo as api/stock.js)
//   GET ?type=photo|video&q=<words>   -> { items: [{ id, thumb, url, user, page, w, h, sec }] }     (no q = popular)
//
// Vercel -> Project -> Settings -> Environment Variables (then Redeploy):
//   PIXABAY_API_KEY   your key from https://pixabay.com/api/docs/  (logged in: shown in the green box)
//
// Pixabay rules kept: responses are cached 24 hours, results show "Pixabay" as the source in the app, files are downloaded into the app.

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  if (req.method === 'OPTIONS') return res.status(204).end();
  const key = String(process.env.PIXABAY_API_KEY || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');
  if (!key) return res.status(500).json({ error: true, message: 'Server is missing PIXABAY_API_KEY' });
  try {
    const type = String((req.query && req.query.type) || 'photo') === 'video' ? 'video' : 'photo';
    const q = String((req.query && req.query.q) || '').trim().slice(0, 100);
    const base = type === 'video' ? 'https://pixabay.com/api/videos/' : 'https://pixabay.com/api/';
    const url = base + '?key=' + encodeURIComponent(key) + '&q=' + encodeURIComponent(q) + '&per_page=30&safesearch=true&order=popular' +
      (type === 'photo' ? '&image_type=photo' : '');
    const r = await fetch(url);
    const j = await r.json().catch(() => ({}));
    if (!r.ok) return res.status(502).json({ error: true, message: 'Stock service error (' + r.status + ')' });
    const items = (j.hits || []).map(h => {
      if (type === 'photo') {
        const thumb = h.previewURL || h.webformatURL, file = h.largeImageURL || h.webformatURL;
        return thumb && file ? { id: String(h.id), thumb, url: file, user: h.user || '', page: h.pageURL || '', w: h.imageWidth || 0, h: h.imageHeight || 0, sec: 0 } : null;
      }
      const v = h.videos || {};
      // medium (about 720p) unless it is very large, else small
      const pick = (v.medium && v.medium.url && (v.medium.size || 0) <= 80 * 1024 * 1024) ? v.medium : (v.small && v.small.url ? v.small : v.tiny);
      const th = (v.medium && v.medium.thumbnail) || (v.small && v.small.thumbnail) || (v.tiny && v.tiny.thumbnail);
      return pick && pick.url && th ? { id: String(h.id), thumb: th, url: pick.url, user: h.user || '', page: h.pageURL || '', w: pick.width || 0, h: pick.height || 0, sec: h.duration || 0 } : null;
    }).filter(Boolean);
    res.setHeader('Cache-Control', 's-maxage=86400');
    return res.status(200).json({ items });
  } catch (e) {
    return res.status(500).json({ error: true, message: String(e && e.message || e) });
  }
};
