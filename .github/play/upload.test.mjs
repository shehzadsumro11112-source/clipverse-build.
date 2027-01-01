import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const calls = [];
let play = {};
const srv = http.createServer((q, s) => {
  const parts = []; q.on('data', d => parts.push(d)); q.on('end', () => {
    const body = Buffer.concat(parts); const u = q.url; calls.push(`${q.method} ${u.replace(/^\/[a-z.]+\.googleapis\.com/, '')}`);
    const send = (c, j) => { s.writeHead(c, { 'content-type': 'application/json' }); s.end(JSON.stringify(j)); };
    if (u.startsWith('/gh')) { assert.equal(q.headers.authorization, 'bearer ghtok'); assert.match(decodeURIComponent(u), /audience=https:\/\/iam\.googleapis\.com\/projects\/42\/locations\/global\/workloadIdentityPools\/github\/providers\/clipverse$/); return send(200, { value: 'jwt' }); }
    if (u.includes('/v1/token')) { const j = JSON.parse(body); assert.equal(j.subjectToken, 'jwt'); assert.equal(j.audience, '//iam.googleapis.com/projects/42/locations/global/workloadIdentityPools/github/providers/clipverse'); return play.noSts ? send(400, { error: 'invalid_target', error_description: 'The target service indicated by the "audience" parameters is invalid.' }) : send(200, { access_token: 'fed' }); }
    if (u.includes(':generateAccessToken')) { assert.equal(q.headers.authorization, 'Bearer fed'); assert.deepEqual(JSON.parse(body).scope, ['https://www.googleapis.com/auth/androidpublisher']); return send(200, { accessToken: 'pass' }); }
    assert.equal(q.headers.authorization, 'Bearer pass');
    if (q.method === 'POST' && /\/edits$/.test(u)) return play.forbidden ? send(403, { error: { message: 'The caller does not have permission' } }) : send(200, { id: 'e1' });
    if (q.method === 'POST' && u.includes('/upload/')) { play.got = body.length; return play.used ? send(403, { error: { message: 'Version code 83 has already been used.' } }) : send(200, { versionCode: 83 }); }
    if (q.method === 'GET' && /\/bundles$/.test(u)) return send(200, { bundles: [{ versionCode: 82 }, { versionCode: 83 }] });
    if (q.method === 'GET' && u.endsWith('/tracks')) return send(200, { tracks: [{ track: 'production', releases: [{ name: '5.1.5', versionCodes: ['82'], status: 'completed' }] }, { track: 'internal' }] });
    if (q.method === 'GET' && u.includes('/tracks/')) return send(200, { releases: play.releases || [{ name: '5.1.5', versionCodes: ['82'], status: 'completed' }] });
    if (q.method === 'GET' && u.endsWith('/details')) return send(200, { defaultLanguage: 'en-US' });
    if (q.method === 'GET' && u.endsWith('/listings')) return send(200, { listings: [{ language: 'en-US', title: 'ClipVerse', shortDescription: 'old', fullDescription: 'old\n\nwords' }] });
    if (q.method === 'GET' && u.includes('/listings/')) return send(200, { language: 'en-US', title: 'ClipVerse', shortDescription: 'old', fullDescription: 'old' });
    if (q.method === 'PUT' && u.includes('/listings/')) { if (play.noStore) return send(403, { error: { message: 'The caller does not have permission' } }); play.words = JSON.parse(body); return send(200, play.words); }
    if (q.method === 'PUT') { play.put = JSON.parse(body); return send(200, play.put); }
    if (u.includes(':commit')) return play.manual && !u.includes('changesNotSentForReview=true') ? send(400, { error: { message: 'Changes cannot be sent for review automatically. Please set the query parameter changesNotSentForReview to true.' } }) : send(200, { id: 'e1' });
    if (q.method === 'DELETE') return send(204, {});
    return send(500, { error: { message: `unexpected ${q.method} ${u}` } });
  });
});
await new Promise(r => srv.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${srv.address().port}`;
process.env.PLAY_TEST_BASE = base; process.env.ACTIONS_ID_TOKEN_REQUEST_URL = `${base}/gh?x=1`; process.env.ACTIONS_ID_TOKEN_REQUEST_TOKEN = 'ghtok';
const { login, look, publish, storePage, storeWords, publishStore } = await import('./upload.mjs');
const google = { projectNumber: '42', serviceAccount: 'play-upload@x.iam.gserviceaccount.com' };
const aab = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'aab-')), 'a.aab'); fs.writeFileSync(aab, Buffer.alloc(3_000_000, 7));
const release = { track: 'production', status: 'draft', name: '5.2.0', notes: 'New' }; const log = () => {};
const fresh = p => { play = p; calls.length = 0; };
test.after(() => srv.close());

test('login without any stored secret, then the AAB goes on the track as a draft', async () => {
  fresh({}); const token = await login(google); assert.equal(token, 'pass');
  const r = await publish({ token, aab, release, log });
  assert.equal(play.got, 3_000_000); assert.deepEqual(r, { code: 83, track: 'production', status: 'draft', lang: 'en-US', review: true, store: false }); assert.equal(play.words, undefined, 'the store text is only touched when asked');
  assert.deepEqual(play.put, { track: 'production', releases: [{ name: '5.2.0', versionCodes: ['83'], status: 'draft', releaseNotes: [{ language: 'en-US', text: 'New' }] }] });
  assert.ok(calls.at(-1).endsWith(':commit'));
});
test('already uploaded by hand: that version is used', async () => { fresh({ used: true }); assert.equal((await publish({ token: 'pass', aab, release, log })).code, 83); });
test('an older version never replaces a newer one, and nothing stays half-done', async () => {
  fresh({ releases: [{ versionCodes: ['84'], status: 'completed' }] }); await assert.rejects(publish({ token: 'pass', aab, release, log }), /not newer than 84/);
  assert.ok(calls.at(-1).startsWith('DELETE')); assert.ok(!calls.some(c => c.includes(':commit') || c.startsWith('PUT')));
});
test('Google wants "send for review" by hand: committed that way and said so', async () => { fresh({ manual: true }); assert.equal((await publish({ token: 'pass', aab, release: { ...release, status: 'completed' }, log })).review, false); });
test('clear words when a step of the setup is missing', async () => {
  await assert.rejects(login({ projectNumber: '' }), /not set up yet/);
  fresh({ noSts: true }); await assert.rejects(login(google), /setup\.sh/);
  fresh({ forbidden: true }); await assert.rejects(publish({ token: 'pass', aab, release, log }), /Users and permissions/);
  await assert.rejects(publish({ token: 'pass', aab, release: { ...release, notes: 'x'.repeat(501) }, log }), /500/);
  await assert.rejects(publish({ token: 'pass', aab, release: { ...release, status: 'live' }, log }), /draft or completed/);
});
test('check only looks: nothing is uploaded, changed or sent', async () => {
  fresh({}); const lines = []; const r = await look({ token: 'pass', log: l => lines.push(l) });
  assert.equal(r.newest, 83); assert.ok(lines.includes('production: 5.1.5 [82] completed'));
  assert.ok(!calls.some(c => c.startsWith('PUT') || c.includes(':commit') || c.includes('/upload/'))); assert.ok(calls.at(-1).startsWith('DELETE'));
  fresh({ forbidden: true }); await assert.rejects(look({ token: 'pass', log }), /Users and permissions/);
});

test('the words of the store page: they fit, they go with the release, and without the permission the release goes alone', async () => {
  const words = storeWords(fs.readFileSync(new URL('./store.txt', import.meta.url), 'utf8')); assert.ok(words.shortDescription.length <= 80 && words.fullDescription.length <= 4000);
  assert.match(words.fullDescription, /made in Pakistan by independent developer Shehzad Sumro/); assert.ok(!/tiktok|capcut|instagram|youtube|whatsapp|#1|best /i.test(words.fullDescription), 'no other brands and no big words: Google refuses them');
  assert.ok(words.title.startsWith('ClipVerse') && words.title.length <= 30, words.title); assert.ok(!/free|best|top|new\b|#/i.test(words.title), 'Google refuses such words in a name');
  assert.throws(() => storeWords(`${'x'.repeat(31)}\nshort\n---\nlong`), /30/); assert.throws(() => storeWords(`Name\n${'x'.repeat(81)}\n---\nlong`), /80/); assert.throws(() => storeWords('Name\nshort only'), /4000/);
  fresh({}); let r = await publish({ token: 'pass', aab, release: { ...release, words }, log }); assert.equal(r.store, true); assert.deepEqual(play.words, { language: 'en-US', ...words });
  fresh({ noStore: true }); r = await publish({ token: 'pass', aab, release: { ...release, words }, log }); assert.equal(r.store, false); assert.ok(calls.at(-1).endsWith(':commit'));
});
test('looking at the store page changes nothing', async () => {
  for (const noStore of [false, true]) { fresh({ noStore }); const r = await storePage({ token: 'pass', log }); assert.equal(r.may, !noStore); assert.ok(!calls.some(c => c.includes(':commit'))); assert.ok(calls.at(-1).startsWith('DELETE')); }
});

test('only the store page: new words, no app version touched', async () => {
  fresh({}); const words = storeWords(fs.readFileSync(new URL('./store.txt', import.meta.url), 'utf8')); const r = await publishStore({ token: 'pass', words, log });
  assert.deepEqual(r, { lang: 'en-US', review: true }); assert.equal(play.words.title, 'ClipVerse: Short Video Editor'); assert.ok(calls.at(-1).endsWith(':commit')); assert.ok(!calls.some(c => c.includes('/tracks') || c.includes('/upload/')));
  fresh({ noStore: true }); await assert.rejects(publishStore({ token: 'pass', words, log })); assert.ok(calls.at(-1).startsWith('DELETE'));
});
