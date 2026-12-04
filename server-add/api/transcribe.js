// ClipVerse auto captions: POST /api/transcribe   (Vercel serverless function, put this file in the website repo: api/transcribe.js)
// Body: { audio: <base64 m4a>, mime: "audio/mp4", lang: "ur" | "roman" | "en" }   Header: Authorization: Bearer <Firebase ID token>
// Returns: { lines: [ { start: seconds, end: seconds, text } ] }
//
// Vercel -> Project -> Settings -> Environment Variables:
//   GEMINI_API_KEY    free key from https://aistudio.google.com/apikey   (required)
//   FIREBASE_API_KEY  the web apiKey of the Firebase project clipverse-df27c (same one as in index.html) - used to check the login
//   GEMINI_MODEL      optional, tried first; if Google retired it, newer names are tried automatically

const LANG = {
  ur: 'Urdu, written in Urdu script (Arabic letters)',
  roman: 'Roman Urdu: the spoken Urdu / Hindi written with English letters (for example "kya haal hai")',
  en: 'English'
};

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  if (req.method === 'OPTIONS') return res.status(204).end();
  if (req.method !== 'POST') return res.status(405).json({ error: 'POST only' });
  try {
    const key = process.env.GEMINI_API_KEY;
    if (!key) return res.status(500).json({ error: 'Server is missing GEMINI_API_KEY' });

    // only logged-in people may use it
    const token = (req.headers.authorization || '').replace(/^Bearer\s+/i, '');
    if (!token) return res.status(401).json({ error: 'Please log in' });
    if (process.env.FIREBASE_API_KEY) {
      const v = await fetch('https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=' + process.env.FIREBASE_API_KEY, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken: token })
      });
      if (!v.ok) return res.status(401).json({ error: 'Please log in again' });
    }

    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    if (!body.audio) return res.status(400).json({ error: 'No audio' });
    const lang = LANG[body.lang] || LANG.en;
    // Google retires model names from time to time: try the chosen one first, then newer names until one works
    const models = [process.env.GEMINI_MODEL, 'gemini-2.5-flash', 'gemini-flash-latest', 'gemini-2.5-flash-lite', 'gemini-3-flash-preview']
      .filter((m, i, a) => m && a.indexOf(m) === i);

    const prompt =
      'Transcribe the speech in this audio as subtitles. Language/script: ' + lang + '. ' +
      'Split it into short caption lines of at most 7 words each. Give each line a start and end time in seconds ' +
      '(decimal, measured from the start of the audio). Lines must be in order and must not overlap. ' +
      'Ignore music and noise. If there is no speech return an empty array. ' +
      'Reply with ONLY a JSON array like [{"start":0.0,"end":1.8,"text":"..."}].';

    const payload = JSON.stringify({
      contents: [{ parts: [{ inline_data: { mime_type: body.mime || 'audio/mp4', data: body.audio } }, { text: prompt }] }],
      generationConfig: { temperature: 0, responseMimeType: 'application/json' }
    });
    let j = null, lastErr = 'Transcription service error';
    for (const model of models) {
      const g = await fetch('https://generativelanguage.googleapis.com/v1beta/models/' + model + ':generateContent?key=' + key, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: payload
      });
      const r = await g.json().catch(() => ({}));
      if (g.ok) { j = r; break; }
      lastErr = (r.error && r.error.message) || lastErr;
      const gone = g.status === 404 || /no longer available|not found|not supported|deprecated/i.test(lastErr);
      if (!gone) return res.status(502).json({ error: lastErr });   // quota, bad key, ... : another model will not help
    }
    if (!j) return res.status(502).json({ error: lastErr });

    let txt = (((j.candidates || [])[0] || {}).content || {}).parts;
    txt = txt && txt[0] && txt[0].text ? txt[0].text : '[]';
    txt = txt.replace(/^```(?:json)?/i, '').replace(/```$/, '').trim();
    let arr = [];
    try { arr = JSON.parse(txt); } catch (e) { arr = []; }
    const lines = (Array.isArray(arr) ? arr : [])
      .map(o => ({ start: Number(o.start) || 0, end: Number(o.end) || 0, text: String(o.text || '').trim() }))
      .filter(o => o.text && o.end > o.start);
    return res.status(200).json({ lines });
  } catch (e) {
    return res.status(500).json({ error: 'Transcription failed' });
  }
};
