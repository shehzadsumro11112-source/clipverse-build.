import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';

// ClipVerse copyright check.
// Every video gets a few still pictures looked at by Gemini. A clip from a film / drama / TV show, a music video,
// a sports or news broadcast counts as copyrighted when it is a plain copy and the check can say what it is (see mustHide).
// Since January 2027 a little softer: own edits, reactions and videos with the watermark of another app stay public.
//   - videos that were already on ClipVerse when the check started  -> moved to `videos_removed` (gone for everyone)
//   - videos uploaded after that                                     -> moved to `videos_hidden` (only the uploader
//     sees them, in their own profile) + a bell notification
// Nothing is destroyed: the documents keep all their data and `node tools/restore.js <id>` puts one back.
// Videos are taken one by one, a few per minute, so the free Gemini quota is enough.

const MUX = /^https:\/\/stream\.mux\.com\/([A-Za-z0-9]+)\//i;
const BUNNY = /^https:\/\/(?:vz-[a-z0-9-]+\.b-cdn\.net|video\.clipverse\.click)\/([0-9a-f-]{30,40})\//i;
const ORACLE = /^https?:\/\/[^/]+\/uploads\/videos\/([A-Za-z0-9._-]+)/;
const R2 = /^https?:\/\/[^/]+\/videos\/[A-Za-z0-9_-]+\/(\d{10,}-[0-9a-f]+\.mp4)(?:\?.*)?$/i;

const PROMPT = `You check videos uploaded to ClipVerse, a short-video app, for copyright problems.
You get a few still frames from ONE video, plus its title and caption.

Be fair to the uploader: only plain copies of somebody else's production are a problem.

Answer "copyrighted": true only when nearly all frames are plain copies of one of these, with nothing of the uploader in them:
- a scene from a film, web series, TV drama, cartoon or TV show
- an official music video or a concert broadcast
- a sports broadcast or a news channel broadcast (channel logo, score bar, ticker)
and you can say which one it is: the name of the film / show / song / match, or the channel whose logo is seen.

Answer "copyrighted": false for
- everything the person filmed or made themselves: selfies, vlogs, people talking, dancing, singing, acting, pranks, cooking, games they play, travel, pets, own animations, AI videos
- own work built on something else: reactions, comments, reviews, parody, memes, lip-sync, duets, split screens, photo or clip edits with own texts, a few seconds of a film inside an own video
- a watermark, logo or @username of TikTok, Instagram, YouTube, CapCut or another app: many people bring their own videos from there (kind "other_app", copyrighted false)
- music in the background
- a video that only looks professional
When unsure, answer false.

Reply with JSON only:
{"copyrighted": boolean, "confidence": number between 0 and 1, "kind": "film_tv" | "music_video" | "sports" | "news" | "other_app" | "none", "work": "name of the film, show, song, match or channel, else empty", "own_part": boolean (true when the uploader added something of their own), "reason": "one short English sentence a normal user understands"}`;

/** When a video is hidden: only a plain copy of a film, show, music video or broadcast that the check can name and is very sure about. */
export const mustHide = (res, minConf = 0.9) => !!(res && res.copyrighted && res.confidence >= minConf && res.kind !== 'other_app' && !res.ownPart && String(res.work || '').trim().length >= 2);

// The link of a video is written by people: this server opens only ordinary https links of the internet with it,
// never a file of this computer, an address inside the network or another kind of link.
export const openable = url => {
  const s = String(url || '');
  if (!/^https:\/\/[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}\/[^\s"'<>|\\]*$/i.test(s)) return false;
  return !/^https:\/\/[^/]*(localhost|\.internal|\.local|\.nip\.io|\.sslip\.io)(:|\/)/i.test(s);
};
const ONLY_WEB = ['-protocol_whitelist', 'http,https,tls,tcp,crypto'];

export function frameSources(url, duration) {
  const d = Number(duration) || 0;
  const times = d > 3 ? [d * 0.15, d * 0.5, d * 0.85].map(t => Math.max(0.5, Math.round(t * 10) / 10)) : [1, 4, 8];
  const m = MUX.exec(url);
  if (m) return { images: times.map(t => `https://image.mux.com/${m[1]}/thumbnail.jpg?time=${t}&width=480`), videos: [], times };
  const b = BUNNY.exec(url);
  if (b) {
    return {
      images: [`https://video.clipverse.click/${b[1]}/thumbnail.jpg`],
      videos: [`https://video.clipverse.click/${b[1]}/play_240p.mp4`, `https://video.clipverse.click/${b[1]}/play_360p.mp4`, url],
      times,
    };
  }
  const r = R2.exec(url);
  if (r) return { images: [], videos: [url, `http://127.0.0.1:3000/uploads/videos/${r[1]}`, `https://clipverse.duckdns.org/uploads/videos/${r[1]}`], times };
  const o = ORACLE.exec(url);
  if (o) return { images: [], videos: [`http://127.0.0.1:3000/uploads/videos/${o[1]}`, url], times };
  return { images: [], videos: openable(url) ? [url] : [], times };
}

function ffmpegBin() {
  return import('ffmpeg-static').then(m => m.default || 'ffmpeg').catch(() => 'ffmpeg');
}

/** One JPEG frame of a video file on the internet at second `t` (ffmpeg reads only the part it needs). */
export async function grabFrame(url, t, timeoutMs = 30000) {
  const bin = await ffmpegBin();
  return new Promise(resolve => {
    const p = spawn(bin, ['-v', 'error', ...ONLY_WEB, '-ss', String(t), '-i', url, '-frames:v', '1', '-vf', 'scale=480:-2', '-f', 'image2', '-c:v', 'mjpeg', '-q:v', '5', 'pipe:1'],
      { stdio: ['ignore', 'pipe', 'ignore'] });
    const chunks = [];
    const timer = setTimeout(() => p.kill('SIGKILL'), timeoutMs);
    p.stdout.on('data', c => chunks.push(c));
    p.on('error', () => { clearTimeout(timer); resolve(null); });
    p.on('close', () => { clearTimeout(timer); const buf = Buffer.concat(chunks); resolve(buf.length > 500 ? buf : null); });
  });
}

async function fetchImage(url) {
  try {
    const r = await fetch(url, { signal: AbortSignal.timeout(15000) });
    if (!r.ok || !String(r.headers.get('content-type') || '').startsWith('image/')) return null;
    const buf = Buffer.from(await r.arrayBuffer());
    return buf.length > 500 ? buf : null;
  } catch {
    return null;
  }
}

/** Up to 4 pictures of a video. */
export async function collectFrames(video, { fetchImg = fetchImage, grab = grabFrame } = {}) {
  const src = frameSources(video.url || '', video.duration);
  const out = [];
  for (const u of src.images) { const b = await fetchImg(u); if (b) out.push(b); }
  if (out.length < 3) {
    for (const v of src.videos) {
      let got = 0;
      for (const t of src.times) { const b = await grab(v, t); if (b) { out.push(b); got++; } }
      if (got) break; // this file worked
    }
  }
  return out.slice(0, 4);
}

export class QuotaError extends Error {}

export class BusyError extends QuotaError {}

/**
 * Gemini models tried in order: when one is busy (503), used up (429) or missing (404), the next one is asked.
 * The Lite models come first: on the free plan they have about 500 requests a day each, Flash only about 20
 * (and ClipClaud, which uses the same key, needs those).
 */
export const modelList = env => String(env.CR_MODEL || 'gemini-flash-lite-latest,gemini-3.1-flash-lite,gemini-flash-latest,gemini-3.6-flash')
  .split(',').map(x => x.trim()).filter(Boolean);

/** One Gemini request with fallback models. Returns { json, model }. Busy / limit errors as above. */
export async function callGemini(parts, env, doFetch = fetch) {
  const base = (env.GEMINI_BASE_URL || 'https://generativelanguage.googleapis.com').replace(/\/+$/, '');
  const body = JSON.stringify({ contents: [{ role: 'user', parts }], generationConfig: { temperature: 0, responseMimeType: 'application/json' } });
  let busy = 0, limited = 0, lastErr = '';
  for (const model of modelList(env)) {
    let r;
    try {
      r = await doFetch(`${base}/v1beta/models/${encodeURIComponent(model)}:generateContent`, {
        method: 'POST', headers: { 'content-type': 'application/json', 'x-goog-api-key': env.GEMINI_API_KEY }, body,
        signal: AbortSignal.timeout(90000),
      });
    } catch (e) {
      busy++; lastErr = `${model}: ${e.message}`; continue; // network hiccup / timeout: next model
    }
    if (r.status === 503 || r.status === 500) { busy++; lastErr = `${model} busy (${r.status})`; continue; }
    if (r.status === 429) { limited++; lastErr = `${model} limit (429)`; continue; }
    const j = await r.json().catch(() => ({}));
    if (r.status === 404 || (r.status === 400 && /model/i.test(j?.error?.message || ''))) { lastErr = `${model} not available`; continue; }
    if (!r.ok) throw new Error(`Gemini ${r.status}: ${j?.error?.message || ''}`.slice(0, 200));
    const raw = j?.candidates?.[0]?.content?.parts?.map(p => p.text || '').join('') || '';
    const m = raw.match(/\{[\s\S]*\}/);
    return { json: m ? JSON.parse(m[0]) : {}, model };
  }
  if (limited && !busy) throw new QuotaError(`Gemini daily/minute limit reached (${lastErr})`);
  if (busy || limited) throw new BusyError(`Gemini busy (${lastErr})`);
  throw new Error(`No Gemini model worked (${lastErr})`);
}

/** Asks Gemini about the pictures. Returns { copyrighted, confidence, kind, reason, model }. */
export async function askGemini(frames, video, env, doFetch = fetch) {
  const text = `${PROMPT}\n\nTitle: ${String(video.title || '').slice(0, 200)}\nCaption: ${String(video.caption || '').slice(0, 300)}`;
  const { json: a, model } = await callGemini([{ text }, ...frames.map(b => ({ inline_data: { mime_type: 'image/jpeg', data: b.toString('base64') } }))], env, doFetch);
  return {
    copyrighted: a.copyrighted === true,
    confidence: Math.max(0, Math.min(1, Number(a.confidence) || 0)),
    kind: String(a.kind || 'none').slice(0, 20),
    work: String(a.work || '').slice(0, 100),
    ownPart: a.own_part === true,
    reason: String(a.reason || '').slice(0, 160),
    model,
  };
}

const toMs = v => (v && typeof v.toMillis === 'function' ? v.toMillis() : typeof v === 'number' ? v : 0);

/** Firestore side of the check (one place, so tests can swap it). */
export function firestoreStore(db, FieldValue, Timestamp) {
  const videos = db.collection('videos');
  const row = d => ({ id: d.id, ...d.data(), createdMs: toMs(d.get('createdAt')) });
  return {
    async listNew(afterMs, limit) {
      const s = await videos.where('createdAt', '>', Timestamp.fromMillis(afterMs)).orderBy('createdAt').limit(limit).get();
      return s.docs.map(row);
    },
    async listOld(cursor, beforeMs, limit) {
      let q = videos.where('createdAt', '<=', Timestamp.fromMillis(beforeMs)).orderBy('createdAt').orderBy('__name__');
      if (cursor) q = q.startAfter(Timestamp.fromMillis(cursor.ms), cursor.id);
      const s = await q.limit(limit).get();
      return s.docs.map(row);
    },
    /** Moves the video document to another collection (all its data kept). False when it is gone already. */
    async move(id, to, extra) {
      return db.runTransaction(async tx => {
        const from = videos.doc(id);
        const snap = await tx.get(from);
        if (!snap.exists) return false;
        tx.set(db.collection(to).doc(id), { ...snap.data(), ...extra, crAt: FieldValue.serverTimestamp() });
        tx.delete(from);
        return true;
      });
    },
    async notify(to, type, vid, text) {
      if (!to) return;
      await db.collection('notifications').add({
        to, from: 'clipverse', fromName: 'ClipVerse', type, vid, text: String(text || '').slice(0, 80),
        createdAt: FieldValue.serverTimestamp(), read: false,
      });
    },
  };
}

/**
 * The scanner. `tick()` does one round: new uploads first, then a slice of the old ones.
 * State (where it got to) is a small JSON file, so a restart goes on from the same place.
 * [onGood] hears about every new upload that stays public.
 */
export function createScanner({ store, env = process.env, dataDir, check, onGood = null, now = () => Date.now(), log = console.log }) {
  fs.mkdirSync(dataDir, { recursive: true });
  const stateFile = path.join(dataDir, 'cr-state.json');
  const logFile = path.join(dataDir, 'cr-log.jsonl');
  let st;
  try { st = JSON.parse(fs.readFileSync(stateFile, 'utf8')); } catch { st = null; }
  if (!st) st = { startedAt: now(), newAfter: now(), oldCursor: null, oldDone: false, checked: 0, hidden: 0, removed: 0, pauseUntil: 0, tries: {} };
  const save = () => fs.writeFileSync(stateFile, JSON.stringify(st));
  save();
  const minConf = Number(env.CR_MIN_CONFIDENCE) || 0.9;
  const perTick = Math.max(1, Number(env.CR_PER_MINUTE) || 4);

  async function handle(v, isOld) {
    let res;
    try {
      res = await check(v);
    } catch (e) {
      if (e instanceof QuotaError) throw e;
      st.tries[v.id] = (st.tries[v.id] || 0) + 1;
      log(`[copyright] ${v.id} check failed (${st.tries[v.id]}/3): ${e.message}`);
      if (st.tries[v.id] < 3) return false; // try again next round
      res = { skipped: 'error' };
    }
    delete st.tries[v.id];
    st.checked++;
    let action = 'ok';
    if (mustHide(res, minConf)) {
      const extra = { cr: { kind: res.kind, reason: res.reason, confidence: res.confidence, old: isOld } };
      if (isOld) {
        if (await store.move(v.id, 'videos_removed', extra)) {
          action = 'removed'; st.removed++;
          await store.notify(v.uid, 'copyright_removed', v.id, res.reason).catch(() => {});
        }
      } else if (await store.move(v.id, 'videos_hidden', extra)) {
        action = 'hidden'; st.hidden++;
        await store.notify(v.uid, 'copyright', v.id, res.reason).catch(() => {});
      }
    }
    fs.appendFileSync(logFile, JSON.stringify({ at: new Date(now()).toISOString(), id: v.id, uid: v.uid, user: v.user, title: v.title || v.caption, action, ...res }) + '\n');
    if (action !== 'ok') log(`[copyright] ${action}: ${v.id} (${v.user || v.uid}) - ${res.reason}`);
    else if (!isOld && onGood) await Promise.resolve().then(() => onGood(v)).catch(e => log(`[copyright] ${v.id} is fine, but telling failed: ${e.message}`));
    return true;
  }

  async function tick() {
    if (now() < st.pauseUntil) return { paused: true };
    let budget = perTick;
    try {
      // 1) new uploads (hide)
      const fresh = await store.listNew(st.newAfter, budget);
      for (const v of fresh) {
        if (!(await handle(v, false))) break;
        st.newAfter = Math.max(st.newAfter, v.createdMs);
        budget--; save();
      }
      // 2) videos that were here before the check started (remove)
      if (!st.oldDone && budget > 0) {
        const old = await store.listOld(st.oldCursor, st.startedAt, budget);
        if (!old.length) st.oldDone = true;
        for (const v of old) {
          if (!(await handle(v, true))) break;
          st.oldCursor = { ms: v.createdMs, id: v.id };
          save();
        }
      }
    } catch (e) {
      if (e instanceof BusyError) {
        st.pauseUntil = now() + 2 * 60_000; // every Gemini model busy right now: try again in 2 minutes
        log(`[copyright] ${e.message}: trying again in 2 minutes`);
      } else if (e instanceof QuotaError) {
        st.pauseUntil = now() + 15 * 60_000; // free limit used up: rest 15 minutes
        log(`[copyright] ${e.message}: pausing 15 minutes`);
      } else {
        log(`[copyright] round failed: ${e.message}`);
      }
    }
    save();
    return { ...st, tries: undefined };
  }

  return { tick, state: () => ({ ...st, tries: undefined }) };
}

/** The real check: pictures + Gemini. A video without any picture is not judged (left alone). */
export function geminiCheck(env, deps = {}) {
  return async v => {
    const frames = await collectFrames(v, deps);
    if (!frames.length) return { copyrighted: false, confidence: 0, kind: 'none', reason: '', skipped: 'no_frames' };
    return askGemini(frames, v, env, deps.fetch || fetch);
  };
}

// ---------------------------------------------------------------- music
// The sound of each video (about 25 seconds) is played to Gemini. When it is someone else's released song,
// the video stays but gets `crMuted: true`: the apps play it silent for everyone except the uploader.

const MUSIC_PROMPT = `You check the sound of a video uploaded to ClipVerse, a short-video app, for copyrighted music.
Listen to the audio clip.

Answer "music_copyrighted": true only when you recognise a specific, well-known commercially released song or music track
and can name it (title and singer/band) — a famous film song or a chart hit
(a professional studio recording by a singer/band/composer: film songs, Bollywood, Punjabi, Pakistani, English pop, rap,
naat/qawwali studio recordings, TV/film soundtracks) and the original recording is the main sound: loud and clear for most of the clip.

Answer false for: people talking, people singing themselves without a professional backing track, live street sound,
ambient noise, pets, simple sound effects, silence, background/stock music, and any song you cannot name.
Also answer false when the song is only quiet behind somebody who talks, when it plays by chance at a wedding, in a shop, a car or on a TV,
when only a few seconds of it are heard, and for covers, remixes and karaoke that the person sings or plays.
When unsure, answer false.

Reply with JSON only:
{"music_copyrighted": boolean, "confidence": number between 0 and 1, "song": "song name and artist if you recognise it, else empty", "main_sound": boolean (true when the original recording is the main sound for most of the clip), "reason": "one short English sentence a normal user understands"}`;

/** Files ffmpeg can read the sound from, best first. */
export function audioSources(url) {
  const m = MUX.exec(url);
  if (m) return [url, `https://stream.mux.com/${m[1]}/low.mp4`, `https://stream.mux.com/${m[1]}/medium.mp4`];
  const src = frameSources(url, 0);
  return src.videos;
}

/** About `secs` seconds of sound as a small mono MP3 (null when the file has no sound). */
export async function grabAudio(url, start, secs = 25, timeoutMs = 60000) {
  const bin = await ffmpegBin();
  return new Promise(resolve => {
    const p = spawn(bin, ['-v', 'error', ...ONLY_WEB, '-ss', String(start), '-t', String(secs), '-i', url, '-vn', '-ac', '1', '-ar', '22050', '-b:a', '40k', '-f', 'mp3', 'pipe:1'],
      { stdio: ['ignore', 'pipe', 'ignore'] });
    const chunks = [];
    const timer = setTimeout(() => p.kill('SIGKILL'), timeoutMs);
    p.stdout.on('data', c => chunks.push(c));
    p.on('error', () => { clearTimeout(timer); resolve(null); });
    p.on('close', () => { clearTimeout(timer); const buf = Buffer.concat(chunks); resolve(buf.length > 4000 ? buf : null); });
  });
}

export async function askGeminiMusic(audio, video, env, doFetch = fetch) {
  const text = `${MUSIC_PROMPT}\n\nTitle: ${String(video.title || '').slice(0, 200)}\nCaption: ${String(video.caption || '').slice(0, 300)}`;
  const { json: a, model } = await callGemini([{ text }, { inline_data: { mime_type: 'audio/mp3', data: audio.toString('base64') } }], env, doFetch);
  return {
    music: a.music_copyrighted === true,
    confidence: Math.max(0, Math.min(1, Number(a.confidence) || 0)),
    song: String(a.song || '').slice(0, 100),
    main: a.main_sound !== false,
    reason: String(a.reason || '').slice(0, 160),
    model,
  };
}

/** The real music check: sound + Gemini. A video without sound is not judged. */
export function geminiMusicCheck(env, deps = {}) {
  return async v => {
    const d = Number(v.duration) || 0;
    const start = d > 40 ? Math.round(d * 0.3) : d > 12 ? 3 : 0;
    let audio = null;
    for (const u of audioSources(v.url || '')) { audio = await (deps.grabAudio || grabAudio)(u, start); if (audio) break; }
    if (!audio) return { music: false, confidence: 0, song: '', reason: '', skipped: 'no_sound' };
    return askGeminiMusic(audio, v, env, deps.fetch || fetch);
  };
}

/** Firestore: mark / unmark a video as "music muted". False when the video is gone (e.g. hidden meanwhile). */
export function firestoreMusicStore(db, FieldValue, Timestamp) {
  const base = firestoreStore(db, FieldValue, Timestamp);
  return {
    listNew: base.listNew, listOld: base.listOld, notify: base.notify,
    async mute(id, info) {
      try {
        await db.collection('videos').doc(id).update({ crMuted: true, crMusic: { ...info, at: FieldValue.serverTimestamp() } });
        return true;
      } catch (e) {
        if (String(e.code) === '5' || /NOT_FOUND|No document/i.test(e.message)) return false;
        throw e;
      }
    },
  };
}

/** Music scanner: same rhythm as the picture check (new uploads first, then the older ones), its own place file. */
export function createMusicScanner({ store, env = process.env, dataDir, check, now = () => Date.now(), log = console.log }) {
  fs.mkdirSync(dataDir, { recursive: true });
  const stateFile = path.join(dataDir, 'mu-state.json');
  const logFile = path.join(dataDir, 'mu-log.jsonl');
  let st;
  try { st = JSON.parse(fs.readFileSync(stateFile, 'utf8')); } catch { st = null; }
  if (!st) st = { startedAt: now(), newAfter: now(), oldCursor: null, oldDone: false, checked: 0, muted: 0, pauseUntil: 0, tries: {} };
  const save = () => fs.writeFileSync(stateFile, JSON.stringify(st));
  save();
  const minConf = Number(env.MU_MIN_CONFIDENCE) || 0.95;
  const needSong = env.MU_REQUIRE_SONG !== '0'; // only a song Gemini can name ("Title - Singer") is muted
  const perTick = Math.max(1, Number(env.MU_PER_MINUTE) || 2);

  async function handle(v) {
    if (v.crMuted || v.crOk || v.crMusicOk) return true; // already muted, or the owner restored it
    let res;
    try {
      res = await check(v);
    } catch (e) {
      if (e instanceof QuotaError) throw e;
      st.tries[v.id] = (st.tries[v.id] || 0) + 1;
      log(`[music] ${v.id} check failed (${st.tries[v.id]}/3): ${e.message}`);
      if (st.tries[v.id] < 3) return false;
      res = { skipped: 'error' };
    }
    delete st.tries[v.id];
    st.checked++;
    let action = 'ok';
    if (res && res.music && res.main !== false && res.confidence >= minConf && (!needSong || String(res.song || '').trim().length >= 3)) {
      if (await store.mute(v.id, { song: res.song, reason: res.reason, confidence: res.confidence })) {
        action = 'muted'; st.muted++;
        await store.notify(v.uid, 'music_muted', v.id, res.song || res.reason).catch(() => {});
        log(`[music] muted: ${v.id} (${v.user || v.uid}) - ${res.song || res.reason}`);
      }
    }
    fs.appendFileSync(logFile, JSON.stringify({ at: new Date(now()).toISOString(), id: v.id, uid: v.uid, user: v.user, title: v.title || v.caption, action, ...res }) + '\n');
    return true;
  }

  async function tick() {
    if (now() < st.pauseUntil) return { paused: true };
    let budget = perTick;
    try {
      const fresh = await store.listNew(st.newAfter, budget);
      for (const v of fresh) {
        if (!(await handle(v))) break;
        st.newAfter = Math.max(st.newAfter, v.createdMs);
        budget--; save();
      }
      if (!st.oldDone && budget > 0) {
        const old = await store.listOld(st.oldCursor, st.startedAt, budget);
        if (!old.length) st.oldDone = true;
        for (const v of old) {
          if (!(await handle(v))) break;
          st.oldCursor = { ms: v.createdMs, id: v.id };
          save();
        }
      }
    } catch (e) {
      if (e instanceof BusyError) { st.pauseUntil = now() + 2 * 60_000; log(`[music] ${e.message}: trying again in 2 minutes`); }
      else if (e instanceof QuotaError) { st.pauseUntil = now() + 15 * 60_000; log(`[music] ${e.message}: pausing 15 minutes`); }
      else log(`[music] round failed: ${e.message}`);
    }
    save();
    return { ...st, tries: undefined };
  }

  return { tick, state: () => ({ ...st, tries: undefined }) };
}
