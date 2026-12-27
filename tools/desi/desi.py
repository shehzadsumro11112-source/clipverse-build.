"""Desi instruments and the way they are played: tabla, dhol, dholak, bansuri, harmonium, shehnai, santoor, tumbi, strings; melodies are written in sargam."""
import sys; sys.path.insert(0, '/home/claude/song/py')
from eng import *
DEG = {'S': 0, 'r': 1, 'R': 2, 'g': 3, 'G': 4, 'm': 5, 'M': 6, 'P': 7, 'd': 8, 'D': 9, 'n': 10, 'N': 11}
def one(tok):
    o = 12 * (tok.count("'") - tok.count(',')); return DEG[tok[0]] + o
def sarg(txt):
    """'S:1 /R:.5 G>m>G:2~ -:1' -> [(beat, length, [degrees], slide, vibrato, accent)]"""
    out, b = [], 0.0
    for w in txt.replace('|', ' ').split():
        sl = w[0] == '/'; w = w[1:] if sl else w; vb = '~' in w; ac = '!' in w; w = w.replace('~', '').replace('!', ''); k, _, d = w.partition(':'); d = float(d) if d else 1.0
        if k != '-': out.append((b, d, [one(x) for x in k.split('>')], sl, vb, ac))
        b += d
    return out, b
def tune(s, bus, fn, txt, at, octv=0, g=1.0, pan=0.0, loose=.006, swing=0.0, legato=1.0):
    """plays a melody with the instrument [fn](midi, seconds, bend, vib, vel, slid)"""
    notes, total = sarg(txt); last = None
    for i, (b, d, deg, sl, vb, ac) in enumerate(notes):
        nxt = notes[i + 1][0] if i + 1 < len(notes) else None; joined = nxt is not None and abs(nxt - b - d) < 1e-6
        off = swing * s.b * .5 if swing and abs((b % 1) - .5) < 1e-3 else 0
        sec = d * s.b * legato + (.045 if joined and legato >= 1 else 0); m = s.sa + 12 * octv + deg[0]; pts = []
        if sl and last is not None: k = min(.16, sec * .3); pts += [(0, last - m), (k * .35, (last - m) * .8), (k, 0)]
        elif fn.scoop: pts += [(0, -fn.scoop), (.05, 0)]
        else: pts += [(0, 0)]
        if len(deg) > 1:
            seg = sec / len(deg); cur = 0
            for j, q in enumerate(deg[1:], 1): v = q - deg[0]; pts += [(seg * j - .02, cur), (seg * j + min(.13, seg * .5), v)]; cur = v
        v = g * (1.18 if ac else 1.0) * (1 + s.r.g(.05)); y = fn(m, sec, pts, vb, v, sl)
        s.at(bus, y, at * s.b + b * s.b + off + s.r.g(loose), v, pan); last = m + deg[-1] - deg[0]
    return total
def voice(scoop=0.0):
    def w(f): f.scoop = scoop; return f
    return w
@voice(.4)
def bansuri(m, sec, pts, vb, v, sl):
    r = R(int(m * 7 + sec * 100)); vib = (.3 if vb else .08, 5.2 + r.u(-.3, .3), .28 if vb else .5)
    if sl: pts = [(t * .5, p) for t, p in pts[:3]] + pts[3:]
    x = play('trec', m, sec, pts, vib, att=.012, rel=.09) * .25; y = play('flute', m, sec, pts, vib, att=.016, rel=.1) * .75; n = min(len(x), len(y)); z = x[:n] + flt(y[:n], lp=5200)
    nz = r.r.standard_normal((n, 2)); nz = flt(nz, hp=1200, lp=6500) * .035; t = np.arange(n) / SR; nz *= (np.clip(t / .03, 0, 1) * (1 + 2.5 * np.exp(-t / .05)) * np.clip((n / SR - t) / .08, 0, 1))[:, None]; return (z + nz).astype('float32')
@voice(.0)
def harmonium(m, sec, pts, vb, v, sl):
    k = dict(att=.03, rel=.07); a = play('harms', m, sec, None, (0, 5, 0), **k) * .8; b = play('harm', m + 12, sec, [(0, .05)], (0, 5, 0), **k) * .3; c = play('harm', m, sec, [(0, -.06)], (0, 5, 0), **k) * .5; n = min(len(a), len(b), len(c)); return flt(a[:n] + b[:n] + c[:n], hp=140, lp=5200)
@voice(.7)
def shehnai(m, sec, pts, vb, v, sl):
    vib = (.42 if vb else .16, 5.8, .18); sk = .1 if sl else .02; at = .03 if sl else .015
    a = play('oboe', m, sec, pts, vib, att=at, skip=sk) * .8; b = play('oboe', m, sec, [(t, p + .09) for t, p in pts], (vib[0] * .8, 5.5, .22), att=at + .01, skip=sk + .04) * .5; n = min(len(a), len(b)); y = a[:n] + b[:n]
    return sat(peq(peq(y, 1500, 6, 1.1), 3100, 5, 1.4), 1.8) * .7
@voice(.25)
def violin(m, sec, pts, vb, v, sl): return play('violin', m, sec, pts, (.22 if vb else .06, 5.6, .25), att=.05 if sl else .03, rel=.12, skip=.12 if sl else .02)
def ens(m, sec, pts, vel=1.0, att=.09, rel=.28):
    """the big film strings: violins, violas an octave lower"""
    a = play('violins', m, sec, pts, (0, 5, 0), att=att, rel=rel, skip=.04); 
    if m - 12 >= 45: b = play('violas', m - 12, sec, pts, (0, 5, 0), att=att, rel=rel, skip=.04) * .7; n = min(len(a), len(b)); a = a[:n] + b[:n]
    return a * vel
@voice(.12)
def strings(m, sec, pts, vb, v, sl): return ens(m, sec, pts, 1.0, .07 if sl else .06, .22)
@voice(.0)
def santoor(m, sec, pts, vb, v, sl):
    """struck strings; ~ = the soft roll of the two mallets"""
    r = R(int(m * 13 + sec * 1000)); y = np.zeros((int((max(sec, .9) + 1.4) * SR), 2), 'float32'); step = .068; k = max(1, int(sec / step)) if vb else 1
    for i in range(k):
        for d, p in ((0, .35), (6, -.35)):
            x = play('psalt', m if m >= 67 else m, 2.2, [(0, d / 100)], att=.0015, rel=.3, dec=2.2); q = int((i * step + r.u(0, .006)) * SR); g = (.5 + .5 * math.sin(math.pi * min(1, (i + 1) / k))) * (.62 if vb else 1); e = min(len(y) - q, len(x))
            if e > 0: y[q:q + e] += x[:e] * g * np.array([1 - p * .5, 1 + p * .5], 'float32')
    return y * .6
@voice(.0)
def tumbi(m, sec, pts, vb, v, sl): x = play('strumh', m, max(sec, .16), [(0, .25), (.03, 0)] if not pts or len(pts) < 2 else pts, att=.001, rel=.09, dec=.75); return sat(peq(x, 2300, 6, .9), 2.2) * .6
@voice(.0)
def rubab(m, sec, pts, vb, v, sl): x = play('strum', m, max(sec, .3), pts, att=.001, rel=.12, dec=1.5); return peq(peq(x, 420, 3, .8), 2600, 3, .9)
@voice(.0)
def sit(m, sec, pts, vb, v, sl):
    if vb: k = np.linspace(.18, max(.3, sec), 24); pts = (pts or [(0, 0)]) + [(a, .28 * math.sin(2 * math.pi * 5.6 * (a - .18))) for a in k if a > (pts[-1][0] if pts else 0)]
    return sitar(m, max(sec, .35), pts, 1.0, seed=int(m * 3 + sec * 97))
@voice(.0)
def zither(m, sec, pts, vb, v, sl):
    if vb: k = np.linspace(.2, max(.35, sec), 20); pts = (pts or [(0, 0)]) + [(a, .3 * math.sin(2 * math.pi * 5.4 * (a - .2))) for a in k if a > (pts[-1][0] if pts else 0)]
    return play('tranh', m, max(sec, .4) + .5, pts, att=.001, rel=.25, dec=3.2)
@voice(.0)
def harp(m, sec, pts, vb, v, sl): return play('harp', m, max(sec, .5) + .9, None, att=.002, rel=.5, dec=3.4)
@voice(.0)
def piano(m, sec, pts, vb, v, sl): return play('piano', m, max(sec, .25), None, att=.002, rel=.22)
@voice(.0)
def ep(m, sec, pts, vb, v, sl): return epiano(m, max(sec, .2))
# ---------------------------------------------------------------- drums
def shot(inst, f, semi=0.0, dur=None, bend=None, dec=None, lp=None, hp=None):
    x = smp(inst, f + '.flac'); n = int((dur or len(x) / SR / 2 ** (semi / 12)) * SR); p = np.full(n, float(semi)); p = p + (smooth(bend, n) if bend else 0); y = cubic(x, np.cumsum(2 ** (p / 12)) - 1); t = np.arange(n) / SR
    if dec: y = y * (10 ** (-3 * t / dec))[:, None]
    q = min(n, 480); y[-q:] *= np.linspace(1, 0, q)[:, None]; y = y.astype('float32'); return flt(y, hp=hp, lp=lp) if hp or lp else y
def add(*l):
    n = max(len(x) for x, _ in l); y = np.zeros((n, 2), 'float32')
    for x, g in l: y[:len(x)] += x * g
    return y
def click(ms, lo, hi, seed):
    n = int(SR * ms * 6 / 1000); r = np.random.default_rng(seed).standard_normal(n) * np.exp(-np.arange(n) / (SR * ms / 1000)); return mono(flt(flt(r, hp=lo), lp=hi))
_d = {}
def memo(k, f):
    if k not in _d: _d[k] = f()
    return _d[k]
def dhol(k, i):
    """k: D = both sides, d = the deep side, n = the stick side, r = soft stick, x = rim"""
    j = i % 3
    deep = lambda: memo(('deep', j), lambda: add((shot('frame', f'HDrumL_Hit_v3_rr{1 + j % 2}_Sum', -1 + .1 * j, .6, [(0, 2.5), (.06, 0)], dec=.75), 1), (shot('conga', 'Tumba_HitN_v4_rr1_Sum', -7, .4, [(0, 3), (.05, 0)], dec=.5), .7), (click(2, 1200, 6000, j), .2)))
    high = lambda: memo(('high', j), lambda: add((shot('frame', f'HDrumS_Hit_v3_rr{1 + j % 2}_Sum', 4 + .1 * j, .3, [(0, 1.5), (.03, 0)], dec=.36), 1), (click(5, 2200, 11000, 7 + j), .6), (shot('conga', f'Quinto_HitN_v3_rr{1 + j % 2}_Sum', 8, .2, dec=.24), .5)))
    if k == 'D': return add((deep(), 1.0), (high(), .75))
    if k == 'd': return deep()
    if k == 'n': return high() * .78
    if k == 'r': return high() * .4
    if k == 'x': return add((click(5, 2200, 9000, 20 + j), .5), (shot('darb', 'Darbuka_2_hit_vl1_rr1', 5, .1, dec=.1), .5))
def dholak(k, i):
    j = i % 3
    ge = lambda up: memo(('ge', j, up), lambda: sat(add((shot('conga', f'Tumba_HitN_v3_rr{1 + j % 2}_Sum', -5, .42, [(0, 1.5), (.04, 0), (.1, 0), (.24, up)], dec=.55), 1.0), (shot('tabla', 'tabla_ghe5', -1, .4, [(0, 0), (.1, 0), (.24, up)], dec=.5), .5)), 1.4))
    na = lambda: memo(('na', j), lambda: add((shot('conga', f'Quinto_HitN_v3_rr{1 + j % 2}_Sum', 6.5 + .15 * j, .28, dec=.3), .9), (shot('darb', f'Darbuka_2_hit_vl2_rr{1 + j % 2}', -3, .15, dec=.16), .5), (click(2, 1500, 8000, 40 + j), .15)))
    te = lambda: memo(('te', j), lambda: add((shot('conga', f'Quinto_HitFM1_v1_rr{1 + j % 2}_Sum', 5, .12, dec=.1), .7), (shot('darb', f'Darbuka_3_hit_vl2_rr{1 + j % 2}', 6, .1, dec=.09), .5)))
    return {'D': lambda: add((ge(0), 1.0), (na(), .7)), 'G': lambda: ge(5), 'g': lambda: ge(0) * .8, 'n': na, 't': lambda: te() * .8, 'N': lambda: na() * 1.2}[k]()
def tabla(k, i, sa=62):
    j = i % 3; p = sa - 63.2; p = p - 12 if p > 5 else p; q = min(0, p / 3)
    A = {'na': lambda: shot('tabla', 'tabla_na', p), 'nas': lambda: shot('tabla', 'tabla_na_s', p), 'tin': lambda: shot('tabla', f'tabla_tun{1 + j}', p, .7, dec=1.3) * .7, 'tun': lambda: shot('tabla', f'tabla_tun{1 + j}', p), 'te': lambda: shot('tabla', ['tabla_te1', 'tabla_te2', 'tabla_te_m'][j], p) * .8, 're': lambda: shot('tabla', ['tabla_te_ne', 'tabla_re', 'tabla_te_ne'][j], p) * .7,
         'ke': lambda: shot('tabla', f'tabla_ke{1 + j}', q) * .7, 'ge': lambda: shot('tabla', ['tabla_ghe2', 'tabla_ghe7', 'tabla_ghe3'][j], q), 'gi': lambda: shot('tabla', 'tabla_ghe5', q, 1.1, [(0, 0), (.09, 0), (.3, 4)])}
    if k == 'dha': return add((A['na'](), .85), (A['ge'](), .95))
    if k == 'dhin': return add((A['tin'](), 1.0), (A['ge'](), .9))
    if k == 'dhi': return add((A['tin'](), 1.0), (A['gi'](), .85))
    if k == 'dhe': return add((A['te'](), .9), (A['ge'](), .8))
    return A[k]()
def drums(s, bus, kit, pat, at, step=.25, g=1.0, pan=0.0, swing=0.0, hum=.05, reps=1, loose=.003):
    """pat: one letter per step ('.' = silence, capital = loud where the kit knows it); '>' before a letter = accent"""
    i = 0; pos = 0; out = []; acc = False
    for c in pat.replace(' ', '').replace('|', ''):
        if c == '>': acc = True; continue
        if c != '.': out.append((pos, c, acc))
        acc = False; pos += 1
    for r in range(reps):
        for q, c, a in out:
            b = at + (r * pos + q) * step + (swing * step if q % 2 else 0); s.beat(bus, kit(c, i), b, g * (1.25 if a else 1.0) * (1 + s.r.g(hum)), pan, loose); i += 1
    return pos * step * reps
def bols(s, bus, txt, at, step=.5, g=1.0, pan=0.0, reps=1, hum=.06):
    """tabla words: 'dha te>te dha' - words joined with '>' share one step"""
    W = txt.replace('|', ' ').split(); i = 0
    for r in range(reps):
        for q, w in enumerate(W):
            P = w.split('>')
            for j, k in enumerate(P):
                if k != '-': loud = 1.15 if q % 4 == 0 and j == 0 else .92; s.beat(bus, tabla(k, i, s.sa), at + (r * len(W) + q + j / len(P)) * step, g * loud * (1 + s.r.g(hum)), pan, .003)
                i += 1
    return len(W) * step * reps
def hit(s, bus, inst, f, beat, g=1.0, semi=0.0, pan=0.0, dur=None, dec=None, hp=None, lp=None): s.beat(bus, memo((inst, f, semi, dur, dec, hp, lp), lambda: shot(inst, f, semi, dur, None, dec, lp, hp)), beat, g, pan)
def clap(s, beat, g=1.0, big=True):
    for i in range(4 if big else 1): s.at('claps', smp('claps', f'Clap_rr{1 + int(s.r.u(0, 5.99))}.flac'), beat * s.b + s.r.u(0, .018), g * s.r.u(.6, 1), s.r.u(-.7, .7))
def tanpura(s, at, beats, pa=7, g=1.0):
    """the drone: Pa Sa' Sa' Sa, again and again"""
    t = at * s.b; end = (at + beats) * s.b; k = 0; step = .92
    while t < end:
        d = [pa - 12, 0, 0, -12][k % 4]; x = memo(('tp', s.sa + d), lambda: sitar(s.sa + d, 4.2, None, .8, bright=.9, buzz=1.5, rel=.8, ring=3.4, seed=5)); s.at('tanpura', x, t, g * (.9 if k % 4 else .8), [-.25, .15, -.1, .2][k % 4]); t += step * (1.35 if k % 4 == 3 else 1); k += 1
def chord(s, bus, fn, degs, beat, beats, g=1.0, strum=.0, octv=0):
    for i, d in enumerate(degs): y = fn(s.sa + 12 * octv + d, beats * s.b, None, False, 1.0, False); s.at(bus, y, beat * s.b + i * strum, g * (1 + s.r.g(.05)), (-1) ** i * .25)
