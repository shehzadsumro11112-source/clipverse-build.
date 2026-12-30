# ClipVerse AI Songs (Hindi and Punjabi)

Twelve short sung songs for the page "Add sound" (files `server-add/account-server/public/desi/song_*.m4a`, lines in `list.json`).

- **Words:** ClipVerse's own (`words.py`). No line of a known song, no singer's name.
- **Music and voices:** made with the open music model ACE-Step 1.5 (MIT licence, https://github.com/ace-step/ACE-Step-1.5) and the program acestep.cpp (MIT licence, https://github.com/ServeurpersoCom/acestep.cpp, commit dea01b4). The voices are not copies of real people.
- **Shown in the app as** "ClipVerse AI Songs", so everybody can see that the voice is made by a computer.
- **How:** the branch `songtest` holds only these files and two workflows (`song-make.yml`, `song-listen.yml`). `make.sh` makes every song twice, `check.py` listens (Whisper: which words can be heard, Audiobox Aesthetics: how clean it sounds), `pick.py` takes the better version, `songpack.py` cuts it and sets the loudness.
- Date: 27 December 2026.

## Funny songs (30 December 2026)

Ten comedy songs (group "Funny songs"), made the same way: words in `funny.json` (ClipVerse's own), packed by `funnypack.py`.
