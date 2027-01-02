import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createNews } from './news.js';
import { createScanner } from './copyright.js';

const NOW = 1_800_000_000_000; const HOUR = 3_600_000; const push = { app: 91 };
function setup(more = {}, dir = fs.mkdtempSync(path.join(os.tmpdir(), 'news-'))) {
  const data = {
    'users/hina1': { following: ['ali1'] }, 'users/omar1': { following: ['ali1', 'sara1'] }, 'users/zoya1': { following: ['sara1'] }, 'users/ali1': { following: ['ali1'] },
    'users_private/ali1': { blocked: [], fcm: ['own'] }, 'users_private/hina1': { fcm: ['h1', 'h2'], push }, 'users_private/omar1': { fcm: ['o1'], push: { app: 95, new: true } }, 'users_private/zoya1': { fcm: ['z1'], push }, ...more
  };
  const snap = (c, id) => ({ id, exists: `${c}/${id}` in data, data: () => data[`${c}/${id}`] });
  const db = {
    collection: c => ({
      doc: id => ({ c, id, get: async () => snap(c, id) }),
      where: (f, op, v) => { assert.deepEqual([c, f, op], ['users', 'following', 'array-contains']); return { select: () => ({ limit: n => ({ get: async () => ({ docs: Object.keys(data).filter(k => k.startsWith('users/') && (data[k].following || []).includes(v)).slice(0, n).map(k => ({ id: k.slice(6) })) }) }) }) }; }
    }),
    getAll: async (...refs) => refs.map(r => snap(r.c, r.id))
  };
  const sent = []; const removed = []; let time = NOW; const warm = [];
  const news = createNews({ db, dir, now: () => time, log: () => {}, warm: async id => { warm.push(id); }, remove: async (u, l) => { removed.push([u, l]); }, send: async l => ({ responses: l.map(m => { if (m.token.startsWith('dead')) return { success: false, error: { code: 'messaging/registration-token-not-registered' } }; sent.push(m); return { success: true }; }) }) });
  return { data, news, sent, removed, warm, dir, later: ms => { time += ms; }, v: (id, m = {}) => ({ id, uid: 'ali1', user: 'Ali Khan', title: '', caption: 'My cat\nat the window', createdMs: time - 60_000, ...m }), db };
}

test('the followers hear about it, once, on all their phones; the maker and others do not', async () => {
  const s = setup(); assert.deepEqual(await s.news.tell(s.v('vid1')), { sent: 3, people: 2 });
  assert.deepEqual(s.sent.map(m => m.token).sort(), ['h1', 'h2', 'o1']); const m = s.sent[0];
  assert.deepEqual(m.data, { kind: 'new', vid: 'vid1', by: 'ali1', title: '@Ali Khan posted a new video', body: 'My cat at the window' });
  assert.equal(m.notification, undefined, 'the phone makes the notification itself'); assert.equal(m.android.priority, 'high'); assert.deepEqual(s.warm, ['vid1']);
  assert.equal((await s.news.tell(s.v('vid1'))).why, 'already'); assert.equal(s.sent.length, 3);
});
test('a restart does not tell it again', async () => {
  const s = setup(); await s.news.tell(s.v('vid1')); const t = setup({}, s.dir); assert.equal((await t.news.tell(t.v('vid1'))).why, 'already');
});
test('switched off, blocked by one of the two, no phone, old', async () => {
  const s = setup({ 'users_private/hina1': { fcm: ['h1'], push: { app: 91, new: false } }, 'users_private/omar1': { fcm: ['o1'], push, blocked: ['ali1'] } });
  assert.equal((await s.news.tell(s.v('a'))).why, 'nobody to tell');
  const b = setup({ 'users_private/ali1': { blocked: ['hina1'] }, 'users_private/omar1': {} }); assert.equal((await b.news.tell(b.v('b'))).why, 'nobody to tell');
  assert.equal((await b.news.tell(b.v('c', { createdMs: NOW - 7 * HOUR }))).why, 'old'); assert.equal((await b.news.tell(b.v('d', { uid: 'nobody1' }))).why, 'no followers');
});
test('an app without the switch is not told', async () => {
  const s = setup({ 'users_private/hina1': { fcm: ['h1'] }, 'users_private/omar1': { fcm: ['o1'], push: { app: 90 } } }); assert.equal((await s.news.tell(s.v('a'))).why, 'nobody to tell');
});
test('nobody is told too often', async () => {
  const s = setup({ 'users_private/omar1': {} }); s.data['users/hina1'].following = ['ali1', 'p1', 'p2', 'p3', 'p4'];
  assert.equal((await s.news.tell(s.v('a'))).people, 1); s.later(HOUR); assert.equal((await s.news.tell(s.v('b'))).sent, 0, 'the same person an hour later');
  s.later(2.1 * HOUR); assert.equal((await s.news.tell(s.v('c'))).people, 1, 'after three hours');
  assert.equal((await s.news.tell(s.v('d', { uid: 'p1' }))).people, 1); assert.equal((await s.news.tell(s.v('e', { uid: 'p2' }))).people, 1);
  assert.equal((await s.news.tell(s.v('f', { uid: 'p3' }))).sent, 0, 'the fifth of a day'); s.later(25 * HOUR); assert.equal((await s.news.tell(s.v('g', { uid: 'p4' }))).people, 1, 'the next day');
});
test('phones that do not exist any more are forgotten; no name, no words', async () => {
  const s = setup({ 'users_private/hina1': { fcm: ['dead1', 'h2'], push }, 'users_private/omar1': { fcm: ['dead2'], push } });
  assert.deepEqual(await s.news.tell(s.v('a', { user: '', caption: ' ' })), { sent: 1, people: 1 }); assert.deepEqual(s.removed, [['hina1', ['dead1']], ['omar1', ['dead2']]]);
  assert.equal(s.sent[0].data.title, 'Somebody you follow posted a new video'); assert.equal(s.sent[0].data.body, 'Tap to watch it.');
});
test('the copyright check tells it for new videos that stay, never for hidden or old ones', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cr-')); const good = []; const moved = [];
  const list = [{ id: 'ok1', uid: 'a', createdMs: NOW + 1 }, { id: 'film1', uid: 'a', createdMs: NOW + 2 }]; const old = [{ id: 'old1', uid: 'a', createdMs: NOW - 9 }];
  const sc = createScanner({ dataDir: dir, now: () => NOW, log: () => {}, onGood: async v => { good.push(v.id); if (v.id === 'ok1') throw new Error('push is down'); }, check: async v => (v.id === 'film1' ? { copyrighted: true, confidence: 1, work: 'Some Film', kind: 'film', reason: 'x' } : { copyrighted: false, confidence: 1 }),
    store: { listNew: async (a, n) => list.filter(v => v.createdMs > a).slice(0, n), listOld: async c => (c ? [] : old), move: async id => { moved.push(id); return true; }, notify: async () => {} } });
  await sc.tick(); await sc.tick(); assert.deepEqual(good, ['ok1']); assert.deepEqual(moved, ['film1']); assert.equal(sc.state().newAfter, NOW + 2);
});
