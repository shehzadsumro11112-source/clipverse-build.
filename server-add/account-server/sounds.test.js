import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { createSounds, count, HOT } from './sounds.js';

const T = 1_800_000_000_000; const H = 3_600_000;
const vid = (id, o = {}) => ({ id, uid: 'u' + id, user: 'User ' + id, url: `https://v/${id}.mp4`, duration: 15, likedBy: [], views: 0, createdAt: { toMillis: () => T - 5 * H }, ...o });
const uses = (id, of, o = {}) => vid(id, { sound: { id: of, url: `https://v/${of}.mp4`, by: 'x' }, ...o });
function fake(videos, users = {}) {
  let reads = 0; const doc = (id, d) => ({ id, exists: !!d, data: () => d });
  const db = { reads: () => reads, getAll: async (...r) => r.map(x => doc(x.id, users[x.id])), collection: name => ({
    doc: id => ({ id, get: async () => { reads++; return doc(id, name === 'videos' ? videos.find(v => v.id === id) : users[id]); } }),
    orderBy: () => ({ limit: n => ({ select: () => ({ get: async () => { reads++; return { docs: videos.filter(v => !v.old).slice(0, n).map(v => { const { id, ...d } = v; return doc(id, d); }) }; } }) }) }),
  }) };
  return db;
}
const dir = new URL('./public/desi', import.meta.url).pathname;
const make = (videos, users, mu = { newAfter: T, startedAt: 0, oldDone: true }, clock = { t: T }) => { const db = fake(videos, users); return { db, clock, s: createSounds({ db, dir, music: () => mu, now: () => clock.t, log: () => {} }) }; };

test('the beats: every file is there, short enough, and known as our own', () => {
  const l = JSON.parse(fs.readFileSync(dir + '/list.json', 'utf8')); const { s } = make([]);
  assert.equal(s.beats(), l.items.length); assert.ok(l.items.length >= 12);
  for (const x of l.items) { assert.match(x.id, /^cv:[a-z_]+$/); assert.ok(fs.statSync(`${dir}/${x.file}`).size > 100_000); assert.ok(x.ms > 20_000 && x.best < x.ms - 10_000); assert.ok(l.groups.includes(x.group)); assert.ok(s.isOwn(x.id)); }
  assert.equal(s.isOwn('cv:other'), false); assert.equal(s.isOwn('ov:1'), false);
});
test('the sound that most videos use is first; its maker is named', async () => {
  const { s } = make([vid('aaaa'), vid('bbbb'), uses('cccc', 'bbbb'), uses('dddd', 'bbbb'), uses('eeee', 'aaaa')]);
  const l = await s.hot(); assert.deepEqual(l.slice(0, 2).map(x => [x.id, x.uses, x.by, x.uid]), [['bbbb', 3, 'User bbbb', 'ubbbb'], ['aaaa', 2, 'User aaaa', 'uaaaa']]); assert.equal(l[0].ms, 15000);
});
test('muted music, private profiles, deleted first videos and videos that were not heard yet are left out', async () => {
  const videos = [vid('mute', { crMuted: true }), uses('uses', 'mute'), vid('priv'), vid('newv', { createdAt: { toMillis: () => T + 1 } }), uses('lost', 'gone'), vid('fine'), vid('nodu', { noDuet: true }), uses('nod2', 'nodu'), vid('oldm', { old: true, crMuted: true }), uses('oldu', 'oldm'), vid('oldf', { old: true }), uses('oldx', 'oldf')];
  const { s } = make(videos, { upriv: { private: true } }); const ids = (await s.hot()).map(x => x.id).sort(); assert.deepEqual(ids, ['fine', 'oldf']);
});
test('free songs are listed with their own name, invented ones are not; without the music check nothing else is listed', async () => {
  const v = [uses('one1', 'ov:1', { sound: { id: 'ov:1', url: 'https://x/1.mp3', by: 'Song · Artist (CC0)' } }), uses('two2', 'cv:wedding_dhol', { sound: { id: 'cv:wedding_dhol', url: 'https://x/w.m4a', by: 'Wedding Dhol' } }), uses('bad3', 'cv:nothing', { sound: { id: 'cv:nothing', url: 'https://x/n.m4a', by: 'N' } }), vid('mine')];
  const l = await make(v, {}, null).s.hot(); assert.deepEqual(l.map(x => x.id).sort(), ['cv:wedding_dhol', 'ov:1']); assert.equal(l.find(x => x.id === 'ov:1').by, 'Song · Artist (CC0)');
});
test('the database is asked once in three hours; after a mistake the last list stays', async () => {
  const { s, db, clock } = make([vid('aaaa')]); await Promise.all([s.hot(), s.hot()]); await s.hot(); assert.equal(db.reads(), 1);
  clock.t += HOT.every + 1; const c = db.collection; db.collection = () => { throw new Error('down'); }; assert.equal((await s.hot()).length, 1); db.collection = c; await s.hot(); assert.equal(db.reads(), 1); clock.t += HOT.wait + 1; await s.hot(); assert.equal(db.reads(), 2);
});
test('very long sounds are left out', () => { assert.deepEqual(count([vid('long', { duration: 240 }), vid('okay')], T).map(x => x.id), ['okay']); });

test('through the app: the list, a piece of a beat, the most used sounds, health', async () => {
  const { createApp } = await import('./app.js'); const { s } = make([vid('aaaa')]); const srv = createApp({ db: {}, auth: {}, env: {}, sounds: s }).listen(0); await new Promise(r => srv.once('listening', r));
  const u = `http://127.0.0.1:${srv.address().port}`;
  try {
    const l = await fetch(u + '/desi/list.json'); assert.equal(l.headers.get('access-control-allow-origin'), '*'); const j = await l.json(); assert.ok(j.items.length >= 12);
    const p = await fetch(`${u}/desi/${j.items[0].file}`, { headers: { range: 'bytes=100-299' } }); assert.equal(p.status, 206); assert.equal((await p.arrayBuffer()).byteLength, 200); assert.match(p.headers.get('content-type'), /audio\/(mp4|x-m4a)/);
    assert.deepEqual((await (await fetch(u + '/sounds/hot')).json()).items.map(x => x.id), ['aaaa']); assert.equal((await (await fetch(u + '/health')).json()).beats, j.items.length);
  } finally { srv.close(); }
});
