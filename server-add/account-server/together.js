// ClipVerse "together": the links behind Catch It (https://v.clipverse.click/c/<code>) and One Roof (/r/<code>).
//  - A clip comes from the app in small pieces (no login), lies on this server's own disk and gets a short random code.
//    Only who has the link can see it. After 30 days without a visit it is deleted.
//  - Catch It: every clip knows which clip was caught before it, so a chain (or a tree, when several friends catch) grows.
//  - One Roof: a room with up to 8 guests; every guest is one small video (the person alone, without the real room).
//  - Without the app the pages lead to Google Play with a note, and the app opens the same link after it was installed.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import express from 'express';
import rateLimit from 'express-rate-limit';

const PKG = 'com.clipverse.app';
const PLAY = `https://play.google.com/store/apps/details?id=${PKG}`;
export const THINGS = { slipper: ['a flying slipper', 'Flying slipper'], rose: ['a rose', 'Rose'], heart: ['a heart', 'Heart'], football: ['a football', 'Football'], cricket: ['a cricket ball', 'Cricket ball'], chai: ['a cup of chai', 'Cup of chai'], gift: ['a gift', 'Gift'], eidi: ['an Eidi envelope', 'Eidi'] };
export const ROOMS = { eid: 'Eid table', living: 'Family evening', birthday: 'Birthday' };
const WAYS = ['lens', 'left', 'right', 'up'];
const LETTERS = 'abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const CODE_RE = /^[A-Za-z0-9]{6,12}$/;
const DAY = 86_400_000;
const LIMIT = { catch: 20 * 1024 * 1024, roof: 16 * 1024 * 1024 };
const PIECE = 600 * 1024;
const GUESTS = 8;

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
/** a name as people write it: no control signs, not too long */
const text = (v, max) => String(v ?? '').normalize('NFC').replace(/[\u0000-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069<>]/g, '').replace(/\s+/g, ' ').trim().slice(0, max);
const num = (v, lo, hi, or) => { const n = Number(v); return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : or; };
const random = n => Array.from(crypto.randomBytes(n), b => LETTERS[b % LETTERS.length]).join('');
const sha = s => crypto.createHash('sha256').update(String(s)).digest('hex');
const own = (o, k) => Object.prototype.hasOwnProperty.call(o, k);

const SOURCE = { c: 'catch', r: 'roof', shadow: 'shadow' };
export const playLink = (kind, code) => `${PLAY}&referrer=${encodeURIComponent(`utm_source=${SOURCE[kind]}&utm_medium=link&utm_campaign=${kind}${code ? `&cv_${kind}=${code}` : ''}`)}`;

export function createTogether({ dir, img, push = null, env = process.env, now = () => Date.now() }) {
  const root = path.join(dir, 'together');
  const D = Object.fromEntries(['nodes', 'roofs', 'clips', 'up'].map(n => [n, path.join(root, n)]));
  for (const d of Object.values(D)) fs.mkdirSync(d, { recursive: true });
  const base = () => String(env.SHARE_BASE || 'https://v.clipverse.click').replace(/\/$/, '');
  const mostBytes = () => (Number(env.TOGETHER_MAX_GB) || 8) * 1024 ** 3;

  // ---- small JSON files, written in one go
  const read = f => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return null; } };
  const write = (f, j) => { const t = `${f}.${random(6)}.tmp`; fs.writeFileSync(t, JSON.stringify(j)); fs.renameSync(t, f); };
  const nodeFile = c => path.join(D.nodes, `${c}.json`); const roofFile = c => path.join(D.roofs, `${c}.json`);
  const getNode = c => (CODE_RE.test(c) ? read(nodeFile(c)) : null); const getRoof = c => (CODE_RE.test(c) ? read(roofFile(c)) : null);
  const newCode = has => { for (;;) { const c = random(8); if (!has(c)) return c; } };
  const clipUrl = n => `${base()}/together/clip/${n}`;
  const mark = (f, j) => { if (now() - (j.used || 0) > 3600_000) { j.used = now(); write(f, j); } };

  // ---- how much lies here
  let bytes = null;
  const used = () => { if (bytes == null) { bytes = 0; for (const d of [D.clips, D.up]) for (const f of fs.readdirSync(d)) try { bytes += fs.statSync(path.join(d, f)).size; } catch { /* gone */ } } return bytes; };
  const room = n => { if (used() + n > mostBytes()) return false; try { const s = fs.statfsSync(root); return s.bavail * s.bsize > n + 2 * 1024 ** 3; } catch { return true; } };

  // ---- numbers per day, no names
  const statFile = path.join(root, 'counts.json'); const stats = read(statFile) || { days: {} }; let timer = null;
  const count = e => { const d = new Date(now()).toISOString().slice(0, 10); const x = (stats.days[d] ||= {}); x[e] = (x[e] || 0) + 1; for (const o of Object.keys(stats.days).sort().slice(0, -120)) delete stats.days[o]; if (!timer) { timer = setTimeout(save, 4000); timer.unref?.(); } };
  const save = () => { timer = null; try { write(statFile, stats); } catch (e) { console.error('[together] save', e.message); } };

  const tell = (token, title, body, data) => { if (!push || !token) return; Promise.resolve().then(() => push({ token, title, body, data })).catch(e => console.error('[together] push', e.message)); };
  const token = v => (typeof v === 'string' && v.length > 20 && v.length < 400 && /^[\w:.-]+$/.test(v) ? v : '');

  // ---------------------------------------------------------------- clips come in pieces
  const upFile = id => path.join(D.up, `${id}.part`); const upInfo = id => path.join(D.up, `${id}.json`);
  const sizeOf = f => { try { return fs.statSync(f).size; } catch { return -1; } };
  /** a finished upload becomes a clip; null = there is no such upload */
  function take(id, kind) {
    if (!/^[a-f0-9]{32}$/.test(String(id))) return null;
    const i = read(upInfo(id)); if (!i || i.kind !== kind || sizeOf(upFile(id)) !== i.size) return null;
    const h = Buffer.alloc(12); const fd = fs.openSync(upFile(id), 'r'); fs.readSync(fd, h, 0, 12, 0); fs.closeSync(fd);
    if (h.toString('latin1', 4, 8) !== 'ftyp') { drop(upFile(id)); drop(upInfo(id)); return null; }
    const name = `${kind[0]}${random(22)}.mp4`; fs.renameSync(upFile(id), path.join(D.clips, name)); drop(upInfo(id)); return name;
  }
  const drop = f => { const s = sizeOf(f); try { fs.rmSync(f, { force: true }); } catch { /* gone */ } if (s > 0 && bytes != null && !f.endsWith('.json')) bytes = Math.max(0, bytes - s); };

  // ---------------------------------------------------------------- Catch It
  /** the clips from the first one to this one */
  function pathOf(n) { const l = []; let x = n; while (x && l.length < 60) { l.unshift(x); x = x.parent ? getNode(x.parent) : null; } return l.filter(k => !k.hidden && k.clip); }
  const seen = n => ({ code: n.code, name: n.name, city: n.city, way: n.way, y: n.y, turn: n.turn, ms: n.ms, url: clipUrl(n.clip) });
  const kids = n => (n.kids || []).map(getNode).filter(k => k && !k.hidden && k.clip).map(k => ({ code: k.code, name: k.name, city: k.city, ended: !k.way, at: k.at }));

  function addNode(b) {
    if (!own(THINGS, b.thing)) return { bad: 'Unknown thing.' };
    const end = b.end === true; if (!end && !WAYS.includes(b.way)) return { bad: 'Unknown way.' };
    let p = null; if (b.parent) { p = getNode(String(b.parent)); if (!p || p.hidden || !p.clip) return { gone: true }; if (!p.way) return { bad: 'This throw has ended.' }; if (pathOf(p).length >= 50) return { bad: 'This film is long enough.' }; }
    const clip = take(b.up, 'catch'); if (!clip) return { bad: 'The clip did not arrive completely. Please try again.' };
    const key = random(24); const code = newCode(c => fs.existsSync(nodeFile(c)));
    const n = { code, parent: p ? p.code : null, thing: p ? p.thing : b.thing, name: text(b.name, 24) || 'A friend', city: text(b.city, 24), way: end ? null : b.way, y: num(b.y, 0, 1, .45), turn: num(b.turn, -4, 4, 0), ms: Math.round(num(b.ms, 200, 120_000, 5000)), clip, at: now(), used: now(), push: token(b.push), key: sha(key), kids: [] };
    write(nodeFile(code), n); count(p ? 'caught' : 'thrown');
    if (p) {
      p.kids = [...(p.kids || []), code].slice(-200); p.used = now(); write(nodeFile(p.code), p);
      const what = THINGS[n.thing][1].toLowerCase(); tell(p.push !== n.push ? p.push : '', `${n.name} caught it! 🎉`, end ? `${n.name} kept your ${what}. See the film.` : `Your ${what} is flying again. Catch it back or see the film.`, { catch: code });
      // everybody further up in the chain hears it too, one message each
      const said = new Set([p.push, n.push, '']); for (const x of pathOf(p).slice(0, -1)) if (!said.has(x.push)) { said.add(x.push); tell(x.push, `${THINGS[n.thing][1]}: ${pathOf(n).length} videos 🎬`, `${n.name} caught it too. See the film.`, { catch: code }); }
    }
    return { code, key };
  }

  // ---------------------------------------------------------------- One Roof
  function guestInfo(i) {
    const list = (v, n, lo, hi) => (Array.isArray(v) && v.length === n && v.every(x => Number.isFinite(Number(x)) && Number(x) >= lo && Number(x) <= hi) ? v.map(Number) : null);
    const face = list(i?.face, 4, 0, 1280); const parts = list(i?.parts, 4, 0, 60_000); const light = list(i?.light, 3, 0, 1) || [.6, .48, .42];
    if (!face || !parts || parts[1] <= parts[0] || parts[2] < parts[1] || parts[3] < parts[2] || face[2] < 40) return null;
    return { face, parts, light, child: i.child === true };
  }
  const seenRoof = r => ({ code: r.code, room: r.room, title: r.title, host: r.host, guests: r.guests.map(g => ({ id: g.id, name: g.name, place: g.place, info: g.info, url: clipUrl(g.clip) })) });

  // ---------------------------------------------------------------- old things go
  function clean() {
    const old = now() - (Number(env.TOGETHER_DAYS) || 30) * DAY; const keep = new Set();
    for (const f of fs.readdirSync(D.nodes)) { if (!f.endsWith('.json')) { if (now() - (fs.statSync(path.join(D.nodes, f)).mtimeMs || 0) > DAY) fs.rmSync(path.join(D.nodes, f), { force: true }); continue; } const n = read(path.join(D.nodes, f)); if (!n || (n.used || n.at) < old) fs.rmSync(path.join(D.nodes, f), { force: true }); else if (n.clip) keep.add(n.clip); }
    for (const f of fs.readdirSync(D.roofs)) { if (!f.endsWith('.json')) continue; const r = read(path.join(D.roofs, f)); if (!r || (r.used || r.at) < old) fs.rmSync(path.join(D.roofs, f), { force: true }); else for (const g of r.guests) keep.add(g.clip); }
    for (const f of fs.readdirSync(D.clips)) if (!keep.has(f) && now() - fs.statSync(path.join(D.clips, f)).mtimeMs > 3600_000) drop(path.join(D.clips, f));
    for (const f of fs.readdirSync(D.up)) if (now() - fs.statSync(path.join(D.up, f)).mtimeMs > 6 * 3600_000) drop(path.join(D.up, f));
    bytes = null;
  }
  setInterval(() => { try { clean(); } catch (e) { console.error('[together] clean', e.message); } }, 6 * 3600_000).unref?.();

  // ---------------------------------------------------------------- the pages behind the links
  function page({ kind, code, title, desc, image, art, button, note }) {
    const url = `${base()}/${kind}${code ? `/${code}` : ''}`; const go = `${base()}/together/go?k=${kind}${code ? `&code=${code}` : ''}`;
    const intent = `intent://${url.replace(/^https:\/\//, '')}#Intent;scheme=https;package=${PKG};S.browser_fallback_url=${encodeURIComponent(go)};end`;
    return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex">
<title>${esc(title)} · ClipVerse</title><meta name="description" content="${esc(desc)}">
<meta property="og:site_name" content="ClipVerse"><meta property="og:type" content="website"><meta property="og:title" content="${esc(title)}"><meta property="og:description" content="${esc(desc)}"><meta property="og:url" content="${esc(url)}">
<meta property="og:image" content="${esc(image)}"><meta property="og:image:secure_url" content="${esc(image)}"><meta property="og:image:type" content="image/jpeg"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630">
<meta name="twitter:card" content="summary_large_image"><meta name="twitter:title" content="${esc(title)}"><meta name="twitter:image" content="${esc(image)}">
<meta property="al:android:package" content="${PKG}"><meta property="al:android:url" content="${esc(url)}"><meta property="al:android:app_name" content="ClipVerse"><link rel="icon" href="/logo.png">
<style>*{box-sizing:border-box}body{margin:0;min-height:100vh;background:radial-gradient(120% 60% at 50% 0,#4a1a86 0,#160826 60%,#0b0614 100%) no-repeat #0b0614;color:#fff;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;overflow-x:hidden}
.c{max-width:460px;margin:0 auto;padding:18px 20px 40px;text-align:center}.logo{display:flex;align-items:center;justify-content:center;gap:8px;font-weight:800;font-size:18px}.logo img{width:30px;height:30px;border-radius:8px}
h1{font-size:28px;line-height:1.2;margin:8px 0 8px;text-wrap:balance}p{color:#d5c9ea;margin:0 0 20px;font-size:16px;line-height:1.45}
.fly{height:300px;display:flex;align-items:center;justify-content:center}.fly img{width:250px;height:250px;object-fit:contain;filter:drop-shadow(0 24px 30px #000a);animation:in 1.1s cubic-bezier(.2,.7,.3,1) both,hang 3.4s ease-in-out 1.1s infinite}
@keyframes in{0%{transform:scale(7) rotate(200deg);opacity:0}35%{opacity:1}100%{transform:none}}@keyframes hang{50%{transform:translateY(-14px) rotate(6deg)}}@media(prefers-reduced-motion:reduce){.fly img{animation:none}}
.pic{width:100%;border-radius:22px;display:block;margin:18px 0;box-shadow:0 18px 50px #0009;border:2px solid #ffffff26}
a.b{display:block;padding:18px;border-radius:30px;text-decoration:none;font-weight:800;font-size:18px;color:#fff;background:linear-gradient(90deg,#d13fc8,#8b3df0);box-shadow:0 8px 26px #8b3df055}.n{color:#a597c2;font-size:13.5px;margin:14px 0 0;line-height:1.5}.n b{color:#fff;font-size:20px;letter-spacing:2px;display:block;margin-top:4px}
ol{text-align:left;color:#d5c9ea;font-size:15px;line-height:1.5;padding-left:22px;margin:26px 0 0}</style></head><body><div class="c">
<div class="logo"><img src="/logo.png" alt="">ClipVerse</div>${art}
<h1>${esc(title)}</h1><p>${esc(desc)}</p><a class="b" id="go" href="${esc(go)}">${esc(button)}</a>
<div class="n" id="n">Opens in the free ClipVerse app${code ? `<br>If the app asks for a code:<b>${code}</b>` : ''}</div><ol>${note.map(x => `<li>${esc(x)}</li>`).join('')}</ol>
</div><script>(function(){if(/android/i.test(navigator.userAgent)){document.getElementById('go').href=${JSON.stringify(intent)};}else{document.getElementById('n').textContent='ClipVerse is an app for Android phones. Open this link on an Android phone.';}})();</script></body></html>`;
  }
  const bot = ua => /bot|crawl|spider|whatsapp|facebookexternalhit|facebot|telegram|twitter|slack|preview|curl|wget|python|node|okhttp|headless/i.test(ua || 'bot');
  const pic = n => path.join(img, n);

  function mount(app) {
    const bad = (res, status, error, message, more = {}) => res.status(status).json({ error, message, ...more });
    const limit = (windowMs, max) => rateLimit({ windowMs, limit: max, standardHeaders: true, legacyHeaders: false, handler: (req, res) => bad(res, 429, 'busy', 'Too many tries. Please wait a few minutes.') });
    app.use('/together', (req, res, next) => { res.set('Cache-Control', 'no-store'); next(); });
    const some = limit(60_000, 90); const pieces = limit(60_000, 900); const starts = limit(3600_000, Number(env.TOGETHER_UPLOADS_HOUR) || 60);

    app.post('/together/up', starts, (req, res) => {
      const size = Number(req.body?.size); const kind = String(req.body?.kind || '');
      if (!own(LIMIT, kind) || !Number.isInteger(size) || size < 1000) return bad(res, 400, 'bad', 'This upload is not possible.');
      if (size > LIMIT[kind]) return bad(res, 413, 'large', 'The clip is too long.');
      if (!room(size)) return bad(res, 507, 'full', 'The server is full at the moment. Please try again tomorrow.');
      const id = crypto.randomBytes(16).toString('hex'); fs.writeFileSync(upFile(id), ''); write(upInfo(id), { size, kind, at: now() }); res.json({ id, at: 0 });
    });
    app.get('/together/up/:id', pieces, (req, res) => { const at = /^[a-f0-9]{32}$/.test(req.params.id) ? sizeOf(upFile(req.params.id)) : -1; return at < 0 ? bad(res, 404, 'gone', 'This upload is over. Please try again.') : res.json({ at }); });
    app.put('/together/up/:id', pieces, express.raw({ type: () => true, limit: PIECE }), (req, res) => {
      const id = req.params.id; const i = /^[a-f0-9]{32}$/.test(id) ? read(upInfo(id)) : null; const at = i ? sizeOf(upFile(id)) : -1;
      if (!i || at < 0) return bad(res, 404, 'gone', 'This upload is over. Please try again.');
      if (Number(req.query.at) !== at) return bad(res, 409, 'place', 'Another piece comes next.', { at });
      const b = Buffer.isBuffer(req.body) ? req.body : Buffer.alloc(0); if (!b.length || at + b.length > i.size) return bad(res, 400, 'bad', 'This piece does not fit.', { at });
      fs.appendFileSync(upFile(id), b); if (bytes != null) bytes += b.length; res.json({ at: at + b.length });
    });
    app.get('/together/clip/:name', limit(60_000, 240), (req, res) => {
      const n = req.params.name; if (!/^[cr][A-Za-z0-9]{22}\.mp4$/.test(n) || !fs.existsSync(path.join(D.clips, n))) return bad(res, 404, 'gone', 'This clip is not there any more.');
      res.set({ 'Cache-Control': 'private, max-age=86400', 'X-Content-Type-Options': 'nosniff', 'X-Robots-Tag': 'noindex' }).type('video/mp4').sendFile(path.join(D.clips, n), { cacheControl: false, dotfiles: 'allow' });
    });

    app.post('/together/catch', some, (req, res) => { const r = addNode(req.body || {}); return r.gone ? bad(res, 404, 'gone', 'This throw is not there any more.') : r.bad ? bad(res, 400, 'bad', r.bad) : res.json({ ...r, url: `${base()}/c/${r.code}` }); });
    app.get('/together/catch/:code', some, (req, res) => {
      const n = getNode(req.params.code); if (!n || n.hidden || !n.clip) return bad(res, 404, 'gone', 'This throw is not there any more.');
      mark(nodeFile(n.code), n); res.json({ code: n.code, thing: n.thing, ended: !n.way, path: pathOf(n).map(seen), kids: kids(n) });
    });
    app.post('/together/catch/:code/report', some, (req, res) => { const n = getNode(req.params.code); if (n) { n.hidden = true; write(nodeFile(n.code), n); console.log('[together] reported', n.code, n.clip); } res.json({ ok: true }); });
    app.delete('/together/catch/:code', some, (req, res) => {
      const n = getNode(req.params.code); if (!n) return res.json({ ok: true }); if (sha(req.get('x-key') || '') !== n.key) return bad(res, 403, 'key', 'Only who made it can delete it.');
      drop(path.join(D.clips, String(n.clip))); n.clip = null; n.push = ''; n.name = ''; n.city = ''; write(nodeFile(n.code), n); res.json({ ok: true });
    });

    app.post('/together/roof', starts, (req, res) => {
      const b = req.body || {}; if (!own(ROOMS, b.room)) return bad(res, 400, 'bad', 'Unknown room.');
      const key = random(24); const code = newCode(c => fs.existsSync(roofFile(c))); write(roofFile(code), { code, room: b.room, title: text(b.title, 42), host: text(b.host, 24), push: token(b.push), key: sha(key), guests: [], at: now(), used: now() }); count('rooms'); res.json({ code, key, url: `${base()}/r/${code}` });
    });
    app.get('/together/roof/:code', some, (req, res) => { const r = getRoof(req.params.code); if (!r || r.hidden) return bad(res, 404, 'gone', 'This room is closed.'); mark(roofFile(r.code), r); res.json(seenRoof(r)); });
    app.post('/together/roof/:code/guest', some, (req, res) => {
      const r = getRoof(req.params.code); if (!r || r.hidden) return bad(res, 404, 'gone', 'This room is closed.'); if (r.guests.length >= GUESTS) return bad(res, 409, 'full', `The table is full: ${GUESTS} people.`);
      const info = guestInfo(req.body?.info); if (!info) return bad(res, 400, 'bad', 'This recording cannot be used.'); const clip = take(req.body?.up, 'roof'); if (!clip) return bad(res, 400, 'bad', 'The clip did not arrive completely. Please try again.');
      const key = random(24); const g = { id: random(10), name: text(req.body?.name, 24) || 'Guest', place: text(req.body?.place, 24), info, clip, key: sha(key), at: now() }; r.guests.push(g); r.used = now(); write(roofFile(r.code), r); count('guests');
      if (r.guests.length > 1) tell(r.push, `${g.name} sat down at your table 🎉`, r.guests.length >= 3 ? `${r.guests.length} people are there. Make the film!` : `"${r.title}": see who is there.`, { roof: r.code }); res.json({ id: g.id, key });
    });
    app.delete('/together/roof/:code/guest/:id', some, (req, res) => {
      const r = getRoof(req.params.code); const g = r?.guests.find(x => x.id === req.params.id); if (!g) return res.json({ ok: true }); const k = sha(req.get('x-key') || ''); if (k !== g.key && k !== r.key) return bad(res, 403, 'key', 'Only the host or the guest can do that.');
      r.guests = r.guests.filter(x => x !== g); write(roofFile(r.code), r); drop(path.join(D.clips, g.clip)); res.json({ ok: true });
    });
    app.post('/together/roof/:code/report', some, (req, res) => { const r = getRoof(req.params.code); if (r) { r.hidden = true; write(roofFile(r.code), r); console.log('[together] reported room', r.code); } res.json({ ok: true }); });
    app.delete('/together/roof/:code', some, (req, res) => { const r = getRoof(req.params.code); if (!r) return res.json({ ok: true }); if (sha(req.get('x-key') || '') !== r.key) return bad(res, 403, 'key', 'Only the host can close the room.'); for (const g of r.guests) drop(path.join(D.clips, g.clip)); fs.rmSync(roofFile(r.code), { force: true }); res.json({ ok: true }); });

    app.get('/together/go', some, (req, res) => { const k = own(SOURCE, req.query.k) ? req.query.k : 'c'; const code = CODE_RE.test(String(req.query.code || '')) ? String(req.query.code) : ''; if (!bot(req.get('user-agent'))) count('play'); res.redirect(302, playLink(k, code)); });
    app.get('/together/img/:name', (req, res) => { const n = req.params.name; if (!/^[a-z]+(-card)?\.(jpg|webp)$/.test(n) || !fs.existsSync(pic(n))) return res.status(404).end(); res.set('Cache-Control', 'public, max-age=604800').sendFile(pic(n)); });
    app.get('/together/stats', some, (req, res) => {
      const cols = [['thrown', 'Thrown'], ['caught', 'Caught'], ['rooms', 'Rooms'], ['guests', 'Guests'], ['opened', 'Links opened'], ['play', 'To Google Play']]; const days = Object.keys(stats.days).sort().reverse().slice(0, 30); const sum = k => Object.values(stats.days).reduce((a, d) => a + (d[k] || 0), 0);
      res.set('X-Robots-Tag', 'noindex').type('html').send(`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Catch It and One Roof: numbers</title><style>body{background:#0b0614;color:#fff;font-family:system-ui,sans-serif;margin:0;padding:18px}h1{font-size:20px}.k{display:grid;grid-template-columns:1fr 1fr;gap:10px}.k div{background:#1e1530;border-radius:14px;padding:14px;font-size:13px;color:#b9b0cc}.k b{display:block;font-size:26px;color:#fff}.t{overflow-x:auto;margin-top:20px}table{border-collapse:collapse;font-size:13px;width:100%}td,th{padding:7px 9px;border-bottom:1px solid #2a1f40;text-align:right;white-space:nowrap}td:first-child,th:first-child{text-align:left}</style>
<h1>Catch It and One Roof</h1><div class="k">${cols.map(([k, l]) => `<div><b>${sum(k)}</b>${l}</div>`).join('')}</div><p>On the disk: ${(used() / 1024 ** 2).toFixed(0)} MB</p><div class="t"><table><tr><th>Day</th>${cols.map(c => `<th>${c[1]}</th>`).join('')}</tr>${days.map(d => `<tr><td>${d}</td>${cols.map(c => `<td>${stats.days[d][c[0]] || 0}</td>`).join('')}</tr>`).join('')}</table></div>`);
    });

    app.get('/shadow', some, (req, res) => {
      if (!bot(req.get('user-agent'))) count('opened');
      res.set('Cache-Control', 'no-store').type('html').send(page({ kind: 'shadow', code: '', title: 'My shadow has its own life', desc: 'You stand still. Your shadow dances, waves or walks away. Make your own video, free.', image: `${base()}/together/img/shadow-card.jpg`, art: '<img class="pic" src="/together/img/shadow-card.jpg" alt="Living Shadow">', button: 'Make mine', note: ['Stand in front of a wall.', 'Choose what your shadow does: dance, wave, walk away.', 'Record and send it.'] }));
    });

    const HOW_C = ['Watch the video until it flies out.', 'Hold up your hand and catch it.', 'Throw it to the next friend. ClipVerse makes one film of all videos.'];
    app.get(['/c', '/c/:code'], some, (req, res) => {
      const code = req.params.code; const n = code ? getNode(code) : null; if (code && (!n || n.hidden || !n.clip)) return res.redirect(302, '/c');
      if (!bot(req.get('user-agent'))) count('opened'); const th = n ? n.thing : 'slipper'; const many = n ? pathOf(n).length : 0;
      const title = !n ? 'Throw it out of your video' : n.way ? `${n.name} threw ${THINGS[th][0]} at you!` : `${THINGS[th][1]}: ${many} videos, one film`; const desc = !n ? 'Your friend catches it with the hand, in the next video.' : n.way ? 'It flies out of the video into your camera. Catch it with your hand before it hits you!' : 'See how it flew from phone to phone.';
      res.set('Cache-Control', 'no-store').type('html').send(page({ kind: 'c', code: n?.code || '', title, desc, image: `${base()}/together/img/${th}-card.jpg`, art: `<div class="fly"><img src="/together/img/${th}.webp" alt="${esc(THINGS[th][1])}"></div>`, button: !n ? 'Throw something' : n.way ? 'Catch it now' : 'See the film', note: HOW_C }));
    });
    app.get(['/r', '/r/:code'], some, (req, res) => {
      const code = req.params.code; const r = code ? getRoof(code) : null; if (code && (!r || r.hidden)) return res.redirect(302, '/r'); if (!bot(req.get('user-agent'))) count('opened');
      const room = r ? r.room : 'eid'; const title = r ? `${r.host || 'Your family'} saved you a seat` : 'The whole family at one table'; const who = r ? r.guests.map(g => g.name).slice(0, 6).join(', ') : '';
      const desc = r ? `"${r.title}"${who ? ` with ${who}` : ''}. Record 10 seconds where you are and sit down with us.` : 'Everybody records 10 seconds somewhere else. The film shows all of you in one room.';
      res.set('Cache-Control', 'no-store').type('html').send(page({ kind: 'r', code: r?.code || '', title, desc, image: `${base()}/together/img/${room}-card.jpg`, art: `<img class="pic" src="/together/img/${room}-card.jpg" alt="${esc(ROOMS[room])}">`, button: r ? 'Take my seat' : 'Open a room', note: ['Look into the camera, smile and say something.', 'ClipVerse puts you at the table. Your real room is never sent.', 'When everybody is there, make the film.'] }));
    });
  }
  return { mount, clean, save, count, used, get stats() { return stats; } };
}
