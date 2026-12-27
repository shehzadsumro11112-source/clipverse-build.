// The page "Add sound" of the app.
//   /desi/list.json + /desi/<name>.m4a  -> ClipVerse's own beats (plain files in public/desi; ids "cv:<name>"), never muted
//   GET /sounds/hot                     -> { items: [...] } the sounds of ClipVerse's own videos that people use most
// A sound is only listed when its video is public, passed the music check, allows Duets and its maker has no private profile.
import fs from 'node:fs';
import path from 'node:path';

const HOUR = 3_600_000;
const FREE = /^(ov|ai|cv):/;                                              // sounds everybody may use
export const HOT = { videos: 400, list: 50, every: 3 * HOUR, wait: 5 * 60_000, longest: 180 };
const ms = v => (v && typeof v.toMillis === 'function' ? v.toMillis() : typeof v === 'number' ? v : 0);
const text = (s, n) => String(s ?? '').replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, n);

/** Counts the sounds of [videos] ({ id, ...fields }): the best 50 of them as { id, url, by, uid, uses, likes, ms, at, own } */
export function count(videos, now) {
  const all = new Map();
  for (const v of videos) {
    const s = v.sound && typeof v.sound === 'object' ? v.sound : null; const used = !!(s && typeof s.url === 'string' && s.url.startsWith('https://'));
    const id = used ? String(s.id || s.url) : v.id; const url = used ? s.url : v.url; if (!url || !/^https:\/\//.test(url)) continue;
    const x = all.get(id) || { id, url, by: '', uid: '', uses: 0, likes: 0, views: 0, ms: 0, at: 0, own: false };
    x.uses++; x.likes += Array.isArray(v.likedBy) ? v.likedBy.length : 0; x.views += Number(v.views) || 0; x.at = Math.max(x.at, ms(v.createdAt));
    if (used) x.by ||= text(s.by, 120); else Object.assign(x, { own: true, closed: v.noDuet === true, uid: v.uid || '', by: text(v.user, 40), url: v.url, ms: (Number(v.duration) || 0) * 1000 });
    all.set(id, x);
  }
  const worth = x => (x.uses - 1) * 12 + Math.min(30, x.likes) * 1.5 + Math.log2(1 + x.views) + Math.max(0, 6 - (now - x.at) / (5 * 24 * HOUR));
  return [...all.values()].filter(x => !x.closed && x.ms <= HOT.longest * 1000).sort((a, b) => worth(b) - worth(a));
}

export function createSounds({ db, dir, music = () => null, now = () => Date.now(), log = console.log }) {
  let own = new Set(); try { own = new Set(JSON.parse(fs.readFileSync(path.join(dir, 'list.json'), 'utf8')).items.map(x => x.id)); } catch (e) { log(`[sounds] no beats: ${e.message}`); }
  let have = null, at = 0, busy = null;

  async function make() {
    const t = now(); const mu = music();                                  // how far the music check is; without it only the free songs are listed
    const heard = c => !!mu && c <= (mu.newAfter || 0) && (mu.oldDone || c > (mu.startedAt || 0));
    const snap = await db.collection('videos').orderBy('createdAt', 'desc').limit(HOT.videos).select('uid', 'user', 'url', 'type', 'duration', 'sound', 'likedBy', 'views', 'createdAt', 'crMuted', 'noDuet').get();
    const videos = snap.docs.map(d => ({ id: d.id, ...d.data() })); const bad = new Set(videos.filter(v => v.crMuted).map(v => v.id));
    const found = count(videos.filter(v => !v.crMuted && (heard(ms(v.createdAt)) || FREE.test(v.sound?.id || ''))), t).filter(x => !bad.has(x.id)).slice(0, HOT.list + 30);
    // a sound whose first video is older than the ones read here: is that video still there, and is its music fine?
    for (const x of found.filter(x => !x.own && !FREE.test(x.id) && /^[A-Za-z0-9_-]{4,64}$/.test(x.id)).slice(0, 30)) {
      const d = await db.collection('videos').doc(x.id).get(); const v = d.exists ? d.data() : null;
      if (!v || v.crMuted || v.noDuet === true) x.gone = true; else { x.uid = v.uid || ''; x.by = text(v.user, 40) || x.by; x.ms = (Number(v.duration) || 0) * 1000; x.own = true; }
    }
    const uids = [...new Set(found.filter(x => x.own && x.uid).map(x => x.uid))].slice(0, 90); const shut = new Set();
    if (uids.length) for (const u of await db.getAll(...uids.map(u => db.collection('users').doc(u)))) if (u.exists && u.data().private === true) shut.add(u.id);
    return found.filter(x => !x.gone && (FREE.test(x.id) ? !x.id.startsWith('cv:') || own.has(x.id) : x.own && !shut.has(x.uid))).slice(0, HOT.list)
      .map(x => ({ id: x.id, url: x.url, by: x.by, uid: FREE.test(x.id) ? '' : x.uid, uses: x.uses, ms: x.ms }));
  }
  /** at most one look into the database in three hours, only when somebody opens the page; after a mistake the last list stays */
  async function hot() {
    if (have && now() - at < HOT.every) return have;
    busy ||= make().then(l => { have = l; at = now(); log(`[sounds] hot: ${l.length}`); }).catch(e => { log(`[sounds] hot: ${e.message}`); at = now() - HOT.every + HOT.wait; have ||= []; }).finally(() => { busy = null; });
    await busy; return have;
  }
  return {
    hot, isOwn: id => own.has(String(id || '')), beats: () => own.size,
    mount(app, limit) { if (limit) app.use('/sounds', limit); app.get('/sounds/hot', async (req, res) => { res.set('Cache-Control', 'public, max-age=600'); res.json({ items: await hot() }); }); },
  };
}
