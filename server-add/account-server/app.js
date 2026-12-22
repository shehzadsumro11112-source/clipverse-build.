import crypto from 'node:crypto';
import express from 'express';
import rateLimit from 'express-rate-limit';
import nodemailer from 'nodemailer';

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
const EMAIL_RE = /^[^\s@]{1,64}@[^\s@]{1,190}\.[^\s@]{2,24}$/;

export function createApp({ db, auth, mailer, env = process.env }) {
  const mailReady = () => !!(env.CV_MAIL_USER && env.CV_MAIL_PASS);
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

  const sendCodeMail = (to, code) => mail().sendMail({
    from: `ClipVerse <${env.CV_MAIL_USER}>`,
    to,
    subject: `ClipVerse code: ${code}`,
    text: `Your ClipVerse code is ${code}\n\nType it in the ClipVerse app to set a new password. It works for ${CODE_MINUTES} minutes.\n\nIf you did not ask for this, ignore this email; your password stays the same.`,
    html: `<div style="font-family:Arial,sans-serif;max-width:420px;margin:auto;padding:24px;background:#120c1f;color:#fff;border-radius:16px">
<h2 style="margin:0 0 8px">ClipVerse</h2><p style="color:#cbb8ff">Your code to set a new password:</p>
<div style="font-size:34px;font-weight:bold;letter-spacing:8px;background:#2a1b45;padding:14px;border-radius:12px;text-align:center">${code}</div>
<p style="color:#cbb8ff;font-size:13px">Type it in the ClipVerse app. It works for ${CODE_MINUTES} minutes.<br>If you did not ask for this, ignore this email.</p></div>`,
  });

  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', 1);
  app.use(express.json({ limit: '10kb' }));
  const err = (res, status, error, message) => res.status(status).json({ error, message });

  app.get('/health', (req, res) => res.json({ ok: true, mail: mailReady() }));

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
      let exists = true;
      try { await auth.getUserByEmail(email); } catch { exists = false; }
      if (exists) {
        const code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
        try {
          await sendCodeMail(email, code);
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

  app.post('/password/confirm', async (req, res) => {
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
  });

  app.use((req, res) => err(res, 404, 'not_found', 'Unknown address.'));
  return app;
}
