"""Turns the free (CC0) recordings into a small, tuned library: lib/<instrument>/<n>.flac + lib/index.json"""
import glob, json, os, re, sys
import numpy as np, soundfile as sf
from scipy.signal import resample_poly
from math import gcd
B = '/home/claude/song'; SR = 48000; L = B + '/lib'
N = {'C': 0, 'C#': 1, 'D': 2, 'D#': 3, 'E': 4, 'F': 5, 'F#': 6, 'G': 7, 'G#': 8, 'A': 9, 'A#': 10, 'B': 11, 'b': 11}
def load(f, sec):
    x, r = sf.read(f, dtype='float32', always_2d=True)
    x = x[:int(r * (sec + 1))]
    if r != SR: g = gcd(r, SR); x = resample_poly(x, SR // g, r // g, axis=0).astype('float32')
    if x.shape[1] == 1: x = np.repeat(x, 2, 1)
    x = x[:, :2]; e = np.abs(x).max(1); t = e.max() * .012; i = int(np.argmax(e > t)); i = max(0, i - 96)
    x = x[i:i + int(SR * sec)].copy(); n = min(len(x), 2400); x[-n:] *= np.linspace(1, 0, n)[:, None]; x[:48] *= np.linspace(0, 1, 48)[:, None]
    return x
def f0(x, near=None):
    """pitch in midi numbers (float) of the steady part; near = the pitch class it should have"""
    m = x.mean(1); a = int(.12 * SR); s = m[a:a + 16384]
    if len(s) < 16384: s = np.pad(m[:16384], (0, max(0, 16384 - len(m[:16384]))))
    s = s - s.mean(); s = s * np.hanning(len(s)); F = np.fft.rfft(s, 65536); ac = np.fft.irfft(np.abs(F) ** 2)[:8192]; ac /= ac[0] + 1e-12
    lo, hi = int(SR / 2200), int(SR / 50); best = None
    pk = [i for i in range(lo, hi) if ac[i] > ac[i - 1] and ac[i] >= ac[i + 1]]
    if not pk: return None
    top = max(ac[i] for i in pk)
    for i in pk:
        if ac[i] > .86 * top: best = i; break
    d = .5 * (ac[best - 1] - ac[best + 1]) / (ac[best - 1] - 2 * ac[best] + ac[best + 1] + 1e-12); return 69 + 12 * np.log2(SR / (best + d) / 440)
idx = {}
def melodic(name, pat, sec, rx, keep=lambda f: True):
    os.makedirs(f'{L}/{name}', exist_ok=True); out = []
    for f in sorted(glob.glob(f'{B}/{pat}')):
        b = os.path.basename(f)
        if not keep(b): continue
        m = re.search(rx, b)
        if not m: continue
        pc = N[m[1]]; octv = int(m[2]); x = load(f, sec); p = f0(x)
        if p is None: print('no pitch', b); continue
        near = round((p - pc) / 12) * 12 + pc; cents = (p - near) * 100
        if abs(cents) > 70: print(f'  {name}: {b} heard {p:.2f}, name says {pc}: left out'); continue
        if any(o['n'] == near for o in out): continue
        k = f'{near}.flac'; g = .7 / max(1e-6, np.abs(x).max()); sf.write(f'{L}/{name}/{k}', x * g, SR, subtype='PCM_16'); out.append({'f': k, 'n': int(near), 'c': round(float(cents), 1), 'o': octv})
    out.sort(key=lambda o: o['n']); idx[name] = out; print(name, len(out), [o['n'] for o in out], 'cents', [o['c'] for o in out][:12], 'octave names', sorted({(o['n'] // 12 - 1) - o['o'] for o in out}))
def hits(name, files, sec):
    os.makedirs(f'{L}/{name}', exist_ok=True); out = []
    for f in files:
        x = load(f, sec); k = os.path.splitext(os.path.basename(f))[0].replace(' ', '_') + '.flac'; g = .8 / max(1e-6, np.abs(x).max()); sf.write(f'{L}/{name}/{k}', x * g, SR, subtype='PCM_16'); out.append({'f': k})
    idx[name] = out; print(name, len(out))
V = 'vcsl/'; O = 'vsco/'
nt = r'_([A-G]#?)(\d)[_.]'
melodic('strum', V + 'Chordophones/Composite Chordophones/Strumstick/Finger/*.wav', 3.5, nt, lambda f: 'vl2' in f or 'vl3' in f)
melodic('strumh', V + 'Chordophones/Composite Chordophones/Strumstick/Finger/*.wav', 3, nt, lambda f: 'vl3' in f)
melodic('psalt', V + 'Chordophones/Zithers/Psaltery, Bowed and Plucked/Pluck/*.wav', 4, nt)
melodic('tranh', V + 'Chordophones/Zithers/Dan Tranh/Normal/*.wav', 4, r'^([A-Gb]#?)(\d)_', lambda f: '_f_' in f)
melodic('trec', V + 'Aerophones/Edge-blown Aerophones/Baroque Tenor Recorder/Sustain/*.wav', 7, nt)
melodic('trecv', V + 'Aerophones/Edge-blown Aerophones/Baroque Tenor Recorder/SusVib/*.wav', 7, nt)
melodic('arec', V + 'Aerophones/Edge-blown Aerophones/Baroque Alto Recorder/Sustain/*.wav', 7, nt)
melodic('harm', V + 'Aerophones/Free Aerophones/Harmonica-Hohner-Special20-C/Sustains/Normal/*.wav', 7, nt)
melodic('harms', V + 'Aerophones/Free Aerophones/Harmonica-Hohner-Special20-C/Sustains/Soft/*.wav', 7, nt)
melodic('violins', O + 'Strings/Violin Section/susVib/*.wav', 7, nt, lambda f: '_v1' in f)
melodic('violas', O + 'Strings/Viola Section/susvib/*.wav', 7, nt, lambda f: '_v1' in f or '_v2' in f)
melodic('cellos', O + 'Strings/Cello Section/susvib/*.wav', 7, nt, lambda f: '_v1' in f or '_v2' in f)
melodic('violin', O + 'Strings/Solo Violin/Arco Vib/*.wav', 7, nt, lambda f: '_p.' in f)
melodic('bassp', O + 'Strings/Solo Contrabass/Pizz/*.wav', 3, nt, lambda f: True)
melodic('harp', O + 'Strings/Harp/*.wav', 5, nt)
melodic('flute', O + 'Woodwinds/Flute/susvib/*.wav', 7, nt)
melodic('flutex', O + 'Woodwinds/Flute/expvib/*.wav', 7, nt)
melodic('oboe', O + 'Woodwinds/Oboe/Vib/*.wav', 6, nt, lambda f: '_v3' in f)
melodic('trom', O + 'Brass/Tenor Trombone/sus/*.wav', 6, nt, lambda f: '_v2' in f or '_v3' in f or '_v1' in f)
melodic('piano', O + 'Keys/Upright Nr1/*.wav', 5, nt, lambda f: '_mf_' in f)
g = lambda p: sorted(glob.glob(f'{B}/{p}'))
hits('tabla', g('sp/etc/samples/tabla_*.flac'), 2.2)
hits('kit', [f'{B}/sp/etc/samples/{n}.flac' for n in 'bd_808 bd_fat bd_haus bd_tek bd_klub bd_zum bd_boom sn_dub sn_dolf sn_generic sn_zome elec_snare elec_hi_snare elec_filt_snare hat_zild hat_tap hat_snap hat_metal hat_cab hat_bdu drum_cymbal_closed drum_cymbal_open drum_cymbal_soft drum_cymbal_hard drum_splash_soft drum_splash_hard drum_heavy_kick drum_tom_lo_hard drum_tom_mid_hard drum_tom_hi_hard drum_bass_hard drum_roll perc_snap perc_snap2 perc_bell perc_impact1 perc_impact2 perc_swoosh perc_swash misc_cineboom vinyl_hiss vinyl_scratch vinyl_rewind vinyl_backspin bass_hit_c bass_hard_c bass_woodsy_c bass_thick_c elec_triangle ambi_swoosh ambi_choir ambi_drone guit_em9 guit_harmonics'.split()], 6)
I = V + 'Idiophones/Struck Idiophones/'; M = V + 'Membranophones/Struck Membranophones/'
hits('claps', g(I + 'Claps/*.wav'), 1.2); hits('manj', g(I + 'Finger Cymbals/*.wav') + g(I + 'Hand Bells, Nepalese/*.wav'), 3); hits('shak', g(I + 'Shaker, Small/*.wav'), 1); hits('ghung', g(I + 'Sleigh Bells/*.wav'), 1.5); hits('tamb', g(I + 'Tambourine 1/*.wav'), 1.5)
hits('cajon', g(I + 'Cajon/*.wav'), 1.2); hits('darb', g(M + 'Darbuka/*.wav'), 1.5); hits('frame', g(M + 'Frame Drum/*.wav'), 2); hits('conga', g(M + 'Conga/*.wav'), 1.5); hits('bassd', g(M + 'Bass Drum 2/*.wav'), 2)
json.dump(idx, open(L + '/index.json', 'w'))
