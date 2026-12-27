"""songpack.py : the chosen versions, cut (no silence before and after), at one loudness -> /home/claude/song/pack/<id>.m4a + songs.json (the lines for the server's list.json)"""
import json, os, re, subprocess, sys; sys.path.insert(0, '/home/claude/song/py')
from words import S, T
P = '/home/claude/song/pack'; os.makedirs(P, exist_ok=True); best = json.load(open('/home/claude/song/best.json')); C = json.load(open('/home/claude/song/chosen.json')) if os.path.exists('/home/claude/song/chosen.json') else {}
meta = {s[0]: dict(title=s[1], lang=s[2], c1=s[6], c2=s[7], emoji=s[9], lines=s[12], mood=s[8]) for s in S}
meta['try_romantic'] = dict(title='O Re Sanam', lang='hi', c1='#C2185B', c2='#F29A4A', emoji='🌹', lines=T[0][4], mood='Romantic'); meta['try_dhol'] = dict(title='Dhol Bulave', lang='pa', c1='#E4572E', c2='#F2B705', emoji='🥁', lines=T[1][4], mood='Dhol')
def n_of(i): return i.replace('try_romantic', 'o_re_sanam').replace('try_dhol', 'dhol_bulave').replace('-', '_')
def ff(*a): return subprocess.run(['ffmpeg', '-hide_banner', *a], capture_output=True, text=True).stderr
items = []; heard = json.load(open('/home/claude/song/heard.json'))
def begin(key, ch, a, d):
    """where the song begins in a video (ms): at the chorus when 20 seconds are left there, or else at the first sung word"""
    w = heard[key]['words']; first = w[0][0] - a if w and w[0][0] > .5 else None; c = ch - a if ch else None
    t = c if c is not None and d - c >= 20 else first if first is not None and d - first >= 20 else 0
    return int(max(0, t - .3) * 1000)
for i, m in meta.items():
    if i not in best: print('missing', i); continue
    _, key, cer, pq, ce, lufs, sec, ch = C.get(i) or best[i]; f = f'/home/claude/song/got/{key}.m4a'
    e = ff('-i', f, '-af', 'silencedetect=n=-42dB:d=0.25', '-f', 'null', '-'); a, z = 0.0, sec; st = [float(x) for x in re.findall(r'silence_start: (-?[\d.]+)', e)]; en = [float(x) for x in re.findall(r'silence_end: ([\d.]+)', e)]
    if st and st[0] <= 0.05 and en: a = max(0, en[0] - .03)
    if st and (len(en) < len(st) or en[-1] >= sec - .15) and st[-1] > sec / 2: z = min(sec, st[-1] + .45)
    I = float(re.findall(r'I:\s+(-?[\d.]+) LUFS', ff('-i', f, '-af', 'ebur128', '-f', 'null', '-'))[-1]); n = 'song_' + n_of(i); o = f'{P}/{n}.m4a'; d = z - a
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f'{a:.3f}', '-t', f'{d:.3f}', '-i', f, '-af', f'afade=t=in:d=0.02,volume={-14 - I:.2f}dB,alimiter=limit=0.76:level=0,afade=t=out:st={d - .5:.3f}:d=0.5,aresample=48000', '-c:a', 'aac', '-b:a', '128k', '-movflags', '+faststart', '-metadata', f"title={m['title']}", '-metadata', 'artist=ClipVerse AI Songs', o], check=True)
    items.append(dict(id='cv:' + n, title=m['title'], artist='ClipVerse AI Songs', group='Hindi songs' if m['lang'] == 'hi' else 'Punjabi songs', emoji=m['emoji'], c1=m['c1'], c2=m['c2'], file=n + '.m4a', ms=int(d * 1000), best=begin(key, ch, a, d)))
    print(f"{n:22} {key:28} cut {a:.2f}-{z:.2f} of {sec}, chorus {None if ch is None else round(ch - a, 2)}, {os.path.getsize(o) // 1024} KB, begins at {items[-1]['best'] / 1000:.1f}, {d - items[-1]['best'] / 1000:.0f} s left")
json.dump(items, open(P + '/songs.json', 'w'), ensure_ascii=False, indent=1)
# the preview: about 20 seconds of every song, around the beginning of the chorus
G = '/home/claude/song/cut'; os.makedirs(G, exist_ok=True); cards = []
for n, x in enumerate(items, 1):
    m = next(v for v in meta.values() if v['title'] == x['title']); d = x['ms'] / 1000; c = next(v[7] for k, v in best.items() if n_of(k) in x['id']); a = max(0, min((c or d * .45) - 6, d - 21)); f = f"{G}/{n:02}.wav"
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f'{a:.2f}', '-t', f'{min(21, d - a):.2f}', '-i', f"{P}/{x['file']}", '-af', 'afade=t=in:d=0.25', f], check=True)
    cards.append(dict(n=n, file=f, title=x['title'], sub=f"{'Hindi' if m['lang'] == 'hi' else 'Punjabi'}, {m['mood'].lower()}", c1=x['c1'], c2=x['c2'], lines=m['lines']))
json.dump(cards, open('/home/claude/song/cards2.json', 'w'), ensure_ascii=False)
