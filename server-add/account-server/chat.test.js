import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createApp } from './app.js';
import { createChat } from './chat.js';

const NOW = 1_800_000_000_000; const at = t => ({ toMillis: () => t });
function setup(more = {}) {
  const data = {
    'chats/ali1_hina1': { u: ['ali1', 'hina1'], by: 'ali1', ok: ['ali1', 'hina1'], n: { ali1: 0, hina1: 2 }, wait: 1, last: { id: 'message000001', by: 'ali1', t: 'Salam!\nHow are you?', k: 't', at: at(NOW - 2000) } },
    'users/ali1': { name: 'Ali Khan' }, 'users/hina1': { name: 'Hina', following: [] }, 'users_private/hina1': { fcm: ['tokenA', 'tokenB'], blocked: [] }, ...more
  };
  const db = { collection: c => ({ doc: id => ({ get: async () => ({ exists: `${c}/${id}` in data, data: () => data[`${c}/${id}`] }) }) }) };
  const sent = []; const removed = []; let time = NOW;
  const auth = { verifyIdToken: async t => { if (!t.startsWith('is-')) throw new Error('no'); return { uid: t.slice(3) }; } };
  const chat = createChat({ db, auth, now: () => time, push: async m => { if (m.token === 'dead') throw Object.assign(new Error('x'), { code: 'messaging/registration-token-not-registered' }); sent.push(m); }, remove: async (uid, l) => { removed.push([uid, ...l]); } });
  return { data, chat, sent, removed, db, auth, later: x => { time += x; } };
}
const M = 'message000001';

test('the other person hears it, with the words, once', async () => {
  const s = setup(); assert.deepEqual(await s.chat.tell('ali1', 'ali1_hina1', M), { sent: 2 });
  assert.deepEqual(s.sent[0], { token: 'tokenA', title: 'Ali Khan', body: 'Salam! How are you?', data: { chat: 'ali1' }, tag: 'chat_ali1' });
  assert.equal((await s.chat.tell('ali1', 'ali1_hina1', M)).why, 'already'); assert.equal(s.sent.length, 2);
});
test('a video, and a long text', async () => {
  const s = setup(); const c = s.data['chats/ali1_hina1']; c.last.k = 'v'; c.last.t = ''; await s.chat.tell('ali1', 'ali1_hina1', M); assert.equal(s.sent[0].body, 'sent you a video 🎬');
  c.last = { id: 'message000002', by: 'ali1', t: 'x'.repeat(500), k: 't', at: at(NOW) }; await s.chat.tell('ali1', 'ali1_hina1', 'message000002'); assert.equal(s.sent.at(-1).body.length, 120);
});
test('a stranger: one time and without the words; a follower of mine is no stranger', async () => {
  const s = setup(); const c = s.data['chats/ali1_hina1']; c.ok = ['ali1']; await s.chat.tell('ali1', 'ali1_hina1', M); assert.equal(s.sent[0].body, 'wants to send you a message'); assert.ok(!JSON.stringify(s.sent).includes('Salam'));
  c.wait = 2; c.last = { ...c.last, id: 'message000002' }; assert.equal((await s.chat.tell('ali1', 'ali1_hina1', 'message000002')).why, 'waiting');
  s.data['users/hina1'].following = ['ali1']; await s.chat.tell('ali1', 'ali1_hina1', 'message000002'); assert.equal(s.sent.at(-1).body, 'Salam! How are you?');
});
test('no push: blocked, old, taken back, a wrong number, not my message, a third person', async () => {
  let s = setup({ 'users_private/hina1': { fcm: ['tokenA'], blocked: ['ali1'] } }); assert.equal((await s.chat.tell('ali1', 'ali1_hina1', M)).why, 'blocked');
  s = setup(); s.later(6 * 60_000); assert.equal((await s.chat.tell('ali1', 'ali1_hina1', M)).why, 'old');
  s = setup(); s.data['chats/ali1_hina1'].last.k = 'x'; assert.equal((await s.chat.tell('ali1', 'ali1_hina1', M)).why, 'old');
  s = setup(); assert.equal((await s.chat.tell('ali1', 'ali1_hina1', 'message000009')).why, 'old'); assert.equal((await s.chat.tell('hina1', 'ali1_hina1', M)).why, 'old');
  assert.equal((await s.chat.tell('sara1', 'ali1_hina1', M)).status, 403); assert.equal((await s.chat.tell('ali1', 'ali1_nobody', M)).status, 403); assert.equal(s.sent.length, 0);
  s = setup({ 'users_private/hina1': {} }); assert.equal((await s.chat.tell('ali1', 'ali1_hina1', M)).why, 'no devices');
});
test('phones that are gone are forgotten; not more than 30 in a minute', async () => {
  const s = setup({ 'users_private/hina1': { fcm: ['dead', 'tokenB'] } }); assert.deepEqual(await s.chat.tell('ali1', 'ali1_hina1', M), { sent: 1 }); assert.deepEqual(s.removed, [['hina1', 'dead']]);
  const c = s.data['chats/ali1_hina1']; let n = 1; for (let i = 0; i < 40; i++) { const id = 'message1000' + String(i).padStart(2, '0'); c.last = { ...c.last, id, at: at(NOW) }; n += (await s.chat.tell('ali1', 'ali1_hina1', id)).sent; }
  assert.equal(n, 30); s.later(61_000); c.last = { ...c.last, id: 'messageLater1', at: at(NOW + 61_000) }; assert.equal((await s.chat.tell('ali1', 'ali1_hina1', 'messageLater1')).sent, 1);
});
test('through the web address', async () => {
  const s = setup(); const server = http.createServer(createApp({ db: s.db, auth: s.auth, env: {}, chat: s.chat })); await new Promise(r => server.listen(0, '127.0.0.1', r)); const base = `http://127.0.0.1:${server.address().port}`;
  const post = (h, b) => fetch(base + '/chat/push', { method: 'POST', headers: { 'Content-Type': 'application/json', ...h }, body: JSON.stringify(b) }).then(async r => [r.status, await r.json()]);
  try {
    assert.equal((await post({}, { chat: 'ali1_hina1', msg: M }))[0], 401); assert.equal((await post({ Authorization: 'Bearer nobody' }, { chat: 'ali1_hina1', msg: M }))[0], 401);
    assert.equal((await post({ Authorization: 'Bearer is-ali1' }, { chat: '../x', msg: M }))[0], 400); assert.equal((await post({ Authorization: 'Bearer is-sara1' }, { chat: 'ali1_hina1', msg: M }))[0], 403);
    assert.deepEqual(await post({ Authorization: 'Bearer is-ali1' }, { chat: 'ali1_hina1', msg: M }), [200, { sent: 2 }]); assert.equal((await (await fetch(base + '/health')).json()).chat, true);
  } finally { server.close(); }
});
