"""More checks for ci/run.py: tabs, menu, history, dialogs, error pages, real websites (the parts a person sees)."""
import re
import time


def suites(m):
    site = m.site
    PKG = m.PKG

    def d():
        return m.d

    def rid(name, timeout=8):
        e = d()(resourceId=PKG + ":id/" + name)
        return e if e.wait(timeout=timeout) else None

    def check(name, ok, why=""):
        m.result(name, ok, why if not ok else "")

    def guard(name, fn):
        """one check that cannot stop the others"""
        try:
            fn()
        except Exception as e:
            m.shot("error_" + name)
            m.result(name, False, "%s :: %s" % (e, m.texts()[:400]))
            back_to_page()

    def back_to_page():
        for _ in range(4):
            if d()(resourceId=PKG + ":id/btnMenu").exists:
                return
            d().press("back")
            time.sleep(1)

    def menu(item, more=False):
        m.tap("Menu")
        time.sleep(0.8)
        if more:
            if not m.find("More tools", 2):
                d().swipe(800, 1800, 800, 900, 0.2)
            m.tap("More tools")
            time.sleep(0.6)
        if item and not m.find(item, 2):
            d().swipe(800, 1700, 800, 900, 0.2)
            time.sleep(0.6)
        if item:
            m.tap(item)
        time.sleep(1.2)

    def address():
        e = rid("etAddress")
        return e.get_text() if e else None

    def typed(text):
        """types into the browser's search page and opens it"""
        (rid("etAddress") if d()(resourceId=PKG + ":id/etAddress").exists else rid("etHomeSearch")).click()
        time.sleep(1.5)
        f = d()(className="android.widget.EditText")
        f.wait(timeout=8)
        f.set_text(text)
        time.sleep(1.6)

    def go(text):
        typed(text)
        d().press("enter")
        time.sleep(0.5)
        # some keyboards of the emulator do not send "enter" as Go: the first row is the same
        if d()(className="android.widget.EditText").exists:
            m.tap(text, 3, must=False)
        time.sleep(1)

    def hits(p):
        with site.lock:
            return site.hits.get(p, 0)

    # ------------------------------------------------------------------
    def chrome():
        m.shell("am force-stop " + PKG)
        m.shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
        time.sleep(9)
        m.shot("home")

        def address_bar():
            m.open_url("/page/A", "Page A")
            time.sleep(1.5)
            m.shot("page")
            a = address() or ""
            check("address without http://", a.startswith("localhost:8123/page/A"), a)

        def main_menu():
            m.tap("Menu")
            time.sleep(1)
            m.shot("menu")
            t = m.texts()
            check("menu has Chrome's entries", all(x in t for x in ("New tab", "New Incognito tab", "History", "Downloads", "Bookmarks", "Share…", "Find in page", "Desktop site")), t[:500])
            d().swipe(800, 1800, 800, 900, 0.2)
            time.sleep(0.6)
            m.shot("menu_end")
            m.tap("More tools")
            time.sleep(0.8)
            m.shot("menu_more")
            d().press("back")

        def page_info():
            m.tap("Not secure. Site information", 3, must=False) or m.tap("Site information", 3)
            time.sleep(1.5)
            m.shot("page_info")
            check("lock opens the site's sheet", m.find("Copy address", 3) is not None, m.texts()[:300])
            d().press("back")
            time.sleep(0.8)

        def back_forward():
            m.tap("NEXT A")
            assert m.find("Page A1", 15), "no next page"
            time.sleep(1)
            d().press("back")
            check("back goes to the page before", m.find("NEXT A", 10) is not None, m.texts()[:300])
            menu(None)
            m.tap("Forward")
            check("forward in the menu", m.find("NEXT A1", 10) is not None, m.texts()[:300])

        def new_tab_link():
            m.open_url("/page/B", "NEXT B")
            m.tap("NEWTAB B")
            assert m.find("NEXT newB", 15), "no new tab"
            time.sleep(1)
            d().press("back")
            check("back closes a tab that a link opened", m.find("NEXT B", 10) is not None and "newB" not in (address() or ""), "%s | %s" % (address(), m.texts()[:300]))

        def long_press():
            m.open_url("/page/C", "NEXT C")
            m.tap("NEXT C", long=True)
            time.sleep(1.5)
            m.shot("link_menu")
            m.tap("Open in new tab")
            time.sleep(1)
            m.shot("tab_opened")
            check("open in new tab stays on the page", "page/C1" not in (address() or "") and m.find("Switch", 3) is not None, address())
            m.tap("Switch", 3)
            time.sleep(1.2)
            m.shot("switched")
            check("Switch shows the new tab", "page/C1" in (address() or ""), m.texts()[:300])

        def tab_grid():
            rid("btnTabs").click()
            time.sleep(2)
            m.shot("tab_grid")
            t = m.texts()
            check("tab screen shows the tabs", "Page C1" in t and "Page A1" in t, t[:500])
            m.tap("Close tab Page C1", 5)
            time.sleep(1)
            m.shot("tab_closed")
            m.tap("Undo", 4)
            time.sleep(2)
            m.shot("tab_undo")
            time.sleep(4)
            m.tap("Incognito tabs", 4)
            time.sleep(1.5)
            m.shot("tab_grid_incognito")
            m.tap("New tab", 4)
            time.sleep(2)
            m.shot("incognito_home")
            check("new Incognito tab", m.find("You've gone Incognito", 5) is not None, m.texts()[:300])
            rid("btnTabs").click()
            time.sleep(1.5)
            m.tap("Close tab Incognito tab", 5, must=False)
            time.sleep(1)
            m.tap("Tabs", 4, must=False)
            time.sleep(1)
            for _ in range(5):
                d().swipe(540, 700, 540, 1900, 0.1)
            for _ in range(8):
                if m.find("Page A1", 1):
                    break
                d().swipe(540, 1500, 540, 900, 0.3)
                time.sleep(0.8)
            m.tap("Page A1", 5)
            time.sleep(1.5)
            check("a card opens its tab", "page/A1" in (address() or ""), address())

        def bookmark_history():
            m.open_url("/page/A", "NEXT A")
            menu(None)
            m.tap("Bookmark")
            time.sleep(1)
            menu("Bookmarks")
            m.shot("bookmarks")
            check("bookmark is in the list", m.find("Page A", 4) is not None, m.texts()[:300])
            m.tap("Options for Page A", 4)
            time.sleep(0.8)
            m.shot("bookmark_menu")
            d().press("back")
            d().press("back")
            time.sleep(1)
            menu("History")
            m.shot("history")
            t = m.texts()
            check("history by day", "Today" in t and "Page B" in t, t[:400])
            m.tap("Page B", 5)
            check("history opens a page", m.find("NEXT B", 10) is not None, m.texts()[:300])

        def find_bar():
            menu("Find in page")
            f = d()(className="android.widget.EditText")
            f.wait(timeout=5)
            f.set_text("text")
            time.sleep(2)
            m.shot("find")
            t = m.texts()
            check("find in page counts", re.search(r"\b1/9\d\d|1/\d{3}", t) is not None, t[:300])
            m.tap("Next match")
            time.sleep(1)
            check("find next", re.search(r"\b2/\d{3}", m.texts()) is not None, m.texts()[:300])
            m.tap("Close")

        def restore():
            m.open_url("/page/R", "NEXT R")
            m.tap("NEXT R")
            assert m.find("NEXT R1", 15), "no R1"
            time.sleep(6)
            m.shell("am force-stop " + PKG)
            time.sleep(1)
            m.shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
            ok = m.find("NEXT R1", 40) is not None
            m.shot("restored")
            check("the page comes back after a restart", ok, m.texts()[:300])
            time.sleep(1)
            d().press("back")
            check("its back list comes back too", m.find("NEXT R", 12) is not None, "%s | %s" % (address(), m.texts()[:300]))
            strip = d()(resourceId=PKG + ":id/tvTabTitle")
            names = [strip[i].get_text() for i in range(min(strip.count, 12))]
            check("restored tabs have their names", any(n and n.startswith("Page") for n in names) and not any(n and n.startswith("http") for n in names), names)

        def refresh():
            m.open_url("/long", "Paragraph 0", timeout=30) if False else m.open_url("/long")
            time.sleep(3)
            n = hits("/long")
            d().swipe(540, 700, 540, 1700, 0.35)
            time.sleep(3)
            check("pull down refreshes at the top", hits("/long") == n + 1, "%s -> %s" % (n, hits("/long")))
            d().swipe(540, 1700, 540, 500, 0.1)
            time.sleep(1.5)
            n = hits("/long")
            d().swipe(540, 900, 540, 1500, 0.3)
            time.sleep(2)
            check("no refresh in the middle of a page", hits("/long") == n, "%s -> %s" % (n, hits("/long")))

        def select_text():
            m.open_url("/long")
            time.sleep(3)
            d().long_click(300, 900, 0.9)
            time.sleep(2)
            m.shot("selected_text")
            t = m.texts()
            check("selected text has Copy, Share, Web search", "Copy" in t and ("Share" in t or "Web search" in t or "More options" in t), t[:400])
            d().press("back")

        for n, f in (("address bar", address_bar), ("menu", main_menu), ("page info", page_info), ("back and forward", back_forward),
                     ("link in a new tab", new_tab_link), ("long press on a link", long_press), ("tab screen", tab_grid),
                     ("bookmarks and history", bookmark_history), ("find in page", find_bar), ("restart", restore),
                     ("pull to refresh", refresh), ("selected text", select_text)):
            m.note("--", n)
            guard(n, f)

    # ------------------------------------------------------------------
    def pages():
        """search page, settings, downloads page, dialogs, error pages"""
        def search_page():
            m.open_url("/page/A", "NEXT A")
            rid("etAddress").click()
            time.sleep(2)
            m.shot("search_open")
            check("search page shows the open page", m.find("Copy address", 3) is not None, m.texts()[:300])
            f = d()(className="android.widget.EditText")
            f.set_text("page")
            time.sleep(2.5)
            m.shot("search_typed")
            t = m.texts()
            check("typed words find pages of the history", "Page A" in t and "search" in t, t[:400])
            f.set_text("localhost:8123/page/B")
            time.sleep(1.5)
            m.shot("search_address")
            d().press("enter")
            check("an address is opened", m.find("NEXT B", 15) is not None, m.texts()[:300])

        def settings():
            menu("Settings")
            time.sleep(1)
            m.shot("settings")
            t = m.texts()
            check("settings page", "Search engine" in t and "Theme" in t, t[:300])
            d().swipe(540, 1900, 540, 500, 0.2)
            time.sleep(1)
            m.shot("settings_2")
            d().swipe(540, 1900, 540, 300, 0.2)
            time.sleep(1)
            m.shot("settings_3")
            d().swipe(540, 500, 540, 1900, 0.1)
            d().swipe(540, 500, 540, 1900, 0.1)
            d().swipe(540, 500, 540, 1900, 0.1)
            time.sleep(1)
            m.tap("Theme")
            time.sleep(0.8)
            m.tap("Dark")
            time.sleep(1.5)
            m.shot("settings_dark")
            d().press("back")
            time.sleep(1.5)
            m.shot("page_dark")
            m.tap("Menu")
            time.sleep(1)
            m.shot("menu_dark")
            d().press("back")
            rid("btnTabs").click()
            time.sleep(1.5)
            m.shot("grid_dark")
            d().press("back")
            time.sleep(0.5)
            menu("New tab")
            time.sleep(1)
            m.shot("home_dark")
            menu("Settings")
            m.tap("Theme")
            m.tap("Light")
            time.sleep(1)
            d().press("back")
            time.sleep(1)
            m.shot("home_light")

        def shortcuts():
            m.tap("Add shortcut", 5)
            time.sleep(1)
            f = d()(className="android.widget.EditText")
            f[0].set_text("Test")
            f[1].set_text("localhost:8123/page/S")
            m.shot("shortcut_new")
            m.tap("Done")
            time.sleep(1)
            m.shot("shortcut_added")
            m.tap("Test")
            check("own shortcut opens", m.find("NEXT S", 15) is not None, m.texts()[:300])

        def dialogs():
            m.open_url("/prompts", "DO ALERT")
            n = len(site.logs)
            m.tap("DO ALERT")
            time.sleep(1)
            m.shot("alert")
            m.tap("OK", 5)
            check("alert", m.wait_log("ALERT done", 8, n), site.logs[n:])
            m.tap("DO CONFIRM")
            m.tap("Cancel", 6)
            check("confirm", m.wait_log("CONFIRM false", 8, n), site.logs[n:])
            m.tap("DO PROMPT")
            time.sleep(1)
            m.shot("prompt")
            m.tap("OK", 6)
            check("prompt", m.wait_log("PROMPT Ali", 8, n), site.logs[n:])
            m.tap("PLAIN LIST", 6)
            time.sleep(1)
            m.shot("select")
            m.tap("Two", 5)
            check("select list", m.wait_log("SELECT Two", 8, n), site.logs[n:])
            m.tap("DO COPY")
            check("clipboard", m.wait_log("COPY ok", 8, n), site.logs[n:])
            m.tap("DO PRINT")
            time.sleep(4)
            m.shot("print")
            check("print screen", "Save as PDF" in m.texts() or "Select a printer" in m.texts() or "Copies" in m.texts(), m.texts()[:300])
            d().press("back")
            time.sleep(1)

        def more_inputs():
            m.open_url("/more", "PLAIN LINK")
            n = len(site.logs)
            e = m.find("GROUP LIST", 3) or m.find("Apple", 3)
            e.click()
            if m.find("Oak", 4, exact=False) is None:
                # (a tap in the very moment in which the page appears is lost, in every browser)
                m.note("second tap on the list")
                e.click()
            time.sleep(1)
            m.shot("select_groups")
            m.tap("Oak", 5, exact=False)
            check("select with groups", m.wait_log("GROUP Oak", 8, n), site.logs[n:])
            m.tap("COLOR FIELD", 5)
            time.sleep(1)
            m.shot("color")
            m.tap("#188038", 5)
            m.tap("OK", 5)
            check("colour", m.wait_log("COLOR #188038", 8, n), site.logs[n:])
            for k, y in (("DATE", 0), ("DATETIME", 1)):
                # the little calendar at the end of the field
                cal = d()(textMatches="(?i)Calendar") if d()(textMatches="(?i)Calendar").exists else d()(descriptionMatches="(?i)Calendar")
                if cal.count > y:
                    cal[y].click()
                    time.sleep(1.2)
                    m.shot("picker_" + k)
                    m.tap("OK", 5)
                    time.sleep(1)
                    if k == "DATETIME":
                        m.tap("OK", 5)
                        time.sleep(1)
                else:
                    m.note("no calendar button", k, m.texts()[:300])
            m.note("dates:", site.logs[n:])
            m.tap("DO NOTIFY", 5)
            time.sleep(1)
            m.shot("notify_question")
            m.tap("Allow", 5)
            ok = m.wait_log("NOTIFY granted", 8, n)
            shown = m.wait_log("NOTE shown", 8, n)
            check("website notification", ok and shown, site.logs[n:])
            d().open_notification()
            time.sleep(1.5)
            m.shot("notification")
            m.tap("Hello from the site", 4, must=False)
            check("its tap reaches the page", m.wait_log("NOTE clicked", 8, n), site.logs[n:])
            time.sleep(1)
            n = len(site.logs)
            m.tap("LATE POPUP", 5)
            check("late pop-up is held back", m.wait_log("POPUP blocked", 14, n), site.logs[n:])
            m.shot("popup_blocked")

        def pictures():
            m.shell("rm -f /sdcard/Download/image-*")
            m.open_url("/more", "PLAIN LINK")
            time.sleep(3)
            for i, alt in enumerate(("BLOB PICTURE", "DATA PICTURE")):
                b = m.find("DO GEO", 5).info["bounds"]
                d().long_click(b["left"] + 200, b["bottom"] + 180 + i * 330, 0.9)
                time.sleep(1.5)
                m.shot("picture_menu_" + alt)
                m.tap("Download image", 5)
                time.sleep(3)
            out = m.shell("ls -la /sdcard/Download/ | grep image-")
            check("pictures inside the page are saved", out.count("image-") >= 2, out)

        def errors():
            m.open_url("http://localhost:8199/", "This site can't be reached", 20)
            m.shot("error_refused")
            check("error page", m.find("Reload", 3) is not None, m.texts()[:300])
            m.open_url("https://localhost:%d/page/T" % (site.PORT + 1), "Your connection is not private", 25)
            m.shot("error_cert")
            m.tap("Advanced", 5)
            time.sleep(0.8)
            m.tap("Continue to localhost", 5, exact=False)
            check("continue on a bad certificate", m.find("NEXT T", 15) is not None, m.texts()[:300])
            time.sleep(1)
            m.shot("cert_continued")
            m.shell("svc wifi disable; svc data disable")
            time.sleep(3)
            m.open_url("https://example.com/", "You are offline", 25)
            m.shot("error_offline")
            m.shell("svc wifi enable; svc data enable")
            check("the page opens when the internet is back", m.find("Example Domain", 45) is not None, m.texts()[:300])

        def downloads_page():
            m.open_url("/big", "BIG PAUSE")
            m.tap("BIG PAUSE")
            time.sleep(3)
            menu("Downloads")
            time.sleep(1.5)
            m.shot("downloads_running")
            m.tap("Pause", 5)
            time.sleep(1.5)
            m.shot("downloads_paused")
            size1 = m.texts()
            check("download is paused", "Paused" in size1, size1[:300])
            time.sleep(3)
            m.tap("Resume", 5)
            ok, why = m.wait_file("pause.apk", m.sha(site.file_bytes("pause.apk", 40000000)), 60)
            with site.lock:
                asked = [r for r in site.requests if r[0] == "pause.apk"]
            check("paused download goes on and is right", ok and len(asked) >= 2 and asked[-1][1], "%s %s" % (why, asked))
            time.sleep(1.5)
            m.shot("downloads_done")
            t = m.texts()
            check("finished file is in the list", "pause.apk" in t and "MB" in t, t[:300])
            m.tap("pause.apk", 5)
            time.sleep(3)
            m.shot("apk_tapped")
            m.note("apk tapped ->", m.texts()[:300])
            for _ in range(3):
                if m.find("Downloads", 1):
                    break
                d().press("back")
                time.sleep(1)
            back_to_page()
            m.open_url("/big", "BIG CANCEL")
            m.tap("BIG CANCEL")
            time.sleep(3)
            menu("Downloads")
            m.tap("Cancel download", 5)
            time.sleep(2)
            left = m.shell("ls -la /sdcard/Download/ | grep -c cancel").strip()
            check("cancelled download leaves nothing", left == "0", m.shell("ls -la /sdcard/Download/ | grep cancel"))
            back_to_page()

        for n, f in (("search page", search_page), ("settings", settings), ("shortcuts", shortcuts), ("dialogs", dialogs), ("more inputs", more_inputs),
                     ("pictures", pictures), ("downloads page", downloads_page), ("error pages", errors)):
            m.note("--", n)
            guard(n, f)

    # ------------------------------------------------------------------
    def tools():
        """the entries of "More tools", typing, full screen, landscape"""
        def typing():
            m.open_url("/prompts", "DO ALERT")
            time.sleep(2)
            n = len(site.logs)
            # the field stands right below the last button
            b = m.find("DO FULL", 6).info["bounds"]
            d().click(b["left"] + 200, b["bottom"] + (b["bottom"] - b["top"]) // 2 + 10)
            time.sleep(1.5)
            said = m.wait_log("FIELD", 14, n)
            m.shot("keyboard")
            m.note("field:", said)
            check("the keyboard does not cover the text field", said is not None and said.startswith("FIELD seen"), said)
            if m.H >= 2300 and int(m.shell("getprop ro.build.version.sdk").strip() or 0) >= 34:
                # the keys of the phone's own keyboard, at the speed of a quick thumb
                for x, y in ((654, 1932), (270, 1779), (966, 1932), (966, 1932), (912, 1779)):
                    d().click(x, y)
                    time.sleep(0.12)
                check("typing with the phone's keyboard", m.wait_log("TYPED hello", 8, n) or m.wait_log("TYPED Hello", 1, n), site.logs[n:][-6:])
                m.shot("typed")
                for _ in range(5):
                    m.shell("input keyevent 67")
                # much faster than any thumb: all taps in one go
                rows = {1779: "qwertyuiop", 1932: "asdfghjkl", 2088: "zxcvbnm"}
                first = {1779: 57, 1932: 111, 2088: 216}
                keys = {c: (first[y] + 107 * i, y) for y, r in rows.items() for i, c in enumerate(r)}
                keys[" "] = (591, 2247)
                text = "hello world again"
                n2 = len(site.logs)
                m.shell(";".join("input tap %d %d" % keys[c] for c in text), timeout=90)
                time.sleep(2.5)
                with site.lock:
                    typed = [x[6:] for x in site.logs[n2:] if x.startswith("TYPED ")]
                # (the messages of the page can overtake each other: the longest one is the last)
                last = max(typed, key=len) if typed else ""
                m.note("fast typing:", last)
                m.shot("typed_fast")
                check("fast typing keeps the order of the letters", last.strip().lower() == text, typed[-5:])
                for _ in range(len(last) + 2):
                    m.shell("input keyevent 67")
            for c in "123":
                m.shell("input text " + c)
                time.sleep(0.25)
            check("typing in a page", m.wait_log("TYPED 123", 10, n), site.logs[n:][-4:])
            d().press("back")
            time.sleep(1)
            # a field inside a frame of another site, far down on the page
            m.open_url("/framed")
            time.sleep(3)
            for _ in range(8):
                e = m.find("INNER FIELD", 1)
                if e is not None and 900 < e.info["bounds"]["bottom"] < m.H - 200:
                    break
                d().swipe(540, 1700, 540, 1100, 0.3)
                time.sleep(0.8)
            n = len(site.logs)
            m.tap("INNER FIELD", 5)
            said = m.wait_log("FRAME", 10, n)
            m.shot("keyboard_frame")
            m.note("frame:", said)
            check("the keyboard does not cover a field in a frame", said is not None and said.startswith("FRAME seen"), said)
            d().press("back")
            time.sleep(1)

        def full():
            m.open_url("/prompts", "DO FULL")
            time.sleep(1.5)
            n = len(site.logs)
            m.tap("DO FULL", 6)
            ok = m.wait_log("FULL ok", 8, n)
            time.sleep(2)
            m.shot("full_screen")
            check("full screen hides the bars", ok and not d()(resourceId=PKG + ":id/btnMenu").exists, site.logs[n:])
            d().press("back")
            time.sleep(1.5)
            check("back leaves full screen", d()(resourceId=PKG + ":id/btnMenu").exists, m.texts()[:200])

        def reading():
            m.open_url("/long")
            time.sleep(3)
            menu("Reading mode", more=True)
            time.sleep(1.5)
            m.shot("reading")
            check("reading mode", m.find("Read aloud", 4, exact=False) is not None, m.texts()[:300])
            d().press("back")
            time.sleep(1)

        def pdf():
            m.shell("rm -f /sdcard/Download/*.pdf")
            menu("Save as PDF", more=True)
            ok = False
            for _ in range(20):
                out = m.shell("ls -la /sdcard/Download/ | grep '.pdf'")
                if out.strip() and ".pending" not in out:
                    ok = True
                    break
                time.sleep(1)
            m.shot("pdf_saved")
            check("save as PDF", ok, out)

        def long_shot():
            menu("Screenshot of the whole page", more=True)
            time.sleep(5)
            m.shot("long_screenshot")
            out = m.shell("ls -la /sdcard/Pictures/RayanBrowser/")
            check("picture of the whole page", "Rayan-" in out, out + m.texts()[:200])

        def offline():
            m.tap("Menu")
            time.sleep(0.8)
            m.tap("Save page for offline reading")
            time.sleep(1.5)
            m.shot("offline_saved")
            menu("Offline pages", more=True)
            time.sleep(1)
            m.shot("offline_pages")
            check("offline page is kept", m.find("reads without internet", 4, exact=False) is not None, m.texts()[:300])
            back_to_page()

        def turned():
            m.open_url("/page/L", "NEXT L")
            d().set_orientation("left")
            time.sleep(3)
            m.shot("landscape_page")
            menu("New tab")
            time.sleep(1.5)
            m.shot("landscape_home")
            rid("btnTabs").click()
            time.sleep(2)
            m.shot("landscape_grid")
            d().press("back")
            m.tap("Menu")
            time.sleep(1)
            m.shot("landscape_menu")
            d().press("back")
            d().set_orientation("natural")
            time.sleep(2.5)
            m.shot("upright_again")
            check("turned and back", d()(resourceId=PKG + ":id/btnMenu").exists, m.texts()[:200])
            d().unfreeze_rotation() if hasattr(d(), "unfreeze_rotation") else d().freeze_rotation(False)

        def desktop():
            # (a site is only remembered by a real address, not by "localhost")
            base = "http://127.0.0.1:%d" % site.PORT
            m.open_url(base + "/page/D", "NEXT D")
            menu("Desktop site")
            time.sleep(5)
            m.shot("desktop_site")
            check("desktop site turns the phone", d().info["displayWidth"] > d().info["displayHeight"], d().info)
            # typing on a desktop page (the phone is turned: little room above the keyboard)
            m.open_url(base + "/prompts")
            time.sleep(4)
            check("the site is remembered as a desktop site", d().info["displayWidth"] > d().info["displayHeight"], d().info)
            for _ in range(8):
                e = m.find("DO FULL", 1)
                if e is not None and e.info["bounds"]["bottom"] < d().info["displayHeight"] - 150:
                    break
                d().swipe(900, 800, 900, 500, 0.3)
                time.sleep(0.8)
            m.shot("desktop_prompts")
            b = m.find("DO FULL", 3).info["bounds"]
            n = len(site.logs)
            d().click(b["left"] + 160, b["bottom"] + (b["bottom"] - b["top"]) // 2)
            said = m.wait_log("FIELD", 14, n)
            m.shot("desktop_keyboard")
            m.note("desktop field:", said)
            check("the keyboard does not cover a field of a desktop page", said is not None and said.startswith("FIELD seen"), said)
            d().press("back")
            time.sleep(1.5)
            # the phone is turned now ("Turn to landscape on desktop sites"): the menu has to be scrolled
            m.tap("Menu")
            time.sleep(1)
            for _ in range(5):
                if m.find("Desktop site", 1):
                    break
                w = d().info["displayWidth"]
                d().swipe(w - 300, 900, w - 300, 400, 0.2)
                time.sleep(0.6)
            m.shot("desktop_menu")
            m.tap("Desktop site")
            time.sleep(4)
            check("and off again", d().info["displayWidth"] < d().info["displayHeight"], d().info)

        def step():
            m.open_url("/page/X", "NEXT X")
            m.open_url("/page/Y", "NEXT Y")
            b = rid("etAddress").info["bounds"]
            y = (b["top"] + b["bottom"]) // 2
            d().swipe(300, y, 800, y, 0.08)
            time.sleep(2)
            check("swipe over the toolbar goes to the tab before", "page/X" in (address() or ""), address())
            d().swipe(400, y, 400, y + 500, 0.08)
            time.sleep(2)
            m.shot("grid_by_swipe")
            check("swipe down opens the tab screen", m.find("Tab options", 3) is not None, m.texts()[:200])
            d().press("back")

        for n, f in (("typing", typing), ("full screen", full), ("reading mode", reading), ("pdf", pdf), ("long screenshot", long_shot),
                     ("offline", offline), ("toolbar swipe", step), ("desktop site", desktop), ("landscape", turned)):
            m.note("--", n)
            guard(n, f)

    # ------------------------------------------------------------------
    def web():
        """real websites"""
        def look(url, name, words, wait=12):
            m.shell("am start -n %s -a android.intent.action.VIEW -d '%s'" % (m.ACT, url))
            time.sleep(wait)
            m.shot(name)
            t = m.texts()
            check("opens " + name, any(w.lower() in t.lower() for w in words), t[:400])

        def github():
            # a real app file of about 60 MB from a public release page
            url = "https://github.com/shehzadsumro11112-source/clipverse-build./releases/tag/studio-apk"
            m.shell("am start -n %s -a android.intent.action.VIEW -d '%s'" % (m.ACT, url))
            time.sleep(12)
            m.shot("github_release")
            for _ in range(12):
                if m.find("ClipVerse-phone.apk", 1, exact=False):
                    break
                d().swipe(540, 1800, 540, 700, 0.2)
                time.sleep(0.8)
            m.shot("github_file")
            m.tap("ClipVerse-phone.apk", 5, exact=False)
            time.sleep(4)
            m.shot("github_downloading")
            d().press("home")
            # the fingerprint that GitHub publishes for this file
            import json
            import urllib.request
            want = ""
            try:
                with urllib.request.urlopen("https://api.github.com/repos/shehzadsumro11112-source/clipverse-build./releases/tags/studio-apk", timeout=30) as r:
                    want = [a["digest"] for a in json.load(r)["assets"] if a["name"] == "ClipVerse-phone.apk"][0].replace("sha256:", "")
            except Exception as e:
                m.note("no fingerprint from GitHub", e)
            ok, why = m.wait_file("ClipVerse-phone.apk", want, 200)
            m.note("github file:", m.shell("ls -la /sdcard/Download/ | grep ClipVerse-phone").strip(), want)
            check("the real ClipVerse APK is downloaded from GitHub, byte for byte", ok and want, why)
            d().press("home")
            d().open_notification()
            time.sleep(1.5)
            m.shot("github_notification")
            d().press("back")

        guard("github download", github)

        def http_only():
            m.shell("am start -n %s" % m.ACT)
            time.sleep(3)
            go("neverssl.com")
            time.sleep(8)
            m.shot("http_only")
            t = m.texts()
            check("a site without https opens when typed", "neverssl" in t.lower(), t[:300])

        guard("http only", http_only)

        def secure_only():
            def switch():
                menu("Settings")
                for _ in range(8):
                    if m.find("Always use secure connections", 1):
                        break
                    d().swipe(540, 1800, 540, 900, 0.2)
                    time.sleep(0.6)
                m.tap("Always use secure connections")
                time.sleep(1)
                m.shot("secure_only_setting")
                d().press("back")
                time.sleep(1.5)
            switch()
            go("http://neverssl.com/")
            time.sleep(8)
            m.shot("secure_only_question")
            check("not secure site is held back", m.find("This site is not secure", 8) is not None, m.texts()[:300])
            m.tap("Continue to", 6, exact=False)
            time.sleep(6)
            m.shot("secure_only_continued")
            check("continue to a not secure site", "neverssl" in m.texts().lower() and not m.find("This site is not secure", 1), m.texts()[:300])
            switch()

        guard("secure only", secure_only)

        for url, name, words in (
            ("https://www.google.com/search?q=rayan+browser", "google", ("Google", "rayan")),
            ("https://vercel.com/new", "vercel", ("Vercel", "Continue", "Log in", "Sign")),
            ("https://en.wikipedia.org/wiki/Karachi", "wikipedia", ("Karachi",)),
            ("https://clipverse.click/", "clipverse", ("ClipVerse",)),
            ("https://www.daraz.pk/", "daraz", ("Daraz", "Search")),
        ):
            guard(name, lambda u=url, n=name, w=words: look(u, n, w))


    return {"chrome": chrome, "pages": pages, "tools": tools, "web": web}
