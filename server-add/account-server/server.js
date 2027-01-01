import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';
import { createApp } from './app.js';
import { createMusic } from './music.js';
import { createStock } from './stock.js';
import { createVoice } from './voice.js';
import { createSongs } from './songs.js';
import { createShare } from './share.js';
import { createWish } from './wish.js';
import { createTogether } from './together.js';
import { createChat } from './chat.js';
import { createNews } from './news.js';
import { createSounds } from './sounds.js';
import { createAdmin } from './admin.js';
import { createViews } from './views.js';
import { createRequire } from 'node:module';
import { createScanner, firestoreStore, geminiCheck, createMusicScanner, firestoreMusicStore, geminiMusicCheck } from './copyright.js';

// Firebase admin access to the ClipVerse project: the service-account JSON file (chmod 600) next to this file.
const saFile = process.env.FIREBASE_SERVICE_ACCOUNT_FILE || new URL('./service-account.json', import.meta.url).pathname;
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(saFile, 'utf8'))) });
const db = admin.firestore();
const safeMusic = createMusic({ dir: new URL('./data', import.meta.url).pathname });
// the lists of the moods are got quietly, one in three minutes, and kept for a week
setInterval(() => { const m = safeMusic.missing(); if (m) safeMusic.search(m).catch(e => console.log(`[music] ${m}: ${e.message}`)); }, 180_000).unref();
const stock = createStock();
let ffmpegPath = null;
try { ffmpegPath = createRequire(import.meta.url)('ffmpeg-static'); } catch { /* optional */ }
const songs = createSongs({ dir: new URL('./data', import.meta.url).pathname, ffmpeg: ffmpegPath });
const share = createShare({ db, dir: new URL('./data', import.meta.url).pathname, ffmpeg: ffmpegPath, logo: new URL('./public/logo.png', import.meta.url).pathname });
const wish = createWish({ dir: new URL('./data', import.meta.url).pathname, img: new URL('./public/wish', import.meta.url).pathname });
// "somebody caught it" as a push message to the phone of who threw it
const push = ({ token, title, body, data, tag }) => admin.messaging().send({ token, notification: { title, body }, data, android: { priority: 'high', ...(tag ? { notification: { tag } } : {}) } });
const together = createTogether({ dir: new URL('./data', import.meta.url).pathname, img: new URL('./public/together', import.meta.url).pathname, push });
// messages: phones that do not exist any more are forgotten
const forget = (uid, l) => db.collection('users_private').doc(uid).update({ fcm: admin.firestore.FieldValue.arrayRemove(...l) });
const chat = createChat({ db, auth: admin.auth(), push, remove: forget });
// a new video that passed the copyright check: the followers hear about it
const news = createNews({ db, send: l => admin.messaging().sendEach(l), dir: new URL('./data', import.meta.url).pathname, warm: id => share.makeThumb(id), remove: forget });
// the Admin Panel: take a video away, put it back
const adminTools = createAdmin({ db, auth: admin.auth(), FieldValue: admin.firestore.FieldValue, dir: new URL('./data', import.meta.url).pathname });
// real views: the only ones that money is counted from
const views = createViews({ db, auth: admin.auth(), FieldValue: admin.firestore.FieldValue });
setInterval(() => views.save().catch(() => {}), 20_000).unref();
const voice = createVoice({ auth: admin.auth(), dir: new URL('./voice', import.meta.url).pathname, ffmpeg: ffmpegPath });

// Copyright check: on when a Gemini key is set (CR_ENABLED=0 turns it off). One round per minute.
let scanner = null;
let music = null;
// the page "Add sound": ClipVerse's own beats and the most used sounds
const sounds = createSounds({ db, dir: new URL('./public/desi', import.meta.url).pathname, music: () => (music ? music.state() : null) });
if (process.env.GEMINI_API_KEY && process.env.CR_ENABLED !== '0') {
  const dataDir = new URL('./data', import.meta.url).pathname;
  const { FieldValue, Timestamp } = admin.firestore;
  scanner = createScanner({ store: firestoreStore(db, FieldValue, Timestamp), dataDir, check: geminiCheck(process.env), onGood: v => news.tell(v) });
  if (process.env.MU_ENABLED !== '0') {
    const base = geminiMusicCheck(process.env);
    // a video that uses a ClipVerse "Safe music" track is never muted
    const check = async v => {
      const sid = v.sound && v.sound.id;
      if (typeof sid === 'string' && sid.startsWith('ai:') && songs.isSafe(sid)) {
        return { music: false, confidence: 0, song: '', reason: 'ClipVerse AI song', safe: true };
      }
      if (sounds.isOwn(sid)) return { music: false, confidence: 0, song: '', reason: 'ClipVerse beat', safe: true };
      if (typeof sid === 'string' && sid.startsWith('ov:')) {
        const safe = await safeMusic.isSafe(sid);
        if (safe === true) return { music: false, confidence: 0, song: '', reason: 'ClipVerse safe music', safe: true };
        if (safe === null) throw new Error('safe music lookup failed, trying again later');
      }
      return base(v);
    };
    music = createMusicScanner({ store: firestoreMusicStore(db, FieldValue, Timestamp), dataDir, check });
  }
  // one job at a time (the server is small): pictures first, then sound
  let busy = false;
  const round = async () => {
    if (busy) return;
    busy = true;
    try {
      await scanner.tick();
      if (music) await music.tick();
    } catch (e) {
      console.error('[copyright] round:', e.message);
    } finally { busy = false; }
  };
  setTimeout(round, 10_000);
  setInterval(round, 60_000);
  console.log(`copyright check: on (pictures${music ? ' + music' : ''}); followers hear about new videos`);
} else {
  console.log('copyright check: off (no GEMINI_API_KEY)');
}

const port = Number(process.env.PORT) || 3200;
createApp({ db, auth: admin.auth(), scanner, music, safeMusic, stock, voice, songs, share, wish, together, chat, sounds, adminTools, views }).listen(port, '127.0.0.1', () => {
  console.log(`clipverse-account on 127.0.0.1:${port}`);
});
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, async () => { wish.save(); together.save(); await Promise.race([views.save().catch(() => {}), new Promise(r => setTimeout(r, 1200))]); process.exit(0); });   // pm2 restart: keep the last numbers
