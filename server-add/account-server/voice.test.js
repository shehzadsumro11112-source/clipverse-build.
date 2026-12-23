import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { EventEmitter } from 'node:events';
import express from 'express';
import { createVoice } from './voice.js';

function fakeSpawn(calls) {
  return (cmd, args) => {
    calls.push([cmd, ...args]);
    const p = new EventEmitter(); p.stdout = new EventEmitter(); p.stderr = new EventEmitter(); p.kill = () => {};
    setImmediate(() => {
      const last = args[args.length - 1];
      if (cmd.endsWith('python')) {
        const dir = args[2];
        fs.writeFileSync(path.join(dir, 'v.wav'), 'V'); fs.writeFileSync(path.join(dir, 'm.wav'), 'M');
        p.stdout.emit('data', JSON.stringify({ vocals: path.join(dir, 'v.wav'), music: path.join(dir, 'm.wav') }) + '\n');
      } else {
        const i = args.indexOf('-i');
        fs.writeFileSync(last, args[i + 1].endsWith('.wav') && !args[i + 1].endsWith('in.wav') ? 'OUT:' + fs.readFileSync(args[i + 1], 'utf8') + 'x'.repeat(2000) : 'wav');
      }
      p.emit('close', 0);
    });
    return p;
  };
}

test('voice: not ready -> no ops; ready -> job runs and only the owner gets the result', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'voice-'));
  const calls = [];
  const auth = { verifyIdToken: async t => { if (t === 'bad') throw new Error('x'); return { uid: t }; } };
  const voice = createVoice({ auth, dir, ffmpeg: '/bin/ffmpeg', spawn: fakeSpawn(calls) });
  const app = express(); voice.mount(app);
  const srv = app.listen(0); const base = `http://127.0.0.1:${srv.address().port}`;
  try {
    let h = await (await fetch(`${base}/ai/health`)).json();
    assert.deepEqual(h.ops, []);
    fs.writeFileSync(path.join(dir, 'ready'), `${process.execPath}\nmodel.onnx\n`);
    // ready file points at a real program; pretend it is python
    const py = path.join(dir, 'python'); fs.writeFileSync(py, ''); fs.writeFileSync(path.join(dir, 'ready'), `${py}\nmodel.onnx\n`);
    h = await (await fetch(`${base}/ai/health`)).json();
    assert.deepEqual(h.ops, ['vocals', 'novocals']);

    assert.equal((await fetch(`${base}/ai/jobs?op=vocals&ss=0&dur=5`, { method: 'POST', body: 'x' })).status, 401);
    const up = await fetch(`${base}/ai/jobs?op=novocals&ss=1&dur=5`, { method: 'POST', headers: { authorization: 'Bearer u1' }, body: Buffer.alloc(5000, 1) });
    const { id } = await up.json();
    assert.ok(id);
    let st;
    for (let i = 0; i < 50; i++) { st = await (await fetch(`${base}/ai/jobs/${id}`, { headers: { authorization: 'Bearer u1' } })).json(); if (st.state === 'done' || st.state === 'error') break; await new Promise(r => setTimeout(r, 20)); }
    assert.equal(st.state, 'done', JSON.stringify(st));
    assert.equal((await fetch(`${base}/ai/jobs/${id}`, { headers: { authorization: 'Bearer u2' } })).status, 404);
    const out = await (await fetch(`${base}/ai/jobs/${id}/result`, { headers: { authorization: 'Bearer u1' } })).text();
    assert.ok(out.startsWith('OUT:M'), 'novocals = the music part');
    assert.ok(calls.some(c => c.includes('-ss') && c.includes('1')));
  } finally { srv.close(); }
});
