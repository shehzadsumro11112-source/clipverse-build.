import sys; sys.path.insert(0, '/home/claude/song/py')
from desi import *
OUT = B + '/out'; os.makedirs(OUT, exist_ok=True)
def wedding_dhol():
    """dhol alone: chaal, a turn after every fourth bar, claps and bells join, a break, everything once more"""
    s = Song(102, 64, 62, 4, 1.6); sw = .30
    chaal = 'D n n n n D D n'; var = 'D n n D n D D n'; roll = 'D n D n n n n n'; stop = 'D . . D . D D .'
    bar = 0
    def b(p, g=1.0): nonlocal bar; drums(s, 'dhol', dhol, p, bar * 4, .5, g, swing=sw); bar += 1
    b('D . . . D . D .', .95); b(stop)
    for q in range(2): b(chaal); b(chaal); b(var); b(roll)
    for q in range(4):
        at = (2 + q * 2) * 4
    b(stop); b('D D D . D D D .')
    for q in range(1): b(chaal, 1.05); b(var, 1.05); b(chaal, 1.05); b('D D n D D n D D', 1.08)
    # soft sticks in between make it roll
    for k in range(2, 16):
        if k in (10, 11): continue
        for h in (1, 3, 5, 7): s.beat('dhol', dhol('r', h + k), k * 4 + h * .5 + .5 * sw + .13, .55 + .2 * (h in (3, 7)), 0, .004)
    for k in range(6, 16):
        for q in (1, 3): clap(s, k * 4 + q, .9)
    for k in range(2, 16):
        for q in range(8): hit(s, 'bells', 'ghung', 'Sleighbells_Hit_rr1_Mid' if q % 2 else 'Sleighbells_Hit_rr2_Mid', k * 4 + q * .5 + (.5 * sw if q % 2 else 0), .8 if q % 2 == 0 else .5, dur=.5)
    for k in (2, 6, 12): hit(s, 'crash', 'kit', 'drum_splash_hard', k * 4, 1.0)
    s.beat('dhol', dhol('D', 1), 64, 1.2); hit(s, 'crash', 'kit', 'drum_splash_hard', 64, 1.0); clap(s, 64, 1.0)
    s.mix({'dhol': dict(g=-15, room=.28, hall=.05, eq=[(95, 3, .8), (320, -3, 1), (3300, 3, .8)], comp=(-16, 3, .004, .09)), 'claps': dict(g=-25, room=.4, hall=.1, hp=500), 'bells': dict(g=-35, room=.3, hp=2500), 'crash': dict(g=-30, hall=.1, hp=300)}, OUT + '/wedding_dhol.wav', -12)
def monsoon_flute():
    """bansuri alone over the drone, then a slow tabla: sad, evening rain (own phrases, scale S R g m P d n = asavari)"""
    s = Song(66, 48, 62, 7, 3.0); s.hall = 3.0
    tanpura(s, 0, 47)
    a = "-:1 P:1.5~ /d:.5 P:1 m:.5 g:.5 /m:3~ | -:.5 g:.5 m:.5 P:.5 /n:2~ /d:.5 P:.5 | /m:1 P:.5 g:.5 /R:3~ | -:1"
    b = "S':2~ /n:.5 S':.5 /R':1 | /S':.5 n:.5 d:.5 P:.5 /d:2~ | -:.5 P:.5 d:.5 n:.5 /P:1 m:.5 g:.5 | /m:.5 g:.25 R:.25 S:3~"
    n = tune(s, 'flute', bansuri, a, 0, 0, 1.0); m = tune(s, 'flute', bansuri, b, 18, 0, 1.0); c = tune(s, 'flute', bansuri, "-:1 P:1.5~ /d:.5 P:1 m:.5 g:.5 /m:2~ g:.5 R:.5 /S:4~", 34, 0, .95)
    ch = [[0, 7, 12, 15], [-4, 3, 8, 12], [-2, 5, 10, 14], [0, 7, 12, 15]]
    for i in range(6):
        c = [[0, 7, 12, 15], [8 - 12, 0, 3, 8], [3 - 12, 3, 7, 10], [-2, 2, 5, 10], [-7, 0, 5, 8], [0, 7, 12, 15]][i]; s.at('pad', pad([s.sa - 12 + x for x in c], 8 * s.b, 1300, 1.6, 2.2), i * 8 * s.b, 1.0)
        for x in c[:2]: s.at('cello', play('cellos', s.sa - 12 + x, 8 * s.b * .8, None, (0, 5, 0), att=.7, rel=1.2), i * 8 * s.b, .8)
    for r in range(3): bols(s, 'tabla', 'dha - - te dhin - - - ge - te - na - ke -' if r < 2 else 'dha - - te dhin - - - na>te>te - ge - dha - - -', 16 + r * 8, .5, .9)
    bols(s, 'tabla', 'dha - - - dhin - - -', 40, .5, .8)
    s.bus['tanpura'] = taraf(s.bus['tanpura'], s.sa - 12, [0, 3, 7, 10], .05)
    s.mix({'flute': dict(g=-15, hall=.42, room=.1, eq=[(700, -1.5, .8), (2600, 1.5, .8)], comp=(-18, 2, .01, .15)), 'tanpura': dict(g=-30, hall=.15, hp=90, lp=6500), 'pad': dict(g=-31, hall=.3, hp=120), 'cello': dict(g=-31, hall=.3, hp=60), 'tabla': dict(g=-23, room=.2, hall=.16)}, OUT + '/monsoon_flute.wav', -15)
def first_look():
    """a light love song: santoor calls, the flute answers, strings carry; dholak and a soft beat (major, own tune)"""
    s = Song(92, 56, 62, 9, 2.4)
    C = [[0, 4, 7, 12], [-3, 0, 4, 9], [5 - 12, 0, 5, 9], [-5, 2, 7, 11]]     # I vi IV V
    A = "G:.5 P:.5 S':1~ N:.5 D:.5 P:1 | G:.5 m:.5 P:.5 D:.5 P:2~ | m:.5 D:.5 S':1~ R':.5 S':.5 D:1 | P:.5 m:.5 G:.5 R:.5 G:.5 R:1.5~"
    F = "-:.5 P:.5 /D:.5 S':.5 /R':1.5~ S':.5 | /N:.5 S':.5 /D:.5 P:.5 /G:2~ | -:.5 m:.5 P:.5 D:.5 /S':1.5~ R':.25 S':.25 | /N:.5 D:.5 P:.5 m:.5 /P:2~"
    for k in range(14):
        c = C[k % 4]; o = [0, 1, 2, 3, 2, 1, 2, 3]
        if k < 13:
            for q in range(8): s.beat('harp', play('harp', s.sa + c[o[q]], .9, None, att=.002, rel=.6, dec=3.0), k * 4 + q * .5, .9 if q % 4 == 0 else .62, (-1) ** q * .3)
        s.at('bass', bass(s.sa - 24 + c[0] + (12 if c[0] < -4 else 0), 1.4 * s.b, 1, 'pluck'), k * 4 * s.b, 1.0); s.at('bass', bass(s.sa - 24 + c[0] + (12 if c[0] < -4 else 0), .8 * s.b, 1, 'pluck'), (k * 4 + 2.5) * s.b, .8)
        if k >= 6: 
            for x in c[1:]: s.at('str', ens(s.sa + x if s.sa + x >= 55 else s.sa + x + 12, 3.9 * s.b, None, .8, .35, .5), k * 4 * s.b, .8)
    tune(s, 'santoor', santoor, A, 8, 1, 1.0, .1); tune(s, 'flute', bansuri, F, 24, 0, 1.0, -.05); tune(s, 'santoor', santoor, A, 40, 1, .8, .1); tune(s, 'flute', bansuri, "G:1 /P:1 /S':2~ | /D:1 P:1 /G:2~ | m:1 /D:1 /S':1.5~ /N:.25 D:.25 | /P:4~", 40, 0, .95, -.05)
    for k in range(4, 14):
        drums(s, 'dholak', dholak, 'D.tnG.n. D.nnG.nt', k * 4, .25, 1.0, .08, swing=.1)
        if k >= 6:
            for q in (0, 2.5): hit(s, 'kick', 'kit', 'bd_fat', k * 4 + q, 1.0)
            for q in range(8): hit(s, 'shak', 'shak', 'Mid_ShakerDouble_Down_rr1' if q % 2 == 0 else 'Mid_ShakerDouble_Up_rr1', k * 4 + q * .5, .9 if q % 2 == 0 else .55, pan=.35)
            hit(s, 'snap', 'kit', 'perc_snap', k * 4 + 1, .8); hit(s, 'snap', 'kit', 'perc_snap2', k * 4 + 3, .9)
    for k in (8, 24, 40): hit(s, 'bell', 'manj', 'Fing_Cymb', k, .8)
    s.mix({'santoor': dict(g=-19, hall=.24, room=.1, hp=250), 'flute': dict(g=-16.5, hall=.3, room=.08, comp=(-18, 2, .01, .15)), 'harp': dict(g=-23, hall=.2, hp=110), 'bass': dict(g=-21, lp=1800, hp=38), 'str': dict(g=-26, hall=.35, hp=200), 'dholak': dict(g=-21, room=.2, hall=.06, eq=[(100, 2, .9)]), 'kick': dict(g=-23, lp=5000), 'shak': dict(g=-36, room=.1, hp=3000), 'snap': dict(g=-33, room=.3, hall=.15), 'bell': dict(g=-36, hall=.4)}, OUT + '/first_look.wav', -13.5)
if __name__ == '__main__':
    import time
    for f in (globals()[n] for n in (sys.argv[1:] or ['wedding_dhol', 'monsoon_flute', 'first_look'])): t = time.time(); f(); print(f.__name__, round(time.time() - t, 1), 's')
