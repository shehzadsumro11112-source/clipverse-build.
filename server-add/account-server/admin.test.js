import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { createApp } from './app.js';
import { createAdmin } from './admin.js';

const NOW = 1_800_000_000_000; const at = t => ({ toMillis: () => t });
/** a small pretended Firestore: documents in one object, by their path */
function store(data) {
  let n = 0;
  const ref = p => ({ path: p, id: p.split('/').pop(), get: async () => snap(p), delete: async () => { delete data[p]; }, collection: c => col(`${p}/${c}`) });
  const snap = p => ({ id: p.split('/').pop(), exists: p in data, data: () => structuredCloneLoose(data[p]), ref: ref(p) });
  const structuredCloneLoose = x => (x ? { ...x } : undefined);
  const inside = c => Object.keys(data).filter(p => p.startsWith(c + '/') && !p.slice(c.length + 1).includes('/'));
  const q = (c, tests = [], order = null, max = 1e9) => ({
    where: (f, op, v) => q(c, [...tests, d => d[f] === v], order, max), orderBy: f => q(c, tests, f, max), limit: m => q(c, tests, order, m),
    get: async () => { let l = inside(c).filter(p => tests.every(t => t(data[p])) && (!order || data[p][order] !== undefined)); if (order) l.sort((a, b) => data[b][order].toMillis() - data[a][order].toMillis()); return { docs: l.slice(0, max).map(snap) }; },
  });
  const col = c => ({ doc: id => ref(`${c}/${id}`), add: async d => { data[`${c}/auto${++n}`] = d; }, ...q(c) });
  return { collection: col, runTransaction: async f => { const later = []; const out = await f({ get: async r => snap(r.path), set: (r, d) => later.push(() => { data[r.path] = d; }), delete: r => later.push(() => { delete data[r.path]; }) }); later.forEach(x => x()); return out; } };
}
function setup() {
  const data = {
    'users/boss1': { name: 'Shehzad', admin: true }, 'users/madni1': { name: 'Madni' }, 'users/sara1': { name: 'Sara', admin: 'yes' },
    'videos/video0001': { uid: 'madni1', user: 'Madni', url: 'https://x/1.mp4', caption: 'My   clip', type: 'short', duration: 12, views: 41, likedBy: ['sara1'], comments: [{ text: 'hi' }], createdAt: at(NOW - 9e6) },
    'videos/video0002': { uid: 'sara1', user: 'Sara', url: 'https://x/2.mp4', title: 'Tour', type: 'long', createdAt: at(NOW - 8e6) },
    'users/madni1/followers_videos/video0003': { uid: 'madni1', user: 'Madni', url: 'https://x/3.mp4', caption: 'for followers', cmt: 'followers', createdAt: at(NOW - 7e6) },
    'videos_hidden/video0004': { uid: 'sara1', user: 'Sara', url: 'https://x/4.mp4', caption: 'film', cr: { kind: 'film_tv', reason: 'A scene from a film', confidence: .9 }, crAt: at(NOW - 5e6) },
    'reports/sara1_video0001': { vid: 'video0001', by: 'sara1', reason: 'Copyright' }, 'reports/x_video0002': { vid: 'video0002', by: 'x', reason: 'Other' },
  };
  const db = store(data); const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cva-')); let t = NOW;
  const auth = { verifyIdToken: async x => { if (!x.startsWith('is-')) throw new Error('no'); return { uid: x.slice(3) }; } };
  const tools = createAdmin({ db, auth, FieldValue: { serverTimestamp: () => at(t++) }, dir, now: () => NOW, log: () => {} });
  const notes = () => Object.entries(data).filter(([k]) => k.startsWith('notifications/')).map(([, v]) => v);
  return { data, db, auth, tools, dir, notes };
}

test('a video is taken away: gone for everyone, nothing is lost, the uploader is told, its reports are done', async () => {
  const s = setup(); assert.deepEqual(await s.tools.remove('boss1', { id: 'video0001', reason: 'Copyright' }), { ok: true });
  assert.equal(s.data['videos/video0001'], undefined); const kept = s.data['videos_removed/video0001'];
  assert.equal(kept.views, 41); assert.deepEqual(kept.likedBy, ['sara1']); assert.equal(kept.cr.kind, 'admin'); assert.equal(kept.cr.by, 'boss1'); assert.equal(kept.cr.reason, 'Copyright');
  const [n] = s.notes(); assert.equal(n.to, 'madni1'); assert.equal(n.type, 'admin'); assert.equal(n.vid, ''); assert.equal(n.text, 'removed your video "My clip". Reason: Copyright'); assert.equal(n.read, false);
  assert.equal(s.data['reports/sara1_video0001'], undefined); assert.ok(s.data['reports/x_video0002'], 'reports about other videos stay');
  assert.match(fs.readFileSync(path.join(s.dir, 'admin-log.jsonl'), 'utf8'), /"action":"remove","id":"video0001"/);
  assert.deepEqual(await s.tools.remove('boss1', { id: 'video0001', reason: 'x' }), { ok: true, already: true }); assert.equal(s.notes().length, 1, 'a second tap does not tell again');
});
test('and put back, exactly as it was', async () => {
  const s = setup(); const before = { ...s.data['videos/video0001'] }; await s.tools.remove('boss1', { id: 'video0001' }); assert.deepEqual(await s.tools.restore('boss1', { id: 'video0001' }), { ok: true });
  const { crOk, ...now } = s.data['videos/video0001']; assert.equal(crOk, true); assert.deepEqual(now, before); assert.equal(s.data['videos_removed/video0001'], undefined);
  assert.equal(s.notes().at(-1).vid, 'video0001'); assert.match(s.notes().at(-1).text, /put your video back/);
});
test('a video for followers goes back to the followers, not to everybody', async () => {
  const s = setup(); assert.equal((await s.tools.remove('boss1', { id: 'video0003' })).status, 404); assert.deepEqual(await s.tools.remove('boss1', { id: 'video0003', owner: 'madni1' }), { ok: true });
  await s.tools.restore('boss1', { id: 'video0003' }); assert.ok(s.data['users/madni1/followers_videos/video0003']); assert.equal(s.data['videos/video0003'], undefined);
});
test('a mistake of the copyright check can be put right; the list shows both kinds, newest first', async () => {
  const s = setup(); await s.tools.remove('boss1', { id: 'video0002', reason: 'Other' }); const { videos } = await s.tools.removed();
  assert.deepEqual(videos.map(v => [v.id, v.by, v.reason]), [['video0002', 'admin', 'Other'], ['video0004', 'copyright', 'A scene from a film']]); assert.equal(videos[0].title, 'Tour');
  await s.tools.restore('boss1', { id: 'video0004' }); assert.equal(s.data['videos/video0004'].crOk, true); assert.equal(s.data['videos/video0004'].cr, undefined); assert.equal((await s.tools.removed()).videos.length, 1);
});
test('strange numbers of videos are refused', async () => { const s = setup(); for (const id of ['', '../x', 'a/b/c/d', '....', null, { a: 1 }, 'x'.repeat(200)]) { assert.equal((await s.tools.remove('boss1', { id })).status, 400); assert.equal((await s.tools.restore('boss1', { id })).status, 400); } assert.equal((await s.tools.remove('boss1')).status, 400); });
test('through the web address: only an admin', async () => {
  const s = setup(); const server = http.createServer(createApp({ db: s.db, auth: s.auth, env: {}, adminTools: s.tools })); await new Promise(r => server.listen(0, '127.0.0.1', r)); const base = `http://127.0.0.1:${server.address().port}`;
  const go = (p, who, body) => fetch(base + p, { method: body ? 'POST' : 'GET', headers: { ...(who ? { Authorization: `Bearer ${who}` } : {}), 'Content-Type': 'application/json' }, ...(body ? { body: JSON.stringify(body) } : {}) }).then(async r => [r.status, await r.json()]);
  try {
    const one = { id: 'video0001', reason: 'Spam or scam' };
    assert.equal((await go('/admin/remove', '', one))[0], 401); assert.equal((await go('/admin/remove', 'nobody', one))[0], 401); assert.equal((await go('/admin/remove', 'is-madni1', one))[0], 403);
    assert.equal((await go('/admin/remove', 'is-sara1', one))[0], 403, 'admin must be true, not a word'); assert.equal((await go('/admin/removed', 'is-madni1'))[0], 403); assert.equal((await go('/admin/restore', 'is-madni1', { id: 'video0004' }))[0], 403);
    assert.ok(s.data['videos/video0001']); assert.deepEqual(await go('/admin/remove', 'is-boss1', one), [200, { ok: true }]); assert.equal((await go('/admin/removed', 'is-boss1'))[1].videos.length, 2);
    assert.deepEqual(await go('/admin/restore', 'is-boss1', { id: 'video0001' }), [200, { ok: true }]); assert.equal((await go('/admin/restore', 'is-boss1', { id: 'video0009' }))[0], 404);
    assert.equal((await (await fetch(base + '/health')).json()).adminTools, true);
  } finally { server.close(); }
});
