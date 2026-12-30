#!/bin/bash
# make.sh <list.json> <dit> <lm> <steps> <versions, like 0,1> [part/parts] : writes the songs of the list to out/<id>_<version>.wav
# The program and the model are open (MIT); the words are ClipVerse's own (see the list).
set -eu
LIST=$1; DIT=$2; LM=$3; STEPS=$4; N=$5; PART=${6:-0/1}
R=Serveurperso/ACE-Step-1.5-GGUF
(sudo apt-get update -qq && sudo apt-get install -y -qq --no-install-recommends libopenblas-dev ffmpeg) >apt.log 2>&1 || { tail -5 apt.log; exit 1; }
pip install -q "huggingface_hub[hf_xet]" 2>&1 | tail -1
[ -d ace ] || { git clone -q https://github.com/ServeurpersoCom/acestep.cpp.git ace; git -C ace checkout -q dea01b490beb0a58dfd6d4b8d37bfb8392236176; git -C ace submodule update -q --init; }
[ -x ace/build/ace-synth ] || { mkdir -p ace/build; (cd ace/build && cmake .. -DGGML_BLAS=ON -DCMAKE_BUILD_TYPE=Release >/dev/null && cmake --build . --config Release -j 4 2>&1 | tail -2); }
mkdir -p models out req
python3 - "$R" "$DIT" "$LM" <<'P'
import sys
from huggingface_hub import list_repo_files, hf_hub_download
r, dit, lm = sys.argv[1:]
fs = [f for f in list_repo_files(r) if f.endswith('.gguf')]
print('CHECK models there:', ' '.join(f for f in fs if 'Q8' in f))
for f in (dit + '.gguf', lm + '.gguf', 'Qwen3-Embedding-0.6B-Q8_0.gguf', 'vae-BF16.gguf'): hf_hub_download(r, f, local_dir='models')
P
df -h . | tail -1; nproc; free -g | sed -n 2p; lscpu | grep "Model name"
python3 - "$LIST" "$DIT" "$LM" "$STEPS" "$N" "$PART" <<'P'
import json, subprocess, sys, time, os, glob
lst, dit, lm, steps, n, part = sys.argv[1:]
songs = json.load(open(lst)); i, k = map(int, part.split('/'))
end = time.time() + float(os.environ.get('MAX_MIN', '300')) * 60
def run(cmd, log):
    t = time.time(); r = subprocess.run(cmd, stdout=open(log, 'w'), stderr=subprocess.STDOUT)
    if r.returncode: print('CHECK FAIL', cmd[0], open(log).read()[-1500:])
    return time.time() - t
for v in map(int, n.split(',')):
    for s in songs[i::k]:
        if time.time() > end: print('CHECK time is over before', s['id'], v); sys.exit(0)
        q = f"req/{s['id']}_{v}.json"
        json.dump({'caption': s['caption'], 'lyrics': s['lyrics'], 'bpm': s['bpm'], 'duration': s['seconds'], 'keyscale': s['key'], 'timesignature': str(s.get('time', 4)), 'vocal_language': s['language'],
                   'seed': 1000 + 77 * v + s.get('seed', 0), 'inference_steps': int(steps), 'output_format': 'wav16', 'synth_model': dit + '.gguf', 'lm_model': lm + '.gguf'}, open(q, 'w'), ensure_ascii=False)
        a = run(['ace/build/ace-lm', '--models', 'models', '--request', q], 'lm.log')
        b = run(['ace/build/ace-synth', '--models', 'models', '--request', q[:-5] + '0.json'], 'synth.log')
        w = q[:-5] + '00.wav'
        if os.path.exists(w): os.rename(w, f"out/{s['id']}_{v}.wav")
        print(f"CHECK made {s['id']}_{v}: words and plan {a:.0f} s, sound {b:.0f} s, {'ok' if os.path.exists(f'''out/{s['id']}_{v}.wav''') else 'NO FILE ' + str(glob.glob('req/*'))[:300]}", flush=True)
if not glob.glob('out/*.wav'): sys.exit('CHECK FAIL nothing was made')
P
