// New videos: when the copyright check let a new public video through, the phones of the people who follow its maker hear about it.
// Nobody is told too often: one video of the same person in three hours, four a day in all. Who switched it off (Settings > Notifications
// in the app) or blocked the maker hears nothing. The phone itself decides about the sound (none at night); an app before 5.8.0 cannot do
// that and has no switch, so it is not told.
import fs from 'node:fs';
import path from 'node:path';

const HOUR = 3_600_000;
const SINCE = 91;                                                         // the number of version 5.8.0
export const LIMITS = { age: 6 * HOUR, same: 3 * HOUR, day: 4, followers: 3000 };
const GONE = new Set(['messaging/registration-token-not-registered', 'messaging/invalid-registration-token', 'messaging/invalid-argument']);
const line = (s, n) => String(s ?? '').replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, n);
const parts = (l, n) => Array.from({ length: Math.ceil(l.length / n) }, (_, i) => l.slice(i * n, i * n + n));

export function createNews({ db, send, dir, warm = null, remove = null, now = () => Date.now(), log = console.log }) {
  fs.mkdirSync(dir, { recursive: true });
  const file = path.join(dir, 'news.json');
  let st; try { st = JSON.parse(fs.readFileSync(file, 'utf8')); } catch { st = null; }
  if (!st || !st.done || !st.told) st = { done: {}, told: {} };          // video -> when; follower -> [[maker, when], ...]
  const save = () => { try { fs.writeFileSync(file + '.tmp', JSON.stringify(st)); fs.renameSync(file + '.tmp', file); } catch (e) { log(`[news] save: ${e.message}`); } };
  function tidy() {
    const t = now();
    for (const [k, at] of Object.entries(st.done)) if (t - at > 24 * HOUR) delete st.done[k];
    for (const [k, l] of Object.entries(st.told)) { const n = l.filter(x => t - x[1] < 24 * HOUR); if (n.length) st.told[k] = n; else delete st.told[k]; }
  }

  /** [v] = a video as the copyright check has it: { id, uid, user, title, caption, createdMs } */
  async function tell(v) {
    if (!v || !v.id || !v.uid || !v.createdMs || now() - v.createdMs > LIMITS.age) return { sent: 0, why: 'old' };
    if (st.done[v.id]) return { sent: 0, why: 'already' };
    tidy(); st.done[v.id] = now(); save();                              // first, so a restart in the middle never tells twice
    const priv = db.collection('users_private');
    const [fans, own] = await Promise.all([db.collection('users').where('following', 'array-contains', v.uid).select().limit(LIMITS.followers).get(), priv.doc(v.uid).get()]);
    const shut = new Set((own.exists && own.data().blocked) || []);
    const ids = fans.docs.map(d => d.id).filter(id => id !== v.uid && !shut.has(id));
    if (!ids.length) return { sent: 0, why: 'no followers' };

    const t = now(); const people = [];
    for (const some of parts(ids, 200)) {
      for (const p of await db.getAll(...some.map(id => priv.doc(id)))) {
        const d = p.exists ? p.data() : null; if (!d) continue;
        if ((d.blocked || []).includes(v.uid) || !(Number(d.push?.app) >= SINCE) || d.push.new === false) continue;
        const heard = st.told[p.id] || [];
        if (heard.length >= LIMITS.day || heard.some(x => x[0] === v.uid && t - x[1] < LIMITS.same)) continue;
        const tokens = (Array.isArray(d.fcm) ? d.fcm : []).filter(x => typeof x === 'string' && x).slice(-10);
        if (tokens.length) people.push({ id: p.id, tokens });
      }
    }
    if (!people.length) return { sent: 0, why: 'nobody to tell' };

    if (warm) await Promise.race([Promise.resolve(warm(v.id)).catch(() => {}), new Promise(r => setTimeout(r, 25_000).unref?.())]);   // the picture is ready when the phones ask for it
    const name = line(v.user, 30);
    const data = { kind: 'new', vid: String(v.id), by: String(v.uid), title: `${name ? '@' + name : 'Somebody you follow'} posted a new video`, body: line(v.title || v.caption, 100) || 'Tap to watch it.' };
    const all = people.flatMap(p => p.tokens.map(token => ({ who: p.id, token }))); const dead = new Map(); const got = new Set(); let sent = 0;
    for (const some of parts(all, 400)) {
      const r = await send(some.map(x => ({ token: x.token, data, android: { priority: 'high', ttl: 6 * HOUR } })));
      r.responses.forEach((a, i) => {
        const x = some[i];
        if (a.success) { sent++; got.add(x.who); } else if (GONE.has(a.error?.code)) dead.set(x.who, [...(dead.get(x.who) || []), x.token]); else log(`[news] push: ${a.error?.code || a.error?.message}`);
      });
    }
    for (const id of got) st.told[id] = [...(st.told[id] || []), [v.uid, t]];
    save();
    if (remove) for (const [id, l] of dead) await Promise.resolve(remove(id, l)).catch(() => {});
    log(`[news] ${v.id}: told ${got.size} of ${ids.length} followers`);
    return { sent, people: got.size };
  }
  return { tell, state: () => st };
}
