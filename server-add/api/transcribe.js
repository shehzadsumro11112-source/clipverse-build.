// ClipVerse auto captions: POST /api/transcribe   (Vercel serverless function: website repo -> api/transcribe.js)
// Body: { audio: <base64 m4a>, mime: "audio/mp4", lang: "ur" | "roman" | "en" }   Header: Authorization: Bearer <Firebase ID token>
// Returns: { words: [ { start, end, text } ] }   (seconds)  - or { lines: [...] } when the Gemini fallback is used
//
// Vercel -> Project -> Settings -> Environment Variables (then Redeploy):
//   OPENAI_API_KEY    OpenAI key (Whisper whisper-1, word timestamps)        <- main engine
//   FIREBASE_API_KEY  web apiKey of Firebase project clipverse-df27c (checks the login)
//   GEMINI_API_KEY    optional: used only if OPENAI_API_KEY is missing or Whisper fails

const clean = v => String(v || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');

async function checkLogin(token) {
  const key = clean(process.env.FIREBASE_API_KEY);
  if (!key) return { ok: true };
  const v = await fetch('https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=' + key, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken: token })
  });
  if (v.ok) return { ok: true };
  const j = await v.json().catch(() => ({}));
  const m = String((j.error && j.error.message) || '');
  // only a bad / expired person-token is a login problem; a wrong server key is OUR problem
  if (/INVALID_ID_TOKEN|TOKEN_EXPIRED|USER_NOT_FOUND|USER_DISABLED|CREDENTIAL_TOO_OLD/i.test(m)) return { ok: false, auth: true };
  return { ok: false, auth: false, message: 'Server login check failed (' + (m || v.status) + '). Check FIREBASE_API_KEY in Vercel.' };
}

async function whisper(buf, mime, lang, key) {
  const form = new FormData();
  form.append('file', new Blob([buf], { type: mime || 'audio/mp4' }), 'audio.m4a');
  form.append('model', 'whisper-1');
  form.append('response_format', 'verbose_json');
  form.append('timestamp_granularities[]', 'word');
  form.append('language', lang === 'en' ? 'en' : 'ur');
  const r = await fetch('https://api.openai.com/v1/audio/transcriptions', {
    method: 'POST', headers: { Authorization: 'Bearer ' + key }, body: form
  });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error((j.error && j.error.message) || ('Whisper error ' + r.status));
  return (j.words || []).map(w => ({ start: Number(w.start) || 0, end: Number(w.end) || 0, text: String(w.word || '').trim() }))
    .filter(w => w.text && w.end >= w.start);
}

// Urdu script -> Roman Urdu (same number of words, same order)
async function toRoman(words, key) {
  try {
    const r = await fetch('https://api.openai.com/v1/chat/completions', {
      method: 'POST', headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        model: 'gpt-4o-mini', temperature: 0, response_format: { type: 'json_object' },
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
  const prompt = 'Transcribe the speech in this audio as subtitles. Language/script: ' + L + '. Split into short lines of at most 7 words with start and end time in seconds. ' +
    'Reply with ONLY a JSON array like [{"start":0.0,"end":1.8,"text":"..."}]. If there is no speech return [].';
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
    if (!login.ok) return login.auth ? res.status(401).json({ error: 'Login expired' }) : res.status(500).json({ error: login.message });

    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    if (!body.audio) return res.status(400).json({ error: 'No audio' });
    const lang = ['ur', 'roman', 'en'].includes(body.lang) ? body.lang : 'en';
    const openai = clean(process.env.OPENAI_API_KEY), gem = clean(process.env.GEMINI_API_KEY);
    if (!openai && !gem) return res.status(500).json({ error: 'Server is missing OPENAI_API_KEY' });

    if (openai) {
      try {
        let words = await whisper(Buffer.from(body.audio, 'base64'), body.mime, lang, openai);
        if (lang === 'roman' && words.length) words = await toRoman(words, openai);
        return res.status(200).json({ words });
      } catch (e) {
        if (!gem) return res.status(502).json({ error: String(e.message || 'Whisper failed') });
      }
    }
    const lines = await gemini(body, lang, gem);
    return res.status(200).json({ lines });
  } catch (e) {
    return res.status(500).json({ error: 'Transcription failed' });
  }
};
