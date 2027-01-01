import test from 'node:test';
import assert from 'node:assert/strict';
import express from 'express';
import { createViews, RULES, pkDay } from './views.js';

// a small database in memory: documents, batches that fail as a whole when a document exists, +n
const inc = n => ({ __inc: n }), stamp = { __at: 1 };
function fakeDb() {
  const d = new Map(); let reads = 0;
  const merge = (o, x) => { for (const [k, v] of Object.entries(x)) o[k] = v && v.__inc !== undefined ? (o[k] || 0) + v.__inc : v === stamp ? 1 : v && typeof v === 'object' ? merge({ ...(o[k] || {}) }, v) : v; return o; };
  const ref = p => ({ path: p, id: p.split('/').pop(), collection: c => col(p + '/' + c), get: async () => { reads++; await new Promise(r => setTimeout(r, Math.random() * 4)); return { exists: d.has(p), data: () => d.get(p) }; },
    update: async x => { if (!d.has(p)) throw Object.assign(new Error('NOT_FOUND'), { code: 5 }); merge(d.get(p), x); }, set: async x => { d.set(p, merge({ ...(d.get(p) || {}) }, x)); } });
  const col = c => ({ doc: id => ref(c + '/' + id), orderBy: () => ({ limit: () => ({ get: async () => ({ docs: [...d].filter(([k]) => k.startsWith(c + '/') && k.split('/').length === 2).map(([k, v]) => ({ id: k.split('/')[1], data: () => v })) }) }) }) });
  return { d, get reads() { return reads; }, collection: col, batch: () => { const l = []; return { create: (r, x) => l.push(['c', r, x]), set: (r, x) => l.push(['s', r, x]), commit: async () => {
    await new Promise(r => setTimeout(r, Math.random() * 4)); if (l.some(([k, r]) => k === 'c' && d.has(r.path))) throw Object.assign(new Error('ALREADY_EXISTS'), { code: 6 }); for (const [, r, x] of l) d.set(r.path, merge({ ...(d.get(r.path) || {}) }, x)); } }; } };
}
function make() {
  let t = Date.parse('2027-01-05T10:00:00Z'); const db = fakeDb(), old = new Date(t - 90 * 864e5).toUTCString();
  const users = { fresh: { emailVerified: true, metadata: { creationTime: new Date(t - 36e5).toUTCString() } }, nomail: { emailVerified: false, metadata: { creationTime: old } }, off: { emailVerified: true, disabled: true, metadata: { creationTime: old } } };
  const auth = { getUser: async u => users[u] || { emailVerified: true, metadata: { creationTime: old } }, verifyIdToken: async x => { if (!x.startsWith('t-')) throw new Error('bad'); return { uid: x.slice(2) }; } };
  for (const i of [1, 2, 3]) db.d.set('videos/video00' + i, { uid: 'maker', duration: 20, views: 10, monetized: i === 1 });
  db.d.set('videos/tiny0001', { uid: 'maker', duration: 2, views: 0 }); db.d.set('creator_applications/maker', { status: 'approved' }); db.d.set('users/boss', { admin: true }); db.d.set('users/ali', {});
  const v = createViews({ db, auth, FieldValue: { increment: inc, serverTimestamp: () => stamp }, now: () => t, log: () => {} });
  let n = 0; const see = (uid, id = 'video001', more = {}) => v.count({ id, uid, ms: 3000, phone: 'phone-' + (uid || ++n), ip: '10.0.' + (++n >> 8) + '.' + (n & 255), ...more });
  return { v, db, see, go: ms => { t += ms; }, seen: id => db.d.get('videos/' + id).views, money: () => db.d.get('creator_views/maker') || {}, now: () => t };
}

test('a real person counts once for a video, for ever', async () => {
  const { v, see, go, money, seen, db, now } = make();
  assert.equal((await see('ali')).real, true); go(5000); assert.equal((await see('ali')).real, 'again'); go(40 * 864e5); assert.equal((await see('ali')).real, 'again');
  go(5000); assert.equal((await see('ali', 'video002')).real, true);
  assert.equal(money().real, 2); assert.equal(money().earn, 1, 'only the video with Monetization ON earns'); assert.equal(money().days[pkDay(now())], 1);
  await v.save(); assert.equal(seen('video001'), 12, 'shown: once now, once again after days'); assert.equal(seen('video002'), 11);
  assert.deepEqual(await v.mine('maker'), { real: 2, earn: 1, today: 1 }); assert.deepEqual(await v.mine('nobody'), { real: 0, earn: 0, today: 0 }); assert.equal(db.d.get('video_views/video001').uid, 'maker');
});
test('who does not count for money', async () => {
  const { v, see, go, money, seen } = make();
  for (const [u, why] of [['', 'guest'], ['maker', 'own'], ['fresh', 'new'], ['nomail', 'unproven'], ['off', 'unproven']]) { go(5000); const r = await see(u); assert.equal(r.real, why, u); assert.equal(r.shown, true); }
  go(5000); assert.equal((await see('ali', 'video001', { ms: 900 })).real, 'short'); assert.equal((await see('hina', 'tiny0001', { ms: 1400 })).real, true, 'a video of 2 seconds'); assert.equal((await see('ali', 'nothere1')).real, 'gone'); assert.equal((await see('ali', '../users/x')).real, 'id');
  await v.save(); assert.equal(money().earn, 0); assert.equal(seen('video001'), 16);
});
test('cheating: second accounts, one phone, one house, a script', async () => {
  const { v, see, go, money, seen } = make();
  assert.equal((await see('a1', 'video001', { phone: 'same', ip: '1.1.1.1' })).real, true); go(5000); assert.equal((await see('a2', 'video001', { phone: 'same', ip: '1.1.1.2' })).real, 'again', 'one phone, two accounts');
  await see('maker', 'video002', { ip: '5.5.5.5' }); go(5000); assert.equal((await see('brother', 'video001', { ip: '5.5.5.5' })).real, 'odd:home');
  for (let i = 0; i < 6; i++) { go(5000); assert.equal((await see('h' + i, 'video003', { ip: '2a00:1:2:3::' + i })).real, i < 3 ? true : 'odd:address', 'one IPv6 house ' + i); }
  const r = await Promise.all(['video001', 'video002', 'video003', 'tiny0001'].map(id => see('quick', id))); assert.equal(r.filter(x => x.real === true).length, 1); assert.equal(r.filter(x => x.real === 'odd:fast').length, 3, 'four videos in one moment');
  const before = money().real; const m = await Promise.all(Array.from({ length: 50 }, () => see('zain', 'video002'))); assert.equal(m.filter(x => x.real === true).length, 1, '50 at once'); assert.equal(money().real, before + 1);
  await v.save(); const s = seen('video001'); for (let i = 0; i < 3000; i++) await see('', 'video001', { phone: 'x' + i, ip: '9.9.9.9' }); await v.save(); assert.equal(seen('video001'), s + RULES.addressVideoHour, '3000 from one address'); assert.ok(money().odd >= 7);
});
test('the addresses: login, admin, the website', async () => {
  const { v, db } = make(); const app = express(); app.set('trust proxy', 1); app.use(express.json()); v.mount(app); const s = app.listen(0); const u = `http://127.0.0.1:${s.address().port}/views`;
  const post = (b, h = {}) => fetch(u, { method: 'POST', headers: { 'content-type': 'application/json', 'x-forwarded-for': '7.7.7.7', ...h }, body: JSON.stringify(b) });
  try {
    let r = await post({ id: 'video001', ms: 5000, d: 'p1' }, { authorization: 'Bearer t-ali', origin: 'https://clipverse.click' }); assert.deepEqual(await r.json(), { ok: true }); assert.equal(r.headers.get('access-control-allow-origin'), 'https://clipverse.click'); assert.equal(db.d.get('creator_views/maker').real, 1);
    r = await post({ id: 'video001', ms: 5000, d: 'p2' }, { authorization: 'Bearer forged', origin: 'https://evil.com' }); assert.deepEqual(await r.json(), { ok: true }, 'a forged login is a guest, and he is not told'); assert.equal(r.headers.get('access-control-allow-origin'), null); assert.equal(db.d.get('creator_views/maker').real, 1);
    assert.equal((await post({ id: { a: 1 } })).status, 400); assert.equal((await fetch(u, { method: 'OPTIONS', headers: { origin: 'https://clipverse.click' } })).status, 204);
    const get = (p, t) => fetch(u + p, { headers: t ? { authorization: 'Bearer t-' + t } : {} });
    assert.equal((await get('/mine')).status, 401); assert.deepEqual(await (await get('/mine', 'maker')).json(), { real: 1, earn: 1, today: 1 }); assert.equal((await get('/creators', 'ali')).status, 403); assert.deepEqual((await (await get('/creators', 'boss')).json()).creators, { maker: { real: 1, earn: 1, odd: 0 } });
  } finally { s.close(); }
});
test('a fault of the database loses no shown view', async () => {
  const { v, db, see, seen } = make(); await see('ali', 'video002'); const c = db.collection; db.collection = () => { throw new Error('down'); }; await v.save(); db.collection = c; await v.save(); assert.equal(seen('video002'), 11); await v.save(); assert.equal(seen('video002'), 11);
});
