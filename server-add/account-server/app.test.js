import crypto from 'node:crypto';
import test from 'node:test';
import assert from 'node:assert/strict';
import { createApp } from './app.js';

// in-memory Firestore + Auth
const store = new Map();
const db = { collection: () => ({ doc: id => ({
  get: async () => ({ exists: store.has(id), data: () => store.get(id) }),
  set: async d => { store.set(id, { ...d }); },
  update: async d => { store.set(id, { ...store.get(id), ...d }); },
}) }) };
const passwords = [];
const auth = {
  getUserByEmail: async e => { if (e !== 'fan@clipverse.test') throw new Error('none'); return { uid: 'fan1', displayName: 'Fan' }; },
  updateUser: async (uid, d) => { passwords.push([uid, d.password]); },
  revokeRefreshTokens: async () => {},
};

test('code by email, wrong codes count down, right code sets the password once; a failed email costs no try', async () => {
  const sent = [];
  let fail = false;
  const mailer = { sendMail: async m => { if (fail) throw new Error('smtp'); sent.push(m); } };
  const app = createApp({ db, auth, mailer, env: { CV_MAIL_USER: 'resend', CV_MAIL_PASS: 'p', CV_MAIL_FROM: 'no-reply@clipverse.click' } });
  const srv = app.listen(0);
  await new Promise(r => srv.once('listening', r));
  const url = `http://127.0.0.1:${srv.address().port}`;
  const post = (p, body) => fetch(url + p, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) })
    .then(async r => ({ status: r.status, body: await r.json() }));
  try {
    assert.deepEqual(await (await fetch(url + '/health')).json(), { ok: true, mail: true, from: '…@clipverse.click', copyright: { on: false }, stock: { on: false }, voice: [] });
    
    assert.deepEqual((await post('/password/send', { email: 'nobody@x.com' })).body, { ok: true, minutes: 10 });
    assert.equal(sent.length, 0);
    fail = true;
    assert.equal((await post('/password/send', { email: 'fan@clipverse.test' })).body.error, 'mail_failed');
    fail = false;
    assert.equal((await post('/password/send', { email: ' Fan@ClipVerse.test ' })).status, 200); // not blocked by the failed one
    const code = sent[0].text.match(/code: (\d{6})/)[1];
    assert.equal(sent[0].subject, 'Your ClipVerse password code');
    assert.deepEqual(sent[0].from, { name: 'ClipVerse', address: 'no-reply@clipverse.click' });
    assert.equal((await post('/password/send', { email: 'fan@clipverse.test' })).body.error, 'wait');
    const wrong = code === '000000' ? '111111' : '000000';
    assert.match((await post('/password/confirm', { email: 'fan@clipverse.test', code: wrong, password: 'secret123' })).body.message, /4 tries left/);
    assert.equal((await post('/password/confirm', { email: 'fan@clipverse.test', code, password: '12' })).body.error, 'weak_password');
    assert.deepEqual((await post('/password/confirm', { email: 'fan@clipverse.test', code, password: 'secret123' })).body, { ok: true });
    assert.deepEqual(passwords, [['fan1', 'secret123']]);
    assert.equal((await post('/password/confirm', { email: 'fan@clipverse.test', code, password: 'secret123' })).body.error, 'code_expired');
  } finally {
    srv.close();
  }
});

test('twenty wrong codes in the same moment: only five count', async () => {
  const app = createApp({ db, auth, mailer: { sendMail: async () => {} }, env: { CV_MAIL_USER: 'u', CV_MAIL_PASS: 'p' } });
  const email = 'guess@clipverse.test', k = crypto.createHash('sha256').update(email).digest('hex');
  await db.collection('cv_password_codes').doc(k).set({ hash: crypto.createHmac('sha256', 'p').update(`${email}:123456`).digest('hex'), expires: Date.now() + 60000, tries: 0, sends: [] });
  const srv = app.listen(0); await new Promise(r => srv.once('listening', r));
  const all = await Promise.all(Array.from({ length: 20 }, (_, i) => fetch(`http://127.0.0.1:${srv.address().port}/password/confirm`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ email, code: String(200000 + i), password: 'secret123' }) }).then(async r => ({ h: r.headers, e: (await r.json()).error }))));
  srv.close();
  assert.ok(all.filter(x => x.e === 'wrong_code').length <= 5, JSON.stringify(all.map(x => x.e)));
  assert.equal(all[0].h.get('x-content-type-options'), 'nosniff'); assert.equal(all[0].h.get('x-frame-options'), 'DENY');
});

test('without the Gmail settings it says so (the app then uses the old reset email)', async () => {
  const app = createApp({ db, auth, env: {} });
  const srv = app.listen(0);
  await new Promise(r => srv.once('listening', r));
  const r = await fetch(`http://127.0.0.1:${srv.address().port}/password/send`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{"email":"a@b.co"}' });
  assert.equal(r.status, 503);
  assert.equal((await r.json()).error, 'mail_not_set_up');
  srv.close();
});

test('legal pages are served', async () => {
  const app = createApp({ db: {}, auth: {}, env: {} });
  const srv = app.listen(0);
  await new Promise(r => srv.once('listening', r));
  const base = `http://127.0.0.1:${srv.address().port}`;
  try {
    for (const p of ['/privacy-policy', '/terms', '/child-safety', '/delete-account', '/']) {
      const r = await fetch(base + p);
      assert.equal(r.status, 200, p);
      assert.match(await r.text(), /ClipVerse/);
    }
    const r = await fetch(base + '/privacy', { redirect: 'manual' });
    assert.equal(r.headers.get('location'), '/privacy-policy');
  } finally {
    srv.close();
  }
});
