// Real views. The number under a video (videos/{id}.views) is for the eyes; money is only ever counted from REAL views, and only this server writes those.
//   POST /views            { id, ms, d }   -> { ok }            from the app and the website; with or without a login
//   GET  /views/mine       (login)         -> { real, earn, today, since }   the creator's own real views
//   GET  /views/creators   (admin)         -> { creators: { uid: { real, earn, odd, last } }, since }
// A view is REAL when: a person is logged in with a proven email (Google), the account is older than a day, it is not his own video, he watched at least
// 3 seconds, and neither this person nor this phone ever counted for this video before. Also: nobody watches faster than the clock, and not more than
// 3 people of one internet address count for one video on a day. `earn` = real views while the creator was approved and the video had Monetization ON.
// The answer never says whether a view was real, so that nobody can feel his way around the checks. `odd` = tries that look like cheating.
//   video_views/{video}              { uid, real, earn }        video_views/{video}/by/{u_person | d_phone}   one mark each, for ever
//   creator_views/{uid}              { real, earn, odd, days }  (all closed in the database rules: only this server reads and writes them)
import crypto from 'node:crypto';
import rateLimit from 'express-rate-limit';

const MIN = 60_000, HOUR = 60 * MIN, DAY = 24 * HOUR;
export const RULES = { watchMs: 3000, gapMs: 2700, accountAge: DAY, realPerPersonDay: 400, peoplePerAddressVideo: 3, sameViewerAgain: 6 * HOUR, addressVideoHour: 12, addressHour: 500 };
const SITES = new Set(['https://clipverse.click', 'https://www.clipverse.click', 'https://clipverse-pwa-v7.vercel.app']);
const okId = x => typeof x === 'string' && /^[A-Za-z0-9_-]{6,64}$/.test(x);
export const pkDay = t => new Date(t + 5 * HOUR).toISOString().slice(0, 10);

/** things that are forgotten after a while; never more than `max` of them */
class Memory {
  constructor(max, now) { this.m = new Map(); this.max = max; this.now = now; }
  get(k) { const x = this.m.get(k); if (!x) return undefined; if (x.end <= this.now()) { this.m.delete(k); return undefined; } return x.v; }
  set(k, v, ms) { this.m.delete(k); if (this.m.size >= this.max) this.m.delete(this.m.keys().next().value); this.m.set(k, { v, end: this.now() + ms }); }
  /** counts up inside a window that begins with the first one */
  add(k, ms) { const x = this.m.get(k); if (x && x.end > this.now()) return ++x.v; this.set(k, 1, ms); return 1; }
}

export function createViews({ db, auth, FieldValue, now = () => Date.now(), salt = crypto.randomBytes(16).toString('hex'), log = console.log }) {
  const mem = n => new Memory(n, now);
  const videos = mem(4000), people = mem(4000), creators = mem(2000), again = mem(30_000), perAddress = mem(10_000), perAddressVideo = mem(20_000), realAddress = mem(20_000), lastReal = mem(10_000), perPerson = mem(10_000), homes = mem(10_000);
  const more = new Map(), odd = new Map();      // not written yet
  const hash = x => crypto.createHash('sha256').update(String(x)).digest('hex').slice(0, 24);
  const inc = n => FieldValue.increment(n);
  // an IPv6 home has a whole /64 of addresses: they count as one
  const place = ip => { const s = String(ip || '').replace(/^::ffff:/, ''); return hash(salt + (s.includes(':') ? s.split(':').slice(0, 4).join(':') : s)); };
  const one = (map, k, n = 1) => map.set(k, (map.get(k) || 0) + n);

  async function video(id) {
    let v = videos.get(id);
    if (v === undefined) {
      const s = await db.collection('videos').doc(id).get(); const d = s.exists ? s.data() : null;
      v = d ? { uid: String(d.uid || ''), sec: Number(d.duration) || 0, money: d.monetized === true } : null;
      videos.set(id, v, v ? 5 * MIN : MIN);
    }
    return v;
  }
  async function person(uid) {
    let p = people.get(uid);
    if (p === undefined) {
      try { const u = await auth.getUser(uid); p = { born: Date.parse(u.metadata?.creationTime) || now(), proven: u.emailVerified === true, off: u.disabled === true }; } catch { p = { born: now(), proven: false, off: true }; }
      people.set(uid, p, HOUR);
    }
    return p;
  }
  async function approved(uid) {
    let a = creators.get(uid);
    if (a === undefined) { const s = await db.collection('creator_applications').doc(uid).get(); a = s.exists && s.data().status === 'approved'; creators.set(uid, a, 5 * MIN); }
    return a;
  }

  /** is it a real view? answers true, or the reason why not */
  async function real({ id, v, uid, ms, phone, home }) {
    if (!uid) return 'guest';
    if (!v.uid) return 'nobody';
    if (uid === v.uid) return 'own';
    if (!(ms >= (v.sec > 0 ? Math.min(RULES.watchMs, v.sec * 700) : RULES.watchMs))) return 'short';
    const p = await person(uid);
    if (p.off || !p.proven) return 'unproven';
    if (now() - p.born < RULES.accountAge) return 'new';
    if (homes.get(v.uid) === home) return 'odd:home';               // the same house as the creator: a second account
    // from here on without a pause: two requests in the same moment must not both pass
    if (lastReal.get(uid)) return 'odd:fast';
    if ((perPerson.get(uid) || 0) >= RULES.realPerPersonDay) return 'odd:many';
    if ((realAddress.get(home + id) || 0) >= RULES.peoplePerAddressVideo) return 'odd:address';
    lastReal.set(uid, 1, RULES.gapMs); realAddress.add(home + id, DAY); perPerson.add(uid, DAY);
    const earn = v.money && await approved(v.uid) ? 1 : 0;
    const ref = db.collection('video_views').doc(id), b = db.batch(), at = FieldValue.serverTimestamp();
    b.create(ref.collection('by').doc('u_' + uid), { at });
    if (phone) b.create(ref.collection('by').doc('d_' + hash(phone)), { at });
    b.set(ref, { uid: v.uid, real: inc(1), earn: inc(earn), last: at }, { merge: true });
    b.set(db.collection('creator_views').doc(v.uid), { real: inc(1), earn: inc(earn), last: at, days: { [pkDay(now())]: inc(1) } }, { merge: true });
    try { await b.commit(); return true; } catch (e) {
      if (e.code !== 6 && !/already exists/i.test(e.message)) throw e;
      return 'again';                                               // this person or this phone counted before
    }
  }

  async function count({ id, uid = '', ms = 0, phone = '', ip = '' }) {
    if (!okId(id)) return { shown: false, real: 'id' };
    const home = place(ip);
    if (uid) homes.set(uid, home, DAY);
    if (perAddress.add(home, HOUR) > RULES.addressHour) return { shown: false, real: 'flood' };
    const v = await video(id);
    if (!v) return { shown: false, real: 'gone' };
    // the number under the video: the same viewer again only after some hours
    const who = id + (uid || home + hash(phone)); let shown = false;
    if (!again.get(who)) { again.set(who, 1, RULES.sameViewerAgain); if (perAddressVideo.add(home + id, HOUR) <= RULES.addressVideoHour) { one(more, id); shown = true; } }
    const r = await real({ id, v, uid, ms, phone, home });
    if (typeof r === 'string' && r.startsWith('odd:')) one(odd, v.uid);
    return { shown, real: r };
  }

  let writing = null;
  /** writes the collected numbers */
  const save = () => (writing ||= (async () => {
    const a = [...more], o = [...odd]; more.clear(); odd.clear();
    for (const [id, n] of a) try { await db.collection('videos').doc(id).update({ views: inc(n) }); } catch (e) { if (e.code !== 5 && !/no document|not.?found/i.test(e.message)) { one(more, id, n); log('[views]', e.message); } }
    for (const [uid, n] of o) try { await db.collection('creator_views').doc(uid).set({ odd: inc(n) }, { merge: true }); } catch (e) { one(odd, uid, n); }
  })().finally(() => { writing = null; }));

  async function mine(uid) {
    const s = await db.collection('creator_views').doc(uid).get(); const d = s.exists ? s.data() : {};
    return { real: d.real || 0, earn: d.earn || 0, today: d.days?.[pkDay(now())] || 0 };
  }
  async function all() {
    const s = await db.collection('creator_views').orderBy('real', 'desc').limit(500).get();
    return Object.fromEntries(s.docs.map(x => { const d = x.data(); return [x.id, { real: d.real || 0, earn: d.earn || 0, odd: d.odd || 0 }]; }));
  }

  function mount(app) {
    app.use('/views', (req, res, next) => {
      const o = req.headers.origin;
      if (SITES.has(o)) { res.set({ 'Access-Control-Allow-Origin': o, 'Access-Control-Allow-Headers': 'Authorization, Content-Type', 'Access-Control-Allow-Methods': 'GET, POST', 'Access-Control-Max-Age': '86400' }); res.vary('Origin'); }
      if (req.method === 'OPTIONS') return res.status(204).end();
      next();
    }, rateLimit({ windowMs: MIN, limit: 240, standardHeaders: true, legacyHeaders: false, message: { error: 'too_many', message: 'Too many at once. Wait a minute.' } }));
    const login = async req => { const t = String(req.headers.authorization || '').replace(/^Bearer\s+/i, ''); if (!t) return ''; try { return (await auth.verifyIdToken(t)).uid; } catch { return ''; } };
    const wrong = (res, s, error, message) => res.status(s).json({ error, message });
    app.post('/views', async (req, res) => {
      const b = req.body || {};
      if (!okId(b.id)) return wrong(res, 400, 'id', 'Which video?');
      try { await count({ id: b.id, uid: await login(req), ms: Number(b.ms) || 0, phone: typeof b.d === 'string' ? b.d.slice(0, 64) : '', ip: req.ip }); res.json({ ok: true }); } catch (e) { log('[views]', e.message); wrong(res, 500, 'server_error', 'Something went wrong.'); }
    });
    app.get('/views/mine', async (req, res) => {
      const uid = await login(req); if (!uid) return wrong(res, 401, 'login', 'Log in again.');
      try { res.set('Cache-Control', 'no-store').json(await mine(uid)); } catch (e) { log('[views]', e.message); wrong(res, 500, 'server_error', 'Something went wrong.'); }
    });
    app.get('/views/creators', async (req, res) => {
      const uid = await login(req); if (!uid) return wrong(res, 401, 'login', 'Log in again.');
      try {
        const me = await db.collection('users').doc(uid).get(); if (!me.exists || me.data().admin !== true) return wrong(res, 403, 'admin', 'Only an admin can do this.');
        res.set('Cache-Control', 'no-store').json({ creators: await all() });
      } catch (e) { log('[views]', e.message); wrong(res, 500, 'server_error', 'Something went wrong.'); }
    });
  }
  return { count, save, mine, all, mount };
}
