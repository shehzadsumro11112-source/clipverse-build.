// One test song (uses 1 of the ~50 free requests of the day):   node ~/clipverse-account/tools/song-test.js
import 'dotenv/config';
import fs from 'node:fs';
import { readAnswer, buildPrompt } from '../songs.js';

const key = String(process.env.OPENROUTER_API_KEY || '').trim();
if (!key) { console.log('No OPENROUTER_API_KEY in ~/clipverse-account/.env (run the OPENROUTER command first).'); process.exit(1); }
const model = process.argv[2] || 'google/lyria-3-clip-preview:free';
console.log('model:', model, '... (can take up to a minute)');
const t = Date.now();
const r = await fetch('https://openrouter.ai/api/v1/chat/completions', {
  method: 'POST',
  headers: { authorization: `Bearer ${key}`, 'content-type': 'application/json', 'http-referer': 'https://clipverse.click', 'x-title': 'ClipVerse' },
  body: JSON.stringify({ model, messages: [{ role: 'user', content: buildPrompt({ about: 'a happy sunny day', style: 'pop', vocals: false }) }], modalities: ['text', 'audio'], stream: true }),
});
const body = await r.text();
const a = readAnswer(body);
console.log('status:', r.status, '| seconds:', Math.round((Date.now() - t) / 1000));
if (a.audio) {
  const f = new URL('../data/song-test.bin', import.meta.url).pathname;
  fs.writeFileSync(f, a.audio);
  console.log('SONG OK:', Math.round(a.audio.length / 1024), 'KB, starts with', JSON.stringify(a.audio.subarray(0, 4).toString('latin1')));
} else {
  console.log('NO SONG. error:', a.error || '(none)');
  console.log('answer start:', body.slice(0, 600));
}
