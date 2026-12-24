#!/usr/bin/env python3
"""Runs Rayan Browser on an Android emulator and checks it with the test website in ci/site.py.

  python3 ci/run.py <apk> <suite> [<suite> …]      suites: upload download big ui web

Every check prints PASS or FAIL with the reason; pictures and logs go to out/.
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import traceback

sys.path.insert(0, os.path.dirname(__file__))
import site_loader  # noqa: E402  (ci/site.py under a name that does not clash with Python's own "site")

site = site_loader.site
PKG = os.environ.get("PKG", "com.rayanbrowser.app.test")
ACT = PKG + "/com.desk.browser.MainActivity"
BASE = "http://localhost:%d" % site.PORT
OUT = "out"
os.makedirs(OUT, exist_ok=True)
results = []
d = None


def sh(*a, timeout=60, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return (r.stdout + (b"" if r.returncode == 0 else r.stderr)).decode("utf-8", "replace")


def shell(cmd, timeout=60):
    return sh("shell", cmd, timeout=timeout)


def note(*a):
    line = " ".join(str(x) for x in a)
    print(time.strftime("%H:%M:%S"), line, flush=True)
    with open(OUT + "/run.log", "a") as f:
        f.write(line + "\n")


def result(name, ok, why=""):
    results.append({"name": name, "ok": bool(ok), "why": str(why)[:600]})
    note("PASS" if ok else "FAIL", name, "" if ok and not why else "-- " + str(why)[:600])


shots = 0
H = 2400


def shot(name):
    global shots
    shots += 1
    try:
        subprocess.run("adb exec-out screencap -p > %s/%02d_%s.png" % (OUT, shots, re.sub(r"[^A-Za-z0-9_-]", "_", name)), shell=True, timeout=40)
    except Exception as e:
        note("no picture", name, e)


def esc(t):
    return re.escape(t)


def clear_way():
    """the slow emulator shows "... isn't responding" over everything: away with it"""
    try:
        if d(textContains="isn't responding").exists:
            note("a phone window in the way:", d(textContains="isn't responding").get_text())
            for w in ("Close app", "Wait"):
                if d(text=w).exists:
                    d(text=w).click()
                    time.sleep(1)
                    break
    except Exception as e:
        note("clear_way", e)


def find(text, timeout=10, exact=True, cls=None):
    """an element by its text or its description"""
    end = time.time() + timeout
    pat = "(?is)^\\s*%s\\s*$" % esc(text) if exact else "(?is).*%s.*" % esc(text)
    fresh = time.time() + 6
    while True:
        if time.time() > fresh:
            # the phone's list of what is on the screen can be old: reading all of it makes it new
            fresh = time.time() + 6
            texts()
        for kw in ({"textMatches": pat}, {"descriptionMatches": pat}):
            if cls:
                kw["className"] = cls
            try:
                e = d(**kw)
                if e.exists:
                    return e
            except Exception as ex:
                note("find error", ex)
        clear_way()
        if time.time() > end:
            return None
        time.sleep(0.4)


def tap(text, timeout=12, exact=True, must=True, long=False):
    e = find(text, timeout, exact)
    if e is None:
        if must:
            shot("missing_" + text)
            raise AssertionError("not on the screen: " + text)
        return False
    try:
        b = e.info["bounds"]
        for _ in range(4):
            # a place below the edge of the screen (web pages tell about those too): scroll to it
            if b["bottom"] < H - 60 and b["top"] > 0:
                break
            up = b["bottom"] >= H - 60
            d.swipe(540, 1500 if up else 900, 540, 900 if up else 1500, 0.3)
            time.sleep(1)
            e = find(text, 3, exact)
            if e is None:
                raise AssertionError("lost while scrolling")
            b = e.info["bounds"]
        x, y = (b["left"] + b["right"]) // 2, (b["top"] + b["bottom"]) // 2
        if long:
            d.long_click(x, y, 0.9)
        else:
            d.click(x, y)
        return True
    except Exception as ex:
        if must:
            raise AssertionError("could not tap %s: %s" % (text, ex))
        return False


def texts():
    try:
        xml = d.dump_hierarchy()
    except Exception as e:
        return "dump error %s" % e
    out = []
    for m in re.finditer(r'(?:text|content-desc)="([^"]+)"', xml):
        if m.group(1) not in out:
            out.append(m.group(1))
    return " | ".join(out)


def wait_log(prefix, timeout=30, start=0):
    end = time.time() + timeout
    while time.time() < end:
        with site.lock:
            for i in range(start, len(site.logs)):
                if site.logs[i].startswith(prefix):
                    return site.logs[i]
        time.sleep(0.3)
    return None


def open_url(url, wait_text=None, timeout=45):
    if url.startswith("/"):
        url = BASE + url
    shell("am start -n %s -a android.intent.action.VIEW -d '%s'" % (ACT, url))
    if wait_text:
        if find(wait_text, timeout) is None:
            shot("page_missing_" + wait_text)
            raise AssertionError("page did not show " + wait_text + " :: " + texts()[:400])
    else:
        time.sleep(4)


def alive():
    return shell("pidof " + PKG).strip() != ""


def crashes():
    log = sh("logcat", "-d", "-v", "brief", timeout=120)
    bad = []
    lines = log.splitlines()
    for i, l in enumerate(lines):
        if "FATAL EXCEPTION" in l or ("ANR in " + PKG) in l:
            bad.append("\n".join(lines[i:i + 30]))
    return bad


# ---------------------------------------------------------------- files on the phone
FOLDER = {
    "index.html": b"<h1>hello</h1>", "api/push.js": b"export default 1", "api/deep/er/four/five/x.json": b"{\"deep\":true}",
    ".well-known/assetlinks.json": b"[]", "file with space.txt": b"space", "empty.txt": b"",
    "icons/icon-192.png": site.png(192, 192, (200, 100, 50)), "big.bin": site.file_bytes("big.bin", 3_000_000),
}
for _i in range(36):
    FOLDER["pages/page%02d.html" % _i] = b"<p>page %d</p>" % _i + b"x" * (_i * 500)


def push_files():
    root = "/tmp/rbfiles/SiteFolder"
    for name, data in FOLDER.items():
        f = os.path.join(root, name)
        os.makedirs(os.path.dirname(f), exist_ok=True)
        with open(f, "wb") as fh:
            fh.write(data)
    shell("mkdir -p /sdcard/Download")
    note(sh("push", root, "/sdcard/Download/", timeout=120).strip().splitlines()[-1:])
    for n, size in (("one.apk", 2_500_000), ("two.txt", 1200), ("large.aab", 45_000_000)):
        with open("/tmp/rbfiles/" + n, "wb") as fh:
            fh.write(site.file_bytes("up-" + n, size))
        sh("push", "/tmp/rbfiles/" + n, "/sdcard/Download/" + n, timeout=180)
    shell("content call --uri content://media --method scan_volume --arg external_primary", timeout=60)


def sha(b):
    return hashlib.sha256(b).hexdigest()


# ---------------------------------------------------------------- suites
def goto_downloads_in_picker(want="SiteFolder"):
    """the phone's file screen: open "Download" whatever it shows first"""
    for _ in range(4):
        if want == "SiteFolder" and find("SiteFolder", 2) or find("two.txt", 1):
            return
        if tap("Download", 3, must=False) or tap("Downloads", 2, must=False):
            time.sleep(1.5)
            continue
        if tap("Show roots", 2, must=False):
            time.sleep(1.5)
            e = find("Downloads", 3) or find("sdk", 3, exact=False)
            if e:
                e.click()
                time.sleep(1.5)
    if not (want == "SiteFolder" and find("SiteFolder", 3) or find("two.txt", 2)):
        shot("picker_lost")
        raise AssertionError("file screen: " + texts()[:500])


def suite_upload():
    open_url("/folder", "PICK FOLDER")
    n0, u0 = len(site.logs), len(site.uploads)
    time.sleep(2)
    tap("PICK FOLDER")
    time.sleep(3)
    if d(resourceId=PKG + ":id/btnMenu").exists:
        note("the first tap was lost, again")
        tap("PICK FOLDER")
        time.sleep(3)
    shot("folder_picker")
    goto_downloads_in_picker()
    tap("SiteFolder")
    time.sleep(1.5)
    # Android 10 says "Allow access to SiteFolder"
    if not tap("USE THIS FOLDER", 6, must=False):
        tap("Allow access to", 6, exact=False)
    tap("ALLOW", 10)
    time.sleep(1.2)
    shot("folder_after_allow")
    # the browser asks once more, like Chrome ("Upload 44 files to this site?")
    if tap("Upload", 12, must=False):
        note("the browser asked, Upload tapped")
    done = wait_log("DONE", 60, n0)
    shot("folder_done")
    with site.lock:
        got = {u["path"]: u for u in site.uploads[u0:]}
        said = site.logs[n0:]
    want = {"SiteFolder/" + k: v for k, v in FOLDER.items()}
    missing = [k for k in want if k not in got]
    wrong = [k for k in want if k in got and got[k]["sha"] != sha(want[k])]
    result("folder upload", done and not missing and not wrong,
           "page said %s; got %d of %d files; missing %s; wrong %s" % (said[:4], len(got), len(want), missing[:6], wrong[:6]))
    n1 = len(site.logs)
    tap("COUNT CLICKS", 10, must=False)
    result("page still answers after folder upload", wait_log("CLICK", 8, n1), texts()[:200])

    # one file, several files
    for button, names in (("PICK ONE", ["one.apk"]), ("PICK MANY", ["one.apk", "two.txt"]), ("PICK ONE", ["large.aab"])):
        open_url("/files", button)
        n0, u0 = len(site.logs), len(site.uploads)
        tap(button)
        time.sleep(3)
        shot("file_picker_" + names[-1])
        if find("Choose file", 1) or find("Files", 1):
            tap("Files", 2, must=False)
            time.sleep(2)
        goto_downloads_in_picker("two.txt")
        if len(names) == 1:
            tap(names[0])
        else:
            tap(names[0], long=True)
            time.sleep(1)
            for n in names[1:]:
                tap(n)
            tap("SELECT", 4, must=False) or tap("Open", 4, must=False)
        done = wait_log("DONE", 60, n0)
        with site.lock:
            got = {u["path"]: u for u in site.uploads[u0:]}
        ok = done and all(n in got and got[n]["sha"] == sha(site.file_bytes("up-" + n, os.path.getsize("/tmp/rbfiles/" + n))) for n in names)
        result("file upload " + "+".join(names), ok, "%s got %s" % (done, {k: v["size"] for k, v in got.items()}))
    for button in ("PICK PICTURE", "PICK APK"):
        open_url("/files", button)
        tap(button)
        time.sleep(3)
        shot("picker_" + button)
        note(button, "->", texts()[:300])
        d.press("back")
        time.sleep(1)


def phone_sha(name):
    out = shell("sha256sum '/sdcard/Download/%s'" % name, timeout=60)
    m = re.match(r"^([0-9a-f]{64})", out.strip())
    return m.group(1) if m else None


def wait_file(name, want, timeout=60):
    end = time.time() + timeout
    got = None
    while time.time() < end:
        got = phone_sha(name)
        if got == want:
            return True, "ok"
        time.sleep(1.5)
    return False, "phone has %s; list: %s" % (got, shell("ls -la /sdcard/Download | tail -25").replace("\n", " ; ")[-900:])


def suite_download():
    shell("rm -rf /sdcard/Download/*.txt /sdcard/Download/*.csv /sdcard/Download/plain* /sdcard/Download/*.zip")
    blob = bytes((i * 7) & 255 for i in range(800000))
    cases = [
        ("DL PLAIN", "plain.apk", site.file_bytes("plain.apk", 300000)),
        ("DL NEWTAB", "newtab.aab", site.file_bytes("newtab.aab", 400000)),
        ("DL REDIRECT", "redirect.apk", site.file_bytes("redirect.apk", 500000)),
        ("DL ATTR", "saved-name.txt", site.file_bytes("inline.txt", 1500)),
        ("DL WINDOW", "opened.zip", site.file_bytes("opened.zip", 250000)),
        ("DL BLOB", "from-blob.aab", blob),
        ("DL BIG BLOB", "big-blob.apk", bytes((i * 31 + (i >> 8)) & 255 for i in range(1 << 20)) * 64),
        ("DL DATA", "table.csv", b"a,b\n1,2\n"),
        ("DL POST", "posted.bin", site.file_bytes("posted.bin", 120000)),
        ("DL CHUNKED", "chunked.apk", site.file_bytes("chunked.apk", 700000)),
        ("DL URDU", "اردو file.pdf", site.file_bytes("اردو file.pdf", 9000)),
        ("DL NOEXT", "noext.apk", site.file_bytes("noext", 5000)),
        ("DL AGAIN", "plain (1).apk", site.file_bytes("plain.apk", 300000)),
    ]
    for button, name, data in cases:
        try:
            open_url("/dl", "DL PLAIN")
            if not find(button, 2):
                d.swipe(500, 1700, 500, 700, 0.2)
                time.sleep(1)
            if button in ("DL NOEXT", "DL AGAIN"):
                d.swipe(540, 1500, 540, 600, 0.2)
                time.sleep(1.5)
            tap(button)
            ok, why = wait_file(name, sha(data), 60 if len(data) > 5_000_000 else 30)
            if button in ("DL PLAIN", "DL NEWTAB"):
                shot("after_" + button)
            result("download " + button, ok, why)
        except AssertionError as e:
            result("download " + button, False, e)
    open_url("/", "Test home")
    shot("downloads_end")


def suite_big():
    """big files: in the background, cut connections, pause, cancel"""
    def data(n, s):
        return sha(site.file_bytes(n, s))
    open_url("/big", "BIG SLOW")
    tap("BIG SLOW")
    time.sleep(4)
    shot("big_started")
    d.press("home")
    time.sleep(10)
    d.open_notification()
    time.sleep(2)
    shot("big_notification")
    note("notification:", texts()[:500])
    d.press("back")
    d.press("home")
    time.sleep(4)
    note("process state:", shell("dumpsys activity processes %s | grep -iE 'curAdj|setAdj|curProcState|isFrozen|foregroundServices' | head -8" % PKG).replace("\n", " ; "))
    if os.environ.get("FREEZE") == "1":
        # what a real phone does to a browser without a download service
        note("freeze:", shell("am freeze %s" % PKG))
        time.sleep(35)
        note("unfreeze:", shell("am unfreeze %s" % PKG))
    ok, why = wait_file("big.apk", data("big.apk", 60000000), 90)
    result("big download while another app is open", ok, why)
    shot("big_done")
    for button, name, size, label in (("BIG CUT", "cut.aab", 30000000, "connection cut, goes on by itself"),
                                      ("BIG CUT NORANGE", "nocut.aab", 16000000, "connection cut, server cannot continue")):
        try:
            open_url("/big", button)
            tap(button)
            ok, why = wait_file(name, data(name, size), 70)
            with site.lock:
                asked = [r for r in site.requests if r[0] == name]
            result("download: " + label, ok, "%s; requests %s" % (why, asked))
        except AssertionError as e:
            result("download: " + label, False, e)
    shot("big_end")
    # the browser is swiped away from the list of apps while a file is coming in
    try:
        open_url("/big", "BIG PAUSE")
        tap("BIG PAUSE")
        time.sleep(4)
        d.press("recent")
        time.sleep(3)
        shot("recent_apps")
        # "Clear all" stands before the first card
        for _ in range(6):
            if tap("Clear all", 1, must=False):
                break
            d.swipe(200, 1200, 1000, 1200, 0.1)
            time.sleep(1)
        else:
            d.swipe(540, 1300, 540, 100, 0.06)
        time.sleep(3)
        shot("recent_apps_swiped")
        note("tasks:", shell("dumpsys activity recents | grep -c '%s'" % PKG).strip(), "pid", shell("pidof " + PKG).strip())
        d.press("home")
        ok, why = wait_file("pause.apk", data("pause.apk", 40000000), 90)
        result("download goes on after the browser is swiped away", ok, why)
        shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
        time.sleep(6)
        shot("after_swiped_away")
        result("the browser opens again", d(resourceId=PKG + ":id/btnMenu").exists, texts()[:300])
    except AssertionError as e:
        result("download goes on after the browser is swiped away", False, e)


def suite_ui():
    shell("am force-stop " + PKG)
    shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
    time.sleep(12)
    shot("home")
    note("home:", texts()[:600])
    for p in ("/page/A", "/page/B", "/long", "/prompts"):
        open_url(p)
        time.sleep(2)
    shot("page")
    if tap("Menu", 5, must=False):
        time.sleep(1.5)
        shot("menu")
        note("menu:", texts()[:900])
        d.press("back")
    if tap("4", 2, must=False) or tap("5", 2, must=False):
        time.sleep(2)
        shot("tabs")
        d.press("back")


SUITES = {"upload": suite_upload, "download": suite_download, "big": suite_big, "ui": suite_ui}


def write_results():
    with open(OUT + "/results.json", "w") as f:
        json.dump({"results": results, "logs": site.logs, "requests": site.requests[-200:], "hits": site.hits}, f, indent=1, ensure_ascii=False)


def main():
    try:
        run()
    except BaseException as e:
        if not isinstance(e, SystemExit):
            result("test run", False, "%s\n%s" % (e, traceback.format_exc()[-1500:]))
            shot("run_error")
            write_results()
            save_log("end")
        raise


def save_log(name):
    """the phone's log goes into the results (the emulator is gone after this script)"""
    try:
        with open(OUT + "/logcat_%s.txt" % name, "w") as f:
            f.write(sh("logcat", "-d", timeout=60)[-3_000_000:])
    except Exception as e:
        note("no logcat", e)


def run():
    global d, H
    apk, names = sys.argv[1], sys.argv[2:]
    import extra_suites
    import more_suites
    SUITES.update(extra_suites.suites(sys.modules[__name__]))
    SUITES.update(more_suites.suites(sys.modules[__name__]))
    site.start()
    for attempt in range(6):
        out = sh("install", "-r", "-g", apk, timeout=300).strip()[-200:]
        note("installing", apk, out)
        if "Success" in out:
            break
        # a new phone picture is still busy with itself
        time.sleep(40)
    for p in (site.PORT, site.PORT + 1):
        sh("reverse", "tcp:%d" % p, "tcp:%d" % p)
    shell("settings put secure show_ime_with_hard_keyboard 1")
    shell("settings put secure immersive_mode_confirmations confirmed")
    shell("settings put system screen_off_timeout 1800000")
    shell("settings put global hide_error_dialogs 1")
    shell("svc power stayon true")
    sh("logcat", "-c")
    push_files()
    import uiautomator2 as u2
    d = u2.connect()
    H = d.info.get("displayHeight") or H
    note("phone:", d.info.get("productName"), "android", shell("getprop ro.build.version.release").strip(), "sdk", shell("getprop ro.build.version.sdk").strip())
    if {"compare", "typing"} & set(names):
        shell("setprop log.tag.RayanTyping DEBUG")
        if os.environ.get("NOKEYS") == "1":
            shell("setprop log.tag.RayanNoKeys DEBUG")
    # the first start of the engine takes long on an emulator
    shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
    time.sleep(25)
    tap("Wait", 1, must=False)
    shot("first_start")
    for n in names:
        note("=== suite", n)
        try:
            SUITES[n]()
        except Exception as e:
            shot("error_" + n)
            result("suite " + n, False, "%s\n%s" % (e, traceback.format_exc()[-900:]))
        c = crashes()
        result("no crash in " + n, not c, "\n".join(c)[:1500])
        save_log(n)
        sh("logcat", "-c")
        write_results()
    bad = [r for r in results if not r["ok"]]
    print("\n==== %d checks, %d failed" % (len(results), len(bad)))
    for r in results:
        print(("PASS " if r["ok"] else "FAIL ") + r["name"] + ("" if r["ok"] else "  -- " + r["why"][:300]))
    sys.exit(1 if bad and os.environ.get("ALLOW_FAIL") != "1" else 0)


if __name__ == "__main__":
    main()
