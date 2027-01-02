import http from 'node:http';
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { openable, audioSources, frameSources, collectFrames, askGemini, createScanner, mustHide, QuotaError, BusyError } from './copyright.js';
import { createApp } from './app.js';

test('pictures come from the right place for every host', () => {
  const mux = frameSources('https://stream.mux.com/AbC123/highest.mp4', 20);
  assert.deepEqual(mux.images, [3, 10, 17].map(t => `https://image.mux.com/AbC123/thumbnail.jpg?time=${t}&width=480`));
  const bunny = frameSources('https://video.clipverse.click/0b4c1c2e-1111-2222-3333-444455556666/play_480p.mp4', 0);
  assert.equal(bunny.images[0], 'https://video.clipverse.click/0b4c1c2e-1111-2222-3333-444455556666/thumbnail.jpg');
  assert.equal(bunny.videos[0], 'https://video.clipverse.click/0b4c1c2e-1111-2222-3333-444455556666/play_240p.mp4');
  assert.deepEqual(bunny.times, [1, 4, 8]);
  const oracle = frameSources('https://clipverse.duckdns.org/uploads/videos/a.mp4', 10);
  assert.equal(oracle.videos[0], 'http://127.0.0.1:3000/uploads/videos/a.mp4');
});

test('frames: a file that fails is skipped, the next one is used', async () => {
  const img = Buffer.alloc(600, 1);
  const frames = await collectFrames({ url: 'https://video.clipverse.click/0b4c1c2e-1111-2222-3333-444455556666/play_480p.mp4', duration: 0 }, {
    fetchImg: async () => img,
    grab: async (u) => (u.includes('240p') ? null : img),
  });
  assert.equal(frames.length, 4); // thumbnail + 3 frames of the 360p file
});

test('Gemini answer is read; 429 means "wait"', async () => {
  const ok = async () => ({ ok: true, status: 200, json: async () => ({ candidates: [{ content: { parts: [{ text: '{"copyrighted":true,"confidence":0.93,"kind":"film_tv","work":"Sholay","own_part":false,"reason":"A scene from a Bollywood film."}' }] } }] }) });
  const a = await askGemini([Buffer.alloc(600)], { title: 'x' }, { GEMINI_API_KEY: 'k' }, ok);
  assert.deepEqual(a, { copyrighted: true, confidence: 0.93, kind: 'film_tv', work: 'Sholay', ownPart: false, reason: 'A scene from a Bollywood film.', model: 'gemini-flash-lite-latest' });
  await assert.rejects(askGemini([Buffer.alloc(600)], {}, { GEMINI_API_KEY: 'k' }, async () => ({ ok: false, status: 429, json: async () => ({}) })), e => e instanceof QuotaError && !(e instanceof BusyError));
  // first model busy, second one answers
  const asked = [];
  const mixed = async (url) => { asked.push(url.match(/models\/([^:]+)/)[1]); return asked.length === 1 ? { ok: false, status: 503, json: async () => ({}) } : ok(); };
  const b = await askGemini([Buffer.alloc(600)], {}, { GEMINI_API_KEY: 'k' }, mixed);
  assert.deepEqual(asked, ['gemini-flash-lite-latest', 'gemini-3.1-flash-lite']);
  assert.equal(b.model, 'gemini-3.1-flash-lite');
  await assert.rejects(askGemini([Buffer.alloc(600)], {}, { GEMINI_API_KEY: 'k' }, async () => ({ ok: false, status: 503, json: async () => ({}) })), BusyError);
});

function fakeStore(videos) {
  const moved = [], notes = [];
  return {
    moved, notes, videos,
    async listNew(after, limit) { return videos.filter(v => v.createdMs > after).sort((a, b) => a.createdMs - b.createdMs).slice(0, limit); },
    async listOld(cursor, before, limit) {
      return videos.filter(v => v.createdMs <= before && (!cursor || v.createdMs > cursor.ms || (v.createdMs === cursor.ms && v.id > cursor.id)))
        .sort((a, b) => a.createdMs - b.createdMs || a.id.localeCompare(b.id)).slice(0, limit);
    },
    async move(id, to, extra) { const i = videos.findIndex(v => v.id === id); if (i < 0) return false; moved.push([id, to, extra.cr.kind]); videos.splice(i, 1); return true; },
    async notify(to, type, vid) { notes.push([to, type, vid]); },
  };
}

test('old copyright videos are removed, new ones hidden + notified, originals left alone, quota pauses', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cr-'));
  let t = 1000;
  const store = fakeStore([
    { id: 'o1', uid: 'a', createdMs: 100, title: 'film clip' },
    { id: 'o2', uid: 'b', createdMs: 200, title: 'my vlog' },
    { id: 'o3', uid: 'c', createdMs: 300, title: 'tiktok reupload' },
  ]);
  const verdict = { 'film clip': [true, 0.9, 'film_tv'], 'tiktok reupload': [true, 0.95, 'other_app'], 'new movie': [true, 0.95, 'film_tv'], 'unsure': [true, 0.5, 'film_tv'] };
  let quota = false;
  let busy = false;
  const check = async v => {
    if (busy) throw new BusyError('busy');
    if (quota) throw new QuotaError('Gemini 429');
    const x = verdict[v.title];
    return x ? { copyrighted: x[0], confidence: x[1], kind: x[2], work: 'Some Film', reason: 'r' } : { copyrighted: false, confidence: 0.1, kind: 'none', reason: '' };
  };
  const sc = createScanner({ store, dataDir: dir, check, now: () => t, env: { CR_PER_MINUTE: '2' }, log: () => {} });
  await sc.tick(); // o1 removed, o2 ok
  await sc.tick(); // o3: only the watermark of another app, stays
  store.videos.push({ id: 'n1', uid: 'd', createdMs: 2000, title: 'new movie' }, { id: 'n2', uid: 'e', createdMs: 2100, title: 'unsure' });
  t = 3000;
  const st = await sc.tick();
  assert.deepEqual(store.moved, [['o1', 'videos_removed', 'film_tv'], ['n1', 'videos_hidden', 'film_tv']]);
  assert.deepEqual(store.notes, [['a', 'copyright_removed', 'o1'], ['d', 'copyright', 'n1']]);
  assert.equal(store.videos.some(v => v.id === 'n2'), true); // 0.5 sure: left alone
  assert.equal(st.checked, 5);
  // quota: pause 15 minutes, nothing lost
  store.videos.push({ id: 'n3', uid: 'f', createdMs: 4000, title: 'new movie' });
  quota = true; t = 5000;
  await sc.tick();
  assert.equal(sc.state().pauseUntil, 5000 + 15 * 60_000);
  quota = false; t = 5000 + 16 * 60_000;
  await sc.tick();
  assert.deepEqual(store.moved.at(-1), ['n3', 'videos_hidden', 'film_tv']);
  // all models busy: only 2 minutes
  store.videos.push({ id: 'n4', uid: 'g', createdMs: 6000, title: 'my vlog' });
  busy = true; t += 1000;
  await sc.tick();
  assert.equal(sc.state().pauseUntil, t + 2 * 60_000);
  busy = false;
  // restart keeps the place
  const again = createScanner({ store, dataDir: dir, check, now: () => t, log: () => {} });
  assert.equal(again.state().hidden, 2);
  assert.equal(again.state().removed, 1);
});

test('/videos/hidden: only the logged-in uploader gets their hidden videos', async () => {
  const docs = [
    { id: 'h1', data: () => ({ uid: 'me', url: 'u1', title: 'T', createdAt: 5, cr: { reason: 'A film scene.' } }) },
  ];
  const db = { collection: name => ({ where: (f, op, val) => ({ limit: () => ({ get: async () => ({ docs: name === 'videos_hidden' && val === 'me' ? docs : [] }) }) }) }) };
  const auth = { verifyIdToken: async t => { if (t !== 'good') throw new Error('bad'); return { uid: 'me' }; } };
  const app = createApp({ db, auth, env: {} });
  const srv = app.listen(0);
  await new Promise(r => srv.once('listening', r));
  const url = `http://127.0.0.1:${srv.address().port}/videos/hidden`;
  try {
    assert.equal((await fetch(url)).status, 401);
    assert.equal((await fetch(url, { headers: { authorization: 'Bearer bad' } })).status, 401);
    const j = await (await fetch(url, { headers: { authorization: 'Bearer good' } })).json();
    assert.equal(j.videos.length, 1);
    assert.equal(j.videos[0].reason, 'A film scene.');
  } finally {
    srv.close();
  }
});

import { createMusicScanner, grabAudio, askGeminiMusic } from './copyright.js';
import { execFileSync } from 'node:child_process';

test('sound is cut from a video; a video without sound gives nothing', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'au-'));
  const bin = (await import('ffmpeg-static')).default;
  const withSound = path.join(dir, 's.mp4'), silent = path.join(dir, 'n.mp4');
  execFileSync(bin, ['-v', 'error', '-f', 'lavfi', '-i', 'testsrc=duration=8:size=160x120:rate=10', '-f', 'lavfi', '-i', 'sine=frequency=440:duration=8', '-shortest', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', withSound]);
  execFileSync(bin, ['-v', 'error', '-f', 'lavfi', '-i', 'testsrc=duration=8:size=160x120:rate=10', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', silent]);
  const srv = http.createServer((q, r) => r.end(fs.readFileSync(path.join(dir, path.basename(q.url))))); await new Promise(r => srv.listen(0, '127.0.0.1', r)); srv.unref(); const at = `http://127.0.0.1:${srv.address().port}/`;
  const a = await grabAudio(at + 's.mp4', 0, 6);
  assert.ok(a && a.length > 4000);
  assert.equal(await grabAudio(at + 'n.mp4', 0, 6), null);
  assert.equal(await grabAudio(withSound, 0, 6), null, 'a file of this computer is never opened');
  srv.close();
});

test('only plain copies that the check can name are hidden', () => {
  const film = { copyrighted: true, confidence: 0.95, kind: 'film_tv', work: 'Sholay' };
  assert.equal(mustHide(film), true);
  for (const x of [{ confidence: 0.85 }, { kind: 'other_app' }, { ownPart: true }, { work: '' }, { copyrighted: false }]) assert.equal(mustHide({ ...film, ...x }), false, JSON.stringify(x));
  assert.equal(mustHide(null), false); assert.equal(mustHide({ skipped: 'error' }), false);
});

test('music answer is read', async () => {
  const ok = async () => ({ ok: true, status: 200, json: async () => ({ candidates: [{ content: { parts: [{ text: '{"music_copyrighted":true,"confidence":0.9,"song":"Song - Singer","reason":"A released film song plays."}' }] } }] }) });
  const r = await askGeminiMusic(Buffer.alloc(5000), {}, { GEMINI_API_KEY: 'k' }, ok);
  assert.deepEqual(r, { music: true, confidence: 0.9, song: 'Song - Singer', main: true, reason: 'A released film song plays.', model: 'gemini-flash-lite-latest' });
});

test('music scanner mutes copyrighted songs only, skips restored ones, tells the uploader', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'mu-'));
  const muted = [], notes = [];
  const videos = [
    { id: 'a', uid: 'u1', createdMs: 10, title: 'song' },
    { id: 'b', uid: 'u2', createdMs: 20, title: 'talk' },
    { id: 'c', uid: 'u3', createdMs: 30, title: 'song', crMusicOk: true },
    { id: 'd', uid: 'u4', createdMs: 40, title: 'weak' },
  ];
  const store = {
    async listNew(after, limit) { return videos.filter(v => v.createdMs > after).slice(0, limit); },
    async listOld(cursor, before, limit) { return videos.filter(v => v.createdMs <= before && (!cursor || v.createdMs > cursor.ms)).slice(0, limit); },
    async mute(id, info) { muted.push([id, info.song]); return true; },
    async notify(to, type, vid) { notes.push([to, type, vid]); },
  };
  videos.push({ id: 'e', uid: 'u5', createdMs: 50, title: 'noname' });
  const check = async v => ({ song: { music: true, confidence: 0.97, song: 'X - Y', reason: 'r' }, talk: { music: false, confidence: 0.1 }, weak: { music: true, confidence: 0.99, song: 'Z', main: false }, noname: { music: true, confidence: 0.95, song: '', reason: 'studio song' } })[v.title];
  const sc = createMusicScanner({ store, dataDir: dir, check, now: () => 1000, env: { MU_PER_MINUTE: '2' }, log: () => {} });
  await sc.tick(); await sc.tick(); await sc.tick(); await sc.tick();
  assert.deepEqual(muted, [['a', 'X - Y']]); // 'noname' (no song name) and 'weak' (only in the background) stay
  assert.deepEqual(notes, [['u1', 'music_muted', 'a']]);
  assert.equal(sc.state().oldDone, true);
});

test('only ordinary links of the internet are opened', () => {
  for (const u of ['file:///home/opc/clipverse-account/.env', '/etc/passwd', 'http://169.254.169.254/opc/v2/instance/', 'https://127.0.0.1/a.mp4', 'https://localhost/a', 'https://x.127.0.0.1.nip.io/a', 'concat:/etc/passwd|a', 'https://a.com:3200/x', 'javascript:1', '', null]) {
    assert.equal(openable(u), false, String(u)); assert.deepEqual(frameSources(u, 5).videos, [], String(u)); assert.deepEqual(audioSources(u), [], String(u));
  }
  assert.equal(openable('https://pub-e1f1.r2.dev/videos/a/1-b.mp4'), true); assert.deepEqual(frameSources('https://cdn.example.com/a.mp4', 5).videos, ['https://cdn.example.com/a.mp4']);
});
