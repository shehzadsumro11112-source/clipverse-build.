"""What does a sound recogniser (YAMNet, 521 sorts of sound) hear in a piece? Plus loudness, tone balance and a picture."""
import sys, zipfile, numpy as np, soundfile as sf, subprocess, re
from scipy.signal import resample_poly
from ai_edge_litert.interpreter import Interpreter
M = '/home/claude/song/yam.tflite'; names = [l.strip() for l in zipfile.ZipFile(M).read(zipfile.ZipFile(M).namelist()[0]).decode().splitlines()]
it = Interpreter(M); it.allocate_tensors(); inp = it.get_input_details()[0]; out = it.get_output_details()[0]; n = inp['shape'][-1]
WANT = ['Tabla', 'Sitar', 'Music of Bollywood', 'Music of Asia', 'Carnatic music', 'Traditional music', 'Drum', 'Drum kit', 'Percussion', 'Flute', 'Wind instrument, woodwind instrument', 'Accordion', 'Harmonica', 'Zither', 'Violin, fiddle', 'Bowed string instrument', 'Strings', 'Orchestra', 'Piano', 'Harp', 'Plucked string instrument', 'Clapping', 'Dance music', 'Electronic music', 'Hip hop music', 'Wedding music', 'Happy music', 'Sad music', 'Tender music', 'Exciting music', 'Angry music', 'Scary music', 'Noise', 'Gong', 'Bell']
for f in sys.argv[1:]:
    x, r = sf.read(f, dtype='float32', always_2d=True); m = resample_poly(x.mean(1), 1, r // 16000).astype('float32'); S = []
    for i in range(0, len(m) - n, n // 2): it.set_tensor(inp['index'], m[i:i + n].reshape(inp['shape'])); it.invoke(); S.append(it.get_tensor(out['index']).ravel())
    s = np.mean(S, 0); mx = np.max(S, 0); top = np.argsort(-s)[:14]
    F = np.abs(np.fft.rfft(x.mean(1))) ** 2; fr = np.fft.rfftfreq(len(x), 1 / r); tot = F[(fr > 25)].sum(); bal = [10 * np.log10(F[(fr >= a) & (fr < b)].sum() / tot + 1e-12) for a, b in ((25, 90), (90, 250), (250, 700), (700, 2000), (2000, 6000), (6000, 16000))]
    e = subprocess.run(['ffmpeg', '-hide_banner', '-i', f, '-af', 'ebur128=peak=true', '-f', 'null', '-'], capture_output=True, text=True).stderr; I = re.findall(r'I:\s+(-?[\d.]+) LUFS', e)[-1]; P = re.findall(r'Peak:\s+(-?[\d.]+) dBFS', e)[-1]; lra = re.findall(r'LRA:\s+([\d.]+) LU', e)[-1]; w = (x[:, 0] - x[:, 1]).std() / (x.mean(1).std() * 2 + 1e-9)
    print(f"== {f.split('/')[-1]}  {len(x) / r:.1f}s  {I} LUFS peak {P} LRA {lra} side/mid {w:.2f}  bands(25-90,-250,-700,-2k,-6k,-16k) {' '.join(f'{b:.0f}' for b in bal)}")
    print('   ' + ', '.join(f'{names[i]} {s[i]:.2f}' for i in top)); print('   also: ' + ', '.join(f'{w} {mx[names.index(w)]:.2f}' for w in WANT if w in names and mx[names.index(w)] > .08 and names.index(w) not in top))
