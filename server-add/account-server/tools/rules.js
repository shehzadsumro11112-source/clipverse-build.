// Puts the database rules of ClipVerse (rules/firestore.rules) into Firebase:   node ~/clipverse-account/tools/rules.js
// Careful: it changes them only when the rules that are there now are a version of ours; the old ones are kept in data/.
import 'dotenv/config';
import crypto from 'node:crypto';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

/** the same rules whatever the spaces and line ends */
export const plain = s => String(s || '').replace(/\r/g, '').split('\n').map(l => l.trim()).filter(Boolean).join('\n').replace(/[ \t]+/g, ' ');
export const print = s => crypto.createHash('sha256').update(plain(s)).digest('hex').slice(0, 16);

/** [rules] = { read(): the text that is there now, write(text) } ; the answer: one word and a line for people */
export async function putRules({ rules, wanted, known, keep, force = false }) {
  let there;
  try { there = await rules.read(); } catch (e) { return { state: 'closed', text: `The rules could not be read (${e.message}).` }; }
  if (print(there) === print(wanted)) return { state: 'same', text: 'Database rules: already the newest.' };
  if (!known.includes(print(there)) && !force) return { state: 'unknown', text: `Database rules: the ones in Firebase were changed by hand (${print(there)}). Nothing was changed.` };
  const file = keep(there);
  try { await rules.write(wanted); } catch (e) { return { state: 'closed', text: `Firebase does not let this key change the rules (${e.message}).` }; }
  const now = await rules.read().catch(() => '');
  return print(now) === print(wanted) ? { state: 'done', text: `Database rules: NEW ones are on. The old ones are kept in ${file}` } : { state: 'closed', text: 'Database rules: Firebase still shows the old ones.' };
}

async function main() {
  const { default: admin } = await import('firebase-admin'); const at = p => new URL(p, import.meta.url).pathname;
  const sa = process.env.FIREBASE_SERVICE_ACCOUNT_FILE || at('../service-account.json');
  admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(sa, 'utf8'))) }); const r = admin.securityRules();
  const out = await putRules({
    rules: { read: async () => (await r.getFirestoreRuleset()).source.map(f => f.content).join('\n'), write: text => r.releaseFirestoreRulesetFromSource(text) },
    wanted: fs.readFileSync(at('../rules/firestore.rules'), 'utf8'), known: JSON.parse(fs.readFileSync(at('../rules/known.json'), 'utf8')), force: process.argv.includes('--force'),
    keep: old => { const f = at(`../data/rules-before-${new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-')}.txt`); fs.mkdirSync(at('../data'), { recursive: true }); fs.writeFileSync(f, old); return f; }
  });
  console.log(out.text); if (out.state === 'closed' || out.state === 'unknown') console.log('Messages in the app stay closed until the new rules are in Firebase. Send these lines to Claude.');
  return out.state === 'done' || out.state === 'same' ? 0 : 2;
}
if (process.argv[1] === fileURLToPath(import.meta.url)) main().catch(e => { console.log(`Database rules: could not be checked (${e.message}). Send this line to Claude.`); return 2; }).then(c => process.exit(c));
