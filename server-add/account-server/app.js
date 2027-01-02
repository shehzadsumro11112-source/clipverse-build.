import crypto from 'node:crypto';
import express from 'express';
import rateLimit from 'express-rate-limit';
import nodemailer from 'nodemailer';
import { MOODS } from './music.js';

// ClipVerse account service (its own small server, separate from everything else):
// "Forgot password?" inside the ClipVerse app. A 6-digit code goes to the email; the person types the code and the
// new password in the app, and this service sets it with Firebase admin rights.
//   POST /password/send     { email }                  -> { ok }  (same answer whether the account exists or not)
//   POST /password/confirm  { email, code, password }  -> { ok }
//   GET  /health
// Caddy sends https://clipverse.duckdns.org/account/... here (the /account part is removed).

const CODE_MINUTES = 10;
const MAX_TRIES = 5;
const MAX_SENDS_PER_HOUR = 5;
const EMAIL_RE = /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[a-z0-9.-]{1,190}\.[a-z0-9-]{2,24}$/i;   // plain addresses only: no < > , ; \" ( )

export function createApp({ db, auth, mailer, env = process.env, scanner = null, music = null, safeMusic = null, stock = null, voice = null, songs = null, share = null, wish = null, together = null, chat = null, sounds = null, adminTools = null, views = null }) {
  const mailReady = () => !!(env.CV_MAIL_USER && env.CV_MAIL_PASS);
  const sender = () => env.CV_MAIL_FROM || env.CV_MAIL_USER;
  const col = () => db.collection('cv_password_codes');
  const key = email => crypto.createHash('sha256').update(email).digest('hex');
  const codeHash = (email, code) => crypto.createHmac('sha256', env.CV_MAIL_PASS || 'x').update(`${email}:${code}`).digest('hex');
  const clean = e => String(e || '').trim().toLowerCase();

  let transport = mailer || null;
  const mail = () => (transport ||= nodemailer.createTransport({
    host: env.CV_MAIL_HOST || 'smtp.gmail.com',
    port: Number(env.CV_MAIL_PORT) || 465,
    secure: (Number(env.CV_MAIL_PORT) || 465) === 465,
    auth: { user: env.CV_MAIL_USER, pass: env.CV_MAIL_PASS },
  }));

  // Plain, personal-looking mail (light HTML, name, short text): heavy dark templates and codes in the subject
  // are what Gmail's spam filter dislikes most from a new sender.
  const sendCodeMail = (to, code, name) => {
    const hi = name ? `Hi ${String(name).replace(/[<>&"]/g, '').slice(0, 40)},` : 'Hi,';
    return mail().sendMail({
      // CV_MAIL_FROM = an address on ClipVerse's own domain (no-reply@clipverse.click) sent through Resend, whose
      // SPF/DKIM records on the domain are what let Gmail put the mail in the Inbox. Without it: the Gmail login itself.
      from: { name: 'ClipVerse', address: env.CV_MAIL_FROM || env.CV_MAIL_USER },
      to,
      subject: 'Your ClipVerse password code',
      headers: { 'X-Entity-Ref-ID': crypto.randomUUID() }, // each mail stands alone (no grouping into one thread)
      text: `${hi}\n\nSomeone (hopefully you) asked to change the password of your ClipVerse account.\n\nYour code: ${code}\n\nType it in the ClipVerse app. It works for ${CODE_MINUTES} minutes.\nIf it was not you, ignore this email. Your password stays the same.\n\nThe ClipVerse team`,
      html: `<div style="font-family:Arial,Helvetica,sans-serif;font-size:15px;line-height:1.5;color:#222;max-width:480px">
<p>${hi}</p>
<p>Someone (hopefully you) asked to change the password of your ClipVerse account.</p>
<p>Your code: <b style="font-size:22px;letter-spacing:3px">${code}</b></p>
<p>Type it in the ClipVerse app. It works for ${CODE_MINUTES} minutes.<br>If it was not you, ignore this email. Your password stays the same.</p>
<p>The ClipVerse team</p></div>`,
    });
  };

  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', 1);
  app.use((req, res, next) => { res.set({ 'X-Content-Type-Options': 'nosniff', 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'strict-origin-when-cross-origin', 'Strict-Transport-Security': 'max-age=15552000' }); next(); });
  app.use(express.json({ limit: '16kb' }));
  const err = (res, status, error, message) => res.status(status).json({ error, message });

  app.get('/health', (req, res) => {
    const st = scanner ? scanner.state() : null;
    const mu = music ? music.state() : null;
    res.json({
      ok: true, mail: mailReady(), from: mailReady() ? sender().replace(/^[^@]*/, '…') : '',
      copyright: st ? { on: true, soft: true, checked: st.checked, hidden: st.hidden, removed: st.removed, oldDone: st.oldDone, paused: Date.now() < st.pauseUntil } : { on: false },
      stock: stock ? { on: true, videos: stock.hasKey() } : { on: false },
      voice: voice ? voice.ops() : [],
      ...(songs ? { songs: songs.state() } : {}),
      ...(chat ? { chat: true } : {}),
      ...(adminTools ? { adminTools: true } : {}),
      ...(views ? { realViews: true } : {}),
      ...(sounds ? { beats: sounds.beats() } : {}),
      ...(mu ? { music: { on: true, checked: mu.checked, muted: mu.muted, oldDone: mu.oldDone } } : {}),
    });
  });

  // The uploader's own videos that the copyright check hid (only they see them, in their profile).
  app.get('/videos/hidden', async (req, res) => {
    try {
      const token = String(req.headers.authorization || '').replace(/^Bearer\s+/i, '');
      if (!token) return err(res, 401, 'login', 'Log in first.');
      let uid;
      try { uid = (await auth.verifyIdToken(token)).uid; } catch { return err(res, 401, 'login', 'Log in again.'); }
      const snap = await db.collection('videos_hidden').where('uid', '==', uid).limit(100).get();
      const ms = v => (v && typeof v.toMillis === 'function' ? v.toMillis() : typeof v === 'number' ? v : 0);
      const videos = snap.docs.map(d => {
        const x = d.data();
        return {
          id: d.id, url: x.url || '', title: x.title || '', caption: x.caption || '', type: x.type || 'short',
          duration: Number(x.duration) || 0, thumbAt: Number(x.thumbAt) || 0, user: x.user || '', uid,
          createdAt: ms(x.createdAt), reason: x.cr?.reason || 'This video looks like copyrighted content.',
        };
      }).sort((a, b) => b.createdAt - a.createdAt);
      res.json({ videos });
    } catch (e) {
      console.error('[hidden]', e.message);
      err(res, 500, 'server_error', 'Something went wrong. Please try again.');
    }
  });

  // the Admin Panel of the app (only accounts with users/{uid}.admin == true)
  if (adminTools) {
    app.use('/admin', rateLimit({ windowMs: 60_000, limit: 60, standardHeaders: true, legacyHeaders: false, message: { error: 'too_many', message: 'Too many at once. Wait a minute.' } }));
    const boss = work => async (req, res) => {
      try {
        const me = await adminTools.who(req.headers.authorization);
        const out = me.uid ? await work(me.uid, req) : me;
        if (out.status) return err(res, out.status, out.status === 401 ? 'login' : out.status === 403 ? 'no_admin' : 'not_done', out.message);
        res.set('Cache-Control', 'no-store'); res.json(out);
      } catch (e) {
        console.error('[admin]', e.message);
        err(res, 500, 'server_error', 'Something went wrong. Please try again.');
      }
    };
    app.get('/admin/removed', boss(() => adminTools.removed()));
    app.post('/admin/remove', boss((uid, req) => adminTools.remove(uid, req.body || {})));
    app.post('/admin/restore', boss((uid, req) => adminTools.restore(uid, req.body || {})));
  }

  // at most 8 requests per 15 minutes from one internet address
  app.use('/password', rateLimit({ windowMs: 15 * 60_000, limit: 8, standardHeaders: true, legacyHeaders: false,
    message: { error: 'too_many', message: 'Too many tries. Wait 15 minutes and try again.' } }));

  app.post('/password/send', async (req, res) => {
    try {
      if (!mailReady()) return err(res, 503, 'mail_not_set_up', 'Password codes are not set up yet.');
      const email = clean(req.body?.email);
      if (!EMAIL_RE.test(email)) return err(res, 400, 'bad_email', 'Type a valid email.');
      const ref = col().doc(key(email));
      const snap = await ref.get();
      const now = Date.now();
      const sends = (snap.exists ? snap.data().sends || [] : []).filter(t => now - t < 3600_000);
      if (sends.length && now - sends[sends.length - 1] < 60_000) return err(res, 429, 'wait', 'Wait one minute before asking for a new code.');
      if (sends.length >= MAX_SENDS_PER_HOUR) return err(res, 429, 'too_many', 'Too many codes for this email. Try again in an hour.');
      let user = null;
      try { user = await auth.getUserByEmail(email); } catch { user = null; }
      if (user) {
        const code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
        try {
          await sendCodeMail(email, code, user.displayName);
        } catch (e) {
          console.error('[mail]', e.message);
          return err(res, 502, 'mail_failed', 'The email could not be sent. Try again in a minute.');
        }
        await ref.set({ hash: codeHash(email, code), expires: now + CODE_MINUTES * 60_000, tries: 0, sends: [...sends, now] });
      } else {
        await ref.set({ hash: '', expires: 0, tries: 0, sends: [...sends, now] });
      }
      // the same answer either way, so nobody can find out which emails have an account
      res.json({ ok: true, minutes: CODE_MINUTES });
    } catch (e) {
      console.error('[send]', e.message);
      err(res, 500, 'server_error', 'Something went wrong. Please try again.');
    }
  });

  // One try after the other for the same email: many tries in the same moment must not slip past the limit of 5
  const trying = new Map();
  const inTurn = (k, f) => { const p = (trying.get(k) || Promise.resolve()).then(f, f); trying.set(k, p); return p.finally(() => { if (trying.get(k) === p) trying.delete(k); }); };
  app.post('/password/confirm', (req, res) => inTurn(key(clean(req.body?.email)), async () => {
    try {
      const email = clean(req.body?.email);
      const code = String(req.body?.code || '').replace(/\D/g, '');
      const password = String(req.body?.password || '');
      if (!EMAIL_RE.test(email) || code.length !== 6) return err(res, 400, 'bad_code', 'Type the 6-digit code from the email.');
      if (password.length < 6 || password.length > 128) return err(res, 400, 'weak_password', 'The new password needs at least 6 characters.');
      const ref = col().doc(key(email));
      const snap = await ref.get();
      const d = snap.exists ? snap.data() : null;
      if (!d || !d.hash || Date.now() > d.expires) return err(res, 400, 'code_expired', 'This code has expired. Ask for a new code.');
      if ((d.tries || 0) >= MAX_TRIES) return err(res, 400, 'code_locked', 'Too many wrong codes. Ask for a new code.');
      if (!crypto.timingSafeEqual(Buffer.from(codeHash(email, code)), Buffer.from(d.hash))) {
        await ref.update({ tries: (d.tries || 0) + 1 });
        const left = MAX_TRIES - (d.tries || 0) - 1;
        return err(res, 400, 'wrong_code', left > 0 ? `Wrong code. ${left} tries left.` : 'Wrong code. Ask for a new code.');
      }
      const user = await auth.getUserByEmail(email);
      await auth.updateUser(user.uid, { password });
      await auth.revokeRefreshTokens(user.uid); // other phones are signed out: only the new password works now
      await ref.set({ hash: '', expires: 0, tries: 0, sends: d.sends || [] });
      res.json({ ok: true });
    } catch (e) {
      console.error('[confirm]', e.message);
      err(res, 500, 'server_error', 'Something went wrong. Please try again.');
    }
  }));

  // Safe music for the app's editor (songs that are free to use and are never muted)
  if (safeMusic) {
    app.use('/music', rateLimit({ windowMs: 60_000, limit: 30, standardHeaders: true, legacyHeaders: false,
      message: { error: 'too_many', message: 'Too many searches. Wait a minute.' } }));
    app.get('/music/moods', (req, res) => res.json({ moods: MOODS }));
    app.get('/music/search', async (req, res) => {
      try {
        res.set('Cache-Control', 'public, max-age=3600');
        res.json(await safeMusic.search(req.query.q, req.query.page));
      } catch (e) {
        console.error('[music]', e.message);
        err(res, e.status === 429 ? 429 : 502, 'music', e.status ? e.message : 'The music library is not answering. Try again.');
      }
    });
  }

  // Stock photos / videos for the editor
  if (stock) {
    app.use('/stock', rateLimit({ windowMs: 60_000, limit: 40, standardHeaders: true, legacyHeaders: false,
      message: { error: 'too_many', message: 'Too many searches. Wait a minute.' } }));
    app.get('/stock', async (req, res) => {
      try {
        res.set('Cache-Control', 'public, max-age=3600');
        res.json(await stock.search(req.query.type, req.query.q));
      } catch (e) {
        console.error('[stock]', e.message);
        err(res, e.status || 502, 'stock', e.status ? e.message : 'The stock library is not answering. Try again.');
      }
    });
  }

  // AI songs (editor): Lyria through OpenRouter, with a daily limit; off until .env names the models
  if (songs) {
    const uidOf = async req => {
      const token = String(req.headers.authorization || '').replace(/^Bearer\s+/i, '');
      if (!token) return null;
      try { return (await auth.verifyIdToken(token)).uid; } catch { return null; }
    };
    app.use('/songs', rateLimit({ windowMs: 60_000, limit: 60, standardHeaders: true, legacyHeaders: false,
      message: { error: 'too_many', message: 'Too many requests. Wait a minute.' } }));
    app.get('/songs/file/:name', (req, res) => {
      const f = songs.file(String(req.params.name).replace(/\.m4a$/, ''));
      if (!f) return err(res, 404, 'not_found', 'This song is gone.');
      res.set('Cache-Control', 'public, max-age=604800');
      res.type('audio/mp4').sendFile(f, e => { if (e && !res.headersSent) err(res, 404, 'not_found', 'This song is gone.'); });
    });
    app.get('/songs/on', (req, res) => { res.set('Cache-Control', 'public, max-age=300'); res.json({ on: songs.on() }); });
    app.get('/songs/quota', async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) return err(res, 401, 'login', 'Log in first.');
      res.json(songs.quota(uid));
    });
    app.post('/songs/make', async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) return err(res, 401, 'login', 'Log in first.');
      try { res.json(songs.make(uid, req.body || {})); } catch (e) { err(res, e.status || 500, 'songs', e.status ? e.message : 'Something went wrong. Please try again.'); }
    });
    app.get('/songs/job/:id', async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) return err(res, 401, 'login', 'Log in first.');
      const j = songs.job(uid, String(req.params.id));
      if (!j) return err(res, 404, 'not_found', 'This song job is gone. Please try again.');
      res.json(j);
    });
    app.post('/songs/:id/keep', async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) return err(res, 401, 'login', 'Log in first.');
      res.json({ ok: songs.keep(uid, String(req.params.id).replace(/^ai:/, '')) });
    });
  }

  // Voice only / Remove vocals (editor), the same job API as the AI server
  if (voice) {
    app.use('/ai', rateLimit({ windowMs: 60_000, limit: 60, standardHeaders: true, legacyHeaders: false,
      message: { error: 'Too many requests. Wait a minute.' } }));
    voice.mount(app);
  }

  // Share links (v.clipverse.click): preview picture for WhatsApp etc., and the app opens them
  if (share) share.mount(app);
  if (wish) wish.mount(app, rateLimit({ windowMs: 60_000, limit: 90, standardHeaders: true, legacyHeaders: false }));
  // Catch It and One Roof: clips between friends, /c/<code> and /r/<code>
  if (together) together.mount(app);
  // Add sound: the most used sounds (the beats themselves are plain files, /desi; the website may read them too)
  app.use('/desi', (req, res, next) => { res.set('Access-Control-Allow-Origin', '*'); next(); });
  if (views) views.mount(app);
  if (sounds) sounds.mount(app, rateLimit({ windowMs: 60_000, limit: 60, standardHeaders: true, legacyHeaders: false }));
  // Messages: the push to the other person's phone
  if (chat) chat.mount(app);

  // ClipVerse legal pages (policy.clipverse.click): /privacy-policy, /terms, /child-safety, /delete-account
  const pub = new URL('./public', import.meta.url).pathname;
  app.use(express.static(pub, { extensions: ['html'], maxAge: '1h' }));
  app.get(['/privacy', '/privacy_policy', '/policy'], (req, res) => res.redirect(301, '/privacy-policy'));

  app.use((req, res) => err(res, 404, 'not_found', 'Unknown address.'));
  return app;
}
