// Messages: the app writes a message straight into the database (only the two people can read it there) and then tells this service its number.
// This service looks the message up itself, never at words from the caller, and tells the phones of the other person.
import rateLimit from 'express-rate-limit';

const CHAT_RE = /^[A-Za-z0-9]{4,128}_[A-Za-z0-9]{4,128}$/;
const MSG_RE = /^[A-Za-z0-9]{10,40}$/;
const FRESH = 5 * 60_000;
const GONE = new Set(['messaging/registration-token-not-registered', 'messaging/invalid-registration-token', 'messaging/invalid-argument']);

const line = (s, n) => String(s ?? '').replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, n);
const ms = v => (v && typeof v.toMillis === 'function' ? v.toMillis() : typeof v === 'number' ? v : 0);

export function createChat({ db, auth, push, remove = null, now = () => Date.now() }) {
  const told = new Map();   // chat -> the last message that was told: two quick calls never send twice
  const often = new Map();  // person -> times of the last pushes

  async function tell(uid, chat, msg) {
    const c = await db.collection('chats').doc(chat).get();
    const d = c.exists ? c.data() : null;
    if (!d || !Array.isArray(d.u) || d.u.length !== 2 || !d.u.includes(uid)) return { status: 403, why: 'not allowed' };
    const last = d.last || {};
    if (last.id !== msg || last.by !== uid || last.k === 'x' || now() - ms(last.at) > FRESH) return { sent: 0, why: 'old' };
    if (told.get(chat) === msg) return { sent: 0, why: 'already' };
    const times = (often.get(uid) || []).filter(t => now() - t < 60_000);
    if (times.length >= 30) return { sent: 0, why: 'many' };
    const other = d.u.find(x => x !== uid);
    const [mine, theirs, priv] = await Promise.all([db.collection('users').doc(uid).get(), db.collection('users').doc(other).get(), db.collection('users_private').doc(other).get()]);
    const p = priv.exists ? priv.data() : {};
    if ((p.blocked || []).includes(uid)) return { sent: 0, why: 'blocked' };
    const tokens = (Array.isArray(p.fcm) ? p.fcm : []).filter(t => typeof t === 'string' && t).slice(-10);
    if (!tokens.length) return { sent: 0, why: 'no devices' };
    const known = (d.ok || []).includes(other) || ((theirs.exists && theirs.data().following) || []).includes(uid);
    // a stranger: one notification, without the words
    if (!known && (d.wait || 0) > 1) return { sent: 0, why: 'waiting' };
    told.set(chat, msg); if (told.size > 5000) told.delete(told.keys().next().value);
    times.push(now()); often.set(uid, times); if (often.size > 5000) often.delete(often.keys().next().value);
    const me = mine.exists ? mine.data() : {}; const name = line(me.name || me.displayName, 40) || 'Somebody';
    const body = !known ? 'wants to send you a message' : last.k === 'v' ? 'sent you a video 🎬' : line(last.t, 120) || 'sent you a message';
    let sent = 0; const dead = [];
    await Promise.all(tokens.map(async token => {
      try { await push({ token, title: name, body, data: { chat: uid }, tag: `chat_${uid}` }); sent++; } catch (e) { if (GONE.has(e.code)) dead.push(token); else console.error('[chat] push', e.code || e.message); }
    }));
    if (dead.length && remove) await remove(other, dead).catch(() => {});
    return { sent };
  }

  function mount(app) {
    app.use('/chat', rateLimit({ windowMs: 60_000, limit: 90, standardHeaders: true, legacyHeaders: false, message: { error: 'too_many', message: 'Too many messages. Wait a minute.' } }));
    app.post('/chat/push', async (req, res) => {
      const token = String(req.headers.authorization || '').replace(/^Bearer\s+/i, ''); const chat = String(req.body?.chat || ''); const msg = String(req.body?.msg || '');
      if (!token) return res.status(401).json({ error: 'login', message: 'Log in first.' });
      if (!CHAT_RE.test(chat) || !MSG_RE.test(msg)) return res.status(400).json({ error: 'bad', message: 'Unknown message.' });
      let uid; try { uid = (await auth.verifyIdToken(token)).uid; } catch { return res.status(401).json({ error: 'login', message: 'Log in again.' }); }
      try { const { status = 200, ...r } = await tell(uid, chat, msg); res.status(status).json(r); } catch (e) { console.error('[chat]', e.message); res.status(500).json({ error: 'server_error', message: 'Something went wrong.' }); }
    });
  }
  return { mount, tell };
}
