"""Checks for ci/run.py: cold starts, first use without any permission, update from the last version, videos."""
import io
import os
import re
import time


def suites(m):
    site = m.site
    PKG = m.PKG

    def d():
        return m.d

    def check(name, ok, why=""):
        m.result(name, ok, why if not ok else "")
        return bool(ok)

    def guard(name, fn):
        try:
            fn()
        except Exception as e:
            m.shot("error_" + name)
            m.result(name, False, "%s :: %s" % (e, m.texts()[:400]))
            for _ in range(4):
                if d()(resourceId=PKG + ":id/btnMenu").exists:
                    break
                d().press("back")
                time.sleep(1)

    def start():
        m.shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)

    def rid(name, timeout=8):
        e = d()(resourceId=PKG + ":id/" + name)
        return e if e.wait(timeout=timeout) else None

    def clean():
        """the files that an earlier check saved on the emulator"""
        for n in ("plain.apk", "newtab.aab", "pause.apk"):
            m.shell("rm -f /sdcard/Download/" + n)

    def marks():
        """are the icons of the status bar dark or light?"""
        from PIL import Image
        import subprocess
        raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=40).stdout
        im = Image.open(io.BytesIO(raw)).convert("L")
        w, h = im.size
        px = list(im.crop((0, int(h * 0.012), w, int(h * 0.035))).getdata())
        bg = sorted(px)[len(px) // 2]
        dark, light = sum(1 for p in px if p < bg - 60), sum(1 for p in px if p > bg + 20)
        return bg, dark, light

    def looks_right():
        bg, dark, light = marks()
        return (dark > light if bg > 128 else light > dark), "background %d, dark %d, light %d" % (bg, dark, light)

    # ------------------------------------------------------------------ cold starts
    def cold():
        wrong = []
        for i in range(6):
            m.shell("am force-stop " + PKG)
            time.sleep(1.5)
            out = m.shell("am start -W -n %s" % m.ACT)
            t = re.search(r"TotalTime: (\d+)", out)
            time.sleep(6)
            ok, why = looks_right()
            m.note("cold start", i, "ms:", t and t.group(1), why)
            if not ok:
                wrong.append("%d: %s" % (i, why))
                m.shot("cold_%d_wrong" % i)
        m.shot("cold_last")
        check("status bar can be read after every start", not wrong, wrong)
        # the same in the dark
        m.shell("cmd uimode night yes")
        time.sleep(3)
        wrong = []
        for i in range(3):
            m.shell("am force-stop " + PKG)
            time.sleep(1.5)
            m.shell("am start -W -n %s" % m.ACT)
            time.sleep(6)
            ok, why = looks_right()
            m.note("dark start", i, why)
            if not ok:
                wrong.append("%d: %s" % (i, why))
                m.shot("dark_%d_wrong" % i)
        m.shot("dark_last")
        check("status bar can be read after a start in the dark", not wrong, wrong)
        m.shell("cmd uimode night no")
        time.sleep(3)
        ok, why = looks_right()
        m.shot("light_again")
        check("status bar follows when the phone turns light again", ok, why)

    # ------------------------------------------------------------------ nothing allowed yet
    def first():
        apk = m.sys.argv[1]
        m.sh("uninstall", PKG, timeout=120)
        clean()
        m.note("install without permissions:", m.sh("install", apk, timeout=300).strip()[-100:])
        start()
        time.sleep(20)
        m.shot("fresh")

        def sys_buttons():
            return [w for w in ("Allow", "Don't allow", "Don’t allow", "While using the app", "Only this time") if d()(text=w).exists]

        def note_question():
            m.open_url("/dl", "DL PLAIN")
            time.sleep(2)
            m.tap("DL PLAIN")
            time.sleep(3)
            m.shot("notification_question")
            m.note("buttons:", sys_buttons(), m.texts()[:300])
            for w in ("Don't allow", "Don’t allow"):
                if d()(text=w).exists:
                    d()(text=w).click()
                    break
            ok, why = m.wait_file("plain.apk", m.sha(site.file_bytes("plain.apk", 300000)), 40)
            check("file is saved although notifications are not allowed", ok, why)
            m.shot("after_no")
            time.sleep(1)
            m.tap("DL NEWTAB")
            time.sleep(3)
            check("the question does not come a second time", not sys_buttons(), m.texts()[:300])
            ok, why = m.wait_file("newtab.aab", m.sha(site.file_bytes("newtab.aab", 400000)), 40)
            check("second file is saved", ok, why)

        def big_without_note():
            m.open_url("/big", "BIG PAUSE")
            m.tap("BIG PAUSE")
            time.sleep(3)
            d().press("home")
            ok, why = m.wait_file("pause.apk", m.sha(site.file_bytes("pause.apk", 40000000)), 80)
            check("big file in the background without notifications", ok, why)
            start()
            time.sleep(3)

        def camera():
            m.open_url("/files", "PICK PICTURE")
            time.sleep(1.5)
            m.tap("PICK PICTURE")
            time.sleep(3)
            m.shot("camera_question")
            m.note("buttons:", sys_buttons(), m.texts()[:300])
            for w in ("Don't allow", "Don’t allow"):
                if d()(text=w).exists:
                    d()(text=w).click()
                    time.sleep(3)
                    break
            m.shot("picker_without_camera")
            t = m.texts()
            check("pictures can be chosen without the camera", not d()(resourceId=PKG + ":id/btnMenu").exists, t[:400])
            d().press("back")
            time.sleep(1.5)

        def place():
            # the emulator has no real place: the test gives one
            m.shell("appops set com.android.shell android:mock_location allow")
            m.shell("settings put secure location_mode 3")

            def here():
                out = []
                for p in ("network", "gps", "fused"):
                    out.append(m.shell("cmd location providers add-test-provider %s" % p))
                    out.append(m.shell("cmd location providers set-test-provider-enabled %s true" % p))
                    out.append(m.shell("cmd location providers set-test-provider-location %s --location 31.55,74.35 --accuracy 25" % p))
                return " ".join(x.strip() for x in out if x.strip())[:300]
            m.note("place of the emulator:", here())
            m.open_url("/more", "DO GEO")
            time.sleep(3)
            n0 = len(site.logs)
            m.tap("DO GEO")
            time.sleep(2)
            m.shot("place_question")
            m.note("place:", m.texts()[-300:])
            m.tap("Allow", 4, must=False)
            time.sleep(2.5)
            m.shot("place_question_phone")
            m.note("buttons:", sys_buttons())
            for w in ("Only this time", "While using the app"):
                if d()(text=w).exists:
                    d()(text=w).click()
                    break
            for _ in range(5):
                time.sleep(1.5)
                here()
            said = m.wait_log("GEO", 25, n0)
            m.note("place answer:", said)
            check("the page gets the place", said == "GEO ok", "%s %s" % (said, m.texts()[:300]))
            # Location switched off on the phone: the browser says so
            m.shell("settings put secure location_mode 0")
            time.sleep(1)
            m.open_url("/more", "DO GEO")
            time.sleep(2.5)
            m.tap("DO GEO")
            time.sleep(2)
            m.tap("Allow", 4, must=False)
            time.sleep(1.5)
            m.shot("place_is_off")
            check("says that Location is off", m.find("Location is off on this phone", 3) is not None, m.texts()[:400])
            m.shell("settings put secure location_mode 3")

        def note_site():
            m.open_url("/more", "DO NOTIFY")
            time.sleep(3)
            n0 = len(site.logs)
            m.tap("DO NOTIFY")
            time.sleep(2)
            m.shot("site_note_question")
            m.tap("Allow", 4, must=False)
            time.sleep(2.5)
            m.shot("site_note_question_phone")
            m.note("buttons:", sys_buttons(), m.texts()[:200])
            if d()(text="Allow").exists:
                d()(text="Allow").click()
            said = m.wait_log("NOTIFY", 15, n0)
            check("the page gets an answer about notifications", said is not None, m.texts()[:300])

        guard("notification question", note_question)
        guard("background without notifications", big_without_note)
        guard("camera question", camera)
        guard("place question", place)
        guard("website notification question", note_site)

    # ------------------------------------------------------------------ update from the last version
    def upgrade():
        old, new = os.environ.get("OLD_APK", "rayan-old.apk"), m.sys.argv[1]
        if not os.path.exists(old):
            check("the last version is there", False, old)
            return
        m.sh("uninstall", PKG, timeout=120)
        clean()
        m.note("last version:", m.sh("install", "-g", old, timeout=300).strip()[-60:],
               m.shell("dumpsys package %s | grep versionName" % PKG).strip())
        start()
        time.sleep(22)
        m.shot("old_first")
        for p, w in (("/page/A", "NEXT A"), ("/page/B", "NEXT B"), ("/long", None)):
            m.open_url(p, w)
            time.sleep(2)
            if p == "/page/B":
                m.tap("Bookmark", 5, must=False)
                time.sleep(1)
                m.shot("old_bookmark")
        m.open_url("/dl", "DL PLAIN")
        time.sleep(1)
        m.tap("DL PLAIN")
        ok, why = m.wait_file("plain.apk", m.sha(site.file_bytes("plain.apk", 300000)), 40)
        m.note("last version saved the file:", ok, why[:200])
        time.sleep(3)
        m.shot("old_end")
        d().press("home")
        time.sleep(4)
        m.shell("am force-stop " + PKG)
        m.note("update:", m.sh("install", "-r", "-g", new, timeout=300).strip()[-60:],
               m.shell("dumpsys package %s | grep versionName" % PKG).strip())
        start()
        time.sleep(14)
        m.shot("new_first")
        t = m.texts()
        # (the old version kept the address of the last file as a page: that tab is left out)
        check("open tabs are still there", "Page B" in t and "Long page" in t, t[:400])
        check("no file is downloaded again", "plain (1)" not in m.shell("ls /sdcard/Download"), m.shell("ls /sdcard/Download"))
        rid("btnTabs").click()
        time.sleep(2)
        m.shot("new_tabs")
        t = m.texts()
        check("all tabs with their names", all(x in t for x in ("Page A", "Page B", "Long page")), t[:500])
        m.tap("Page A", 5)
        time.sleep(4)
        m.shot("new_page")
        check("an old tab opens", m.find("NEXT A", 15) is not None, m.texts()[:300])

        def screen(name, want):
            m.tap("Menu")
            time.sleep(0.8)
            m.tap(name)
            time.sleep(1.5)
            m.shot("new_" + name)
            t = m.texts()
            check("%s are still there" % name, all(x in t for x in want), t[:400])
            d().press("back")
            time.sleep(1)

        guard("bookmarks after the update", lambda: screen("Bookmarks", ["Page B"]))
        guard("history after the update", lambda: screen("History", ["Page A", "Page B", "Long page"]))
        guard("downloads after the update", lambda: screen("Downloads", ["plain.apk"]))

        def again():
            m.open_url("/folder", "PICK FOLDER")
            check("new pages open after the update", True)
            m.open_url("/dl", "DL PLAIN")
            m.tap("DL NEWTAB")
            ok, why = m.wait_file("newtab.aab", m.sha(site.file_bytes("newtab.aab", 400000)), 40)
            check("files are saved after the update", ok, why)

        guard("work after the update", again)

    # ------------------------------------------------------------------ videos
    def seconds(since=0):
        with site.lock:
            t = [int(x[5:]) for x in site.logs[since:] if x.startswith("TIME ")]
        return t[-1] if t else -1

    def goes_on(wait=5):
        a = seconds()
        time.sleep(wait)
        b = seconds()
        return b > a, "%s -> %s" % (a, b)

    def video():
        def play(page, title):
            m.open_url(page, "PLAY VIDEO")
            time.sleep(2.5)
            n0 = len(site.logs)
            m.tap("PLAY VIDEO")
            said = m.wait_log("PLAY", 20, n0)
            m.note(title, said)
            for _ in range(20):
                if seconds(n0) >= 1:
                    break
                time.sleep(1)
            return said == "PLAY ok" and seconds(n0) >= 1

        def button():
            for i in range(4):
                try:
                    e = d()(description="Download video")
                    if e.exists:
                        b = e.info["bounds"]
                        d().click((b["left"] + b["right"]) // 2, (b["top"] + b["bottom"]) // 2)
                        return True
                except Exception as ex:
                    m.note("the button went away", ex)
                # a tap on the page brings it back
                b = m.find("PLAY VIDEO", 3).info["bounds"]
                d().click(540, b["top"] - 260)
                time.sleep(0.9)
            return False

        def normal():
            check("video plays", play("/video", "video"), m.texts()[:300])
            check("download button on the video", button(), m.texts()[:300])
            assert m.find("Download to device", 8), "no sheet"
            time.sleep(0.6)
            m.shot("video_sheet")
            m.tap("Download to device", 5)
            with open(os.path.join(os.path.dirname(__file__), "media", "clip.mp4"), "rb") as f:
                want = m.sha(f.read())
            ok, why = m.wait_file("Video test.mp4", want, 40)
            check("video file is saved", ok, why)

        def full():
            m.open_url("/video", "PLAY VIDEO")
            time.sleep(2)
            n0 = len(site.logs)
            m.tap("PLAY VIDEO")
            m.wait_log("PLAY", 20, n0)
            time.sleep(2)
            m.tap("VIDEO FULL")
            time.sleep(4)
            m.shot("video_full")
            i = d().info
            check("full screen video turns to landscape", i["displayWidth"] > i["displayHeight"], i)
            d().press("back")
            time.sleep(3)
            i = d().info
            m.shot("video_full_end")
            check("back leaves the full screen", i["displayWidth"] < i["displayHeight"] and d()(resourceId=PKG + ":id/btnMenu").exists, i)

        def floating():
            m.open_url("/video", "PLAY VIDEO")
            time.sleep(2)
            n0 = len(site.logs)
            m.tap("PLAY VIDEO")
            m.wait_log("PLAY", 20, n0)
            time.sleep(3)
            d().press("home")
            time.sleep(4)
            m.shot("floating")
            st = m.shell("dumpsys activity activities | grep -iE 'pinned|inPip|pictureInPicture' | head -5")
            check("floating window when the browser is left", "pinned" in st.lower(), st[:300])
            ok, why = goes_on()
            check("floating video plays on", ok, why)
            start()
            time.sleep(3)
            m.shot("floating_end")
            check("the browser is whole again", d()(resourceId=PKG + ":id/btnMenu").exists and m.find("PLAY VIDEO", 5) is not None, m.texts()[:300])

        def dark_screen():
            m.open_url("/video", "PLAY VIDEO")
            time.sleep(2)
            n0 = len(site.logs)
            m.tap("PLAY VIDEO")
            m.wait_log("PLAY", 20, n0)
            time.sleep(3)
            m.shell("input keyevent 223")
            time.sleep(2)
            m.note("screen:", m.shell("dumpsys power | grep -E 'mWakefulness='").strip())
            ok, why = goes_on(6)
            check("sound goes on with the screen off", ok, why)
            m.shell("input keyevent 224")
            m.shell("wm dismiss-keyguard")
            time.sleep(2.5)
            m.shot("screen_on_again")
            d().open_notification()
            time.sleep(2)
            m.shot("playing_notification")
            t = m.texts()
            check("player controls of the phone", "Pause" in t and "Video test" in t, t[:600])
            d().press("back")
            time.sleep(1)

        def stopped(what, wait=4):
            """the video stands still after [what]"""
            time.sleep(1.5)
            a = seconds()
            time.sleep(wait)
            b = seconds()
            check(what, b - a <= 1, "%s -> %s" % (a, b))

        def controls():
            m.open_url("/video", "PLAY VIDEO")
            time.sleep(2)
            n0 = len(site.logs)
            m.tap("PLAY VIDEO")
            m.wait_log("PLAY", 20, n0)
            time.sleep(3)
            st = m.shell("dumpsys media_session | grep -A28 '%s' | head -60" % PKG)
            m.note("session:", re.sub(r"\s+", " ", st)[:900])
            check("the phone knows what plays", "Video test" in st and "state=" in st, st[:500])
            keys = "media" if int(m.shell("getprop ro.build.version.sdk").strip() or 34) < 30 else "cmd media_session"
            m.note("headphone:", m.shell(keys + " dispatch pause").strip())
            stopped("headphone button pauses")
            m.shell(keys + " dispatch play")
            time.sleep(1.5)
            ok, why = goes_on(4)
            check("headphone button plays", ok, why)
            # a phone call
            m.note("call:", m.sh("emu", "gsm", "call", "5551234", timeout=20).strip())
            time.sleep(3)
            m.shot("phone_call")
            stopped("a phone call pauses the video")
            m.note("call ends:", m.sh("emu", "gsm", "cancel", "5551234", timeout=20).strip())
            time.sleep(4)
            ok, why = goes_on(5)
            m.shot("phone_call_end")
            check("after the call the video goes on", ok, why)
            # headphones are pulled out
            m.note(m.shell("su 0 am broadcast -a android.media.AUDIO_BECOMING_NOISY").strip()[-120:])
            stopped("pulling out the headphones pauses")

        def silent():
            m.shell("am force-stop " + PKG)
            time.sleep(1)
            n0 = len(site.logs)
            m.open_url("/silent")
            said = m.wait_log("SILENT 2", 25, n0)
            st = m.shell("dumpsys audio | grep -iA12 'Audio Focus stack' | head -16")
            m.note("focus:", re.sub(r"\s+", " ", st)[:500])
            check("a silent clip leaves the phone's music alone", said is not None and PKG not in st, "%s %s" % (said, st[:400]))

        def streamed():
            check("streamed video plays", play("/hls", "stream"), m.texts()[:300])
            check("download button on the streamed video", button(), m.texts()[:300])
            assert m.find("Choose the quality:", 20), "no qualities"
            time.sleep(0.6)
            m.shot("stream_sheet")
            t = m.texts()
            check("qualities of the stream", "360p" in t and "180p" in t, t[:400])
            m.tap("Download to device", 5)
            size = ""
            for _ in range(40):
                time.sleep(1.5)
                size = m.shell("stat -c %s '/sdcard/Download/Stream test.mp4'").strip()
                if size.isdigit() and int(size) > 1_000_000:
                    break
            time.sleep(3)
            m.shot("stream_saved")
            m.sh("pull", "/sdcard/Download/Stream test.mp4", m.OUT + "/stream.mp4", timeout=60)
            head = b""
            try:
                with open(m.OUT + "/stream.mp4", "rb") as f:
                    head = f.read()
            except OSError:
                pass
            check("streamed video is saved as one MP4", len(head) > 1_000_000 and head[4:8] == b"ftyp" and b"moov" in head, "size %s" % size)
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("Downloads")
            time.sleep(1.5)
            m.shot("stream_in_downloads")
            check("it is in Downloads", "Stream test.mp4" in m.texts(), m.texts()[:400])
            d().press("back")

        guard("video", normal)
        guard("full screen video", full)
        if os.environ.get("NO_PIP") != "1":
            guard("floating video", floating)
        guard("video with the screen off", dark_screen)
        guard("player controls", controls)
        guard("silent clip", silent)
        guard("streamed video", streamed)

    # ------------------------------------------------------------------ passwords, bookmark file, backup
    def keep():
        # (made-up test values for the test page on this machine)
        user, word = "ali", "test-pass-1"

        def field(name):
            # a tap on its name puts the cursor into the field
            m.tap(name, 5)
            time.sleep(1.2)

        def filled(n0):
            return m.wait_log("FILLED %s %d" % (user, len(word)), 12, n0) is not None

        def password():
            m.open_url("/login", "SIGN IN")
            time.sleep(2)
            field("USER NAME")
            m.shell("input text " + user)
            field("PASS WORD")
            m.shell("input text " + word)
            time.sleep(0.5)
            m.shot("login")
            d().press("back")       # the keyboard
            time.sleep(0.8)
            m.tap("SIGN IN")
            assert m.find("Signed in", 10) is not None, "not signed in"
            q = m.find("Save password?", 8)
            m.shot("save_password")
            check("asks to save the password", q is not None, m.texts()[:300])
            m.tap("Save", 3)
            time.sleep(1)
            n0 = len(site.logs)
            m.open_url("/login", "SIGN IN")
            ok = filled(n0)
            m.shot("filled")
            check("saved password is filled in", ok, site.logs[n0:][-4:])

        def folder():
            m.open_url("/page/K", "NEXT K")
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("Bookmark")
            time.sleep(1)
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("Bookmarks")
            time.sleep(1)
            m.tap("Options for Page K", 5)
            time.sleep(0.8)
            m.tap("Move to folder…", 5)
            time.sleep(0.8)
            m.tap("New folder…", 5)
            time.sleep(0.8)
            d()(className="android.widget.EditText").set_text("Work")
            m.shot("new_folder")
            m.tap("OK", 3, must=False) or m.tap("Save", 3, must=False) or m.tap("Create", 3)
            time.sleep(1)
            m.shot("bookmark_folder")
            check("bookmark is in its folder", "Work" in m.texts() and "1 bookmark" in m.texts(), m.texts()[:300])
            d().press("back")
            time.sleep(1)

        def settings(name):
            m.tap("Menu")
            time.sleep(0.8)
            if m.find("Settings", 2) is None:
                d().swipe(800, 1700, 800, 700, 0.2)
                time.sleep(0.6)
            m.tap("Settings")
            time.sleep(1.5)
            for _ in range(9):
                if m.find(name, 1) is not None:
                    break
                d().swipe(540, 1900, 540, 900, 0.3)
                time.sleep(0.6)
            # not behind the edge of the screen
            d().swipe(540, 1500, 540, 1200, 0.3)
            time.sleep(0.8)
            m.tap(name, 5)
            time.sleep(1.5)

        def to_page():
            for _ in range(6):
                if d()(resourceId=PKG + ":id/btnMenu").exists:
                    return
                d().press("back")
                time.sleep(1)

        def export():
            m.shell("rm -f /sdcard/Download/Rayan-bookmarks.html")
            settings("Export bookmarks")
            m.shot("save_screen")
            m.tap("SAVE", 8)
            time.sleep(2.5)
            m.shot("exported")
            out = m.shell("cat /sdcard/Download/Rayan-bookmarks.html")
            check("bookmark file with folders", "<H3>Work</H3>" in out and "/page/K" in out, out[:500])
            to_page()

        def backup():
            m.shell("rm -f /sdcard/Download/Rayan-backup-today.rayanbak")
            settings("Back up everything")
            f = d()(className="android.widget.EditText")
            f[0].set_text("secret words")
            f[1].set_text("secret words")
            m.shot("backup_question")
            m.tap("OK", 3)
            time.sleep(2)
            m.tap("SAVE", 8)
            time.sleep(4)
            m.shot("backup_saved")
            name = m.shell("ls /sdcard/Download | grep rayanbak").strip().splitlines()
            check("backup file is there", len(name) >= 1, m.shell("ls -la /sdcard/Download | tail -5"))
            to_page()
            # everything of the browser is deleted, as on a new phone
            m.shell("pm clear " + PKG)
            time.sleep(1)
            m.shell("pm grant %s android.permission.POST_NOTIFICATIONS" % PKG)
            start()
            time.sleep(16)
            settings("Restore a backup")
            time.sleep(1)
            if m.find(name[0], 4) is None:
                m.goto_downloads_in_picker("two.txt")
            for _ in range(4):
                if m.find(name[0], 1.5) is not None:
                    break
                d().swipe(540, 1700, 540, 900, 0.3)
                time.sleep(0.6)
            m.tap(name[0], 5)
            time.sleep(2)
            d()(className="android.widget.EditText").set_text("secret words")
            m.shot("restore_question")
            m.tap("OK", 3)
            time.sleep(5)
            m.shot("restored")
            to_page()
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("Bookmarks")
            time.sleep(1.2)
            m.shot("restored_bookmarks")
            check("bookmarks and folder are back", "Work" in m.texts(), m.texts()[:300])
            to_page()
            n0 = len(site.logs)
            m.open_url("/login", "SIGN IN")
            check("password is back", filled(n0), site.logs[n0:][-4:])

        guard("saved password", password)
        to_page()
        guard("bookmark folder", folder)
        to_page()
        guard("bookmark file", export)
        to_page()
        guard("backup and restore", backup)

    # ------------------------------------------------------------------ quick typing in this browser and in Chrome
    def keep_typing_log(name):
        """what the keyboard did (the test phone writes it down, see QuickTyping.LOG)"""
        t = m.shell("logcat -d -v time -s RayanTyping:D RayanBrowser:D ActivityTaskManager:I | grep -v 'Displayed\\|Fully drawn'", timeout=60)
        t = "\n".join(re.sub(r"START u0.*dat=(\S+).*", r"START \1", x) for x in t.splitlines())
        with open(os.path.join(m.OUT, "typing_%s.txt" % name), "w") as f:
            f.write(t[-6000000:])

    def compare():
        m.shell("logcat -G 32M")
        rows = {1779: "qwertyuiop", 1932: "asdfghjkl", 2088: "zxcvbnm"}
        first_x = {1779: 57, 1932: 111, 2088: 216}
        keys = {c: (first_x[y] + 107 * i, y) for y, r in rows.items() for i, c in enumerate(r)}
        keys[" "] = (591, 2247)
        keys["<"] = (993, 2091)     # delete
        jobs = [("hello world again", "hello world again"), ("hellpp<<o there you", "hello there you")]
        browsers = [("rayan", m.ACT)]
        if os.environ.get("CHROME") == "1":
            m.shell("echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line")
            m.shell("am set-debug-app --persistent com.android.chrome")
            browsers.append(("chrome", "com.android.chrome/com.google.android.apps.chrome.Main"))
        table = {}
        for name, act in browsers:
            for busy, gap in ((0, 0), (40, 0), (90, 0), (40, 0.05)):
                good = bad = 0
                wrong = []
                took = 0
                for i in range(int(os.environ.get("ROUNDS", "6"))):
                    keys_in, want = jobs[i % 2]
                    n0 = len(site.logs)
                    m.shell("am start -n %s -a android.intent.action.VIEW -d '%s/type?busy=%d&x=%s%s%d'" % (act, m.BASE, busy, name, gap, i))
                    time.sleep(4 if i else 8)
                    focused = False
                    for y in (420, 520, 360):
                        d().click(400, y)
                        if m.wait_log("FOCUS", 3, n0):
                            focused = True
                            break
                    if not focused:
                        m.shot("compare_%s_no_field" % name)
                        m.note(name, "no field", m.texts()[:300])
                        continue
                    time.sleep(3.2 if i < 2 else 1.8)
                    n1 = len(site.logs)
                    sep = ";sleep %s;" % gap if gap else ";"
                    t0 = time.time()
                    m.shell(sep.join("input tap %d %d" % keys[c] for c in keys_in), timeout=90)
                    took = time.time() - t0
                    said = m.wait_log("FINAL", 18, n1)
                    got = (said or "")[6:].strip().lower()
                    if got == want:
                        good += 1
                    else:
                        bad += 1
                        wrong.append("%d:%s" % (i, got))
                    d().press("back")
                    time.sleep(0.4)
                table[(name, busy, gap)] = (good, bad)
                m.note("TYPING %s busy %d gap %.2f (%.0f ms a letter): right %d wrong %d %s" % (name, busy, gap, took * 1000 / len(keys_in), good, bad, wrong[:5]))
                if name == "rayan":
                    check("quick typing, busy %d, gap %.2f" % (busy, gap), bad == 0, "right %d wrong %d %s" % (good, bad, wrong))
        # fields that change what is typed: letters taken away, a full field, groups of four, words that become tags
        keys["/"] = (993, 2247)     # enter
        hard = [("noz", "abzcdzef", "abcdef"), ("five", "abcdefgh", "abcde"), ("four", "abcdefghijkl", "abcd efgh ijkl"),
                ("tags", "one two six ", "one|two|six>"), ("lines", "one/two/six", "one/two/six"), ("rich", "hello there you", "hello there you"),
                ("auto", "ok~ok~ok", "ok|ok|ok>")]
        if os.environ.get("KINDS"):
            hard = [x for x in hard if x[0] in os.environ["KINDS"].split(",")]
        for name, act in browsers:
            for kind, keys_in, want in hard:
                said_all, late = [], []
                for i in range(int(os.environ.get("HARD", "4"))):
                    n0 = len(site.logs)
                    m.shell("am start -n %s -a android.intent.action.VIEW -d '%s/hard?f=%s&busy=%d&x=%s%d'" % (act, m.BASE, kind, 40 * (i % 2), name, i))
                    time.sleep(4)
                    for y in (420, 520, 360):
                        d().click(400, y)
                        if m.wait_log("FOCUS", 3, n0):
                            break
                    else:
                        m.shot("hard_%s_%s_no_field" % (name, kind))
                        m.note(name, kind, "no field", m.texts()[:300])
                        continue
                    time.sleep(2)
                    n1 = len(site.logs)
                    m.shell((";sleep 0.05;" if i > 1 else ";").join("input tap %d %d" % keys[c] if c in keys else "sleep 1.6" for c in keys_in), timeout=90)
                    t0 = time.time()
                    said = m.wait_log("FINAL", 15, n1)
                    late.append(round(time.time() - t0 - 3, 1))
                    said_all.append((said or "")[6:].replace("\xa0", " ").strip().lower())
                    if i == 0:
                        m.shot("hard_%s_%s" % (name, kind))
                    d().press("back")
                    time.sleep(0.4)
                m.note("HARD %s %s: right %d of %d %s late %s" % (name, kind, sum(x == want for x in said_all), len(said_all), ["%d:%s" % (i, x) for i, x in enumerate(said_all) if x != want], late))
        keep_typing_log("compare")
        w = re.findall(r"waited (\d+) ms", m.shell("logcat -d -s RayanBrowser | grep 'typing: waited'"))
        m.note("waits:", len(w), "longest", max([int(x) for x in w] or [0]), "all", " ".join(w)[:600])

    def gboard():
        """where the keys of the phone's own keyboard are (they are named in the window list)"""
        import xml.etree.ElementTree as ET
        keys = {}
        for n in ET.fromstring(d().dump_hierarchy()).iter():
            if "inputmethod" not in (n.get("package") or ""):
                continue
            b = [int(v) for v in re.findall(r"-?\d+", n.get("bounds") or "")]
            if len(b) != 4 or b[2] - b[0] < 20:
                continue
            name = (n.get("content-desc") or n.get("text") or "").strip()
            rid = (n.get("resource-id") or "").rsplit("/", 1)[-1]
            at = ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            if len(name) == 1 and name.isalnum():
                keys[name.lower()] = at
            elif "space" in rid or name.lower().startswith("space"):
                keys[" "] = at
            elif "del" in rid or name.lower() in ("delete", "backspace"):
                keys["<"] = at
            elif "ime_action" in rid or name.lower() in ("enter", "go", "return", "done", "next"):
                keys["/"] = at
        return keys

    def typing():
        """the phone's own keyboard: whole sentences as fast as it can, and fields that change what is typed"""
        def field(path):
            n0 = len(site.logs)
            m.shell("am start -n %s -a android.intent.action.VIEW -d '%s%s'" % (m.ACT, m.BASE, path))
            time.sleep(4)
            for y in (420, 520, 360):
                d().click(400, y)
                if m.wait_log("FOCUS", 3, n0):
                    time.sleep(2)
                    return True
            m.shot("typing_no_field")
            return False

        m.shell("logcat -G 32M")
        if not check("a text field opens", field("/type?busy=0&n=0"), m.texts()[:200]):
            return
        m.shot("phone_keyboard")
        keys = gboard()
        m.note("keys:", len(keys), str(sorted(keys.items()))[:900])
        if len(keys) < 20:
            if int(m.shell("getprop ro.build.version.sdk").strip() or 0) < 34:
                m.note("the keys of this keyboard are not named: see the picture")
                return
            rows = {1779: "qwertyuiop", 1932: "asdfghjkl", 2088: "zxcvbnm"}
            first_x = {1779: 57, 1932: 111, 2088: 216}
            keys = {c: (first_x[y] + 107 * i, y) for y, r in rows.items() for i, c in enumerate(r)}
            keys.update({" ": (591, 2247), "<": (993, 2091), "/": (993, 2247)})
        jobs = [("/type?busy=%d" % b, k, w) for b in (0, 40, 90) for k, w in (("hello world again", "hello world again"), ("hellpp<<o there you", "hello there you"))]
        jobs += [("/hard?f=%s&busy=20" % f, k, w) for f, k, w in (
            ("noz", "abzcdzef", "abcdef"), ("five", "abcdefgh", "abcde"), ("four", "abcdefghijkl", "abcd efgh ijkl"),
            ("tags", "one two six ", "one|two|six>"), ("lines", "one/two/six", "one/two/six"), ("rich", "hello there you", "hello there you"),
            ("digits", "123456789012", "1234 5678 9012"),
            # a page that does nothing for 3 seconds after the first letter; a "Send" button pressed right after the last letter
            ("stall", "hello world again", "hello world again"), ("send", "ok thanks", "ok thanks"), ("send", "come home now", "come home now"),
            ("send", "ok", "ok"),
            # the same word again after it was deleted, and after the page itself has emptied the field ("~" = a pause)
            ("rich", "ok<<ok thanks", "ok thanks"), ("rich", "hello~<<<<<~hello you", "hello you"), ("auto", "ok~ok~ok", "ok|ok|ok>"))]
        letters = keys
        for i, (path, text, want) in enumerate(jobs):
            if not field(path + "&n=%d" % (i + 1)):
                check("typing " + path, False, "no field")
                continue
            keys = letters
            if "f=digits" in path:
                keys = gboard()     # (another keyboard)
                m.shot("phone_keyboard_digits")
                m.note("keys:", str(sorted(keys.items()))[:600])
            if any(c not in keys for c in text if c != "~"):
                m.note("no key for", [c for c in text if c not in keys], path)
                continue
            n1 = len(site.logs)
            taps = [keys.get(c) for c in text]
            if "f=send" in path:
                b = m.find("SEND NOW", 5)
                if b is None:
                    check("typing " + path, False, "no button")
                    continue
                b = b.info["bounds"]
                taps.append(((b["left"] + b["right"]) // 2, (b["top"] + b["bottom"]) // 2))
            m.shell(";".join("input tap %d %d" % xy if xy else "sleep 1.6" for xy in taps), timeout=90)
            got = (m.wait_log("FINAL", 18, n1) or "")[6:].replace("\xa0", " ").strip().lower()
            check("typing " + path, got == want, "%r instead of %r" % (got, want))
            if i in (0, len(jobs) - 1):
                m.shot("typing_%d" % i)
            d().press("back")
            time.sleep(0.4)
        keep_typing_log("typing")
        t = m.shell("logcat -d -s RayanBrowser:W | grep 'list of steps'")
        check("the engine's list of steps is known", not t.strip(), t[:300])

    # ------------------------------------------------------------------ camera and microphone
    def camera():
        def phone_yes():
            """the phone's own question, not the browser's"""
            e = d()(resourceIdMatches=".*permission_allow_(foreground_only_)?button")
            if e.exists:
                m.shot("camera_phone_question")
                e.click()
                time.sleep(1)
                return True
            return False

        def use(button, timeout=60):
            """presses the button of the page, says yes to everything; (what the page got, what the browser asked)"""
            n0 = len(site.logs)
            asked = []
            m.tap(button)
            end = time.time() + timeout
            while time.time() < end:
                said = m.wait_log("CAM", 0.8, n0)
                if said:
                    return said, asked
                if phone_yes():
                    asked.append("phone")
                    continue
                q = d()(textContains="wants to use your")
                if q.exists:
                    asked.append(q.get_text())
                    m.shot("camera_question_of_the_browser")
                    d()(text="Allow", packageName=PKG).click() if d()(text="Allow", packageName=PKG).exists else m.tap("Allow", 3)
                    time.sleep(1)
            m.shot("camera_no_answer")
            return None, asked

        def site_uses():
            m.open_url("/cam", "CAM MIC")
            time.sleep(2)
            said, asked = use("CAM MIC")
            m.note("camera and microphone:", said, asked)
            m.shot("camera_on")
            check("a page gets the camera and the microphone", said and said.startswith("CAM ok") and "video:live" in said and "audio:live" in said and "light 0-0" not in said, "%s %s" % (said, asked))
            check("the browser asks for the site", any("camera and microphone" in a for a in asked), asked)
            said, asked = use("CAM MIC")
            check("the answer is kept for the site", said and said.startswith("CAM ok") and not asked, "%s %s" % (said, asked))
            for b in ("CAM ONLY", "CAM BACK", "CAM FRONT", "MIC ONLY"):
                said, asked = use(b)
                m.note(b, said, asked)
                want = {"CAM BACK": "environment", "CAM FRONT": "user"}.get(b, "ok")
                check(b + " works", said and said.startswith("CAM ok") and want in said and not asked, "%s %s" % (said, asked))
            use("CAM MIC")
            n0 = len(site.logs)
            m.tap("RECORD")
            said = m.wait_log("REC", 25, n0)
            check("a page can record", said and int(said.split()[1]) > 5000, said)
            m.tap("CAM OFF")
            time.sleep(1)

        def site_blocked():
            m.open_url("/cam", "CAM MIC")
            time.sleep(1.5)
            rid("ivSecure").click()
            time.sleep(1.5)
            m.shot("camera_page_info")
            t = m.texts()
            check("the page info shows the camera and the microphone", "Camera" in t and "Microphone" in t and "Allowed" in t, t[:500])
            m.tap("Camera")
            time.sleep(1)
            m.shot("camera_page_info_blocked")
            check("the camera can be blocked there", "Blocked" in m.texts(), m.texts()[:500])
            d().press("back")
            time.sleep(1.5)
            said, asked = use("CAM ONLY", 15)
            m.shot("camera_blocked")
            check("a blocked site does not get the camera", said and "NotAllowed" in said and not asked, "%s %s" % (said, asked))
            check("the browser says that it is blocked", m.find("Camera blocked for localhost", 4) is not None, m.texts()[:400])
            m.tap("Allow", 4)
            time.sleep(1)
            said, asked = use("CAM ONLY")
            check("allowed again, the camera works", said and said.startswith("CAM ok") and not asked, "%s %s" % (said, asked))
            said, asked = use("MIC ONLY")
            check("the microphone was not blocked with it", said and said.startswith("CAM ok") and not asked, "%s %s" % (said, asked))
            m.tap("CAM OFF")
            time.sleep(1)

        def private():
            """in Incognito the answer is not kept: the question comes every time"""
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("New Incognito tab")
            time.sleep(2.5)
            # (the home page of an Incognito tab has only the address bar)
            (rid("etAddress") or rid("homeSearch")).click()
            time.sleep(2)
            d()(className="android.widget.EditText").set_text("localhost:8123/cam")
            time.sleep(1.5)
            d().press("enter")
            m.find("CAM MIC", 20)
            time.sleep(1.5)
            for i in range(2):
                said, asked = use("CAM ONLY")
                m.note("incognito:", said, asked)
                check("the question comes every time in Incognito %d" % i, said and said.startswith("CAM ok") and asked, "%s %s" % (said, asked))
            m.shot("camera_incognito")
            m.tap("CAM OFF", 3, must=False)

        def photo():
            m.open_url("/cam", "TAKE PHOTO")
            time.sleep(1.5)
            n0 = len(site.logs)
            m.tap("TAKE PHOTO")
            end = time.time() + 75
            said = None
            while time.time() < end and not said:
                phone_yes()
                for r in (".*:id/shutter_button", ".*:id/done_button", ".*:id/confirm_button"):
                    e = d()(resourceIdMatches=r)
                    if e.exists and e.info.get("enabled"):
                        m.shot("camera_app")
                        e.click()
                        time.sleep(2.5)
                for w in ("NEXT", "Next", "OK", "Got it"):
                    e = d()(text=w)
                    if e.exists:
                        e.click()
                        time.sleep(1)
                said = m.wait_log("PHOTO", 0.8, n0)
            m.shot("photo_done")
            check("a photo from the camera goes to the page", said and int(said.split()[1]) > 1000 and "image/jpeg" in said, "%s %s" % (said, m.texts()[:300]))

        def phone_no():
            if int(m.shell("getprop ro.build.version.sdk").strip()) < 30:
                m.note("(older phones have no command to say no for ever)")
                return
            for p in ("CAMERA", "RECORD_AUDIO"):
                m.shell("pm revoke %s android.permission.%s" % (PKG, p))
                m.shell("pm set-permission-flags %s android.permission.%s user-set user-fixed" % (PKG, p))
            start()
            time.sleep(14)
            m.open_url("/cam", "CAM ONLY")
            time.sleep(1.5)
            said, asked = use("CAM ONLY", 20)
            m.shot("camera_phone_no")
            m.note("not allowed on the phone:", said, asked)
            check("the page hears no", said and not said.startswith("CAM ok"), said)
            check("the browser says where to allow it", m.find("Camera is not allowed for Rayan Browser", 5) is not None, m.texts()[:400])
            if m.tap("Settings", 4, must=False):
                time.sleep(2.5)
                m.shot("camera_phone_settings")
                check("the phone's settings of the browser open", "settings" in d().app_current().get("package", ""), d().app_current())
                d().press("back")
            for p in ("CAMERA", "RECORD_AUDIO"):
                m.shell("pm clear-permission-flags %s android.permission.%s user-set user-fixed" % (PKG, p))
                m.shell("pm grant %s android.permission.%s" % (PKG, p))

        m.note("cameras:", " ".join(m.shell("dumpsys media.camera | grep -i 'number of camera devices\\|Facing:'").split())[:300])
        for p in ("CAMERA", "RECORD_AUDIO"):
            m.shell("pm revoke %s android.permission.%s" % (PKG, p))
        time.sleep(1)
        start()
        time.sleep(14)
        guard("a page uses the camera", site_uses)
        guard("a blocked page", site_blocked)
        guard("incognito", private)
        guard("a photo for the page", photo)
        guard("not allowed on the phone", phone_no)

    return {"camera": camera, "typing": typing, "compare": compare, "keep": keep, "cold": cold, "first": first, "upgrade": upgrade, "video": video}
