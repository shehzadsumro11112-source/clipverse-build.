import sys; sys.path.insert(0, '/home/claude/song/py')
from list import L
import json, os, subprocess, re
D = '/home/claude/clipverse-build._/server-add/account-server/public/desi'; os.makedirs(D, exist_ok=True); items = []
for i, t, g, e, c1, c2, at in L:
    f = f'{D}/{i}.m4a'; subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', f'/home/claude/song/out/{i}.wav', '-c:a', 'aac', '-b:a', '128k', '-movflags', '+faststart', '-metadata', f'title={t}', '-metadata', 'artist=ClipVerse', f], check=True)
    d = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f], capture_output=True, text=True).stdout); items.append(dict(id='cv:' + i, title=t, group=g, emoji=e, c1=c1, c2=c2, file=i + '.m4a', ms=int(d * 1000), best=int(at * 1000)))
G = ['Dhol', 'Wedding', 'Party', 'Romantic', 'Sad', 'Sufi', 'Attitude', 'Lo-fi', 'Classical']; assert set(x['group'] for x in items) == set(G)
json.dump({'groups': G, 'artist': 'ClipVerse Beats', 'items': items}, open(D + '/list.json', 'w'), ensure_ascii=False, indent=1); print(len(items), sum(os.path.getsize(f'{D}/{x["file"]}') for x in items) // 1024, 'KB', items[0])
