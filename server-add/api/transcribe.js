// ClipVerse auto captions: POST /api/transcribe   (Vercel serverless function: website repo -> api/transcribe.js)
// Body: { audio: <base64 m4a>, mime: "audio/mp4", lang: "ur" | "roman" | "en" }   Header: Authorization: Bearer <Firebase ID token>
// Returns: { words: [ { start, end, text } ] }   (seconds)  - or { lines: [...] } when the Gemini fallback is used
//
// Vercel -> Project -> Settings -> Environment Variables (then Redeploy):
//   GROQ_API_KEY      FREE key from https://console.groq.com/keys (no card)  <- main engine: Whisper large-v3-turbo with word timing
//   GEMINI_API_KEY    FREE key from https://aistudio.google.com/apikey        <- backup if Groq is missing or busy
//   OPENAI_API_KEY    optional (paid), used only if neither of the above exists
//   (the login token is checked inside this file; no Firebase key is needed)

const clean = v => String(v || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');

// Checks the Firebase login token here (signature, project, expiry) - no Firebase API key needed.
const crypto = require('crypto');
let certCache = { at: 0, certs: null };
async function googleCerts() {
  if (certCache.certs && Date.now() - certCache.at < 3600e3) return certCache.certs;
  const r = await fetch('https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com');
  certCache = { at: Date.now(), certs: await r.json() };
  return certCache.certs;
}
async function checkLogin(token) {
  try {
    const [h, p, sig] = token.split('.');
    const head = JSON.parse(Buffer.from(h, 'base64url').toString());
    const pay = JSON.parse(Buffer.from(p, 'base64url').toString());
    const project = clean(process.env.FIREBASE_PROJECT_ID) || 'clipverse-df27c';
    const cert = (await googleCerts())[head.kid];
    if (!cert || head.alg !== 'RS256') return { ok: false, auth: true };
    const good = crypto.createVerify('RSA-SHA256').update(h + '.' + p).verify(cert, Buffer.from(sig, 'base64url'));
    const now = Date.now() / 1000;
    if (!good || pay.aud !== project || pay.iss !== 'https://securetoken.google.com/' + project || !pay.sub || pay.exp < now) return { ok: false, auth: true };
    return { ok: true };
  } catch (e) {
    return { ok: false, auth: true };
  }
}

async function whisper(buf, mime, lang, key, base, model) {
  const form = new FormData();
  form.append('file', new Blob([buf], { type: mime || 'audio/mp4' }), 'audio.m4a');
  form.append('model', model);
  form.append('response_format', 'verbose_json');
  form.append('timestamp_granularities[]', 'word');
  form.append('language', lang === 'en' ? 'en' : 'ur');
  const r = await fetch(base + '/audio/transcriptions', {
    method: 'POST', headers: { Authorization: 'Bearer ' + key }, body: form
  });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error((j.error && j.error.message) || ('Speech service error ' + r.status));
  return (j.words || []).map(w => ({ start: Number(w.start) || 0, end: Number(w.end) || 0, text: String(w.word || '').trim() }))
    .filter(w => w.text && w.end >= w.start);
}

// Urdu script -> Roman Urdu (same number of words, same order)
async function toRoman(words, key, base, model) {
  try {
    const r = await fetch(base + '/chat/completions', {
      method: 'POST', headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        model: model, temperature: 0, response_format: { type: 'json_object' },
        messages: [
          { role: 'system', content: 'You convert Urdu / Hindi words into Roman Urdu (Urdu written with English letters, the way people type on WhatsApp, e.g. "kya haal hai"). Return JSON {"words":[...]} with EXACTLY the same number of items, same order, one Roman word per input word, lower case, no punctuation.' },
          { role: 'user', content: JSON.stringify(words.map(w => w.text)) }
        ]
      })
    });
    const j = await r.json();
    const out = JSON.parse(j.choices[0].message.content).words;
    if (!Array.isArray(out) || out.length !== words.length) return words;
    return words.map((w, i) => ({ start: w.start, end: w.end, text: String(out[i] || w.text).trim() || w.text }));
  } catch (e) { return words; }
}

// fallback: Gemini lines (no word timing)
async function gemini(body, lang, key) {
  const L = { ur: 'Urdu, written in Urdu script', roman: 'Roman Urdu (Urdu written with English letters)', en: 'English' }[lang] || 'English';
  const prompt = 'Transcribe the speech in this audio as subtitles. Language/script: ' + L + '. Give EVERY spoken word its own entry with start and end time in seconds (decimal, from the start of the audio, in order, no overlap). ' +
    'Reply with ONLY a JSON array like [{"start":0.0,"end":0.4,"text":"word"}]. If there is no speech return [].';
  const payload = JSON.stringify({
    contents: [{ parts: [{ inline_data: { mime_type: body.mime || 'audio/mp4', data: body.audio } }, { text: prompt }] }],
    generationConfig: { temperature: 0, responseMimeType: 'application/json' }
  });
  let lastErr = 'Transcription service error';
  for (const model of [process.env.GEMINI_MODEL, 'gemini-2.5-flash', 'gemini-2.5-flash-lite', 'gemini-flash-latest'].filter(Boolean)) {
    const g = await fetch('https://generativelanguage.googleapis.com/v1beta/models/' + model + ':generateContent?key=' + key, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: payload
    });
    const r = await g.json().catch(() => ({}));
    if (g.ok) {
      let txt = (((r.candidates || [])[0] || {}).content || {}).parts;
      txt = txt && txt[0] && txt[0].text ? txt[0].text : '[]';
      txt = txt.replace(/^```(?:json)?/i, '').replace(/```$/, '').trim();
      let arr = []; try { arr = JSON.parse(txt); } catch (e) { arr = []; }
      return (Array.isArray(arr) ? arr : []).map(o => ({ start: Number(o.start) || 0, end: Number(o.end) || 0, text: String(o.text || '').trim() })).filter(o => o.text && o.end > o.start);
    }
    lastErr = (r.error && r.error.message) || lastErr;
    if (![404, 429, 500, 503].includes(g.status) && !/no longer available|not found|not supported/i.test(lastErr)) break;
  }
  throw new Error(lastErr);
}

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  if (req.method === 'OPTIONS') return res.status(204).end();
  if (req.method !== 'POST') return res.status(405).json({ error: 'POST only' });
  try {
    const token = (req.headers.authorization || '').replace(/^Bearer\s+/i, '');
    if (!token) return res.status(401).json({ error: 'Please log in' });
    const login = await checkLogin(token);
    if (!login.ok) return res.status(401).json({ error: 'Login could not be verified. Please close and open the app, then try again.' });

    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    if (!body.audio) return res.status(400).json({ error: 'No audio' });
    const lang = ['ur', 'roman', 'en'].includes(body.lang) ? body.lang : 'en';
    const groq = clean(process.env.GROQ_API_KEY), openai = clean(process.env.OPENAI_API_KEY), gem = clean(process.env.GEMINI_API_KEY);
    if (!groq && !openai && !gem) return res.status(500).json({ error: 'Server is missing GROQ_API_KEY (free) or GEMINI_API_KEY' });

    let lastErr = '';
    const engines = [];
    if (groq) engines.push({ key: groq, base: 'https://api.groq.com/openai/v1', stt: 'whisper-large-v3-turbo', chat: 'llama-3.3-70b-versatile' });
    if (openai) engines.push({ key: openai, base: 'https://api.openai.com/v1', stt: 'whisper-1', chat: 'gpt-4o-mini' });
    for (const e of engines) {
      try {
        let words = await whisper(Buffer.from(body.audio, 'base64'), body.mime, lang, e.key, e.base, e.stt);
        if (lang === 'roman' && words.length) words = await toRoman(words, e.key, e.base, e.chat);
        return res.status(200).json({ words });
      } catch (err) { lastErr = String(err.message || 'Speech service failed'); }
    }
    if (!gem) return res.status(502).json({ error: lastErr });
    const items = await gemini(body, lang, gem);
    // Gemini gives rough times: make sure every entry is one word so the word-by-word captions still work
    const words = [];
    for (const it of items) {
      const parts = it.text.split(/\s+/).filter(Boolean);
      const step = (it.end - it.start) / Math.max(parts.length, 1);
      parts.forEach((t, i) => words.push({ start: it.start + step * i, end: it.start + step * (i + 1), text: t }));
    }
    return res.status(200).json({ words });
  } catch (e) {
    return res.status(500).json({ error: 'Transcription failed' });
  }
};
