"""Drives a simulated phone through the app, the way a person would, and writes down what happened."""
import html, json, os, re, subprocess, sys, time, traceback
import xml.etree.ElementTree as ET

APP, PROBE = "com.littlecrabby.notifier", "com.littlecrabby.probe"
OUT = os.environ.get("OUT", "out")
os.makedirs(OUT, exist_ok=True)
report = []


def adb(*a, timeout=60, binary=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if binary else (r.stdout + r.stderr).decode("utf-8", "replace")


def sh(cmd, timeout=60):
    return adb("shell", cmd, timeout=timeout)


def note(name, good, detail=""):
    report.append({"check": name, "ok": good, "detail": str(detail)})
    print(("PASS  " if good else "FAIL  ") + name + (f"  [{detail}]" if detail != "" else ""), flush=True)
    with open(f"{OUT}/report.json", "w") as f:
        json.dump(report, f, indent=1)


count = [0]


def shot(name):
    count[0] += 1
    with open(f"{OUT}/{count[0]:02d}-{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))


LAST = []   # what nodes() found last


def nodes():
    """Everything on the screen, as a screen reader sees it."""
    global LAST
    for _ in range(4):
        out = sh("uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml")
        at = out.find("<?xml")
        if at >= 0:
            try:
                found = [n.attrib for n in ET.fromstring(out[at:]).iter("node")]
            except ET.ParseError:
                found = None
            hold = next((n for n in found or [] if n.get("text") == "Wait"), None)
            if hold and any(n.get("text", "").endswith("responding") for n in found):   # the simulated phone is slow, and says so
                print("   the phone says that something isn't responding, waiting", flush=True)
                x, y = middle(hold); sh(f"input tap {x} {y}"); time.sleep(8); continue
            if found is not None:
                LAST = found
                return found
        time.sleep(1)
    return []


def middle(n):
    a, b, c, d = map(int, re.findall(r"-?\d+", n["bounds"]))
    return (a + c) // 2, (b + d) // 2


def find(text=None, desc=None, has=None, cls=None, wait=12, last=False):
    end = time.time() + wait
    while True:
        hits = [n for n in nodes() if (text is None or n.get("text") == text) and (desc is None or n.get("content-desc") == desc)
                and (has is None or has.lower() in (n.get("text", "") + " " + n.get("content-desc", "")).lower()) and (cls is None or n.get("class", "").endswith(cls))]
        if hits:
            return hits[-1 if last else 0]
        if time.time() > end:
            return None
        time.sleep(.7)


def tap(text=None, desc=None, has=None, cls=None, wait=12, last=False, hold=False):
    n = find(text, desc, has, cls, wait, last)
    if n is None:
        shot("missing-" + re.sub(r"\W+", "-", str(text or desc or has or cls))[:30])
        raise RuntimeError(f"not on screen: {text or desc or has or cls}")
    x, y = middle(n)
    sh(f"input swipe {x} {y} {x} {y} 900" if hold else f"input tap {x} {y}")
    time.sleep(.9)
    return n


def swipe(up=True, part=.45):
    a, b = (1700, 1700 - int(2340 * part)) if up else (900, 900 + int(2340 * part))
    sh(f"input swipe 540 {a} 540 {b} 350")
    time.sleep(.8)


def drag(part=.4):
    """Scrolls down by just this part of the screen. The finger rests before it lets go, so the page doesn't roll on."""
    a, b = 1700, 1700 - int(2340 * part)
    moves = "; ".join(f"input motionevent MOVE 540 {a + (b - a) * k // 6}" for k in range(1, 7))
    sh(f"input motionevent DOWN 540 {a}; {moves}; sleep .2; input motionevent MOVE 540 {b}; input motionevent UP 540 {b}")
    time.sleep(.4)


def seek(tries=14, **kw):
    """Scrolls down until something is on screen."""
    last = None
    for _ in range(tries):
        n = find(wait=0, **kw)
        if n and middle(n)[1] < 2000:
            return n
        here = [(m.get("text"), m.get("bounds")) for m in LAST]
        if here == last: break   # the end of the page
        last = here
        drag()
    return find(wait=2, **kw)


def write(path, text, how="sync"):
    out = sh(f"am startservice -n {PROBE}/.Writer --es how {how} --es path '{path}' --es text '{text}'")
    if "rror" in out:
        print("write:", out.strip()[:300], flush=True)


def log(tag="Probe"):
    return sh(f"logcat -d -v raw -s {tag}:V")


def step(f):
    print(f"\n== {f.__name__}: {f.__doc__}", flush=True)
    sh("cmd statusbar collapse")
    try:
        f()
    except Exception as e:
        shot("stopped-" + f.__name__)
        note(f"{f.__name__} ran to the end", False, repr(e)[:300])
        traceback.print_exc()
    crashes()


seen_crashes = set()


def crashes():
    text = sh("logcat -d -b crash")
    for part in text.split("FATAL EXCEPTION")[1:]:
        if part[:900] in seen_crashes:
            continue
        seen_crashes.add(part[:900])
        if APP in part:
            note("no crash", False, part[:1800])
        elif "com.android.systemui" in part:
            note("the phone's own screens keep running", False, part[:900])


NOTE = "/storage/emulated/0/Documents/Vault/To-do.md"
TODO = ("---\\ntags: [todo]\\n---\\n## Today\\n- [ ] Finish lab report\\n- [x] Reply to Mei\\n- [ ] Pick up **parcel** by 20:00\\n    - [ ] Bring ID\\n\\n"
        "## This week\\n- [ ] Book dentist\\n- [ ] Renew train pass\\n1. Back up photos\\n2. Call [[Home|home]]\\n\\n> Quote with *style*\\n\\n---\\n| Day | Plan |\\n|---|---|\\n| Mon | Gym |\\n\\nPlain text with `code`, ~~old~~ and ==marked== words that run on for long enough to wrap onto a second line.\\n")


def setup():
    """Installs the app and gives the test helper what it needs"""
    print(sh("getprop ro.build.version.release; getprop ro.build.version.sdk_full; getprop ro.build.fingerprint"))
    for apk in ("app.apk", "probe.apk"):
        print(adb("install", "-r", "-g" if apk == "probe.apk" else "-t", apk, timeout=180).strip())
    sh(f"appops set {PROBE} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"appwidget grantbind --package {PROBE} --user 0; cmd deviceidle whitelist +{PROBE}")
    sh("settings put secure show_ime_with_hard_keyboard 1")
    sh("settings put system screen_off_timeout 1800000; svc power stayon true; settings put secure immersive_mode_confirmations confirmed")
    sh("logcat -G 8M; logcat -c; logcat -b crash -c")
    write(NOTE, TODO)
    write("/storage/emulated/0/Documents/Vault/Shopping.md", "# Shopping\\n- Rice\\n- Eggs\\n- Coffee filters\\n- Hand soap\\n")
    for _ in range(12):
        time.sleep(1.5)
        if {"To-do.md", "Shopping.md"} <= set(sh("ls /storage/emulated/0/Documents/Vault").split()): break
    note("test note written", "To-do.md" in sh("ls /storage/emulated/0/Documents/Vault").split(), sh("ls -la /storage/emulated/0/Documents/Vault").strip()[-200:])
    perms = re.findall(r"android\.permission\.(\w+)", sh(f"dumpsys package {APP} | sed -n '/requested permissions/,/install permissions/p'"))
    note("only three permissions", sorted(set(perms)) == ["POST_NOTIFICATIONS", "POST_PROMOTED_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED"], sorted(set(perms)))


def first_look():
    """Opens the app for the first time"""
    sh(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.MainPage")   # as the home screen does. Android only asks then
    if find(text="Allow", wait=10):
        shot("asks-for-notifications")
        tap(text="Allow")
    note("front page opens", find(text="Nothing here yet") is not None)
    shot("empty")
    tap(desc="Widgets"); shot("widgets-empty")
    tap(desc="Settings"); shot("settings-top")
    swipe(); shot("settings-middle"); swipe(); swipe(); shot("settings-end")


def pick(name):
    """Chooses a note in Android's file picker."""
    if not find(text=name, wait=6):
        if not find(text="Vault", wait=3):
            tap(desc="Show roots"); tap(has="sdk_gphone", wait=6); tap(text="Documents")
        tap(text="Vault")
    tap(text=name)
    time.sleep(2)


def add_widget():
    """Adds a widget, chooses the note and looks at the settings"""
    sh(f"am start -W -n {PROBE}/.Host --ez add true")
    time.sleep(3); shot("file-picker")
    pick("To-do.md")
    note("widget settings show the note", find(text="To-do.md") is not None)
    time.sleep(1.5); shot("widget-settings")
    swipe(); shot("widget-settings-2"); swipe(); shot("widget-settings-3")
    sh("input keyevent 4"); time.sleep(1)
    sh(f"am start -W -n {PROBE}/.Host --es sizes 380x420"); time.sleep(2)
    shot("widget-on-home")
    note("widget shows the formatted note", find(text="Finish lab report") is not None and find(has="Book dentist") is not None)


def drawn_after(t, limit):
    """Milliseconds from [t] until the home screen redrew the widget, or None."""
    end = time.time() + limit
    while time.time() < end:
        times = [int(m) for m in re.findall(r"DRAWN \d+ (\d+)", log())]
        late = [x for x in times if x >= t]
        if late:
            return late[0] - t
        time.sleep(.4)
    return None


def wrote(how, before):
    end = time.time() + 15
    while time.time() < end:
        times = [int(m) for m in re.findall(rf"WROTE {how} (\d+)", log())]
        if len(times) > before:
            return times[-1]
        time.sleep(.2)
    raise RuntimeError("the test helper did not write the file")


def refresh():
    """Changes the note from another app while this app is closed, and times the widget"""
    sh(f"am start -W -n {PROBE}/.Host --es sizes 380x420"); time.sleep(3)
    print("jobs:", sh(f"dumpsys jobscheduler | grep -A28 'JOB #.*{APP}' | head -45"))
    results = {}
    for how, rounds, limit in (("sync", 6, 40), ("noscan", 3, 40), ("edit", 2, 160), ("hidden", 3, 90)):
        if how == "hidden":   # a file that keeps pictures out of the gallery, which many vaults have
            sh("touch /storage/emulated/0/Documents/Vault/.nomedia"); time.sleep(3)
        for k in range(rounds):
            sh(f"am kill {APP}"); time.sleep(3)
            alive = sh(f"pidof {APP}").strip()
            way = "sync" if how == "hidden" else how
            before = len(re.findall(rf"WROTE {way} ", log()))
            word = f"Change {how} {k}"
            write(NOTE, f"## Today\\n- [ ] {word}\\n- [ ] Finish lab report\\n- [x] Reply to Mei\\n", way)
            t = wrote(way, before)
            ms = drawn_after(t, limit)
            shown = ms is not None and find(text=word, wait=5) is not None
            results.setdefault(how, []).append(ms)
            note(f"refresh, {how} {k + 1}", shown, f"{ms} ms, app was {'running' if alive else 'closed'}")
            time.sleep(2)
    print("refresh times:", results)
    shot("after-refresh")


def asleep():
    """Changes the note while the phone sleeps, then wakes it"""
    sh("svc power stayon false; input keyevent 223"); time.sleep(4)
    before = len(re.findall(r"WROTE sync ", log()))
    sh("dumpsys deviceidle force-idle"); time.sleep(2)
    write(NOTE, "## Today\\n- [ ] Changed while asleep\\n")
    try:
        t = wrote("sync", before)
        time.sleep(15)
        early = drawn_after(t, 1)
        sh("dumpsys deviceidle unforce; input keyevent 224"); woke = int(sh("date +%s%3N").strip()); sh("input keyevent 82")
        ms = early if early is not None else drawn_after(woke, 60)
        note("refresh after waking", ms is not None, f"{'already updated while asleep' if early is not None else str(ms) + ' ms after waking'}")
    finally:
        sh("dumpsys deviceidle unforce; input keyevent 224; input keyevent 82; svc power stayon true"); time.sleep(2)


STEPS = [setup, first_look, add_widget, refresh, asleep]

if __name__ == "__main__":
    chosen = os.environ.get("STEPS", "").split()
    try:
        from more import MORE
        STEPS += MORE
    except ImportError:
        pass
    for s in STEPS:
        if not chosen or s.__name__ in chosen or s is setup:
            step(s)
    with open(f"{OUT}/app-log.txt", "w") as f:
        f.write(sh(f"logcat -d -v time | grep -i -E 'notifier|probe|AndroidRuntime|RemoteViews|AppWidget' | tail -1500"))
    bad = [r for r in report if not r["ok"]]
    print(f"\n{len(report) - len(bad)} of {len(report)} checks passed")
    for r in bad:
        print(" -", r["check"], r["detail"][:400])
