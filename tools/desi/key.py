"""does every piece stay in tune? strongest notes against the scale we wrote; and where is a bar empty or clipped"""
import sys, numpy as np, soundfile as sf
for f in sys.argv[1:]:
    x, r = sf.read(f, dtype='float32', always_2d=True); m = x.mean(1); n = 16384; C = np.zeros(1200)
    for i in range(0, len(m) - n, n // 2):
        F = np.abs(np.fft.rfft(m[i:i + n] * np.hanning(n))); fr = np.fft.rfftfreq(n, 1 / r); pk = [k for k in range(2, len(F) - 2) if 110 < fr[k] < 1500 and F[k] == F[k - 2:k + 3].max()]; pk = sorted(pk, key=lambda k: -F[k])[:12]
        for k in pk: d = .5 * (F[k - 1] - F[k + 1]) / (F[k - 1] - 2 * F[k] + F[k + 1] + 1e-9); q = 1200 * np.log2((k + d) * r / n / 261.6256) % 1200; C[int(q) % 1200] += F[k]
    H = [C[(np.arange(-35, 36) + 100 * i) % 1200].sum() for i in range(12)]; t = max(H); N = 'C C# D D# E F F# G G# A A# B'.split(); w = [np.average(np.arange(-35, 36), weights=C[(np.arange(-35, 36) + 100 * i) % 1200] + 1e-9) for i in range(12)]
    e = np.sqrt((m[:len(m) // 4800 * 4800].reshape(-1, 4800) ** 2).mean(1)); print(f.split('/')[-1][:-4].ljust(18), ' '.join(f'{N[i]}{H[i] / t * 100:.0f}({w[i]:+.0f})' for i in np.argsort(H)[::-1][:8]), '| quiet tenths', int((e[:-15] < .01).sum()), 'clipped', int((np.abs(x) > .985).sum()))
