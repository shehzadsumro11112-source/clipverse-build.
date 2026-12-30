"""check.py <list.json> [folder] [part/parts] : listens to every song in out/ (or the folder): are the words sung (Whisper), how good does it sound (Audiobox Aesthetics), how loud, any hole."""
import glob, json, re, subprocess, sys, unicodedata, os
import numpy as np
songs = {s['id']: s for s in json.load(open(sys.argv[1]))}
D = sys.argv[2] if len(sys.argv) > 2 else 'out'; files = sorted(glob.glob(D + '/*.wav') + glob.glob(D + '/*.m4a'))
if len(sys.argv) > 3: a, b = map(int, sys.argv[3].split('/')); files = files[a::b]
def song_of(k): return next(s for i, s in songs.items() if k == i or k.startswith(i + '_'))
def pcm(f): return np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', f, '-ac', '1', '-ar', '16000', '-f', 'f32le', '-'], capture_output=True, check=True).stdout, np.float32)   # not by file name: faster-whisper and the newest PyAV do not fit together
def norm(t):
    t = re.sub(r'\[.*?\]', ' ', t); t = unicodedata.normalize('NFC', t)
    return re.sub(r'\s+', ' ', re.sub(r'[^\w\s\u0900-\u097F\u0A00-\u0A7F\u0600-\u06FF]', ' ', t)).strip()
def dist(a, b):
    p = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        q = [i]
        for j, y in enumerate(b, 1): q.append(min(p[j] + 1, q[-1] + 1, p[j - 1] + (x != y)))
        p = q
    return p[-1]
res = {}
from faster_whisper import WhisperModel
m = WhisperModel(os.environ.get('WHISPER', 'large-v3'), device='cpu', compute_type='int8', cpu_threads=4)
for f in files:
    k = os.path.basename(f)[:-4]; s = song_of(k)
    if s['lyrics'].startswith('[Instrumental'): said, cer, words = '', 0, []
    else:
        seg, info = m.transcribe(pcm(f), language=s['language'], beam_size=5, condition_on_previous_text=False, vad_filter=False, word_timestamps=True)
        seg = list(seg); words = [(round(w.start, 2), w.word.strip()) for x in seg for w in (x.words or [])]; said = ' '.join(x.text.strip() for x in seg); a, b = norm(s['lyrics']).replace(' ', ''), norm(said).replace(' ', ''); cer = dist(a, b) / max(1, len(a))
    e = subprocess.run(['ffmpeg', '-hide_banner', '-i', f, '-af', 'ebur128=peak=true,silencedetect=n=-45dB:d=1.2', '-f', 'null', '-'], capture_output=True, text=True).stderr
    lufs = re.findall(r'I:\s+(-?[\d.]+) LUFS', e); peak = re.findall(r'Peak:\s+(-?[\d.]+) dBFS', e); hole = len(re.findall('silence_start', e)); dur = re.search(r'Duration: 00:(\d+):([\d.]+)', e)
    res[k] = {'cer': round(cer, 3), 'said': said, 'words': words, 'lufs': float(lufs[-1]) if lufs else None, 'peak': float(peak[-1]) if peak else None, 'holes': hole, 'sec': int(dur[1]) * 60 + float(dur[2]) if dur else None}
del m
try:
    import torch
    from audiobox_aesthetics.infer import initialize_predictor
    def wav(f): return torch.from_numpy(np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', f, '-ac', '2', '-ar', '48000', '-f', 'f32le', '-'], capture_output=True, check=True).stdout, np.float32).reshape(-1, 2).T.copy())
    p = initialize_predictor()
    for f in files: res[os.path.basename(f)[:-4]]['aes'] = {a: round(float(b), 2) for a, b in p.forward([{'path': wav(f), 'sample_rate': 48000}])[0].items()}
except Exception as x: print('CHECK no aesthetics:', repr(x)[:400])
json.dump(res, open(D + '/check.json', 'w'), ensure_ascii=False, indent=1)
for k, x in res.items(): print('CHECK', k, json.dumps({a: b for a, b in x.items() if a not in ('said', 'words')}), '|', x['said'][:400]); print('JSON', json.dumps({k: x}, ensure_ascii=False))
