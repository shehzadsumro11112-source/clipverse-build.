"""ClipVerse's own small music studio: real recorded instruments (all CC0) + a synthesised sitar / tanpura / bass. Everything is played from notes written by us."""
import json, math, os, subprocess, zlib
import numpy as np, soundfile as sf
from scipy.signal import butter, sosfilt, sosfiltfilt, fftconvolve, iirpeak, tf2sos
B = '/home/claude/song'; SR = 48000; LIB = B + '/lib'; IDX = json.load(open(LIB + '/index.json'))
_c = {}
def smp(inst, f):
    k = (inst, f)
    if k not in _c: _c[k] = sf.read(f'{LIB}/{inst}/{f}', dtype='float32', always_2d=True)[0]
    return _c[k]
def hz(m): return 440 * 2 ** ((m - 69) / 12)
def cubic(x, pos):
    """x (n,2) read at the positions pos"""
    n = len(x); ok = pos < n - 3; p = np.where(ok, pos, 1.0); i = p.astype(np.int64); f = (p - i).astype('float32')[:, None]
    i = np.clip(i, 1, n - 3); a, b, c, d = x[i - 1], x[i], x[i + 1], x[i + 2]
    y = b + .5 * f * (c - a + f * (2 * a - 5 * b + 4 * c - d + f * (3 * (b - c) + d - a)))
    return y * ok[:, None]
def curve(pts, n):
    t = np.array([p[0] for p in pts]) * SR; v = np.array([p[1] for p in pts]); return np.interp(np.arange(n), t, v)
def smooth(pts, n):
    """like curve, with soft bends (no corners)"""
    y = curve(pts, n); k = int(.018 * SR); w = np.hanning(2 * k + 1); w /= w.sum(); return np.convolve(np.pad(y, k, mode='edge'), w, 'valid')
class R:
    def __init__(s, seed): s.r = np.random.default_rng(seed)
    def g(s, a, b=0.0): return b + a * float(np.clip(s.r.standard_normal(), -2.2, 2.2))
    def u(s, a, b): return float(s.r.uniform(a, b))
    def pick(s, l): return l[int(s.r.integers(len(l)))]
def play(inst, m, dur, bend=None, vib=(0, 5.4, .25), att=.004, rel=.09, skip=0.0, dec=None, lp=None):
    """one note of a recorded instrument. bend: [(s, semitones)...], vib: (semitones, Hz, starts after s), dec: extra fading (s to -60 dB)"""
    L = IDX[inst]; o = min(L, key=lambda o: abs(o['n'] - m) + (.01 if o['n'] > m else 0)); x = smp(inst, o['f'])
    n = int((dur + rel) * SR); r0 = 2 ** ((m - o['n'] - o['c'] / 100) / 12); p = np.zeros(n)
    if bend: p += smooth(bend, n)
    if vib[0]:
        t = np.arange(n) / SR; p += vib[0] * np.clip((t - vib[2]) / .35, 0, 1) * np.sin(2 * np.pi * vib[1] * t)
    pos = skip * SR + np.cumsum(r0 * 2 ** (p / 12)) - r0; y = cubic(x, pos)
    e = np.ones(n); a = max(1, int(att * SR)); e[:a] = np.sin(np.linspace(0, np.pi / 2, a)) ** 2; q = int(rel * SR); e[-q:] *= np.cos(np.linspace(0, np.pi / 2, q)) ** 2
    if dec: e *= 10 ** (-3 * np.arange(n) / SR / dec)
    y = y * e[:, None].astype('float32')
    return flt(y, lp=lp) if lp else y
def flt(x, hp=None, lp=None, o=2):
    y = x
    if hp: y = sosfilt(butter(o, hp, 'hp', fs=SR, output='sos'), y, axis=0)
    if lp: y = sosfilt(butter(o, lp, 'lp', fs=SR, output='sos'), y, axis=0)
    return y.astype('float32')
def peq(x, f, db, q=.9):
    A = 10 ** (db / 40); w = 2 * np.pi * f / SR; al = np.sin(w) / (2 * q); c = np.cos(w)
    b = np.array([1 + al * A, -2 * c, 1 - al * A]); a = np.array([1 + al / A, -2 * c, 1 - al / A]); return sosfilt(tf2sos(b / a[0], a / a[0]), x, axis=0).astype('float32')
def shelf(x, f, db, high=True):
    A = 10 ** (db / 40); w = 2 * np.pi * f / SR; c = np.cos(w); al = np.sin(w) / 2 * math.sqrt(2); k = 2 * math.sqrt(A) * al; s = 1 if high else -1
    b = [A * ((A + 1) + s * (A - 1) * c + k), -2 * s * A * ((A - 1) + s * (A + 1) * c), A * ((A + 1) + s * (A - 1) * c - k)]
    a = [(A + 1) - s * (A - 1) * c + k, 2 * s * ((A - 1) - s * (A + 1) * c), (A + 1) - s * (A - 1) * c - k]
    return sosfilt(tf2sos(np.array(b) / a[0], np.array(a) / a[0]), x, axis=0).astype('float32')
def sat(x, d): return (np.tanh(x * d) / np.tanh(d)).astype('float32')
def mono(y): return np.repeat(y.astype('float32')[:, None], 2, 1)
# ---------------------------------------------------------------- synthesised strings and basses
def sitar(m, dur, bend=None, vel=1.0, bright=1.0, buzz=1.0, rel=.12, ring=2.6, seed=0):
    """a string over a flat bridge: the strong overtones wander down while the note rings (jawari)"""
    n = int((dur + rel) * SR); t = np.arange(n) / SR; p = m + (smooth(bend, n) if bend else 0) + 0 * t; f = hz(p); ph = 2 * np.pi * np.cumsum(f) / SR
    f0 = float(np.mean(f[:200])); K = int(min(46, 15000 / f0)); y = np.zeros(n); rg = np.random.default_rng(seed)
    sweep = 5 + 24 * np.exp(-t / .16) + 5 * np.exp(-t / .9)
    for k in range(1, K + 1):
        a = 1 / k ** 1.05 * (1 + .25 * rg.standard_normal()) * abs(np.sin(np.pi * k * .11)) ** .35
        d = np.exp(-t * (1.0 / ring + .055 * k ** 1.12)); w = 1 + 6.5 * buzz * np.exp(-((k - sweep) / (3.2 + .12 * sweep)) ** 2)
        y += a * d * w * bright ** (k / 8) * np.sin(k * ph + rg.uniform(0, 6.28))
    y *= 1 - np.exp(-t / .0012); c = int(.012 * SR); nz = rg.standard_normal(c) * np.exp(-np.arange(c) / (.0028 * SR)); y[:c] += flt(nz, hp=1500, lp=7000) * 3.0 * vel
    q = int(rel * SR); y[-q:] *= np.cos(np.linspace(0, np.pi / 2, q)) ** 2; y /= 9
    s = mono(y); s[:, 1] = np.roll(y, 9); return s * vel
def taraf(x, sa, scale, amt=.09):
    """the strings under the frets answer softly"""
    n = int(2.6 * SR); t = np.arange(n) / SR; h = np.zeros((n, 2)); rg = np.random.default_rng(3)
    for o in (0, 12):
        for s in scale:
            for k, a in ((1, 1), (2, .6), (3, .45), (4, .3), (5, .22)):
                f = hz(sa + o + s) * k * 2 ** (rg.uniform(-3, 3) / 1200)
                for c in (0, 1): h[:, c] += a * np.sin(2 * np.pi * f * t + rg.uniform(0, 6.28)) * np.exp(-t * (1.6 + .5 * k)) * rg.uniform(.6, 1)
    h /= np.sqrt((h ** 2).sum(0)).max(); w = np.stack([fftconvolve(x[:, c], h[:, c])[:len(x)] for c in (0, 1)], 1); return (x + amt * w * (np.abs(x).max() / (np.abs(w).max() + 1e-9)) * 3).astype('float32')
def bass(m, dur, vel=1.0, kind='sub', slide=None, rel=.06):
    n = int((dur + rel) * SR); t = np.arange(n) / SR; b = smooth(slide, n) if slide else 0 * t
    if kind == '808': b = b + 7 * np.exp(-t / .022); f = hz(m + b); ph = 2 * np.pi * np.cumsum(f) / SR; y = np.tanh(2.1 * np.sin(ph)) * np.exp(-t / max(.35, dur * .8))
    elif kind == 'pluck': f = hz(m + b); ph = 2 * np.pi * np.cumsum(f) / SR; y = sum(np.sin(k * ph) / k ** 1.3 * np.exp(-t * (2.2 + 1.6 * k)) for k in range(1, 9))
    else: f = hz(m + b); ph = 2 * np.pi * np.cumsum(f) / SR; y = np.sin(ph) + .35 * np.sin(2 * ph) + .12 * np.sin(3 * ph); y = np.tanh(1.2 * y) * (.75 + .25 * np.exp(-t / .25))
    a = int(.004 * SR); y[:a] *= np.linspace(0, 1, a); q = int(rel * SR); y[-q:] *= np.linspace(1, 0, q); return mono(y * vel * .6)
def epiano(m, dur, vel=.7, rel=.25):
    n = int((dur + rel) * SR); t = np.arange(n) / SR; f = hz(m); y = np.sin(2 * np.pi * f * t + 1.5 * vel * np.exp(-t / .5) * np.sin(2 * np.pi * f * t)) * np.exp(-t / 1.7) + .16 * np.sin(2 * np.pi * f * 14 * t) * np.exp(-t / .05) * vel
    a = int(.003 * SR); y[:a] *= np.linspace(0, 1, a); q = int(rel * SR); y[-q:] *= np.linspace(1, 0, q); s = mono(y * vel * .4); tr = .16 * np.sin(2 * np.pi * 4.6 * t); s[:, 0] *= 1 + tr; s[:, 1] *= 1 - tr; return s
def pad(ms, dur, lp=1700, att=.7, rel=1.2, vel=1.0, seed=1):
    n = int((dur + rel) * SR); t = np.arange(n) / SR; rg = np.random.default_rng(seed); y = np.zeros((n, 2))
    for m in ms:
        for d in (-9, -3, 4, 10):
            f = hz(m + d / 100); ph = (f * t + rg.uniform()) % 1; w = 2 * ph - 1; c = rg.uniform(.25, .75); y[:, 0] += w * c; y[:, 1] += w * (1 - c)
    y = flt(flt(y, lp=lp), lp=lp * 1.5); e = np.clip(t / att, 0, 1) ** 1.3 * np.clip((dur + rel - t) / rel, 0, 1) ** 1.5; return (y * e[:, None] * vel * .11 / math.sqrt(len(ms))).astype('float32')
# ---------------------------------------------------------------- rooms
_ir = {}
def ir(sec, bright=6500, pre=.012, seed=11):
    k = (sec, bright, pre)
    if k not in _ir:
        n = int(sec * 1.25 * SR); rg = np.random.default_rng(seed); h = rg.standard_normal((n, 2)); t = np.arange(n) / SR; out = np.zeros((n, 2))
        for lo, hi, d in ((150, 700, 1.1), (700, 2600, 1.0), (2600, bright, .62)): out += sosfilt(butter(2, [lo, min(hi, 20000)], 'bp', fs=SR, output='sos'), h, axis=0) * np.exp(-6.9 * t / (sec * d))[:, None]
        for i in range(9): a = int(rg.uniform(.006, .05) * SR); out[a, i % 2] += rg.uniform(1.5, 4) * (-1) ** i
        out *= np.clip(t / .008, 0, 1)[:, None]; out /= np.sqrt((out ** 2).sum(0)); _ir[k] = np.concatenate([np.zeros((int(pre * SR), 2)), out]).astype('float32')
    return _ir[k]
class Song:
    def __init__(s, bpm, beats, sa=62, seed=1, tail=2.0):
        s.b = 60 / bpm; s.n = int((beats * s.b + tail) * SR); s.len = beats * s.b; s.bus = {}; s.sa = sa; s.r = R(seed); s.fx = {}
    def at(s, bus, x, t, g=1.0, pan=0.0):
        """x at the time t (s); pan -1..1"""
        b = s.bus.setdefault(bus, np.zeros((s.n, 2), 'float32')); i = int(round(t * SR))
        if i < 0: x = x[-i:]; i = 0
        m = min(len(x), s.n - i)
        if m <= 0: return
        a = (pan + 1) * np.pi / 4; b[i:i + m, 0] += x[:m, 0] * g * math.cos(a) * 1.414; b[i:i + m, 1] += x[:m, 1] * g * math.sin(a) * 1.414
    def beat(s, bus, x, beat, g=1.0, pan=0.0, loose=.004): s.at(bus, x, max(0, beat * s.b + s.r.g(loose)), g, pan)
    def mix(s, lv, out, lufs=-13.0, glue=True):
        """lv: bus -> {g dB, room, hall, width, hp, eq:[(f,db,q)], duck: bus, comp}; writes out.wav"""
        dry = np.zeros((s.n, 2), 'float32'); sr = np.zeros((s.n, 2), 'float32'); sh = np.zeros((s.n, 2), 'float32')
        for k, x in s.bus.items():
            c = lv.get(k, {}); x = x.copy()
            if c.get('hp'): x = flt(x, hp=c['hp'])
            if c.get('lp'): x = flt(x, lp=c['lp'])
            for f, d, q in c.get('eq', []): x = peq(x, f, d, q)
            if c.get('air'): x = shelf(x, 7000, c['air'])
            if c.get('comp'): x = comp(x, *c['comp'])
            if c.get('drive'): x = sat(x / (np.abs(x).max() + 1e-9), c['drive']) * .8
            rms = np.sqrt((x ** 2).mean() * s.n / max(1, (np.abs(x).max(1) > 1e-3).sum())) + 1e-9
            x = x * (10 ** ((c.get('g', -18)) / 20) / rms)
            if c.get('duck'):
                e = np.abs(s.bus[c['duck']]).max(1); e = sosfiltfilt(butter(1, 9, 'lp', fs=SR, output='sos'), e); e = np.clip(e / (e.max() + 1e-9), 0, 1); x = x * (1 - c.get('duckby', .55) * e)[:, None]
            if 'width' in c: mi, si = x.mean(1), (x[:, 0] - x[:, 1]) / 2 * c['width']; x = np.stack([mi + si, mi - si], 1).astype('float32')
            dry += x; sr += x * c.get('room', 0); sh += x * c.get('hall', 0)
        w = dry
        for z, h, hp in ((sr, ir(.55, 7500, .004), 180), (sh, ir(getattr(s, 'hall', 2.3), 6000, .022), 260)):
            if np.abs(z).max() > 0: w = w + flt(np.stack([fftconvolve(z[:, c], h[:, c])[:s.n] for c in (0, 1)], 1), hp=hp)
        w = flt(w, hp=28); w /= np.abs(w).max() + 1e-9; tmp = out + '.raw.wav'; sf.write(tmp, w * .89, SR, subtype='FLOAT')
        chain = ('acompressor=threshold=-19dB:ratio=2:attack=25:release=180:makeup=1.6,' if glue else '') + 'alimiter=limit=0.95:attack=4:release=60:level=false'
        v = subprocess.run(['ffmpeg', '-hide_banner', '-i', tmp, '-af', chain + ',ebur128', '-f', 'null', '-'], capture_output=True, text=True).stderr; i = float([l for l in v.splitlines() if 'I:' in l][-1].split()[1])
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', tmp, '-af', chain + f',volume={lufs - i:.2f}dB,alimiter=limit=0.89:attack=3:release=70:level=false,aresample=48000', '-c:a', 'pcm_s16le', out], check=True); os.remove(tmp)
def comp(x, thr=-20, ratio=3, att=.006, rel=.12):
    e = np.abs(x).max(1) + 1e-6; b = 48; m = e[:len(e) // b * b].reshape(-1, b).max(1); a1, a2 = math.exp(-b / SR / att), math.exp(-b / SR / rel); g = np.zeros(len(m)); s = 0.0
    p = np.abs(x).max() + 1e-9
    for i, v in enumerate(m): s = (a1 if v > s else a2) * s + (1 - (a1 if v > s else a2)) * v; g[i] = s
    d = 20 * np.log10(g / p + 1e-9); r = np.where(d > thr, (thr - d) * (1 - 1 / ratio), 0); k = np.interp(np.arange(len(x)), np.arange(len(r)) * b, 10 ** (r / 20)); return (x * k[:, None]).astype('float32')
