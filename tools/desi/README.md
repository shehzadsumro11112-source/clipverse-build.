# ClipVerse's Desi beats

18 own pieces for "Add sound" (files: `server-add/account-server/public/desi`). Melodies, rhythms and arrangements are written for ClipVerse
(`songs1.py`, `songs2.py`); nothing is taken from an existing song. They are played with real recordings that are free for every use (CC0):

- tabla and electronic drums: Sonic Pi samples (github.com/sonic-pi-net/sonic-pi, `etc/samples`, CC0)
- strumstick, zither, psaltery, recorders, harmonica, claps, bells, darbuka, frame drum, conga, cajon: VCSL (github.com/sgossner/VCSL, CC0)
- violins, violas, cellos, violin, double bass, harp, flute, oboe, trombone, piano: VSCO 2 Community Edition (github.com/sgossner/VSCO-2-CE, CC0)

How to make them again: get the recordings, `prep.py` (makes a small tuned library), `songs1.py`, `songs2.py`, then `pack.py`
(writes the .m4a files and `list.json`). `hear.py` and `key.py` check loudness, tone and tuning. Paths at the top of the files.
