// ClipVerse share links: https://v.clipverse.click/s/<videoId>  and  /u/<uid>/<name>
//  - WhatsApp / Facebook / Telegram read the page's preview tags (title + picture), so the shared link shows the
//    video's cover picture (made here with ffmpeg from the video, 1200x630, cached on disk).
//  - Phones with ClipVerse open the link straight in the app (Android App Links: /.well-known/assetlinks.json below
//    proves the app and this address belong together). Without the app the page offers "Open in ClipVerse" (Play Store)
//    and "Watch on the website".
import fs from 'node:fs';
import path from 'node:path';
import { spawn as nodeSpawn } from 'node:child_process';
import { frameSources } from './copyright.js';

const PKG = 'com.clipverse.app';
const PLAY = `https://play.google.com/store/apps/details?id=${PKG}`;
// the upload key of the ClipVerse release builds (public information, printed by every GitHub release build)
const UPLOAD_KEY = '66:DE:63:57:A5:2C:D8:68:72:8D:7C:E8:89:FC:87:8A:0B:93:9B:43:41:4E:29:75:C4:1C:0B:70:05:4E:00:ED';
const ID_RE = /^[A-Za-z0-9_-]{4,64}$/;

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const normFp = s => String(s || '').toUpperCase().replace(/[^0-9A-F]/g, '').replace(/(..)(?!$)/g, '$1:');

/** Fingerprints (SHA-256) for assetlinks.json: our upload key, ASSETLINKS_SHA256 from .env, and the ones the website already lists. */
export async function collectFingerprints({ env = process.env, doFetch = fetch } = {}) {
  const set = new Set([UPLOAD_KEY]);
  for (const f of String(env.ASSETLINKS_SHA256 || '').split(/[,\s]+/)) if (f.replace(/[^0-9a-f]/gi, '').length === 64) set.add(normFp(f));
  for (const site of ['https://clipverse-pwa-v7.vercel.app', 'https://clipverse.click']) {
    try {
      const r = await doFetch(`${site}/.well-known/assetlinks.json`, { signal: AbortSignal.timeout(8000) });
      const j = await r.json();
      for (const e of Array.isArray(j) ? j : []) {
        if (e?.target?.package_name !== PKG) continue;
        for (const f of e.target.sha256_cert_fingerprints || []) if (String(f).replace(/[^0-9a-f]/gi, '').length === 64) set.add(normFp(f));
      }
    } catch { /* that site has none */ }
  }
  return [...set];
}

export function sharePage({ kind, id, title, desc, image, url, appUrl, webUrl }) {
  const intent = `intent://${appUrl.replace(/^https:\/\//, '')}#Intent;scheme=https;package=${PKG};S.browser_fallback_url=${encodeURIComponent(PLAY)};end`;
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(title)} · ClipVerse</title>
<meta name="description" content="${esc(desc)}">
<meta property="og:site_name" content="ClipVerse">
<meta property="og:type" content="${kind === 'video' ? 'video.other' : 'profile'}">
<meta property="og:title" content="${esc(title)}">
<meta property="og:description" content="${esc(desc)}">
<meta property="og:url" content="${esc(url)}">
<meta property="og:image" content="${esc(image)}">
<meta property="og:image:secure_url" content="${esc(image)}">
<meta property="og:image:type" content="image/jpeg">
${kind === 'video' ? '<meta property="og:image:width" content="1200"><meta property="og:image:height" content="630">' : ''}
<meta name="twitter:card" content="${kind === 'video' ? 'summary_large_image' : 'summary'}">
<meta name="twitter:title" content="${esc(title)}"><meta name="twitter:image" content="${esc(image)}">
<meta property="al:android:package" content="${PKG}"><meta property="al:android:url" content="${esc(appUrl)}"><meta property="al:android:app_name" content="ClipVerse">
<link rel="icon" href="/logo.png">
<style>
body{margin:0;background:#0b0614;color:#fff;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center}
.c{max-width:440px;width:100%;padding:24px;box-sizing:border-box;text-align:center}
.pic{width:100%;border-radius:18px;display:block;background:#1e1730;aspect-ratio:${kind === 'video' ? '1200/630' : '1/1'};object-fit:cover}
.pic.u{width:140px;height:140px;border-radius:50%;margin:0 auto}
h1{font-size:20px;margin:18px 0 6px;line-height:1.3}
p{color:#b9b0cc;margin:0 0 22px;font-size:14px}
a.b{display:block;padding:15px;border-radius:28px;text-decoration:none;font-weight:700;margin:10px 0;font-size:16px}
.p{background:linear-gradient(90deg,#d13fc8,#8b3df0);color:#fff}.s{background:#262330;color:#fff}
.logo{display:flex;align-items:center;justify-content:center;gap:8px;margin-bottom:18px;font-weight:800;font-size:18px}
.logo img{width:30px;height:30px;border-radius:8px}
</style></head><body><div class="c">
<div class="logo"><img src="/logo.png" alt="">ClipVerse</div>
<img class="pic${kind === 'video' ? '' : ' u'}" src="${esc(image)}" alt="">
<h1>${esc(title)}</h1><p>${esc(desc)}</p>
<a class="b p" id="open" href="${PLAY}">▶ Open in ClipVerse app</a>
<a class="b s" href="${esc(webUrl)}">Watch on the website</a>
</div><script>
(function(){var a=document.getElementById('open');
if(/android/i.test(navigator.userAgent)){a.href=${JSON.stringify(intent)};}
})();
</script></body></html>`;
}

export function createShare({ db, dir, ffmpeg, env = process.env, doFetch = fetch, spawn = nodeSpawn, now = () => Date.now(), logo = null, sources = frameSources }) {
  const thumbs = path.join(dir, 'thumbs');
  fs.mkdirSync(thumbs, { recursive: true });
  const base = () => String(env.SHARE_BASE || 'https://v.clipverse.click').replace(/\/$/, '');
  const cache = new Map();          // id -> { at, v }
  const making = new Map();         // id -> Promise
  let fps = null;
  let fpsAt = 0;
  // read again every hour (a key added on the website, or a site that did not answer the first time)
  const fingerprints = async () => {
    if (!fps || now() - fpsAt > 3600_000) { fps = await collectFingerprints({ env, doFetch }); fpsAt = now(); }
    return fps;
  };
  const failed = new Map();         // id -> time of the last failed picture (tried again after 10 minutes)
  let chain = Promise.resolve();    // one ffmpeg at a time: the server is small

  async function video(id) {
    const c = cache.get(id);
    if (c && now() - c.at < 10 * 60_000) return c.v;
    const d = await db.collection('videos').doc(id).get();
    let v = d.exists ? d.data() : null;
    // videos of a private profile get no public preview
    if (v?.uid) {
      const u = await db.collection('users').doc(String(v.uid)).get();
      if (u.exists && u.data()?.private === true) v = null;
    }
    cache.set(id, { at: now(), v });
    if (cache.size > 1000) cache.delete(cache.keys().next().value);
    return v;
  }

  // the 1200x630 picture: blurred cover in the back, the video picture in the middle
  const card = (src, t) => new Promise(resolve => {
    const out = path.join(thumbs, `tmp-${process.pid}-${Math.random().toString(36).slice(2)}.jpg`);
    const args = ['-v', 'error', '-y'];
    if (t != null) args.push('-ss', String(t));
    if (/^https?:/.test(src)) args.push('-protocol_whitelist', 'http,https,tls,tcp,crypto');
    args.push('-i', src, '-frames:v', '1', '-filter_complex',
      '[0:v]split[a][b];[a]scale=1200:630:force_original_aspect_ratio=increase,crop=1200:630,boxblur=24:2,eq=brightness=-0.12[bg];[b]scale=-2:630[fg];[bg][fg]overlay=(W-w)/2:0',
      '-q:v', '4', out);
    const p = spawn(ffmpeg, args, { stdio: ['ignore', 'ignore', 'ignore'] });
    const timer = setTimeout(() => p.kill('SIGKILL'), 25_000);
    p.on('error', () => { clearTimeout(timer); resolve(null); });
    p.on('close', code => {
      clearTimeout(timer);
      try { if (code === 0 && fs.statSync(out).size > 2000) return resolve(out); } catch { /* none */ }
      fs.rm(out, { force: true }, () => {});
      resolve(null);
    });
  });

  async function makeThumb(id) {
    const file = path.join(thumbs, `${id}.jpg`);
    const v = await video(id);
    if (!v || !v.url || !ffmpeg) return null;      // also when a picture exists: the video was removed
    if (fs.existsSync(file)) return file;
    if (making.has(id)) return making.get(id);
    if (now() - (failed.get(id) || 0) < 600_000) return null;
    const work = async () => {
      const at = Number(v.thumbAt) > 0 ? Number(v.thumbAt) : null;
      const src = sources(v.url, v.duration);
      const tries = [];
      for (const img of src.images) tries.push([at != null && /image\.mux\.com/.test(img) ? img.replace(/time=[\d.]+/, `time=${at}`) : img, null]);
      for (const vid of src.videos) tries.push([vid, at ?? Math.min(1, Math.max(0, (Number(v.duration) || 2) / 4))]);
      for (const [s, t] of tries.slice(0, 4)) {
        const tmp = await card(s, t);
        if (tmp) { fs.renameSync(tmp, file); return file; }
      }
      if (failed.size > 1000) failed.clear();
      failed.set(id, now());
      return null;
    };
    const job = chain.then(work).finally(() => making.delete(id));
    chain = job.catch(() => {});
    making.set(id, job);
    return job;
  }

  // keep the newest 3000 pictures
  setInterval(() => {
    try {
      const all = fs.readdirSync(thumbs).map(f => ({ f, t: fs.statSync(path.join(thumbs, f)).mtimeMs })).sort((a, b) => b.t - a.t);
      for (const x of all.slice(3000)) fs.rm(path.join(thumbs, x.f), { force: true }, () => {});
      for (const x of all) if (x.f.startsWith('tmp-') && now() - x.t > 600_000) fs.rm(path.join(thumbs, x.f), { force: true }, () => {});
    } catch { /* ignore */ }
  }, 3600_000).unref?.();

  function mount(app) {
    app.get('/.well-known/assetlinks.json', async (req, res) => {
      res.set('Cache-Control', 'public, max-age=3600');
      res.json([{ relation: ['delegate_permission/common.handle_all_urls'], target: { namespace: 'android_app', package_name: PKG, sha256_cert_fingerprints: await fingerprints() } }]);
    });

    if (logo) app.get('/logo.png', (req, res) => { res.set('Cache-Control', 'public, max-age=604800'); res.sendFile(logo); });

    app.get('/t/:name', async (req, res) => {
      const id = String(req.params.name).replace(/\.jpg$/, '');
      if (!ID_RE.test(id)) return res.status(404).end();
      try {
        const f = await makeThumb(id);
        if (!f) return logo ? res.sendFile(logo) : res.status(404).end();
        res.set('Cache-Control', 'public, max-age=86400');
        res.type('image/jpeg').sendFile(f);
      } catch (e) {
        console.error('[share] thumb', id, e.message);
        res.status(500).end();
      }
    });

    app.get('/s/:id', async (req, res) => {
      const id = String(req.params.id);
      if (!ID_RE.test(id)) return res.status(404).send('Not found');
      let v = null;
      let down = false;
      try { v = await video(id); } catch (e) { down = true; console.error('[share] video', id, e.message); }
      makeThumb(id).catch(() => {});   // start the picture now, so it is ready when WhatsApp asks for it
      const by = v?.user ? `@${v.user}` : 'ClipVerse';
      const views = Number(v?.views) || 0;
      const title = v ? (String(v.title || v.caption || '').trim().slice(0, 90) || `Video by ${by}`) : 'Video on ClipVerse';
      res.set('Cache-Control', down ? 'no-store' : 'public, max-age=300');
      res.status(v ? 200 : down ? 503 : 404).type('html').send(sharePage({
        kind: 'video', id, title,
        desc: v ? `${by}${views ? ` · ${views.toLocaleString('en')} views` : ''} · Watch on ClipVerse` : down ? 'Watch on ClipVerse' : 'This video is not available.',
        image: `${base()}/t/${id}.jpg`, url: `${base()}/s/${id}`, appUrl: `${base()}/s/${id}`, webUrl: `https://clipverse.click/s/${encodeURIComponent(id)}`,
      }));
    });

    app.get(['/u/:uid', '/u/:uid/:slug'], async (req, res) => {
      const uid = String(req.params.uid);
      if (!ID_RE.test(uid)) return res.status(404).send('Not found');
      let u = null;
      try { const d = await db.collection('users').doc(uid).get(); u = d.exists ? d.data() : null; } catch (e) { console.error('[share] user', uid, e.message); }
      const name = String(u?.name || u?.displayName || 'ClipVerse creator').slice(0, 60);
      const ph = u?.photo || u?.photoURL;
      const photo = typeof ph === 'string' && ph.startsWith('https://') ? ph : `${base()}/logo.png`;
      const slug = req.params.slug ? `/${encodeURIComponent(req.params.slug)}` : '';
      res.set('Cache-Control', 'public, max-age=300');
      res.type('html').send(sharePage({
        kind: 'user', id: uid, title: `${name} on ClipVerse`, desc: u?.bio ? String(u.bio).slice(0, 150) : 'Watch my videos on ClipVerse',
        image: photo, url: `${base()}/u/${uid}${slug}`, appUrl: `${base()}/u/${uid}${slug}`, webUrl: `https://clipverse.click/u/${encodeURIComponent(uid)}${slug}`,
      }));
    });
  }

  return { mount, makeThumb, fingerprints };
}
