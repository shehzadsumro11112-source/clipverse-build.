"""pick.py <run id> <list.json> : what the listening machines heard -> heard.json; the better version of every song, and the second at which its chorus begins"""
import json, re, subprocess, sys, unicodedata, os
R = 'shehzadsumro11112-source/clipverse-build.'; H = '/home/claude/song/heard.json'; heard = json.load(open(H)) if os.path.exists(H) else {}
def sh(*a): return subprocess.run(a, capture_output=True, text=True).stdout
for i in sh('gh', 'api', f'repos/{R}/actions/runs/{sys.argv[1]}/jobs?per_page=100', '-q', '.jobs[].id').split():
    for l in sh('gh', 'api', f'repos/{R}/actions/jobs/{i}/logs').splitlines():
        m = re.search(r'Z JSON (\{.*\})\s*$', l)
        if m: heard.update(json.loads(m[1]))
json.dump(heard, open(H, 'w'), ensure_ascii=False, indent=1); songs = {s['id']: s for s in json.load(open(sys.argv[2]))}
def norm(t): return re.sub(r'[^\w\u0900-\u097F\u0A00-\u0A7F\u0600-\u06FF]', '', unicodedata.normalize('NFC', re.sub(r'\[.*?\]', '', t)))
def chorus(song, words):
    """the time of the first letter of the chorus: letters of the words and letters heard, laid side by side"""
    v, c = song['lyrics'].split('[Chorus]'); a = norm(v) + norm(c); at = len(norm(v)); b = []; t = []
    for s, w in words:
        for ch in norm(w): b.append(ch); t.append(s)
    n, m = len(a), len(b)
    if not m: return None
    D = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1): D[i][0] = i
    for j in range(m + 1): D[0][j] = j
    for i in range(1, n + 1):
        for j in range(1, m + 1): D[i][j] = min(D[i - 1][j] + 1, D[i][j - 1] + 1, D[i - 1][j - 1] + (a[i - 1] != b[j - 1]) * 1.5)
    i, j, best = n, m, None
    while i and j:
        if D[i][j] == D[i - 1][j - 1] + (a[i - 1] != b[j - 1]) * 1.5:
            if a[i - 1] == b[j - 1] and i - 1 >= at: best = t[j - 1]
            i, j = i - 1, j - 1
        elif D[i][j] == D[i - 1][j] + 1: i -= 1
        else: j -= 1
    return best
out = {}
for k, x in sorted(heard.items()):
    s = next((s for i, s in songs.items() if k == i or k.startswith(i + '_')), None)
    if not s: continue
    e = x.get('aes') or {}; score = (1 - min(1, x['cer'])) * 5 + e.get('PQ', 7) * .7 + e.get('CE', 7) * .4; out.setdefault(s['id'], []).append((round(score, 2), k, x['cer'], e.get('PQ'), e.get('CE'), x['lufs'], x['sec'], chorus(s, x.get('words') or [])))
for i, l in out.items():
    l.sort(reverse=True)
    for n, r in enumerate(l): print('*' if n == 0 else ' ', *r)
    print('    ', heard[l[0][1]]['said'][:260])
json.dump({i: l[0] for i, l in out.items()}, open('/home/claude/song/best.json', 'w'), indent=1)
