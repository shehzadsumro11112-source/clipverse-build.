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

function setup({ status = 200, body } = {}) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'songs-'));
  const calls = [];
  const doFetch = async (url, opts) => { calls.push(JSON.parse(opts.body)); return { ok: status < 400, status, text: async () => body ?? `data: ${JSON.stringify({ choices: [{ delta: { audio: { data: mp3.toString('base64') }, content: 'words' } }] })}\n` }; };
  const spawn = (cmd, args) => {
    const p = new EventEmitter(); p.stderr = new EventEmitter(); p.kill = () => {};
    setImmediate(() => { fs.writeFileSync(args[args.length - 1], 'm4a'); p.stderr.emit('data', '  Duration: 00:00:30.50, start: 0'); p.emit('close', 0); });
    return p;
  };
  const songs = createSongs({ env: { OPENROUTER_API_KEY: 'k', SONG_DAY_MAX: '3', SONG_USER_DAY: '2' }, dir, ffmpeg: '/bin/ffmpeg', doFetch, spawn });
  return { songs, calls, dir };
}
const wait = async (songs, uid, id) => { for (let i = 0; i < 100; i++) { const j = songs.job(uid, id); if (j.state === 'done' || j.state === 'error') return j; await new Promise(r => setTimeout(r, 10)); } };

test('songs: made, kept, safe for the music check, limits per user and per app', async () => {
  const { songs, calls } = setup();
  const { id, left } = songs.make('u1', { about: 'summer love', style: 'pop', vocals: true });
  assert.equal(left, 1);
  const j = await wait(songs, 'u1', id);
  assert.equal(j.state, 'done', j.error);
  assert.equal(j.song.id, 'ai:' + id); assert.equal(j.song.ms, 30500); assert.equal(j.song.lyrics, 'words');
  assert.match(j.song.url, /\/songs\/file\/[0-9a-f]{20}\.m4a$/);
  assert.equal(calls[0].model, 'google/lyria-3-clip-preview:free');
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
  assert.equal(calls[1].model, 'google/lyria-3-pro-preview:free');
});

test('songs: a failure gives the user their try back; a rate limit stops the day', async () => {
  const { songs } = setup({ status: 429, body: 'data: {"error":{"message":"Rate limit exceeded: free-models-per-day"}}\n' });
  const { id } = songs.make('u1', { about: 'rain' });
  const j = await wait(songs, 'u1', id);
  assert.equal(j.state, 'error'); assert.match(j.error, /used up/);
  assert.equal(songs.quota('u1').left, 0);
  assert.throws(() => songs.make('u1', { about: 'again' }), e => e.status === 429);
  assert.throws(() => createSongs({ env: {}, dir: fs.mkdtempSync(path.join(os.tmpdir(), 's-')), ffmpeg: 'x' }).make('u', { about: 'a' }), e => e.status === 503);
});
