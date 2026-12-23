// ClipVerse voice tools for the editor: "Voice only" (keep the voice, drop music / noise) and "Remove vocals" (karaoke).
// Same job API the app already uses for the AI server:
//   GET  /ai/health                          -> { ok, ops: ['vocals','novocals'] when ready, queue }
//   POST /ai/jobs?op=vocals|novocals&ss=&dur= (body: the file, Bearer Firebase token) -> { id }
//   GET  /ai/jobs/:id                        -> { state: queued|running|done|error, ahead, progress, error }
//   GET  /ai/jobs/:id/result                 -> the sound (.m4a)
// The split itself is voice/sep.py (MDX-Net model on the CPU), set up once by voice/setup-voice.sh.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawn as nodeSpawn } from 'node:child_process';

const MAX_BYTES = 400 * 1024 * 1024;
const MAX_SEC = 360;
// small servers (about 1 GB RAM): only shorter sounds, so a job never crowds out the app's own services
const totalMb = () => { try { return Math.round(Number(/MemTotal:\s+(\d+)/.exec(fs.readFileSync('/proc/meminfo', 'utf8'))[1]) / 1024); } catch { return 4096; } };
const KEEP_MS = 30 * 60_000;

export function createVoice({ auth, dir, ffmpeg = null, spawn = nodeSpawn, now = () => Date.now(), secPerSec = 1.2, maxSec = totalMb() < 2000 ? 120 : MAX_SEC }) {
  const work = path.join(dir, 'jobs');
  fs.mkdirSync(work, { recursive: true });
  const jobs = new Map();   // id -> job
  const line = [];          // waiting ids
  let running = null;

  const ready = () => {
    try {
      const [py, model] = fs.readFileSync(path.join(dir, 'ready'), 'utf8').split('\n');
      return py && model && fs.existsSync(py) ? { py, model } : null;
    } catch { return null; }
  };
  const ops = () => (ready() && ffmpeg ? ['vocals', 'novocals'] : []);

  const run = (cmd, args, env, ms, onErr = null) => new Promise((resolve, reject) => {
    const p = spawn(cmd, args, { env: { ...process.env, ...env } });
    let out = '', errText = '';
    p.stdout?.on('data', d => { out += d; if (out.length > 20000) out = out.slice(-20000); });
    p.stderr?.on('data', d => { if (onErr) onErr(String(d)); errText += d; if (errText.length > 4000) errText = errText.slice(-4000); });
    const t = setTimeout(() => p.kill('SIGKILL'), ms);
    p.on('error', e => { clearTimeout(t); reject(e); });
    p.on('close', code => { clearTimeout(t); code === 0 ? resolve(out) : reject(new Error(`${path.basename(cmd)} failed (${code}): ${errText.trim().split('\n').pop() || ''}`)); });
  });

  const clean = j => { fs.rm(j.dir, { recursive: true, force: true }, () => {}); jobs.delete(j.id); };
  setInterval(() => { for (const j of jobs.values()) if (j.endAt && now() - j.endAt > KEEP_MS) clean(j); }, 60_000).unref?.();

  async function process1(j) {
    const r = ready();
    if (!r) throw new Error('The voice tools are not set up on the server yet.');
    const env = { PATH: `${path.dirname(ffmpeg)}:${process.env.PATH || ''}` };
    const wav = path.join(j.dir, 'in.wav');
    await run(ffmpeg, ['-loglevel', 'error', '-y', '-ss', String(j.ss), '-t', String(j.dur), '-i', j.input, '-vn', '-ac', '2', '-ar', '44100', wav], {}, 5 * 60_000);
    fs.rm(j.input, { force: true }, () => {});
    j.startedAt = now();
    // the model prints "3/12" style steps: the first bar is the real work
    let firstDone = false;
    const onErr = t => {
      for (const m of t.matchAll(/(\d+)\/(\d+) \[/g)) {
        const n = +m[1], of = +m[2];
        if (firstDone || !of) continue;
        j.real = Math.min(92, Math.round(n / of * 92));
        if (n >= of) firstDone = true;
      }
    };
    const out = await run(r.py, [path.join(dir, 'sep.py'), wav, j.dir, r.model], env, 25 * 60_000, onErr);
    let res;
    try { res = JSON.parse(out.trim().split('\n').pop()); } catch { throw new Error('The voice tool gave no result.'); }
    const stem = j.op === 'vocals' ? res.vocals : res.music;
    if (!stem || !fs.existsSync(stem)) throw new Error('The voice tool gave no result.');
    const m4a = path.join(j.dir, 'out.m4a');
    await run(ffmpeg, ['-loglevel', 'error', '-y', '-i', stem, '-c:a', 'aac', '-b:a', '192k', m4a], {}, 5 * 60_000);
    for (const f of fs.readdirSync(j.dir)) if (f !== 'out.m4a') fs.rm(path.join(j.dir, f), { force: true, recursive: true }, () => {});
    j.result = m4a;
  }

  async function next() {
    if (running || !line.length) return;
    const j = jobs.get(line.shift());
    if (!j) return next();
    running = j; j.state = 'running';
    try { await process1(j); j.state = 'done'; }
    catch (e) { j.state = 'error'; j.error = e.message.slice(0, 200); console.error('[voice]', e.message); }
    finally { j.endAt = now(); running = null; setImmediate(next); }
  }

  async function uidOf(req) {
    const m = /^Bearer (.+)$/.exec(req.headers.authorization || '');
    if (!m) return null;
    try { return (await auth.verifyIdToken(m[1])).uid; } catch { return null; }
  }

  const err = (res, s, message) => res.status(s).json({ error: message, message });

  function mount(app) {
    app.get('/ai/health', (req, res) => res.json({ ok: true, ops: ops(), queue: line.length + (running ? 1 : 0) }));

    app.post('/ai/jobs', async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) return err(res, 401, 'Please log in again.');
      const op = String(req.query.op || '');
      if (!ops().includes(op)) return err(res, 400, 'This tool is not on this server.');
      const ss = Math.max(0, Number(req.query.ss) || 0), dur = Number(req.query.dur) || 0;
      if (!(dur > 0) || dur > maxSec + 1) return err(res, 400, maxSec < MAX_SEC ? `Voice tools work on up to ${Math.round(maxSec / 60)} minutes of sound. Cut it shorter first.` : 'The sound must be 6 minutes or shorter.');
      if ([...jobs.values()].some(j => j.uid === uid && (j.state === 'queued' || j.state === 'running'))) return err(res, 429, 'Your last voice job is still working. Wait for it first.');
      if (line.length >= (maxSec < MAX_SEC ? 3 : 6)) return err(res, 503, 'The voice tool is busy. Please try again in a few minutes.');
      if (Number(req.headers['content-length'] || 0) > MAX_BYTES) return err(res, 413, 'The file is too big.');
      const id = crypto.randomBytes(12).toString('hex');
      const jdir = path.join(work, id);
      fs.mkdirSync(jdir, { recursive: true });
      const input = path.join(jdir, 'input');
      let size = 0, tooBig = false;
      const ws = fs.createWriteStream(input);
      req.on('data', c => { size += c.length; if (size > MAX_BYTES && !tooBig) { tooBig = true; req.unpipe(ws); ws.destroy(); req.resume(); } });
      req.pipe(ws);
      const ok = await new Promise(resolve => { ws.on('finish', () => resolve(true)); ws.on('error', () => resolve(false)); ws.on('close', () => resolve(!tooBig)); req.on('aborted', () => resolve(false)); });
      if (!ok || tooBig || size < 1000) { fs.rm(jdir, { recursive: true, force: true }, () => {}); return err(res, tooBig ? 413 : 400, tooBig ? 'The file is too big.' : 'The upload did not finish.'); }
      const j = { id, uid, op, ss, dur, dir: jdir, input, state: 'queued', createdAt: now() };
      jobs.set(id, j); line.push(id);
      setImmediate(next);
      res.json({ id });
    });

    const own = async (req, res) => {
      const uid = await uidOf(req);
      if (!uid) { err(res, 401, 'Please log in again.'); return null; }
      const j = jobs.get(req.params.id);
      if (!j || j.uid !== uid) { err(res, 404, 'This job is gone. Please try again.'); return null; }
      return j;
    };
    app.get('/ai/jobs/:id', async (req, res) => {
      const j = await own(req, res); if (!j) return;
      const progress = j.state === 'running' && j.real != null ? j.real : j.state === 'running' && j.startedAt ? Math.min(95, Math.round((now() - j.startedAt) / (j.dur * secPerSec * 1000) * 100)) : j.state === 'done' ? 100 : 0;
      res.json({ state: j.state, ahead: Math.max(0, line.indexOf(j.id)) + (running && j.state === 'queued' ? 1 : 0), progress, error: j.error || '' });
    });
    app.get('/ai/jobs/:id/result', async (req, res) => {
      const j = await own(req, res); if (!j) return;
      if (j.state !== 'done' || !j.result) return err(res, 409, 'Not ready yet.');
      res.type('audio/mp4').sendFile(j.result);
    });
  }

  return { mount, ops, state: () => ({ ops: ops(), queue: line.length, running: !!running }) };
}
