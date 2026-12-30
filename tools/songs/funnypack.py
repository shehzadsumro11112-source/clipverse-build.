"""funnypack.py <folder of songs> <out folder> <list.json of the server> : the ten funny songs, cut (no silence before and after), at one loudness, and their lines at the top of the list"""
import json, os, re, subprocess, sys
G, P, L = sys.argv[1:]
# file, name, title, emoji, colours, where it begins in a video (s, in the uncut song)
S = [('khana-khul-gaya_0', 'khana_khul_gaya', 'Khana Khul Gaya', '🍗', '#C2410C', '#EAB308', 14.4), ('rajai_1', 'nahi_nikalna', 'Nahi Nikalna', '🥶', '#1D4ED8', '#7C3AED', 19.0), ('meri-chai_0', 'chai_kis_ne_pi', 'Chai Kis Ne Pi', '☕', '#7C2D12', '#D97706', 15.5),
     ('kal-se-diet_0', 'kal_se_diet', 'Kal Se Diet', '🍔', '#BE185D', '#FB7185', 14.1), ('batti-gayi_0', 'batti_gayi', 'Batti Gayi', '💡', '#3F3F46', '#CA8A04', 17.6), ('wifi_1', 'password_de_de', 'Password De De', '📶', '#0F766E', '#1E3A8A', 22.7),
     ('udhaar_0', 'kal_de_doonga', 'Kal De Doonga', '💸', '#14532D', '#65A30D', 17.9), ('muchh_0', 'haye_meri_muchh', 'Haye Meri Muchh', '💈', '#7F1D1D', '#EA580C', 19.1), ('charger_1', 'charger_kithe', 'Charger Kithe', '🔋', '#4C1D95', '#DB2777', 18.3), ('selfie_1', 'ek_aur_le_le', 'Ek Aur Le Le', '📸', '#0369A1', '#EC4899', 15.3)]
def ff(*a): return subprocess.run(['ffmpeg', '-hide_banner', *a], capture_output=True, text=True).stderr
items = []
for key, n, title, emoji, c1, c2, best in S:
    f = f'{G}/{key}.m4a'; sec = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f], capture_output=True, text=True).stdout)
    e = ff('-i', f, '-af', 'silencedetect=n=-42dB:d=0.25', '-f', 'null', '-'); a, z = 0.0, sec; st = [float(x) for x in re.findall(r'silence_start: (-?[\d.]+)', e)]; en = [float(x) for x in re.findall(r'silence_end: ([\d.]+)', e)]
    if st and st[0] <= .05 and en: a = max(0, en[0] - .03)
    if st and (len(en) < len(st) or en[-1] >= sec - .15) and st[-1] > sec / 2: z = min(sec, st[-1] + .45)
    I = float(re.findall(r'I:\s+(-?[\d.]+) LUFS', ff('-i', f, '-af', 'ebur128', '-f', 'null', '-'))[-1]); d = z - a; o = f'{P}/song_{n}.m4a'
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f'{a:.3f}', '-t', f'{d:.3f}', '-i', f, '-af', f'afade=t=in:d=0.02,volume={-14 - I:.2f}dB,alimiter=limit=0.76:level=0,afade=t=out:st={d - .5:.3f}:d=0.5,aresample=48000', '-c:a', 'aac', '-b:a', '128k', '-movflags', '+faststart', '-metadata', f'title={title}', '-metadata', 'artist=ClipVerse AI Songs', o], check=True)
    b = int(max(0, min(best - a - .3, d - 20)) * 1000)
    items.append(dict(id=f'cv:song_{n}', title=title, artist='ClipVerse AI Songs', group='Funny songs', emoji=emoji, c1=c1, c2=c2, file=f'song_{n}.m4a', ms=int(d * 1000), best=b)); print(f'{title:18} cut {a:.2f}-{z:.2f} of {sec:.2f}, begins at {b / 1000:.1f}, {os.path.getsize(o) // 1024} KB')
j = json.load(open(L)); j['groups'] = ['Funny songs'] + [g for g in j['groups'] if g != 'Funny songs']; mine = {x['id'] for x in items}; j['items'] = items + [x for x in j['items'] if x['id'] not in mine]
json.dump(j, open(L, 'w'), ensure_ascii=False, indent=1); print(len(j['items']), 'in the list')
