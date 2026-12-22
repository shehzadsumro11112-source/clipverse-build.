import test from 'node:test';
import assert from 'node:assert/strict';
import { createMusic } from './music.js';
import { createApp } from './app.js';

const hit = (id, license, extra = {}) => ({ id, title: 'Sunny ' + id, creator: 'Artist', url: `https://cdn.example/${id}.mp3`, license, license_version: '4.0', license_url: 'https://cc/', duration: 120000, foreign_landing_url: 'https://jamendo/x', source: 'jamendo', ...extra });
const ID1 = '11111111-2222-3333-4444-555555555555', ID2 = '22222222-2222-3333-4444-555555555555', ID3 = '33333333-2222-3333-4444-555555555555';

test('only free-to-use licences, short clips dropped, results remembered; safe check', async () => {
  const urls = [];
  const fake = async (url) => {
    urls.push(url);
    if (url.includes('/audio/?')) return { ok: true, status: 200, json: async () => ({ page_count: 3, results: [hit(ID1, 'by'), hit(ID2, 'by-nc'), hit(ID3, 'cc0', { duration: 5000 })] }) };
    if (url.endsWith(`/audio/${ID2}/`)) return { ok: true, status: 200, json: async () => hit(ID2, 'by-nc') };
    return { ok: false, status: 500, json: async () => ({}) };
  };
  const m = createMusic({ env: { OPENVERSE_GAP_MS: 0 }, doFetch: fake });
  const r = await m.search('happy', 1);
  assert.deepEqual(r.items.map(x => x.id), ['ov:' + ID1]);
  assert.equal(r.items[0].by, `Sunny ${ID1} · Artist (CC BY 4.0)`);
  assert.equal(r.more, true);
  assert.match(urls[0], /license=cc0%2Cby%2Cpdm/);
  assert.match(urls[0], /category=music/);
  await m.search('HAPPY', 1);
  assert.equal(urls.length, 1); // from memory
  assert.equal(await m.isSafe('ov:' + ID1), true);     // seen in a search
  assert.equal(await m.isSafe('ov:' + ID2), false);    // non-commercial licence
  assert.equal(await m.isSafe('ov:' + ID3), null);     // Openverse error: unsure
  assert.equal(await m.isSafe('abc'), false);
});

test('/music/search answers through the app', async () => {
  const app = createApp({ db: {}, auth: {}, env: {}, safeMusic: { search: async q => ({ items: [{ id: 'ov:x', title: q }] }), isSafe: async () => true } });
  const srv = app.listen(0);
  await new Promise(r => srv.once('listening', r));
  try {
    const j = await (await fetch(`http://127.0.0.1:${srv.address().port}/music/search?q=lofi`)).json();
    assert.equal(j.items[0].title, 'lofi');
    const m = await (await fetch(`http://127.0.0.1:${srv.address().port}/music/moods`)).json();
    assert.ok(m.moods.includes('chill'));
  } finally { srv.close(); }
});

test('nothing with the strict filter -> a looser one is tried (licence stays)', async () => {
  const urls = [];
  const fake = async url => {
    urls.push(url);
    const strict = url.includes('category=music');
    return { ok: true, status: 200, json: async () => ({ page_count: 1, results: strict ? [] : [hit(ID1, 'cc0', { url: 'https://upload.example/a.ogg' })] }) };
  };
  const m = createMusic({ env: { OPENVERSE_GAP_MS: 0 }, doFetch: fake });
  const r = await m.search('sad', 1);
  assert.equal(r.items.length, 1);
  assert.equal(urls.length, 2);
  assert.ok(urls.every(u => u.includes('license=cc0%2Cby%2Cpdm')));
});
