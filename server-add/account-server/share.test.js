import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import express from 'express';
import { createShare, collectFingerprints } from './share.js';

let ffmpeg = null;
try { execFileSync('ffmpeg', ['-version']); ffmpeg = 'ffmpeg'; } catch { /* no ffmpeg here */ }

test('assetlinks: upload key + .env + the website list, no duplicates', async () => {
  const fp = 'AB'.repeat(32);
  const fps = await collectFingerprints({ env: { ASSETLINKS_SHA256: fp.toLowerCase() }, doFetch: async () => ({ json: async () => [
    { target: { package_name: 'com.clipverse.app', sha256_cert_fingerprints: ['11:'.repeat(31) + '11', fp.replace(/(..)(?!$)/g, '$1:')] } },
    { target: { package_name: 'other.app', sha256_cert_fingerprints: ['22:'.repeat(31) + '22'] } },
  ] }) });
  assert.ok(fps.some(f => f.startsWith('66:DE:63:57')));
  assert.ok(fps.includes('11:'.repeat(31) + '11'));
  assert.ok(!fps.some(f => f.startsWith('22:')));
  assert.equal(fps.filter(f => f.startsWith('AB:AB')).length, 1);
});

test('share page: preview tags, picture, app link', { skip: !ffmpeg && 'no ffmpeg' }, async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'share-'));
  const mp4 = path.join(dir, 'v.mp4');
  execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'testsrc=size=360x640:rate=10:duration=3', '-pix_fmt', 'yuv420p', mp4]);
  const docs = { 'videos/abc123': { url: mp4, title: 'My <b>trip</b>', user: 'ali', views: 1234, duration: 3, thumbAt: 1 }, 'videos/priv01': { url: mp4, title: 'Secret', uid: 'user02' }, 'users/user02': { private: true }, 'users/user01': { name: 'Ali', photo: 'https://x/p.jpg' } };
  const db = { collection: c => ({ doc: id => ({ get: async () => ({ exists: !!docs[`${c}/${id}`], data: () => docs[`${c}/${id}`] }) }) }) };
  const share = createShare({ db, dir, ffmpeg, env: { SHARE_BASE: 'https://v.clipverse.click' }, doFetch: async () => { throw new Error('offline'); }, sources: u => ({ images: [], videos: [u], times: [1] }) });
  const app = express(); share.mount(app);
  const srv = app.listen(0); const base = `http://127.0.0.1:${srv.address().port}`;
  try {
    const html = await (await fetch(`${base}/s/abc123`)).text();
    assert.match(html, /<meta property="og:image" content="https:\/\/v\.clipverse\.click\/t\/abc123\.jpg">/);
    assert.match(html, /og:title" content="My &lt;b&gt;trip&lt;\/b&gt;"/);
    assert.match(html, /@ali · 1,234 views/);
    assert.match(html, /intent:\/\/v\.clipverse\.click\/s\/abc123#Intent;scheme=https;package=com\.clipverse\.app/);
    const img = await fetch(`${base}/t/abc123.jpg`);
    assert.equal(img.status, 200);
    const buf = Buffer.from(await img.arrayBuffer());
    assert.equal(buf[0], 0xff); assert.equal(buf[1], 0xd8);
    const probe = execFileSync('ffprobe', ['-v', 'error', '-show_entries', 'stream=width,height', '-of', 'csv=p=0', path.join(dir, 'thumbs', 'abc123.jpg')]).toString().trim();
    assert.equal(probe, '1200,630');
    assert.equal((await fetch(`${base}/s/nope99`)).status, 404);
    const priv = await fetch(`${base}/s/priv01`);
    assert.equal(priv.status, 404); assert.ok(!(await priv.text()).includes('Secret'), 'private profile: nothing shown');
    assert.equal((await fetch(`${base}/t/priv01.jpg`)).status, 404);
    const u = await (await fetch(`${base}/u/user01/ali`)).text();
    assert.match(u, /og:image" content="https:\/\/x\/p\.jpg"/);
    const al = await (await fetch(`${base}/.well-known/assetlinks.json`)).json();
    assert.equal(al[0].target.package_name, 'com.clipverse.app');
  } finally { srv.close(); }
});
