// ClipVerse video upload to Mux: /api/mux-upload   (Vercel serverless function: put this file in the website repo as api/mux-upload.js)
//   POST { idToken, title }          -> { uploadId, url }     (the app then PUTs the video file to `url`)
//   GET  ?status=<uploadId>          -> { done, error, playbackId, assetId }
//
// Vercel -> Project -> Settings -> Environment Variables (then Redeploy):
//   MUX_TOKEN_ID       your Mux access token id
//   MUX_TOKEN_SECRET   your Mux access token secret   (NEVER put it in the app or in a ZIP)
//   FIREBASE_API_KEY   web apiKey of Firebase project clipverse-df27c (checks that the person is logged in)

const API = 'https://api.mux.com/video/v1';

function auth() {
  // trim spaces / brackets / quotes that sneak in when pasting on a phone
  const clean = v => String(v || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');
  const id = clean(process.env.MUX_TOKEN_ID), secret = clean(process.env.MUX_TOKEN_SECRET);
  if (!id || !secret) return null;
  return 'Basic ' + Buffer.from(id + ':' + secret).toString('base64');
}

async function mux(path, method, body) {
  const r = await fetch(API + path, {
    method, headers: { Authorization: auth(), 'Content-Type': 'application/json' },
    body: body ? JSON.stringify(body) : undefined
  });
  const j = await r.json().catch(() => ({}));
  return { ok: r.ok, status: r.status, j };
}

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  if (req.method === 'OPTIONS') return res.status(204).end();
  if (!auth()) return res.status(500).json({ error: true, message: 'Server is missing MUX_TOKEN_ID / MUX_TOKEN_SECRET' });
  try {
    // ---- status: is the video converted and is the mp4 file ready? ----
    if (req.method === 'GET') {
      const uid = String((req.query && req.query.status) || '').replace(/[^A-Za-z0-9]/g, '');
      if (!uid) return res.status(400).json({ error: true, message: 'No id' });
      const u = await mux('/uploads/' + uid, 'GET');
      if (!u.ok) return res.status(200).json({ done: false, error: false });
      const up = u.j.data || {};
      if (up.status === 'errored' || up.status === 'cancelled' || up.status === 'timed_out') {
        return res.status(200).json({ done: false, error: true, message: 'Upload failed' });
      }
      if (!up.asset_id) return res.status(200).json({ done: false, error: false });
      const a = await mux('/assets/' + up.asset_id, 'GET');
      if (!a.ok) return res.status(200).json({ done: false, error: false });
      const as = a.j.data || {};
      if (as.status === 'errored') return res.status(200).json({ done: false, error: true, message: 'The video could not be processed' });
      const pid = (as.playback_ids || [])[0];
      const playbackId = pid ? pid.id : '';
      // mp4 file ready? (new API: static_renditions.status, old API: mp4_support + master/static renditions)
      let mp4 = true;
      if (as.static_renditions && as.static_renditions.status) mp4 = as.static_renditions.status === 'ready';
      const done = as.status === 'ready' && !!playbackId && mp4;
      return res.status(200).json({ done, error: false, playbackId, assetId: up.asset_id });
    }

    if (req.method !== 'POST') return res.status(405).json({ error: true, message: 'POST or GET only' });
    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    const token = body.idToken || (req.headers.authorization || '').replace(/^Bearer\s+/i, '');
    if (!token) return res.status(401).json({ error: true, message: 'Please log in' });
    let uidFirebase = '';
    if (process.env.FIREBASE_API_KEY) {
      const v = await fetch('https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=' + process.env.FIREBASE_API_KEY, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken: token })
      });
      if (!v.ok) return res.status(401).json({ error: true, message: 'Please log in again' });
      const vj = await v.json().catch(() => ({}));
      uidFirebase = (((vj.users || [])[0]) || {}).localId || '';
    }
    const title = String(body.title || '').slice(0, 90);
    const settings = {
      playback_policy: ['public'],
      video_quality: 'basic',
      passthrough: JSON.stringify({ uid: uidFirebase, title }).slice(0, 255),
      static_renditions: [{ resolution: 'highest' }]
    };
    let r = await mux('/uploads', 'POST', { cors_origin: '*', new_asset_settings: settings });
    if (!r.ok) { // older Mux API shape
      delete settings.static_renditions; settings.mp4_support = 'standard';
      r = await mux('/uploads', 'POST', { cors_origin: '*', new_asset_settings: settings });
    }
    if (!r.ok) {
      const m = (r.j && r.j.error && (r.j.error.messages || []).join(' ')) || ('Mux error ' + r.status);
      return res.status(502).json({ error: true, message: m });
    }
    const d = r.j.data || {};
    return res.status(200).json({ uploadId: d.id, url: d.url });
  } catch (e) {
    return res.status(500).json({ error: true, message: 'Upload server failed' });
  }
};
