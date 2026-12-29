// Admin Panel of the app: take a video away that breaks the rules, and put it back. Only for accounts with users/{uid}.admin == true.
//   POST /admin/remove    { id, owner?, reason }  -> { ok }      the video goes to `videos_removed`: nobody sees it any more, nothing is destroyed
//   POST /admin/restore   { id }                  -> { ok }      and back (also a video that the copyright check took away by mistake)
//   GET  /admin/removed                           -> { videos }  what was taken away, newest first
// The uploader gets a note in the bell, both times. Every step is written down in data/admin-log.jsonl.
import fs from 'node:fs';
import path from 'node:path';

const okId = x => typeof x === 'string' && /^[A-Za-z0-9._-]{4,128}$/.test(x) && !/^\.+$/.test(x);
const ms = v => (v && typeof v.toMillis === 'function' ? v.toMillis() : typeof v === 'number' ? v : 0);
const words = (x, n) => String(x || '').replace(/\s+/g, ' ').trim().slice(0, n);
const bad = (status, message) => ({ status, message });

export function createAdmin({ db, auth, FieldValue, dir = null, now = () => Date.now(), log = console.log }) {
  const stamp = () => FieldValue.serverTimestamp();
  const write = line => { if (dir) try { fs.mkdirSync(dir, { recursive: true }); fs.appendFileSync(path.join(dir, 'admin-log.jsonl'), JSON.stringify({ at: new Date(now()).toISOString(), ...line }) + '\n'); } catch (e) { log(`[admin] log: ${e.message}`); } };
  const note = (to, vid, text) => (to ? db.collection('notifications').add({ to, from: 'clipverse', fromName: 'ClipVerse', type: 'admin', vid, text: text.slice(0, 160), createdAt: stamp(), read: false }) : Promise.resolve());

  /** Who is asking? { uid } or { status, message } */
  async function who(header) {
    const token = String(header || '').replace(/^Bearer\s+/i, '');
    if (!token) return bad(401, 'Log in first.');
    let uid;
    try { uid = (await auth.verifyIdToken(token)).uid; } catch { return bad(401, 'Log in again.'); }
    const me = await db.collection('users').doc(uid).get();
    return me.exists && me.data().admin === true ? { uid } : bad(403, 'Only an admin can do this.');
  }

  async function remove(admin, { id, owner, reason } = {}) {
    if (!okId(id)) return bad(400, 'Which video?');
    const why = words(reason, 80) || 'It breaks the rules of ClipVerse';
    const places = [['videos', db.collection('videos').doc(id)]];
    if (okId(owner)) places.push(['followers', db.collection('users').doc(owner).collection('followers_videos').doc(id)]);
    const to = db.collection('videos_removed').doc(id);
    const video = await db.runTransaction(async tx => {
      for (const [from, ref] of places) {
        const s = await tx.get(ref);
        if (!s.exists) continue;
        const d = s.data();
        tx.set(to, { ...d, cr: { kind: 'admin', reason: why, from, by: admin }, crAt: stamp() });
        tx.delete(ref);
        return d;
      }
      return null;
    });
    if (!video && !(await to.get()).exists) return bad(404, 'This video is not there any more.');
    await settle(id).catch(e => log(`[admin] reports of ${id}: ${e.message}`));
    if (!video) return { ok: true, already: true };
    write({ admin, action: 'remove', id, uid: video.uid, user: video.user, title: words(video.title || video.caption, 80), reason: why });
    log(`[admin] removed ${id} (${video.user || video.uid}): ${why}`);
    const name = words(video.title || video.caption, 40);
    await note(video.uid, '', `removed your video${name ? ` "${name}"` : ''}. Reason: ${why}`).catch(e => log(`[admin] note: ${e.message}`));
    return { ok: true };
  }

  /** The reports about a video that is gone are done. */
  async function settle(id) {
    const s = await db.collection('reports').where('vid', '==', id).limit(200).get();
    await Promise.all(s.docs.map(d => d.ref.delete()));
  }

  async function restore(admin, { id } = {}) {
    if (!okId(id)) return bad(400, 'Which video?');
    for (const col of ['videos_removed', 'videos_hidden']) {
      const ref = db.collection(col).doc(id);
      const video = await db.runTransaction(async tx => {
        const s = await tx.get(ref);
        if (!s.exists) return null;
        const { cr, crAt, ...d } = s.data();
        const back = cr?.from === 'followers' && okId(d.uid) ? db.collection('users').doc(d.uid).collection('followers_videos').doc(id) : db.collection('videos').doc(id);
        tx.set(back, { ...d, crOk: true });
        tx.delete(ref);
        return d;
      });
      if (!video) continue;
      write({ admin, action: 'restore', id, uid: video.uid, user: video.user, was: col });
      log(`[admin] put back ${id} (${video.user || video.uid})`);
      await note(video.uid, id, 'put your video back. Everybody can see it again.').catch(e => log(`[admin] note: ${e.message}`));
      return { ok: true };
    }
    return bad(404, 'This video is not there any more.');
  }

  async function removed() {
    const lists = await Promise.all(['videos_removed', 'videos_hidden'].map(async col => (await db.collection(col).orderBy('crAt', 'desc').limit(40).get()).docs.map(d => {
      const x = d.data();
      return {
        id: d.id, url: x.url || '', title: x.title || '', caption: x.caption || '', type: x.type || 'short', duration: Number(x.duration) || 0, thumbAt: Number(x.thumbAt) || 0,
        user: x.user || '', uid: x.uid || '', views: Number(x.views) || 0, createdAt: ms(x.createdAt), at: ms(x.crAt),
        reason: x.cr?.reason || '', by: x.cr?.kind === 'admin' ? 'admin' : 'copyright',
      };
    })));
    return { videos: lists.flat().sort((a, b) => b.at - a.at).slice(0, 60) };
  }

  return { who, remove, restore, removed };
}
