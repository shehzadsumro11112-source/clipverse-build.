# ClipVerse voice tools: splits a song / clip sound into voice and music (MDX-Net model, CPU).
#   python sep.py <input.wav> <out_dir> <model_file>   -> prints JSON {"vocals": path, "music": path}
import json, os, sys
# this job is never more important than the ClipVerse app: lowest CPU priority, and if memory runs out the system stops
# this job first (not the video server or the other services)
try:
    os.nice(19)
except Exception:
    pass
try:
    with open('/proc/self/oom_score_adj', 'w') as f:
        f.write('1000')
except Exception:
    pass
from audio_separator.separator import Separator

inp, out_dir, model = sys.argv[1], sys.argv[2], sys.argv[3]
here = os.path.dirname(os.path.abspath(__file__))
# bigger pieces = a little better sound but much more memory (256: ~3.5 GB, 128: ~1.5 GB, 64: ~1.2 GB + the song)
avail = 0
try:
    for l in open('/proc/meminfo'):
        if l.startswith('MemAvailable:'):
            avail = int(l.split()[1]) // 1024
except Exception:
    pass
seg = 256 if avail > 6000 else 128 if avail > 3000 else 64
s = Separator(output_dir=out_dir, model_file_dir=os.path.join(here, 'models'), output_format='WAV', log_level=40,
              mdx_params={'hop_length': 1024, 'segment_size': seg, 'overlap': 0.25, 'batch_size': 1, 'enable_denoise': False})
s.load_model(model_filename=model)
files = [f if os.path.isabs(f) else os.path.join(out_dir, os.path.basename(f)) for f in s.separate(inp)]
res = {}
for f in files:
    n = os.path.basename(f).lower()
    if 'vocal' in n and 'instrumental' not in n and 'no_vocal' not in n:
        res['vocals'] = f
    else:
        res['music'] = f
print(json.dumps(res))
