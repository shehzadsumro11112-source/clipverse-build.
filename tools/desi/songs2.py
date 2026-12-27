import sys; sys.path.insert(0, '/home/claude/song/py')
from desi import *
from songs1 import OUT
# ---- small helpers for the accompaniment
def kick(s, b, g=1.0, f='bd_fat'): hit(s, 'kick', 'kit', f, b, g)
def shakers(s, b0, beats, step=.5, g=1.0):
    for q in range(int(beats / step)): hit(s, 'shak', 'shak', 'Mid_ShakerDouble_Down_rr1' if q % 2 == 0 else 'Mid_ShakerDouble_Up_rr1', b0 + q * step, g * (.9 if q % 2 == 0 else .55), pan=.35)
def bells(s, b0, beats, step=.5, g=1.0, sw=0.0):
    for q in range(int(beats / step)): hit(s, 'bells', 'ghung', 'Sleighbells_Hit_rr1_Mid' if q % 2 else 'Sleighbells_Hit_rr2_Mid', b0 + q * step + (step * sw if q % 2 else 0), g * (.8 if q % 2 == 0 else .5), dur=.5)
def tams(s, beats, g=1.0):
    for b in beats: hit(s, 'tamb', 'tamb', 'Tamb1_Hit_v2_rr1_Mid', b, g, pan=-.3)
def low(s, d): return s.sa - 24 + d + (12 if s.sa - 24 + d < 33 else 0)
def bl(s, pat, chords, b0, kind='sub', g=1.0):
    """pat: [(beat, length)] for every chord root"""
    for k, (c, n) in enumerate(chords):
        for q, l in pat:
            if q < n: s.at('bass', bass(low(s, c), l * s.b, 1, kind), (b0 + q) * s.b, g)
        b0 += n
def strs(s, chords, b0, g=1.0, octv=0):
    for c, n in chords:
        for d in c: m = s.sa + d + 12 * octv; m += 12 if m < 55 else 0; s.at('str', ens(m, n * s.b * .98, None, .8, .3, .5), b0 * s.b, g)
        b0 += n
def pads(s, chords, b0, lp=1500, g=1.0):
    for c, n in chords: s.at('pad', pad([s.sa - 12 + x for x in c], n * s.b, lp, .5, .9), b0 * s.b, g); b0 += n
def keys(s, bus, fn, chords, b0, pat, g=1.0, octv=0):
    """pat: [(beat, index of the note or 'all', length)]"""
    for c, n in chords:
        for q, i, l in pat:
            if q >= n: continue
            for j, d in enumerate(c if i == 'all' else [c[i % len(c)] + 12 * (i // len(c))]): y = fn(s.sa + d + 12 * octv, l * s.b, None, False, 1.0, False); s.at(bus, y, (b0 + q) * s.b + j * .012 + s.r.g(.005), g * (1 if q == 0 else .72) * (1 + s.r.g(.06)), (-1) ** j * .22)
        b0 += n
FX = dict(kick=dict(g=-19, lp=6000), shak=dict(g=-37, room=.1, hp=3000), claps=dict(g=-26, room=.4, hall=.1, hp=500), bells=dict(g=-36, room=.3, hp=2500), tamb=dict(g=-34, room=.3, hp=1500), pad=dict(g=-31, hall=.25, hp=140), str=dict(g=-26, hall=.35, hp=180), bell=dict(g=-36, hall=.4), crash=dict(g=-31, hall=.12, hp=300), bass=dict(g=-19, hp=34, lp=2200), tabla=dict(g=-20, room=.18, hall=.08), dhol=dict(g=-17, room=.25, hall=.05, eq=[(95, 3, .8), (320, -2.5, 1), (3300, 2, .8)], comp=(-16, 2.5, .004, .09)), dholak=dict(g=-19, room=.2, hall=.06, eq=[(100, 2, .9)]),
          flute=dict(g=-16.5, hall=.32, room=.08, comp=(-18, 2, .01, .15)), violin=dict(g=-17, hall=.34, room=.1, hp=180), harm=dict(g=-18, hall=.16, room=.15), santoor=dict(g=-19, hall=.24, room=.1, hp=250), zither=dict(g=-18.5, hall=.24, room=.1, hp=120), piano=dict(g=-21, hall=.22, hp=70), harp=dict(g=-22, hall=.22, hp=110), shehnai=dict(g=-16.5, hall=.2, room=.2, hp=250), tumbi=dict(g=-17.5, room=.2, hall=.06, hp=250), rubab=dict(g=-17, room=.18, hall=.12, hp=100), cello=dict(g=-27, hall=.25, hp=50), brass=dict(g=-22, hall=.22, hp=60), tanpura=dict(g=-33, hall=.12, hp=90, lp=6000), ep=dict(g=-21, hall=.12, room=.1), snare=dict(g=-24, room=.25, hall=.08), hat=dict(g=-34, hp=4000), vinyl=dict(g=-47, hp=300), sweep=dict(g=-33, hall=.2, hp=200))
def fin(s, name, lufs=-13, **ch):
    lv = {k: dict(FX.get(k, dict(g=-22, hall=.1))) for k in s.bus}
    for k, v in ch.items(): lv.setdefault(k, {}).update(v)
    s.mix(lv, f'{OUT}/{name}.wav', lufs)
CH = lambda *l: [(list(c), 4) for c in l]
def bhangra_fire():
    s = Song(104, 72, 62, 21, 1.4); sw = .3
    riff = "S:.5 S:.25 g:.25 S:.5 m:.5 g:.5 S:.5 n,:.5 S:.5 | S:.5 S:.25 g:.25 S:.5 P:.5 m:.5 g:.5 S:.5 n,:.5"; r2 = "P:.5 P:.25 n:.25 P:.5 m:.5 g:.5 m:.5 P:1 | S':.5 n:.5 P:.5 m:.5 g:.5 m:.25 g:.25 S:1"
    tune(s, 'tumbi', tumbi, riff, 0, 1, 1.0, swing=.25, loose=.003, legato=.9)
    for r in range(3): tune(s, 'tumbi', tumbi, riff, 8 + r * 16, 1, 1.0, swing=.25, loose=.003, legato=.9); tune(s, 'tumbi', tumbi, r2, 16 + r * 16, 1, 1.0, swing=.25, loose=.003, legato=.9)
    tune(s, 'tumbi', tumbi, riff + " | " + riff, 56, 1, 1.0, swing=.25, loose=.003, legato=.9)
    for k in range(2, 18):
        p = ['D n n n n D D n', 'D n n n n D D n', 'D n n D n D D n', 'D n D n D D n n'][k % 4]
        if k == 9: p = 'D . . D . D D .'
        drums(s, 'dhol', dhol, p, k * 4, .5, 1, swing=sw)
        for h in (1, 3, 5, 7): s.beat('dhol', dhol('r', h + k), k * 4 + h * .5 + .5 * sw + .13, .6)
        for q in (0, 1, 2, 3): kick(s, k * 4 + q, 1.0 if k >= 4 else .0001, 'bd_haus')
        for q in (1, 3): clap(s, k * 4 + q, 1.0)
        bells(s, k * 4, 4, .5, 1, sw)
    roots = [0, 0, -2, 3, 0, 0, -4, -2] * 2
    for k in range(4, 18): d = roots[k % 8]; s.at('bass', bass(low(s, d), .9 * s.b, 1, 'sub'), k * 4 * s.b, 1); s.at('bass', bass(low(s, d), .4 * s.b, 1, 'sub'), (k * 4 + 1.5) * s.b, .9); s.at('bass', bass(low(s, d) , .9 * s.b, 1, 'sub'), (k * 4 + 2.5 + .0) * s.b, 1)
    tune(s, 'harm', harmonium, "S:3 g:1 | m:2 g:1 n,:1 | S:3 P:1 | m:1 g:1 S:2 | S:3 g:1 | m:2 P:2 | n:2 P:1 m:1 | g:1 n,:1 S:2", 24, 0, 1.0); tune(s, 'harm', harmonium, "S:3 g:1 | m:2 g:1 n,:1 | S:3 P:1 | m:1 g:1 S:2", 56, 0, 1.0)
    for k in (8, 24, 40, 56): hit(s, 'crash', 'kit', 'drum_splash_hard', k, 1)
    s.beat('dhol', dhol('D', 1), 72, 1.2); clap(s, 72); kick(s, 72, 1, 'bd_haus'); fin(s, 'bhangra_fire', -11.5, dhol=dict(g=-16.5), harm=dict(g=-23), kick=dict(g=-20), bass=dict(g=-18.5, duck='kick', duckby=.4))
def mehndi_night():
    s = Song(108, 64, 60, 22, 1.6)
    A = "S:.5 R:.5 G:.5 m:.5 P:1 P:1 | D:.5 P:.5 m:.5 G:.5 m:2 | m:.5 G:.5 R:.5 S:.5 R:1 G:1 | R:.5 S:.5 N,:.5 R:.5 S:2"; Bq = "P:1 S':1 S':1 N:.5 D:.5 | N:1 D:1 P:2 | D:.5 P:.5 m:.5 G:.5 m:1 P:1 | G:.5 m:.5 R:.5 N,:.5 S:2"
    for at, m in ((4, A), (20, Bq), (36, A), (52 - 4 + 4, Bq)): tune(s, 'harm', harmonium, m, at, 0, 1.0, legato=1.0)
    tune(s, 'santoor', santoor, "-:2 G':.5 R':.5 S':1 | -:2 P:.5 D:.5 S':1 | -:2 S':.5 N:.5 D:1 | -:2 P:.5 m:.5 G:1", 20, 0, .8, .25); tune(s, 'santoor', santoor, A, 36, 1, .7, .25)
    drums(s, 'dholak', dholak, 'D.nnG.n.N.nnG.nt', 0, .25, 1, swing=.12)
    for k in range(1, 17): drums(s, 'dholak', dholak, ['D.ntG.n.D.nnG.nt', 'D.ntG.n.N.nnG.nt', 'D.ntG.n.D.nnG.nt', 'D.nnG.DnG.nnGnnt'][k % 4], k * 4, .25, 1, swing=.12)
    for k in range(1, 17):
        for q in (1, 3): clap(s, k * 4 + q, .9 if k > 4 else .5)
        for q in (0, 2): hit(s, 'manj', 'manj', 'HB_1', k * 4 + q, .7, dur=.6)
        bells(s, k * 4, 4, .5, .8, .1)
    C = [(0, 4), (5, 4), (7, 4), (0, 4)] * 4; bl(s, [(0, 1.2), (2.5, .8)], C[:15], 4, 'pluck')
    fin(s, 'mehndi_night', -13, harm=dict(g=-17.5), santoor=dict(g=-22), manj=dict(g=-37, hall=.2, hp=1500), bass=dict(g=-22))
def grooms_ride():
    s = Song(112, 72, 62, 23, 1.6); sw = .16
    A = "S:1.5 R:.5 g>R:1 S:1 | P:1.5~ m:.5 g:1 R:1 | m:1 P:.5 m:.5 g:1 R:1 | S:.5 R:.5 n,:1 S:2~"; Bq = "P:1 /d:.5 P:.5 m:1 P:1 | S':2~ /n:1 d:1 | P:1 /d:.5 P:.5 m:1 g:1 | R:.5 g:.5 R:.5 n,:.5 S:2~"
    for at, m in ((8, A), (24, A), (40, Bq), (56, Bq)): tune(s, 'shehnai', shehnai, m, at, 0, 1.0)
    for k in range(0, 18):
        p = ['D n D n D D n n', 'D n D n D D n D', 'D n D n D D n n', 'D D n D D n D D'][k % 4]; drums(s, 'dhol', dhol, p, k * 4, .5, 1 if k > 1 else .9, swing=sw)
        for h in (1, 3, 5, 7): s.beat('dhol', dhol('r', h + k), k * 4 + h * .5 + .22, .5)
        if k >= 2: tams(s, [k * 4 + 1, k * 4 + 3], 1); bells(s, k * 4, 4, .5, .9)
        if k >= 10:
            for q in (1, 3): clap(s, k * 4 + q, .9)
    for at in (24, 40, 56): 
        for i, (d, n) in enumerate([(0, 4), (7, 4), (5, 4), (0, 4)]):
            for q in (0, 1.5, 2.5): y = add((play('trom', s.sa - 12 + d - (12 if d > 5 else 0), .42 * s.b * 1.4, None, att=.012, rel=.08), 1), (play('trom', s.sa - 12 + d + 7 - (12 if d > 5 else 0), .42 * s.b * 1.4, None, att=.012, rel=.08), .7)); s.at('brass', y, (at + i * 4 + q) * s.b, 1 if q == 0 else .75, -.2)
    for k in (8, 24, 40, 56): hit(s, 'crash', 'kit', 'drum_splash_hard', k, 1)
    s.beat('dhol', dhol('D', 1), 72, 1.2); hit(s, 'crash', 'kit', 'drum_splash_hard', 72, 1); fin(s, 'grooms_ride', -12, brass=dict(g=-24), dhol=dict(g=-17.5))
def rose_letter():
    s = Song(76, 48, 62, 24, 2.6); s.hall = 2.6
    c = CH([0, 4, 7, 11], [-3, 0, 4, 7], [5 - 12, -3, 0, 4], [-5, -1, 2, 7]); P = [(0, 0, 1.4), (.5, 1, 1), (1, 2, 1), (1.5, 3, 1), (2, 4, 1.4), (2.5, 3, 1), (3, 2, 1), (3.5, 1, .8)]
    keys(s, 'piano', piano, c * 3, 0, P, 1.0); strs(s, [(x[1:], n) for x, n in c * 2], 16, .8)
    tune(s, 'violin', violin, "-:1 P:1 /S':1.5~ N:.5 | /D:1.5 P:.5 /G:2~ | -:1 G:.5 m:.5 /P:1.5~ D:.5 | /P:.5 m:.5 G:.5 R:.5 /R:2~", 8, 0, 1.0, -.1); tune(s, 'violin', violin, "G':1.5~ R':.5 /S':1 N:1 | /D:.5 N:.5 S':1 /N:.5 D:.5 P:1 | m:1 /D:1 S':1 /R':1 | /S':.5 N:.5 D:.5 N:.5 /S':2~", 24, 0, 1.0, -.1)
    tune(s, 'flute', bansuri, "P:1 /S':3~ | D:1 /G:3~ ", 40, 0, .8, .15)
    for k in range(4, 11): bols(s, 'tabla', 'dha - te na tin - na - ge - na te dhin - na -', k * 4, .25, .9)
    for i in range(12): s.at('bass', bass(low(s, [0, -3, 5, 7][i % 4]), 3.4 * s.b, 1, 'pluck'), i * 4 * s.b, 1)
    fin(s, 'rose_letter', -14, bass=dict(g=-24), tabla=dict(g=-25), flute=dict(g=-21), piano=dict(g=-20))
def moonlight_boat():
    s = Song(84, 48, 60, 25, 2.6); s.hall = 2.6
    c = CH([0, 4, 7, 12], [2, 6, 9, 14], [-3, 0, 4, 9], [-5, -1, 2, 7])
    keys(s, 'harp', harp, c * 3, 0, [(0, 0, 1), (.5, 1, 1), (1, 2, 1), (1.5, 3, 1), (2, 2, 1), (2.5, 3, 1), (3, 1, 1), (3.5, 2, 1)], 1.0)
    A = "N,:.5 R:.5 G:1.5 M:.5 P:1 | M>P:1 G:1 R:2~ | G:.5 M:.5 D:1 N>D:1 P:1 | M:.5 G:.5 R:.5 N,:.5 S:2~"; tune(s, 'zither', zither, A, 8, 0, 1.0, .1); tune(s, 'flute', bansuri, "P:1 /N:1 /S':2~ | /N:.5 D:.5 P:1 /M:.5 G:1.5~ | G:.5 M:.5 /D:1 /N:1 R':1 | /N:.5 D:.5 /P:3~", 24, 0, 1.0, -.1); tune(s, 'zither', zither, "G:.5 R:.5 S:3~ | -:4", 40, 0, 1.0, .1)
    strs(s, [(x[1:], n) for x, n in c * 2], 16, .8)
    for k in range(2, 11): bols(s, 'tabla', 'dha - ge na dhin - na ge tin - ke na dhin - na -', k * 4, .25, .9)
    for i in range(12): s.at('bass', bass(low(s, [0, 2, -3, 7][i % 4]), 3 * s.b, 1, 'pluck'), i * 4 * s.b, 1)
    hit(s, 'bell', 'manj', 'Fing_Cymb', 8, .8); hit(s, 'bell', 'manj', 'Fing_Cymb', 24, .8); s.bus['zither'] = taraf(s.bus['zither'], 48, [0, 2, 4, 6, 7, 9, 11], .06)
    fin(s, 'moonlight_boat', -14, bass=dict(g=-24), tabla=dict(g=-24))
def broken_promise():
    s = Song(68, 44, 62, 26, 3.0); s.hall = 3.0
    c = CH([0, 3, 7, 12], [-4, 0, 3, 8], [-7, 0, 5, 8], [-2, 1, 5, 10]); keys(s, 'piano', piano, c * 2 + c[:2] + CH([0, 3, 7, 12]), 0, [(0, 0, 2), (0, 2, 2), (1, 3, 1), (2, 1, 1.5), (3, 2, 1)], 1.0)
    tune(s, 'violin', violin, "-:.5 P:1 /d:.5 /P:1.5~ m:.5 | /g:1.5 m:.5 /g:.5 r:1.5~ | -:.5 g:.5 m:1 /d:1.5~ P:.5 | /m:.5 g:.5 r:1 /S:2~", 4, 0, 1.0, -.05); tune(s, 'violin', violin, "S':1.5~ /r':.5 /S':.5 n:.5 d:1 | /P:1 d:.5 n:.5 /d:2~ | P:.5 d:.5 /P:.5 m:.5 g:1 m:1 | /g:.5 r:.5 /S:3~", 20, 0, 1.0, -.05)
    tune(s, 'flute', bansuri, "-:1 g:1 /r:1 /S:3~", 36, 0, .8, .1); strs(s, [(x[:3], n) for x, n in c + c[:2]], 16, .8)
    for i in range(11): s.at('cello', play('cellos', s.sa - 12 + [0, -4, -7, -2][i % 4], 3.9 * s.b, None, (0, 5, 0), att=.35, rel=.6), i * 4 * s.b, 1)
    for k in range(5, 9): bols(s, 'tabla', 'dha - - - dhin - - na tin - - - na - ge ke', k * 4, .25, .85)
    fin(s, 'broken_promise', -15, tabla=dict(g=-27), piano=dict(g=-19.5))
def lonely_road():
    s = Song(74, 48, 60, 27, 2.4)
    c = CH([0, 3, 7, 10], [-4, 0, 3, 7], [3 - 12, -2, 3, 7], [-2, 2, 5, 10]); keys(s, 'ep', ep, c * 3, 0, [(0, 'all', 1.8), (2.5, 'all', 1.2)], 1.0)
    tune(s, 'flute', bansuri, "-:1 g:.5 m:.5 P:2~ | /n:1 P:.5 m:.5 /g:2~ | -:1 P:.5 n:.5 /S':1.5~ n:.5 | /P:.5 m:.5 g:.5 R:.5 /S:2~", 8, 0, 1.0); tune(s, 'flute', bansuri, "S':1.5~ n:.5 /P:1 m:1 | /g:1 m:.5 P:.5 /P:2~ | n:.5 S':.5 /R':1 /S':1 n:1 | /P:1 m:.5 g:.5 /m:2~", 24, 0, 1.0); tune(s, 'flute', bansuri, "-:1 g:1 /R:.5 /S:3.5~", 40, 0, .9)
    for k in range(2, 11):
        for q in (0, 2.75): kick(s, k * 4 + q, 1.0 if q == 0 else .7, 'bd_fat')
        hit(s, 'snare', 'kit', 'sn_dub', k * 4 + 1, .8, dec=.25); hit(s, 'snare', 'kit', 'sn_dub', k * 4 + 3, .9, dec=.25)
        for q in range(8): hit(s, 'hat', 'kit', 'hat_zild', k * 4 + q * .5 + (.09 if q % 2 else 0), .8 if q % 2 == 0 else .5, dec=.12)
        bols(s, 'tabla', '- - - - - te na - - - - - - ge na te', k * 4, .25, .8)
    bl(s, [(0, 1.5), (2.75, 1)], [(x[0], n) for x, n in c * 2 + c[:3]], 4, 'sub', 1); v = smp('kit', 'vinyl_hiss.flac')
    for i in range(int(s.len / 5) + 1): s.at('vinyl', v[:int(5.4 * SR)], i * 5.0, 1)
    fin(s, 'lonely_road', -14, tabla=dict(g=-29), bass=dict(g=-21))
def sufi_circle():
    s = Song(110, 72, 62, 28, 1.8)
    A = "S:1 S:.5 R:.5 g:1 g:1 | m:.5 g:.5 R:1 g:2 | g:.5 m:.5 P:1 P:1 m:1 | g:.5 m:.5 g:.5 R:.5 S:2"; Bq = "P:1 P:.5 d:.5 n:1 n:1 | S':1 n:.5 d:.5 P:2 | d:.5 P:.5 m:1 P:.5 m:.5 g:1 | m:.5 g:.5 R:.5 n,:.5 S:2"
    for at, m in ((0, A), (16, A), (32, Bq), (48, Bq)): tune(s, 'harm', harmonium, m, at + (0 if at else 0), 0, 1.0)
    tune(s, 'harm', harmonium, "S:.5 R:.5 g:.5 R:.5 S:1 S:1 | S:.5 R:.5 g:.5 R:.5 S:1 S:1", 64, 0, 1.0)
    for k in range(18): s.at('dr', play('harms', s.sa - 12 + (0 if k % 2 == 0 else 0), 4 * s.b, None, (0, 5, 0), att=.05, rel=.1), k * 4 * s.b, .7); s.at('dr', play('harms', s.sa - 5, 4 * s.b, None, (0, 5, 0), att=.05, rel=.1), k * 4 * s.b, .5)
    for k in range(2, 18): bols(s, 'tabla', ['dha - dhin na dha te>te dhin na dha - tin na dha te>te dhin na', 'dha - dhin na dha te>te dhin na dha ge>na tin na dha>te te>dha dhin na'][k % 2], k * 4, .25, 1); drums(s, 'dholak', dholak, 'D.n.D.n.D.n.G.nt', k * 4, .25, .8)
    for k in range(4, 18):
        for q in (0, 1, 2, 3): clap(s, k * 4 + q, 1.0 if q % 2 else .7)
    fin(s, 'sufi_circle', -12.5, dr=dict(g=-28, hall=.15, lp=3000), dholak=dict(g=-23), harm=dict(g=-16.5))
def desert_caravan():
    s = Song(96, 64, 57, 29, 2.0)
    A = "S:.5 S:.5 r:.5 G:.5 m:1 G:1 | r:.5 G:.5 r:.5 S:.5 S:2 | P:.5 P:.5 d:.5 P:.5 m:.5 G:.5 m:1 | G:.5 m:.5 G:.5 r:.5 S:2"; Bq = "S':1 S':.5 n:.5 d:.5 P:.5 d:1 | P:.5 d:.5 P:.5 m:.5 G:2 | m:.5 G:.5 r:.5 G:.5 m:1 P:1 | m:.5 G:.5 r:.5 G:.5 S:2"
    for at, m in ((4, A), (20, A), (36, Bq), (52 - 4, A)): tune(s, 'rubab', rubab, m, at, 0, 1.0, loose=.005)
    for i in range(int(64 / .5)):
        if i % 4 in (1, 3): s.beat('rubab', rubab(s.sa - 0, .3 * s.b, None, False, 1, False), i * .5 + .25, .28)
    tune(s, 'flute', bansuri, "-:2 S':1 /r':1 | /S':.5 n:.5 d:1 /P:2~ | -:2 d:1 /n:1 | /d:.5 P:.5 m:.5 G:.5 /m:2~", 20, 0, .9, .1); tune(s, 'flute', bansuri, "G':1.5~ /r':.5 /S':2~ | /n:.5 d:.5 /P:3~", 48, 0, .9, .1)
    for k in range(16):
        for q, f, g, sm in ((0, 'HDrumL_Hit_v3_rr1_Sum', 1, 0), (1.5, 'HDrumS_HitMuted_v3_rr1_Sum', .5, 1), (2, 'HDrumL_Hit_v2_rr1_Sum', .7, 0), (3, 'HDrumS_Hit_v3_rr1_Sum', .7, 1), (3.5, 'HDrumS_HitMuted_v2_rr1_Sum', .5, 1)): hit(s, 'frame', 'frame', f, k * 4 + q, g, sm)
        if k >= 4: drums(s, 'darb', lambda c, i: shot('darb', {'d': 'Darbuka_1_hit_vl2_rr1', 't': 'Darbuka_2_hit_vl2_rr1', 'k': 'Darbuka_2_hit_vl1_rr2', 's': 'Darbuka_5_hit_vl2_rr1'}[c]), 'd.tkt.d.d.tkt.kk', k * 4, .25, 1)
        if k >= 2: shakers(s, k * 4, 4, .5, .8)
    for i in range(16): s.at('pad', pad([s.sa - 12, s.sa - 5, s.sa], 4 * s.b, 900, .4, .6), i * 4 * s.b, .8)
    fin(s, 'desert_caravan', -13, frame=dict(g=-20, hall=.14, room=.15), darb=dict(g=-23, room=.2, hall=.08), pad=dict(g=-33), flute=dict(g=-20))
def boss_entry():
    s = Song(140, 80, 60, 30, 1.6)
    rf = "S:1 -:.5 S:.5 g:.5 R:.5 S:1 | n,:1 -:.5 n,:.5 R:.5 S:.5 n,:1 | d,:1 -:.5 d,:.5 S:.5 n,:.5 d,:1 | P,:1 P,:1 n,:1 R:1"
    for at in (0, 16, 32, 48, 64): tune(s, 'zither', zither, rf, at, 0, 1.0, loose=.003)
    for at in (32, 48, 64):
        for i, d in enumerate([0, -2, -4, -5]):
            for m, g in ((s.sa - 12 + d, 1), (s.sa - 24 + d, .8), (s.sa - 12 + d + 7, .5)): s.at('brass', play('trom', max(m, 32), 1.2 * s.b, [(0, -.5), (.08, 0)], att=.02, rel=.15), (at + i * 4) * s.b, g); s.at('brass', play('trom', max(m, 32), .5 * s.b, None, att=.015, rel=.1), (at + i * 4 + 2.5) * s.b, g * .8)
    for k in range(4, 20):
        d = [0, -2, -4, -5][k % 4]
        for q, l in ((0, 1.6), (2.5, 1.2)): s.at('bass', bass(low(s, d) - 0, l * s.b * 1.4, 1, '808'), (k * 4 + q) * s.b, 1 if q == 0 else .85)
        kick(s, k * 4, 1, 'bd_808'); kick(s, k * 4 + 2.5, .8, 'bd_808'); kick(s, k * 4 + .75, .5, 'bd_808') if k % 2 else None
        hit(s, 'snare', 'kit', 'elec_hi_snare', k * 4 + 2, 1, dec=.3); clap(s, k * 4 + 2, 1)
        for q in range(8 if k % 4 != 3 else 6): hit(s, 'hat', 'kit', 'hat_cab', k * 4 + q * .5, .9 if q % 2 == 0 else .6, dec=.09)
        if k % 4 == 3:
            for q in range(6): hit(s, 'hat', 'kit', 'hat_cab', k * 4 + 3 + q / 6, .5 + q * .08, dec=.07)
    for k in range(8, 20): drums(s, 'dhol', dhol, 'D..n..D.n.D.n...', k * 4, .25, .8)
    for at in (16, 32, 48, 64): hit(s, 'sweep', 'kit', 'misc_cineboom', at, 1, dur=3); hit(s, 'crash', 'kit', 'drum_splash_hard', at, 1)
    s.bus['zither'] = sat(s.bus['zither'] / np.abs(s.bus['zither']).max(), 2.2); fin(s, 'boss_entry', -11.5, zither=dict(g=-18, hall=.16), brass=dict(g=-21), bass=dict(g=-16, lp=1500, duck='kick', duckby=.25), dhol=dict(g=-23), kick=dict(g=-19), sweep=dict(g=-26))
def lion_walk():
    s = Song(90, 56, 62, 31, 1.8); sw = .0
    for k in range(14):
        drums(s, 'dhol', dhol, ['D..nD.n.D..nD.nn', 'D..nD.n.D.D.D.nn'][k % 2], k * 4, .25, 1)
        if k >= 2:
            d = [0, 0, -2, 1][k % 4]
            for q, l in ((0, .8), (.75, .4), (2, .8), (2.75, .4)):
                for m, g in ((s.sa - 12 + d, 1), (s.sa - 24 + d, .8)): s.at('cello', play('cellos', max(36, m), l * s.b, None, att=.012, rel=.09), (k * 4 + q) * s.b, g * (1 if q in (0, 2) else .75))
        if k >= 4:
            for q in (1, 3): clap(s, k * 4 + q, 1); hit(s, 'snare', 'kit', 'sn_dolf', k * 4 + q, .9, dec=.35)
            kick(s, k * 4, 1, 'bd_klub'); kick(s, k * 4 + 1.5, .7, 'bd_klub'); kick(s, k * 4 + 2, .9, 'bd_klub')
        if k >= 6:
            for m, g in ((0, 1), (7, .7)): s.at('brass', play('trom', s.sa - 12 + [0, 0, -2, 1][k % 4] + m, 1.5 * s.b, [(0, -.6), (.1, 0)], att=.02, rel=.2), k * 4 * s.b, g)
    m1 = "-:.5 S':.5 S':.5 n:.5 S':.5 r':.5 S':1 | n:.5 d:.5 n:.5 S':.5 /P:2~"; m2 = "-:.5 P:.5 d:.5 n:.5 /S':1.5~ r':.5 | /g':.5 r':.5 S':.5 n:.5 /S':2~"
    for at, m in ((8, m1), (16, m1), (24, m2), (32, m1), (40, m2), (48, m2)): tune(s, 'shehnai', shehnai, m, at, 0, 1.0)
    for at in (8, 16, 24, 40): hit(s, 'crash', 'kit', 'drum_splash_hard', at, 1); hit(s, 'sweep', 'kit', 'misc_cineboom', at, .9, dur=3)
    s.beat('dhol', dhol('D', 1), 56, 1.2); hit(s, 'sweep', 'kit', 'misc_cineboom', 56, 1, dur=3); fin(s, 'lion_walk', -11.5, cello=dict(g=-19, hall=.12, hp=55), brass=dict(g=-22), shehnai=dict(g=-18), sweep=dict(g=-27))
def chai_lofi():
    s = Song(78, 48, 62, 32, 2.0)
    c = CH([2, 5, 9, 12], [-5, 2, 5, 11], [0, 4, 7, 11], [-3, 0, 4, 7]); keys(s, 'ep', ep, c * 3, 0, [(0, 'all', 1.6), (1.75, 'all', .5), (2.75, 'all', 1)], 1.0)
    A = "-:.5 D:.5 S':1 /N:.5 D:.5 P:1 | -:.5 P:.5 D:.5 N:.5 /P:2 | -:.5 G:.5 P:1 /D:.5 P:.5 G:1 | R:.5 G:.5 R:.5 D,:.5 S:2"; tune(s, 'zither', zither, A, 8, 0, 1.0, .15, loose=.014); tune(s, 'zither', zither, A, 32, 0, 1.0, .15, loose=.014); tune(s, 'flute', bansuri, "D:1.5~ P:.5 /m:1 G:1 | /R:1 G:.5 m:.5 /P:2~ | P:1 /N:1 /D:.5 P:1.5 | /G:1 R:.5 /S:2.5~", 24, 0, .85, -.15)
    for k in range(1, 12):
        for q, g in ((0, 1), (1.62, .6), (2.5, .8)): kick(s, k * 4 + q, g, 'bd_fat')
        for q in (1, 3): hit(s, 'snare', 'kit', 'sn_dub', k * 4 + q + .02, .9, dec=.22); hit(s, 'snare', 'kit', 'perc_snap', k * 4 + q + .02, .5)
        for q in range(8): hit(s, 'hat', 'kit', 'hat_tap', k * 4 + q * .5 + (.11 if q % 2 else 0), .8 if q % 2 == 0 else .5, dec=.12)
        if k % 2: bols(s, 'tabla', '- - - - - - na te - - ge - - - na -', k * 4, .25, .8)
    bl(s, [(0, 1.4), (1.62, .7), (2.5, 1.2)], [(x[0], n) for x, n in c * 3][1:], 4, 'sub', 1); v = smp('kit', 'vinyl_hiss.flac')
    for i in range(int(s.len / 5) + 1): s.at('vinyl', v[:int(5.4 * SR)], i * 5.0, 1)
    fin(s, 'chai_lofi', -14, ep=dict(g=-19.5, lp=3800), zither=dict(g=-20, lp=5000), tabla=dict(g=-29), bass=dict(g=-20), snare=dict(lp=6500, g=-25))
def tabla_talk():
    s = Song(100, 64, 60, 33, 1.6); at = 0
    T = "dha dhin dhin dha dha dhin dhin dha dha tin tin na na dhin dhin dha"; Q = "dha te>te dha te>te dha dha tin na na te>te na te>te dha dha dhin na"; K = "dha>te te>dha te>te dha>dha te>te dha>ge tin>na ke>na na>te te>na te>te dha>dha te>te dha>ge dhin>na ge>na"; X = "dha>ge>te>te dha>ge>dhi>na dha>ge>te>te ke>te>dha>ge na>ge>te>te dha>ge>dhi>na dha>ge>te>te ke>te>dha>ge"
    for t, st in ((T, .5), (T, .5), (Q, .5), (K, .5), (Q, .5), (K, .5)): at += bols(s, 'tabla', t, at, st, 1)
    at += bols(s, 'tabla', X, at, 1, 1.0); 
    tihai = "dha>te te>dha te>te dha - dha>te te>dha te>te dha - dha>te te>dha te>te dha - -"; at += bols(s, 'tabla', tihai, at, .5, 1.05)
    A = "S:1 G:1 P:1 G:1 | m:1 P:1 G:2 | R:1 G:1 m:1 R:1 | N,:1 R:1 S:2"
    for r in range(4): tune(s, 'harm', harmonium, A, r * 16, 0, 1.0)
    tanpura(s, 0, 63); fin(s, 'tabla_talk', -13, tabla=dict(g=-15.5, room=.2, hall=.06), harm=dict(g=-27), tanpura=dict(g=-34))
def party_drop():
    s = Song(126, 96, 61, 34, 1.6)
    c = CH([0, 3, 7], [-4, 0, 3], [3 - 12, -2, 3], [-2, 2, 5]); H = "S':.5 S':.5 n:.5 S':.5 g':.5 R':.5 S':1 | d:.5 d:.5 P:.5 d:.5 S':.5 n:.5 d:1 | n:.5 n:.5 d:.5 n:.5 R':.5 S':.5 n:1 | R':.5 S':.5 n:.5 P:.5 n:1 S':1"
    for at in (0, 32, 48, 80): tune(s, 'santoor', santoor, H, at, 0 if at else 0, 1.0, loose=.002)
    for at in (32, 48, 80): tune(s, 'tumbi', tumbi, H, at, 0, 1.0, loose=.002, legato=.9)
    tune(s, 'flute', bansuri, "g:2~ /R:1 S:1 | /d:3~ P:1 | /g:2~ m:1 P:1 | /n:2~ /P:2~", 64, 0, 1.0); pads(s, c * 6, 0, 1400, 1.0)
    for b in range(16, 32): kick(s, b, .8, 'bd_haus')
    for i in range(32): hit(s, 'snare', 'kit', 'sn_dolf', 24 + i * .25, .25 + i * .02, dec=.2)
    for blk in (32, 48, 80):
        for b in range(16):
            kick(s, blk + b, 1, 'bd_haus'); hit(s, 'hat', 'kit', 'drum_cymbal_open', blk + b + .5, .7, dec=.25)
            if b % 2: clap(s, blk + b, 1); hit(s, 'snare', 'kit', 'sn_dolf', blk + b, .8, dec=.3)
        for k in range(4):
            drums(s, 'dhol', dhol, 'D.nnD.nnD.nnD.Dn', blk + k * 4, .25, .9); d = [0, -4, 3, -2][k]
            for q in range(4): s.at('bass', bass(low(s, d), .42 * s.b, 1, 'sub'), (blk + k * 4 + q + .5) * s.b, 1)
        hit(s, 'crash', 'kit', 'drum_splash_hard', blk, 1); hit(s, 'sweep', 'kit', 'misc_cineboom', blk, .8, dur=2.5)
    for k in range(4): drums(s, 'dholak', dholak, 'D.nnG.n.D.nnG.nt', 64 + k * 4, .25, .9)
    fin(s, 'party_drop', -11, bass=dict(g=-17.5, duck='kick', duckby=.5), pad=dict(g=-27, duck='kick', duckby=.6), santoor=dict(g=-19.5), tumbi=dict(g=-21), dhol=dict(g=-20.5), kick=dict(g=-17.5), sweep=dict(g=-30))
def festival_colors():
    s = Song(120, 80, 62, 35, 1.6)
    A = "P:.5 D:.5 P:.5 m:.5 G:1 P:1 | m:.5 P:.5 m:.5 G:.5 R:1 m:1 | G:.5 m:.5 G:.5 R:.5 S:1 G:1 | R:.5 G:.5 m:.5 P:.5 P:2"; Bq = "S':1 N:.5 D:.5 P:1 D:.5 N:.5 | S':1 R':.5 S':.5 N:1 P:1 | D:.5 N:.5 D:.5 P:.5 m:1 P:1 | G:.5 m:.5 R:.5 N,:.5 S:2"
    c = CH([0, 4, 7], [5 - 12, 0, 5], [-3, 0, 4], [-5, -1, 2])
    for at, m in ((0, A), (16, A), (32, Bq), (48, A), (64, Bq)): tune(s, 'flute', bansuri, m, at, 0, 1.0, loose=.004)
    for at, m in ((16, A), (48, A), (64, Bq)): tune(s, 'santoor', santoor, m, at, 0 if m == Bq else 1, .8, .2, loose=.003)
    keys(s, 'harp', harp, c * 5, 0, [(0, 0, .5), (.5, 1, .5), (1, 2, .5), (1.5, 1, .5), (2, 0, .5), (2.5, 1, .5), (3, 2, .5), (3.5, 1, .5)], .8)
    for k in range(1, 20):
        drums(s, 'dholak', dholak, ['D.nnG.n.D.nnG.nt', 'D.nnG.nnD.D.G.nt'][k % 2], k * 4, .25, 1); shakers(s, k * 4, 4, .5)
        for q in (1, 3): clap(s, k * 4 + q, .9)
        if k >= 4:
            for q in range(4): kick(s, k * 4 + q, 1, 'bd_haus')
            tams(s, [k * 4 + .5, k * 4 + 1.5, k * 4 + 2.5, k * 4 + 3.5], .8)
    bl(s, [(0, .8), (1.5, .4), (2, .8), (3.5, .4)], [(x[0], n) for x, n in c * 4], 16, 'pluck', 1); strs(s, [(x, n) for x, n in c * 3], 32, .7)
    for k in (16, 32, 48, 64): hit(s, 'crash', 'kit', 'drum_splash_hard', k, 1)
    fin(s, 'festival_colors', -12, flute=dict(g=-17), kick=dict(g=-21), str=dict(g=-28))
ALL = [bhangra_fire, mehndi_night, grooms_ride, rose_letter, moonlight_boat, broken_promise, lonely_road, sufi_circle, desert_caravan, boss_entry, lion_walk, chai_lofi, tabla_talk, party_drop, festival_colors]
if __name__ == '__main__':
    import time
    for f in ([globals()[n] for n in sys.argv[1:]] or ALL): t = time.time(); f(); print(f.__name__, round(time.time() - t, 1), 's', flush=True)
