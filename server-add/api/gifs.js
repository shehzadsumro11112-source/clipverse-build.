// ClipVerse GIF search for the editor: /api/gifs   (Vercel serverless function: put this file in the website repo as api/gifs.js)
//   GET ?q=<words>      -> { items: [{ id, thumb, gif }] }     (no q = trending)
//
// Vercel -> Project -> Settings -> Environment Variables (then Redeploy):
//   GIPHY_API_KEY   free key from https://developers.giphy.com (Create an App -> API)

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  if (req.method === 'OPTIONS') return res.status(204).end();
  const key = String(process.env.GIPHY_API_KEY || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');
  if (!key) return res.status(500).json({ error: true, message: 'Server is missing GIPHY_API_KEY' });
  try {
    const q = String((req.query && req.query.q) || '').trim().slice(0, 60);
    const url = q
      ? 'https://api.giphy.com/v1/gifs/search?api_key=' + key + '&q=' + encodeURIComponent(q) + '&limit=30&rating=g&lang=en'
      : 'https://api.giphy.com/v1/gifs/trending?api_key=' + key + '&limit=30&rating=g';
    const r = await fetch(url);
    const j = await r.json().catch(() => ({}));
    if (!r.ok) return res.status(502).json({ error: true, message: 'GIF service error (' + r.status + ')' });
    const items = (j.data || []).map(g => {
      const im = g.images || {};
      const thumb = (im.fixed_width_small_still || im.fixed_width_still || im.fixed_width || {}).url;
      const gif = (im.downsized || im.fixed_width || {}).url;
      return thumb && gif ? { id: g.id, thumb, gif } : null;
    }).filter(Boolean);
    res.setHeader('Cache-Control', 's-maxage=300');
    return res.status(200).json({ items });
  } catch (e) {
    return res.status(500).json({ error: true, message: String(e && e.message || e) });
  }
};
