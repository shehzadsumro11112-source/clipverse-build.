import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { EventEmitter } from 'node:events';
import { createSongs, readAnswer, buildPrompt } from './songs.js';

const mp3 = Buffer.concat([Buffer.from('ID3'), Buffer.alloc(5000, 7)]);

test('readAnswer: streamed pieces, plain JSON, errors', () => {
  const b64 = mp3.toString('base64');
  const cut = [b64.slice(0, 400), b64.slice(400, 1200), b64.slice(1200)];
  const sse = cut.map((c, i) => `data: ${JSON.stringify({ choices: [{ delta: { audio: { data: c }, ...(i === 0 ? { content: 'La la love' } : {}) } }] })}`).join('\n\n') + '\n\ndata: [DONE]\n';
  const a = readAnswer(sse);
  assert.ok(a.audio.equals(mp3));
  assert.equal(a.text, 'La la love');
  // pieces that each have their own padding
  const own = [mp3.subarray(0, 1001), mp3.subarray(1001)].map(x => `data: ${JSON.stringify({ choices: [{ delta: { audio: { data: x.toString('base64') } } }] })}`).join('\n');
  assert.ok(readAnswer(own).audio.equals(mp3));
  const plain = JSON.stringify({ choices: [{ message: { content: [{ type: 'output_audio', data: b64 }] } }] });
  assert.ok(readAnswer(plain).audio.equals(mp3));
  const e = readAnswer('data: {"error":{"message":"Rate limit exceeded: free-models-per-day"}}\n');
  assert.equal(e.audio, null); assert.match(e.error, /free-models-per-day/);
});

test('buildPrompt: instrumental vs lyrics', () => {
  assert.match(buildPrompt({ about: 'rain', style: 'lofi', vocals: false }), /Instrumental only/);
  const p = buildPrompt({ about: 'my mother', style: 'ghazal', language: 'Urdu', vocals: true, lyrics: 'Maa teri yaad', length: 'full' });
  assert.match(p, /sung in Urdu/); assert.match(p, /Maa teri yaad/); assert.match(p, /2 minutes/);
});

const PAID = { SONG_MODEL_SHORT: 'google/lyria-3-clip-preview', SONG_MODEL_FULL: 'google/lyria-3-pro-preview' };
function setup({ status = 200, body, env = {}, now } = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'songs-'));
  const calls = [];
  const answer = { status, body };
  const doFetch = async (url, opts) => { calls.push(JSON.parse(opts.body)); return { ok: answer.status < 400, status: answer.status, text: async () => answer.body ?? `data: ${JSON.stringify({ choices: [{ delta: { audio: { data: mp3.toString('base64') }, content: 'words' } }] })}\n` }; };
  const spawn = (cmd, args) => {
    const p = new EventEmitter(); p.stderr = new EventEmitter(); p.kill = () => {};
    setImmediate(() => { fs.writeFileSync(args[args.length - 1], 'm4a'); p.stderr.emit('data', '  Duration: 00:00:30.50, start: 0'); p.emit('close', 0); });
    return p;
  };
  const e = { OPENROUTER_API_KEY: 'k', SONG_DAY_MAX: '3', SONG_USER_DAY: '2', ...PAID, ...env };
  return { songs: createSongs({ env: e, dir, ffmpeg: '/bin/ffmpeg', doFetch, spawn, ...(now ? { now } : {}) }), calls, dir, env: e, answer };
}
const wait = async (songs, uid, id) => { for (let i = 0; i < 100; i++) { const j = songs.job(uid, id); if (j.state === 'done' || j.state === 'error') return j; await new Promise(r => setTimeout(r, 10)); } };

test('songs: made, kept, safe for the music check, limits per user and per app', async () => {
  const { songs, calls } = setup();
  assert.equal(songs.on(), true);
  const { id, left } = songs.make('u1', { about: 'summer love', style: 'pop', vocals: true });
  assert.equal(left, 1);
  const j = await wait(songs, 'u1', id);
  assert.equal(j.state, 'done', j.error);
  assert.equal(j.song.id, 'ai:' + id); assert.equal(j.song.ms, 30500); assert.equal(j.song.lyrics, 'words');
  assert.match(j.song.url, /\/songs\/file\/[0-9a-f]{20}\.m4a$/);
  assert.equal(calls[0].model, 'google/lyria-3-clip-preview');
  assert.deepEqual(calls[0].modalities, ['text', 'audio']);
  assert.ok(songs.file(id));
  assert.equal(songs.isSafe('ai:' + id), true);
  assert.equal(songs.isSafe('ai:0000'), false);
  assert.equal(songs.job('u2', id), null, 'other users cannot see it');
  assert.equal(songs.keep('u2', id), false);
  assert.equal(songs.keep('u1', id), true);
  const b = songs.make('u1', { about: 'second', length: 'full' });
  await wait(songs, 'u1', b.id);
  assert.throws(() => songs.make('u1', { about: 'third' }), e => e.status === 429 && /2 songs today/.test(e.message));
  const c = songs.make('u2', { about: 'x' }); await wait(songs, 'u2', c.id);
  assert.throws(() => songs.make('u3', { about: 'y' }), e => e.status === 429 && /used up/.test(e.message));
  assert.equal(calls[1].model, 'google/lyria-3-pro-preview');
});

test('songs: off without a key or without a model name (the free models ended)', () => {
  const off = setup({ env: { SONG_MODEL_SHORT: '', SONG_MODEL_FULL: '' } }).songs;
  assert.equal(off.on(), false); assert.equal(off.state().on, false);
  assert.deepEqual([off.quota('u').on, off.quota('u').left], [false, 0]);
  assert.throws(() => off.make('u', { about: 'a' }), e => e.status === 503 && /not switched on/.test(e.message));
  assert.equal(setup({ env: { OPENROUTER_API_KEY: '' } }).songs.on(), false);
  const shortOnly = setup({ env: { SONG_MODEL_FULL: '' } }).songs;
  assert.equal(shortOnly.on(), true);
  assert.throws(() => shortOnly.make('u', { about: 'a', length: 'full' }), e => e.status === 503 && /30 seconds/.test(e.message));
});

test('songs: a model that ended switches the feature off until another one is set', async () => {
  const s = setup({ status: 404, env: { SONG_MODEL_SHORT: 'google/lyria-3-clip-preview:free' },
    body: '{"error":{"message":"This model is unavailable for free. The paid version is available now - use this slug instead: google/lyria-3-clip-preview"}}' });
  assert.equal(s.songs.on(), true);
  const j = await wait(s.songs, 'u1', s.songs.make('u1', { about: 'rain' }).id);
  assert.equal(j.state, 'error'); assert.match(j.error, /not switched on/);
  assert.equal(s.songs.on(), false);
  const again = createSongs({ env: s.env, dir: s.dir, ffmpeg: 'x' });
  assert.equal(again.on(), false, 'still off after a restart');
  assert.equal(createSongs({ env: { ...s.env, ...PAID }, dir: s.dir, ffmpeg: 'x' }).on(), true, 'on again with the paid name');
});

test('songs: no credit -> off for an hour; busy -> try again, the user keeps the try', async () => {
  let t = Date.UTC(2026, 11, 23, 10);
  const s = setup({ status: 402, body: '{"error":{"message":"Insufficient credits"}}', now: () => t });
  const j = await wait(s.songs, 'u1', s.songs.make('u1', { about: 'rain' }).id);
  assert.match(j.error, /not switched on/); assert.equal(s.songs.on(), false);
  t += 3601_000; assert.equal(s.songs.on(), true);
  s.answer.status = 429; s.answer.body = '{"error":{"message":"Rate limit exceeded"}}';
  const k = await wait(s.songs, 'u1', s.songs.make('u1', { about: 'rain' }).id);
  assert.match(k.error, /busy/); assert.equal(s.songs.on(), true);
  assert.equal(s.songs.quota('u1').left, 1, 'two failures: the user still has tries, the app-wide day count goes on');
});

test('songs: the free day limit pauses until tomorrow', async () => {
  const { songs } = setup({ status: 429, env: { SONG_MODEL_SHORT: 'x/y:free' }, body: 'data: {"error":{"message":"Rate limit exceeded: free-models-per-day"}}\n' });
  const j = await wait(songs, 'u1', songs.make('u1', { about: 'rain' }).id);
  assert.equal(j.state, 'error'); assert.match(j.error, /used up/);
  assert.equal(songs.quota('u1').left, 0);
  assert.throws(() => songs.make('u1', { about: 'again' }), e => e.status === 429);
});
