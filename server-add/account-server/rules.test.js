import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { plain, print, putRules } from './tools/rules.js';

const read = f => fs.readFileSync(new URL(f, import.meta.url), 'utf8'); const known = JSON.parse(read('./rules/known.json')); const wanted = read('./rules/firestore.rules');
function fake(there, { shut = false, deaf = false } = {}) { const s = { there, kept: [], writes: 0 }; return { s, go: more => putRules({ wanted, known, keep: t => { s.kept.push(t); return 'old.txt'; }, rules: { read: async () => s.there, write: async t => { if (shut) throw new Error('PERMISSION_DENIED'); s.writes++; if (!deaf) s.there = t; } }, ...more }) }; }

test('spaces and line ends do not matter, words do', () => { assert.equal(print('a {\r\n  b;\r\n}\n\n'), print('a {\nb;\n}')); assert.notEqual(print('allow read: if true;'), print('allow read: if false;')); assert.ok(plain(wanted).includes('match /chats/{cid} {')); });
test('new rules take the place of a version of ours, and the old ones are kept', async () => {
  const old = read('./rules/before.rules'); assert.ok(known.includes(print(old)), 'the version of 5.3.0 is known'); const f = fake(old.replace(/\n/g, '\r\n') + '\n'); const r = await f.go(); assert.equal(r.state, 'done'); assert.equal(f.s.there, wanted); assert.equal(f.s.kept.length, 1);
  assert.equal((await f.go()).state, 'same'); assert.equal(f.s.writes, 1);
});
test('rules that somebody changed by hand are not touched', async () => { const f = fake('service x {}'); assert.equal((await f.go()).state, 'unknown'); assert.equal(f.s.there, 'service x {}'); assert.equal((await f.go({ force: true })).state, 'done'); assert.deepEqual(f.s.kept, ['service x {}']); });
test('a key without the right says so', async () => { const old = read('./rules/before.rules'); assert.equal((await fake(old, { shut: true }).go()).state, 'closed'); assert.equal((await fake(old, { deaf: true }).go()).state, 'closed'); });
