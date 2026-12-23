// ClipVerse "AI song": a user describes a song (or writes lyrics) and Google's Lyria music model makes it, through
// OpenRouter. The free Lyria models ended on 23 Dec 2026, so this is OFF until .env names the models to use (paid):
//   SONG_MODEL_SHORT=google/lyria-3-clip-preview (about 30 s, $0.04)   SONG_MODEL_FULL=google/lyria-3-pro-preview ($0.08)
// The whole app gets SONG_DAY_MAX songs per day (default 45) and each user SONG_USER_DAY (default 10).
// It also switches itself off when OpenRouter says the model is gone, or (for an hour) when the credit is used up.
//   GET  /songs/on                        -> { on }   (public: the app shows the AI song button only when true)
// Made songs are original, so a video that uses one is never muted by the music check.
//   GET  /songs/quota            (login)  -> { left, appLeft, on }
//   POST /songs/make  {about, style, language, vocals, lyrics, length:'short'|'full'}  (login) -> { id, left }
//   GET  /songs/job/:id          (login)  -> { state: queued|running|done|error, error, song }
//   POST /songs/:id/keep         (login)  -> { ok }   (the user uses it: the file is kept for good)
//   GET  /songs/file/:id.m4a              -> the song (public, so posted videos can play their sound)
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawn as nodeSpawn } from 'node:child_process';

const API = 'https://openrouter.ai/api/v1/chat/completions';
export const STYLES = ['pop', 'lofi', 'romantic', 'sad', 'dance', 'hip hop', 'cinematic', 'acoustic', 'rock', 'electronic', 'qawwali', 'ghazal'];
export const LANGUAGES = ['English', 'Urdu', 'Hindi', 'Punjabi', 'Arabic', 'Spanish'];
const KEEP_UNUSED_MS = 3 * 24 * 3600_000;

const utcDay = ms => new Date(ms).toISOString().slice(0, 10);
const clean = (s, n) => String(s ?? '').replace(/[\u0000-\u0008\u000b-\u001f]/g, '').trim().slice(0, n);

/** The text sent to the model. */
export function buildPrompt({ about, style, language, vocals, lyrics, length }) {
  const st = STYLES.includes(style) ? style : 'pop';
  const lang = LANGUAGES.includes(language) ? language : 'English';
  const parts = [`An original ${st} song${about ? ` about: ${about}` : ''}.`];
  if (!vocals) parts.push('Instrumental only, no vocals, no singing.');
  else if (lyrics) parts.push(`With vocals, sung in ${lang}. Use these lyrics:\n${lyrics}`);
  else parts.push(`With vocals. Write short original lyrics in ${lang}${about ? ` about ${about}` : ''}.`);
  parts.push(length === 'full' ? 'About 2 minutes long, with verse and chorus.' : 'About 30 seconds long, catchy, good for a short video.');
  parts.push('Do not copy or imitate any real song or artist.');
  return parts.join('\n');
}

/**
 * Takes the audio out of an OpenRouter answer: a streamed one ("data: {...}" lines) or a plain JSON one.
 * Returns { audio: Buffer|null, text, error }.
 */
export function readAnswer(body) {
  const pieces = [];
  let text = '';
  let error = '';
  const look = (o, depth = 0) => {
    if (!o || typeof o !== 'object' || depth > 8) return;
    if (Array.isArray(o)) { o.forEach(x => look(x, depth + 1)); return; }
    if (o.error && (o.error.message || typeof o.error === 'string')) error = String(o.error.message || o.error);
    if (o.audio && typeof o.audio.data === 'string') pieces.push(o.audio.data);
    else if (o.input_audio && typeof o.input_audio.data === 'string') pieces.push(o.input_audio.data);
    else if (typeof o.type === 'string' && /audio/.test(o.type) && typeof o.data === 'string') pieces.push(o.data);
    const url = o.audio_url?.url || (typeof o.audio_url === 'string' ? o.audio_url : '');
    if (url && url.startsWith('data:')) pieces.push(url.slice(url.indexOf(',') + 1));
    if (typeof o.content === 'string' && depth >= 2) text += o.content;
    for (const [k, v] of Object.entries(o)) if (v && typeof v === 'object' && k !== 'audio' && k !== 'error') look(v, depth + 1);
  };
  const raw = String(body || '');
  const lines = raw.split('\n').map(l => l.trim()).filter(l => l.startsWith('data:'));
  if (lines.length) {
    for (const l of lines) {
      const d = l.slice(5).trim();
      if (!d || d === '[DONE]') continue;
      try { look(JSON.parse(d)); } catch { /* keep-alive comments etc. */ }
    }
  } else {
    try { look(JSON.parse(raw)); } catch { error ||= raw.slice(0, 200); }
  }
  let audio = null;
  if (pieces.length) {
    // one base64 text cut into pieces, or pieces that each stand alone (own "=" padding): both work
    const joined = pieces.slice(0, -1).every(p => p.length % 4 === 0 && !p.includes('='));
    audio = joined ? Buffer.from(pieces.join(''), 'base64') : Buffer.concat(pieces.map(p => Buffer.from(p, 'base64')));
    if (audio.length < 2000) audio = null;
  }
  return { audio, text: text.trim(), error };
}

export function createSongs({ env = process.env, dir, ffmpeg = null, doFetch = fetch, spawn = nodeSpawn, now = () => Date.now() }) {
  const files = path.join(dir, 'songs');
  fs.mkdirSync(files, { recursive: true });
  const stateFile = path.join(dir, 'songs.json');
  let st = { day: '', total: 0, users: {}, songs: {} };
  try { st = { ...st, ...JSON.parse(fs.readFileSync(stateFile, 'utf8')) }; } catch { /* first start */ }
  const save = () => { try { fs.writeFileSync(stateFile + '.tmp', JSON.stringify(st)); fs.renameSync(stateFile + '.tmp', stateFile); } catch (e) { console.error('[songs] save:', e.message); } };
  const key = () => String(env.OPENROUTER_API_KEY || '').trim();
  const modelOf = length => String((length === 'full' ? env.SONG_MODEL_FULL : env.SONG_MODEL_SHORT) || '').trim();
  // models that cannot be used now: name -> until when (0 = until another name is set in .env)
  const usable = m => { if (!m) return false; const u = (st.gone || {})[m]; return u === undefined || (u > 0 && now() > u); };
  const markGone = (m, ms) => { st.gone = { ...(st.gone || {}), [m]: ms ? now() + ms : 0 }; save(); };
  const isOn = () => !!(key() && ffmpeg && usable(modelOf('short')));
  const OFF = 'AI songs are not switched on right now.';
  const dayMax = () => Number(env.SONG_DAY_MAX) || 45;
  const userMax = () => Number(env.SONG_USER_DAY) || 10;
  const roll = () => { const d = utcDay(now()); if (st.day !== d) { st.day = d; st.total = 0; st.users = {}; st.pausedDay = ''; } };
  const jobs = new Map();
  const line = [];
  let busy = false;

  const left = uid => { roll(); return Math.max(0, Math.min(userMax() - (st.users[uid] || 0), dayMax() - st.total)); };

  const run = (args, ms) => new Promise((resolve, reject) => {
    const p = spawn(ffmpeg, args);
    let errText = '';
    p.stderr?.on('data', d => { errText += d; if (errText.length > 8000) errText = errText.slice(-8000); });
    const t = setTimeout(() => p.kill('SIGKILL'), ms);
    p.on('error', e => { clearTimeout(t); reject(e); });
    p.on('close', code => { clearTimeout(t); code === 0 ? resolve(errText) : reject(new Error('ffmpeg failed: ' + errText.trim().split('\n').pop())); });
  });

  async function generate(j) {
    const model = modelOf(j.length);
    const r = await doFetch(API, {
      method: 'POST',
      headers: { authorization: `Bearer ${key()}`, 'content-type': 'application/json', 'http-referer': 'https://clipverse.click', 'x-title': 'ClipVerse' },
      body: JSON.stringify({ model, messages: [{ role: 'user', content: j.prompt }], modalities: ['text', 'audio'], stream: true }),
      signal: AbortSignal.timeout(Number(env.SONG_TIMEOUT_MS) || 240_000),
    });
    const body = await r.text();
    const ans = readAnswer(body);
    if (!r.ok || !ans.audio) {
      const msg = ans.error || `status ${r.status}`;
      console.error('[songs] model:', r.status, msg.slice(0, 300));
      if (r.status === 404 && /unavailable|no endpoints|not a valid model|paid version/i.test(msg)) { markGone(model, 0); throw new Error(OFF); }
      if (r.status === 402) { markGone(model, 3600_000); throw new Error(OFF); }   // the OpenRouter credit is used up
      if (/safety|blocked|policy|recitation|copyright|flagged|moderation/i.test(msg)) throw new Error('This song idea was not allowed. Try other words (no real artists or famous songs).');
      if (r.status === 401 || r.status === 403) throw new Error(OFF);
      if (/free-models-per-day/i.test(msg) || (r.status === 429 && /:free$/.test(model))) {
        st.pausedDay = st.day; save();
        throw new Error("Today's AI songs are used up. Try again tomorrow.");
      }
      if (r.status === 429 || /rate.?limit/i.test(msg)) throw new Error('The song maker is busy right now. Try again in a few minutes.');
      throw new Error('The AI could not make this song. Please try again.');
    }
    const id = j.id;
    const tmp = path.join(files, `${id}.src`);
    fs.writeFileSync(tmp, ans.audio);
    const out = path.join(files, `${id}.m4a`);
    try {
      const log = await run(['-y', '-i', tmp, '-vn', '-c:a', 'aac', '-b:a', '128k', '-movflags', '+faststart', out], 120_000);
      const m = /Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)/.exec(log);
      j.ms = m ? Math.round(((+m[1]) * 3600 + (+m[2]) * 60 + (+m[3])) * 1000) : 0;
    } finally { fs.rm(tmp, { force: true }, () => {}); }
    j.lyrics = j.vocals ? ans.text.slice(0, 3000) : '';
  }

  async function next() {
    if (busy || !line.length) return;
    const j = jobs.get(line.shift());
    if (!j) return next();
    busy = true; j.state = 'running'; j.startedAt = now();
    try {
      await generate(j);
      j.state = 'done';
      st.songs[j.id] = { uid: j.uid, title: j.title, at: now(), ms: j.ms, kept: false };
      save();
    } catch (e) {
      j.state = 'error'; j.error = e.message;
      // the user gets their try back; the app-wide count stays (the free account counted it too)
      roll(); if (st.users[j.uid]) st.users[j.uid]--; save();
    } finally { busy = false; j.endAt = now(); setImmediate(next); }
  }

  // unused songs (never "kept") go after 3 days; finished jobs after 1 hour
  const sweep = () => {
    for (const [id, s] of Object.entries(st.songs)) {
      if (!s.kept && now() - s.at > KEEP_UNUSED_MS) { fs.rm(path.join(files, `${id}.m4a`), { force: true }, () => {}); delete st.songs[id]; }
    }
    for (const j of jobs.values()) if (j.endAt && now() - j.endAt > 3600_000) jobs.delete(j.id);
    save();
  };
  setInterval(sweep, 3600_000).unref?.();

  const publicUrl = id => `${(env.SONG_PUBLIC_BASE || 'https://account.clipverse.duckdns.org').replace(/\/$/, '')}/songs/file/${id}.m4a`;
  const songOf = j => ({ id: `ai:${j.id}`, title: j.title, artist: 'ClipVerse AI', url: publicUrl(j.id), ms: j.ms || 0, license: 'AI song', lyrics: j.lyrics || '', by: `${j.title} · AI song` });

  return {
    on: isOn,
    state: () => { roll(); return { on: isOn(), today: st.total, max: dayMax(), paused: st.pausedDay === st.day }; },
    quota: uid => { roll(); return { on: isOn(), left: !isOn() || st.pausedDay === st.day ? 0 : left(uid), appLeft: st.pausedDay === st.day ? 0 : Math.max(0, dayMax() - st.total), perDay: userMax() }; },

    make(uid, input) {
      if (!isOn()) throw Object.assign(new Error(OFF), { status: 503 });
      roll();
      if (st.pausedDay === st.day || st.total >= dayMax()) throw Object.assign(new Error("Today's AI songs are used up. Try again tomorrow."), { status: 429 });
      if ((st.users[uid] || 0) >= userMax()) throw Object.assign(new Error(`You made ${userMax()} songs today. Try again tomorrow.`), { status: 429 });
      if ([...jobs.values()].some(j => j.uid === uid && (j.state === 'queued' || j.state === 'running'))) throw Object.assign(new Error('Your last song is still being made. Wait for it first.'), { status: 429 });
      const about = clean(input.about, 200);
      const lyrics = clean(input.lyrics, 1500);
      const vocals = input.vocals !== false;
      if (!about && !(vocals && lyrics)) throw Object.assign(new Error('Write what the song should be about.'), { status: 400 });
      const length = input.length === 'full' ? 'full' : 'short';
      if (!usable(modelOf(length))) throw Object.assign(new Error('Full songs are not available right now. Choose 30 seconds.'), { status: 503 });
      const id = crypto.randomBytes(10).toString('hex');
      const title = (about || lyrics.split('\n')[0]).replace(/\s+/g, ' ').slice(0, 40) || 'My AI song';
      const j = { id, uid, vocals, length, title: title.charAt(0).toUpperCase() + title.slice(1), state: 'queued', createdAt: now(),
        prompt: buildPrompt({ about, style: clean(input.style, 20).toLowerCase(), language: clean(input.language, 20), vocals, lyrics, length }) };
      st.total++; st.users[uid] = (st.users[uid] || 0) + 1; save();
      jobs.set(id, j); line.push(id);
      setImmediate(next);
      return { id, left: left(uid) };
    },

    job(uid, id) {
      const j = jobs.get(id);
      if (!j || j.uid !== uid) return null;
      return { state: j.state, ahead: Math.max(0, line.indexOf(id)) + (j.state === 'queued' && busy ? 1 : 0), error: j.error || '', song: j.state === 'done' ? songOf(j) : null };
    },

    keep(uid, id) {
      const s = st.songs[id];
      if (!s || s.uid !== uid) return false;
      s.kept = true; save();
      return true;
    },

    file(id) { return /^[0-9a-f]{20}$/.test(id) && st.songs[id] ? path.join(files, `${id}.m4a`) : null; },

    /** For the music check: a ClipVerse AI song (true), not one (false). */
    isSafe(soundId) { const id = String(soundId || '').replace(/^ai:/, ''); return !!st.songs[id]; },
  };
}
