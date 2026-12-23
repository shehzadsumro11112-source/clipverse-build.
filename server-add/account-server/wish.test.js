import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createApp } from './app.js';
import { createWish, DESIGNS, playLink } from './wish.js';

const phone = { 'user-agent': 'Mozilla/5.0 (Linux; Android 14) Chrome/131 Mobile' };
const img = new URL('./public/wish', import.meta.url).pathname;

test('wish pages: preview tags, app link, Google Play with source, numbers without names', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'wish-'));
  const wish = createWish({ dir, img, env: { SHARE_BASE: 'https://v.clipverse.click' } });
  const app = createApp({ db: {}, auth: {}, mailer: null, env: {}, wish });
  const srv = app.listen(0); const base = `http://127.0.0.1:${srv.address().port}`;
  try {
    const html = await (await fetch(`${base}/w/neon`, { headers: phone })).text();
    assert.match(html, /og:image" content="https:\/\/v\.clipverse\.click\/w\/img\/neon-card\.jpg"/);
    assert.match(html, /intent:\/\/v\.clipverse\.click\/w\/neon#Intent;scheme=https;package=com\.clipverse\.app;S\.browser_fallback_url=https%3A%2F%2Fv\.clipverse\.click%2Fw%2Fgo%3Fd%3Dneon;end/);
    assert.match(html, /Happy New Year video with your friend's name/);
    assert.equal((await fetch(`${base}/w`, { headers: phone })).status, 200);
    const un = await fetch(`${base}/w/%3Cscript%3E`, { redirect: 'manual' }); assert.equal(un.status, 302); assert.equal(un.headers.get('location'), '/w');
    // every design of the app has its two pictures
    for (const d of DESIGNS) for (const n of [`${d.id}.jpg`, `${d.id}-card.jpg`]) { const r = await fetch(`${base}/w/img/${n}`); assert.equal(r.status, 200, n); assert.equal(r.headers.get('content-type'), 'image/jpeg'); await r.arrayBuffer(); }
    for (const n of ['../../server.js', 'nope.jpg', '..%2Fwish.js']) assert.equal((await fetch(`${base}/w/img/${encodeURIComponent(n)}`)).status, 404);
    const go = await fetch(`${base}/w/go?d=neon`, { redirect: 'manual', headers: phone });
    assert.equal(go.headers.get('location'), playLink('neon'));
    assert.match(decodeURIComponent(go.headers.get('location')), /referrer=utm_source=wish&utm_medium=video&utm_campaign=neon/);
    // WhatsApp's own look at the link is not a person
    await fetch(`${base}/w/neon`, { headers: { 'user-agent': 'WhatsApp/2.24 A' } });
    assert.equal((await fetch(`${base}/w/count?e=made&d=neon`, { method: 'POST' })).status, 204);
    assert.equal((await fetch(`${base}/w/count?e=made&d=__proto__`, { method: 'POST' })).status, 204);
    assert.equal((await fetch(`${base}/w/count?e=opened&d=neon`, { method: 'POST' })).status, 400);
    assert.equal((await fetch(`${base}/w/count?e=constructor`, { method: 'POST' })).status, 400);
    assert.deepEqual(wish.data.total, { opened: { neon: 1, all: 1 }, play: { neon: 1 }, made: { neon: 1, all: 1 } });
    const st = await (await fetch(`${base}/w/stats`)).text(); assert.match(st, /<b>2<\/b>Videos made/); assert.match(st, /Neon: 1/);
    wish.save();
    assert.equal(createWish({ dir, img }).data.total.made.neon, 1, 'numbers survive a restart');
  } finally { srv.close(); }
});
