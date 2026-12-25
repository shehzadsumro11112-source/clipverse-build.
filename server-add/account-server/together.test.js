import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createApp } from './app.js';
import { createTogether, THINGS, ROOMS, playLink } from './together.js';

const phone = { 'user-agent': 'Mozilla/5.0 (Linux; Android 14) Chrome/131 Mobile' };
const img = new URL('./public/together', import.meta.url).pathname;
const mp4 = n => Buffer.concat([Buffer.from([0, 0, 0, 24]), Buffer.from('ftypisom'), crypto.randomBytes(n - 12)]);
const T1 = 'token_of_phone_one_1234567890'; const T2 = 'token_of_phone_two_1234567890'; const T3 = 'token_of_phone_three_123456789';

async function world(opts, f) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'tog-')); const sent = []; const clock = { t: Date.parse('2026-12-26T10:00:00Z') };
  const make = () => createTogether({ dir, img, push: m => { sent.push(m); }, env: { SHARE_BASE: 'https://v.clipverse.click', TOGETHER_UPLOADS_HOUR: '1000', ...opts }, now: () => clock.t });
  const together = make(); const srv = createApp({ db: {}, auth: {}, mailer: null, env: {}, together }).listen(0); const base = `http://127.0.0.1:${srv.address().port}`;
  const j = async (method, p, body, headers = {}) => { const r = await fetch(base + p, { method, redirect: 'manual', headers: { ...(body && !Buffer.isBuffer(body) ? { 'content-type': 'application/json' } : {}), ...headers }, body: body ? (Buffer.isBuffer(body) ? body : JSON.stringify(body)) : undefined }); const t = await r.text(); let v = t; try { v = JSON.parse(t); } catch { /* a page */ } return { s: r.status, b: v, h: r.headers }; };
  const up = async (kind, buf, piece = 300_000) => { const a = await j('POST', '/together/up', { size: buf.length, kind }); assert.equal(a.s, 200, JSON.stringify(a.b)); for (let at = 0; at < buf.length; at += piece) { const r = await j('PUT', `/together/up/${a.b.id}?at=${at}`, buf.subarray(at, at + piece)); assert.equal(r.s, 200); assert.equal(r.b.at, Math.min(buf.length, at + piece)); } return a.b.id; };
  try { await f({ j, up, sent, dir, together, clock, base, make }); } finally { srv.close(); }
}
const throwIt = (up, more = {}) => ({ up, thing: 'slipper', name: 'Shehzad', city: 'Karachi', way: 'lens', y: .4, turn: .2, ms: 5200, push: T1, ...more });

test('a throw goes from phone to phone', () => world({}, async ({ j, up, sent, base }) => {
  const clip = mp4(900_000); const a = await j('POST', '/together/catch', throwIt(await up('catch', clip))); assert.equal(a.s, 200); assert.match(a.b.code, /^[A-Za-z0-9]{8}$/); assert.equal(a.b.url, `https://v.clipverse.click/c/${a.b.code}`); assert.equal(sent.length, 0);
  let n = (await j('GET', `/together/catch/${a.b.code}`)).b; assert.equal(n.thing, 'slipper'); assert.equal(n.ended, false); assert.equal(n.path.length, 1); assert.deepEqual([n.path[0].name, n.path[0].city, n.path[0].way, n.path[0].y, n.path[0].ms], ['Shehzad', 'Karachi', 'lens', .4, 5200]); assert.ok(!JSON.stringify(n).includes(T1), 'no push address leaves the server'); assert.ok(!JSON.stringify(n).includes(a.b.key));
  const u = n.path[0].url.replace('https://v.clipverse.click', base); const whole = Buffer.from(await (await fetch(u)).arrayBuffer()); assert.ok(whole.equals(clip)); const part = await fetch(u, { headers: { range: 'bytes=100-199' } }); assert.equal(part.status, 206); assert.ok(Buffer.from(await part.arrayBuffer()).equals(clip.subarray(100, 200))); assert.equal(part.headers.get('content-type'), 'video/mp4');
  // Ali catches it and throws on, Sara catches the same one too, Hina keeps Ali's
  const b = await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { parent: a.b.code, name: 'Ali', city: 'Lahore', way: 'left', push: T2, thing: 'rose' })); assert.equal(b.s, 200);
  assert.deepEqual(sent.map(m => [m.token, m.title, m.data.catch]), [[T1, 'Ali caught it! 🎉', b.b.code]]);
  await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { parent: a.b.code, name: 'Sara', push: '' }));
  const d = await j('POST', '/together/catch', { up: await up('catch', mp4(5000)), thing: 'slipper', parent: b.b.code, name: 'Hina', city: 'Dubai', end: true, ms: 3000, push: T3 }); assert.equal(d.s, 200); assert.deepEqual(sent.slice(-2).map(m => m.token), [T2, T1]);
  n = (await j('GET', `/together/catch/${d.b.code}`)).b; assert.deepEqual(n.path.map(x => x.name), ['Shehzad', 'Ali', 'Hina']); assert.equal(n.thing, 'slipper', 'it stays the same thing'); assert.equal(n.ended, true); assert.equal(n.path[2].way, null);
  n = (await j('GET', `/together/catch/${a.b.code}`)).b; assert.deepEqual(n.kids.map(k => [k.name, k.ended]), [['Ali', false], ['Sara', false]]);
  assert.equal((await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { parent: d.b.code }))).s, 400, 'nobody can catch what was kept'); assert.equal((await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { parent: 'nothing1' }))).s, 404);
  // only who made it can delete it; the film of the others goes on without it
  assert.equal((await j('DELETE', `/together/catch/${b.b.code}`, null, { 'x-key': 'wrong' })).s, 403); assert.equal((await j('DELETE', `/together/catch/${b.b.code}`, null, { 'x-key': b.b.key })).s, 200); assert.equal((await j('GET', `/together/catch/${b.b.code}`)).s, 404); assert.deepEqual((await j('GET', `/together/catch/${d.b.code}`)).b.path.map(x => x.name), ['Shehzad', 'Hina']);
  assert.equal((await j('POST', `/together/catch/${a.b.code}/report`)).s, 200); assert.equal((await j('GET', `/together/catch/${a.b.code}`)).s, 404);
}));

test('a weak network: pieces are sent again, nothing wrong gets in', () => world({}, async ({ j, up, dir }) => {
  const c = mp4(700_000); const a = (await j('POST', '/together/up', { size: c.length, kind: 'catch' })).b; assert.equal((await j('PUT', `/together/up/${a.id}?at=0`, c.subarray(0, 300_000))).b.at, 300_000);
  const twice = await j('PUT', `/together/up/${a.id}?at=0`, c.subarray(0, 300_000)); assert.equal(twice.s, 409); assert.equal(twice.b.at, 300_000); assert.equal((await j('GET', `/together/up/${a.id}`)).b.at, 300_000);
  assert.equal((await j('POST', '/together/catch', throwIt(a.id))).s, 400, 'not complete'); assert.equal((await j('PUT', `/together/up/${a.id}?at=300000`, c.subarray(0, 500_000))).s, 400, 'too much');
  assert.equal((await j('PUT', `/together/up/${a.id}?at=300000`, c.subarray(300_000))).s, 200); assert.equal((await j('POST', '/together/catch', throwIt(a.id))).s, 200); assert.equal((await j('POST', '/together/catch', throwIt(a.id))).s, 400, 'every upload only once');
  for (const b of [{ size: 10, kind: 'catch' }, { size: 5e8, kind: 'catch' }, { size: 5000, kind: 'exe' }, { size: '5000x', kind: 'catch' }, { size: 5000, kind: '__proto__' }]) assert.ok((await j('POST', '/together/up', b)).s >= 400, JSON.stringify(b));
  assert.equal((await j('POST', '/together/catch', throwIt(await up('catch', crypto.randomBytes(5000))))).s, 400, 'not a video'); assert.equal((await j('POST', '/together/catch', throwIt(await up('roof', mp4(5000))))).s, 400, 'wrong kind');
  const id = await up('catch', mp4(5000)); assert.equal((await j('POST', '/together/catch', throwIt(id, { thing: 'constructor' }))).s, 400); assert.equal((await j('POST', '/together/catch', throwIt(id, { way: 'down' }))).s, 400);
  const odd = (await j('POST', '/together/catch', throwIt(id, { name: '<b>Ali\u202e</b>\n  '.padEnd(90, 'x'), city: null, y: 'NaN', ms: 1e12, push: '../../x' }))).b; const n = (await j('GET', `/together/catch/${odd.code}`)).b.path[0]; assert.match(n.name, /^bAli\/b x+$/); assert.ok(n.name.length <= 24); assert.equal(n.y, .45); assert.equal(n.ms, 120000);
  for (const p of ['/together/clip/..%2f..%2fserver.js', '/together/clip/c123.mp4', '/together/catch/..%2f..', '/together/catch/%00', '/together/up/zz', '/together/img/..%2fserver.js']) assert.equal((await j('GET', p)).s, 404, p);
  assert.ok(!fs.readdirSync(path.join(dir, 'together', 'up')).some(f => f.startsWith(a.id)));
}));

test('one roof: people sit down, the host decides', () => world({}, async ({ j, up, sent }) => {
  const info = { face: [360, 480, 150, 195], parts: [0, 3200, 7000, 9800], light: [.6, .5, .4], child: false, evil: 'x'.repeat(2000) };
  const r = (await j('POST', '/together/roof', { room: 'eid', title: 'Eid Mubarak', host: 'Shehzad', push: T1 })).b; assert.match(r.url, /\/r\/[A-Za-z0-9]{8}$/); assert.equal((await j('POST', '/together/roof', { room: 'toString' })).s, 400);
  const sit = async (name, more = {}) => j('POST', `/together/roof/${r.code}/guest`, { up: await up('roof', mp4(4000)), name, place: 'Karachi', info, ...more });
  const a = await sit('Shehzad'); assert.equal(a.s, 200); assert.equal(sent.length, 0, 'the host sits down first: no message'); const b = await sit('Ammi'); assert.deepEqual([sent[0].token, sent[0].title, sent[0].data.roof], [T1, 'Ammi sat down at your table 🎉', r.code]);
  assert.equal((await sit('X', { info: { face: [1, 2, 3] } })).s, 400); assert.equal((await sit('X', { info: { ...info, parts: [0, 5000, 3000, 1] } })).s, 400);
  let v = (await j('GET', `/together/roof/${r.code}`)).b; assert.deepEqual(v.guests.map(g => g.name), ['Shehzad', 'Ammi']); assert.deepEqual(v.guests[1].info, { face: info.face, parts: info.parts, light: info.light, child: false }); assert.ok(!JSON.stringify(v).includes(T1) && !JSON.stringify(v).includes(r.key));
  assert.equal((await j('DELETE', `/together/roof/${r.code}/guest/${b.b.id}`, null, { 'x-key': a.b.key })).s, 403, 'a guest cannot send others away'); assert.equal((await j('DELETE', `/together/roof/${r.code}/guest/${b.b.id}`, null, { 'x-key': r.key })).s, 200);
  for (let i = 0; i < 7; i++) assert.equal((await sit(`G${i}`)).s, 200); const full = await sit('late'); assert.equal(full.s, 409); assert.match(full.b.message, /full/);
  assert.equal((await j('DELETE', `/together/roof/${r.code}`, null, { 'x-key': 'no' })).s, 403); assert.equal((await j('DELETE', `/together/roof/${r.code}`, null, { 'x-key': r.key })).s, 200); assert.equal((await j('GET', `/together/roof/${r.code}`)).s, 404);
}));

test('the pages: preview tags, app link, Google Play with a note for the app', () => world({}, async ({ j, up, together }) => {
  const a = (await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { name: 'O\'Brien & "Co"' }))).b; const h = await j('GET', `/c/${a.code}`, null, phone); assert.equal(h.s, 200);
  assert.match(h.b, /og:title" content="O&#39;Brien &amp; &quot;Co&quot; threw a flying slipper at you!"/); assert.match(h.b, /og:image" content="https:\/\/v\.clipverse\.click\/together\/img\/slipper-card\.jpg"/); assert.ok(h.b.includes(`intent://v.clipverse.click/c/${a.code}#Intent;scheme=https;package=com.clipverse.app;`)); assert.ok(h.b.includes(`<b>${a.code}</b>`)); assert.ok(!h.b.includes('"Co"'));
  const go = await j('GET', `/together/go?k=c&code=${a.code}`, null, phone); assert.equal(go.s, 302); assert.equal(go.h.get('location'), playLink('c', a.code)); assert.match(decodeURIComponent(go.h.get('location')), new RegExp(`referrer=utm_source=catch&utm_medium=link&utm_campaign=c&cv_c=${a.code}$`));
  assert.equal((await j('GET', '/together/go?k=c&code=%3Cscript%3E', null, phone)).h.get('location'), playLink('c', '')); assert.equal((await j('GET', '/c/nothing1', null, phone)).h.get('location'), '/c'); assert.equal((await j('GET', '/c', null, phone)).s, 200); assert.equal((await j('GET', '/r', null, phone)).s, 200); const sh = await j('GET', '/shadow', null, { 'user-agent': 'WhatsApp/2' }); assert.equal(sh.s, 200); assert.ok(sh.b.includes('/together/img/shadow-card.jpg') && sh.b.includes('k=shadow')); assert.equal((await j('GET', '/together/img/shadow-card.jpg')).s, 200); assert.equal((await j('GET', '/together/go?k=__proto__', null, { 'user-agent': 'WhatsApp/2' })).h.get('location'), playLink('c', ''));
  const r = (await j('POST', '/together/roof', { room: 'eid', title: 'Eid <Mubarak>', host: 'Ammi' })).b; const p = await j('GET', `/r/${r.code}`, null, phone); assert.match(p.b, /Ammi saved you a seat/); assert.ok(p.b.includes('Eid Mubarak'));
  await j('GET', `/c/${a.code}`, null, { 'user-agent': 'WhatsApp/2.24' }); const d = together.stats.days['2026-12-26']; assert.deepEqual(d, { thrown: 1, opened: 4, play: 2, rooms: 1 }); assert.match((await j('GET', '/together/stats')).b, /<b>1<\/b>Thrown/);
  for (const t of Object.keys(THINGS)) for (const n of [`${t}.webp`, `${t}-card.jpg`]) assert.equal((await j('GET', `/together/img/${n}`)).s, 200, n);
  for (const t of Object.keys(ROOMS)) assert.equal((await j('GET', `/together/img/${t}-card.jpg`)).s, 200, t);
}));

test('old clips go, used ones stay', () => world({ TOGETHER_MAX_GB: '0.00002' }, async ({ j, up, together, clock, dir }) => {
  const a = (await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000))))).b; clock.t += 20 * 86400_000; const b = (await j('POST', '/together/catch', throwIt(await up('catch', mp4(5000)), { parent: a.code, name: 'Ali' }))).b;
  assert.equal((await j('POST', '/together/up', { size: 15000, kind: 'catch' })).s, 507, 'the disk is never filled'); clock.t += 25 * 86400_000; together.clean(); assert.equal((await j('GET', `/together/catch/${a.code}`)).s, 200, 'it was used 25 days ago'); assert.equal(fs.readdirSync(path.join(dir, 'together', 'clips')).length, 2);
  clock.t += 31 * 86400_000; together.clean(); assert.equal((await j('GET', `/together/catch/${a.code}`)).s, 404); assert.equal((await j('GET', `/together/catch/${b.code}`)).s, 404); assert.equal(fs.readdirSync(path.join(dir, 'together', 'clips')).length, 0); assert.equal(together.used(), 0);
}));
