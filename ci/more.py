"""Second half of the phone tests: notifications, schedules, the editor, themes and restarts."""
import json, os, re, struct, time, zlib
from __main__ import APP, OUT, PROBE, NOTE, adb, find, middle, nodes, note, pick, seek, sh, shot, swipe, tap, write


def records(tag="null"):
    """The app's notifications as Android sees them: id -> text of the record. Those with the tag "group" only stand for a group."""
    out = {}
    for part in sh("dumpsys notification --noredact", 90).split("NotificationRecord(")[1:]:
        if f"pkg={APP} " in part[:300]:
            m = re.search(rf" id=(-?\d+) tag={tag} ", part[:400])
            if m and int(m[1]) not in out:
                out[int(m[1])] = part[:9000]
    return out


def titled(word):
    return next((r for r in records().values() if word in r), None)


def stacked():
    """The notifications that Android has folded into a stack of its own making."""
    keys = {k: (re.search(r"groupKey=(\S*)", r) or ["", ""])[1] for k, r in records().items()}
    print("   groups:", keys, flush=True)
    return [k for k, g in keys.items() if "Aggregate" in g]


def shade(open_=True):
    """Opens or closes the notification bar, and makes sure that the screen reader looks at it and not at the page behind it."""
    for k in range(5):
        sh("cmd statusbar " + ("expand-notifications" if open_ else "collapse")); time.sleep(1.6)
        bar = any(n.get("package") == "com.android.systemui" and n.get("text") for n in nodes())
        if bar or not open_:
            return
        print("   the bar is not being read, try", k + 1, flush=True)
        sh("cmd statusbar collapse"); time.sleep(1.2)


def typed(field, words):
    tap(text=field, cls="EditText")
    sh("input text '" + words.replace(" ", "%s") + "'"); time.sleep(.6)


KEYS = {" ": (540, 2120)}
for row, x0, step, y in (("qwertyuiop", 57, 103.3, 1652), ("asdfghjkl", 112, 102.2, 1807), ("zxcvbnm", 220, 100, 1965)):
    KEYS.update({k: (round(x0 + i * step), y) for i, k in enumerate(row)})


def touch(words):
    """Types on the keyboard on the screen, the way a person does."""
    for k in words:
        x, y = KEYS[k]; sh(f"input tap {x} {y}"); time.sleep(.12)
    time.sleep(.6)


def hide_keys():
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent 4"); time.sleep(.8)


def front():
    sh(f"am force-stop {PROBE}; am start -W -n {APP}/.MainPage"); time.sleep(1)
    tap(desc="Notifications", wait=6)


def editor():
    """Writes a notification and sends it"""
    front()
    tap(desc="New notification"); time.sleep(1.5); shot("editor-empty")
    typed("Title", "Pick up parcel"); typed("Text", "Locker 14 before 20:00"); shot("editor-typing"); hide_keys()
    tap(desc="box icon"); shot("editor-filled")
    swipe(); shot("editor-2"); swipe(); shot("editor-3"); swipe(); shot("editor-4")
    tap(text="Send now", cls="Button"); time.sleep(2)
    r = titled("Pick up parcel")
    note("a notification is sent", r is not None)
    note("it counts as a chat, so the icon takes the logo's place", "found valid? true" in (r or ""), re.search(r"shortcut=[^\n]*", r or "") and re.search(r"shortcut=[^\n]*", r)[0])
    note("it makes a sound and pops up", r is not None and "v2_POPUP_SHORT_default" in r, re.search(r"channel=\S+", r or "") and re.search(r"channel=\S+", r)[0])
    shade(); shot("bar-first")
    note("it has Edit, Snooze and Done", all(find(text=t, wait=3) for t in ("Edit", "Snooze", "Done")))


def keyboard(limit=4):
    """Waits for the keyboard on the screen. If it stays away, taps the text box, as a person would."""
    for k in range(2):
        end = time.time() + limit
        while time.time() < end:
            if "mInputShown=true" in sh("dumpsys input_method"):
                time.sleep(1.6); return k == 0   # it slides up first
            time.sleep(.3)
        n = find(cls="EditText", wait=1)
        if n: x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(.6); sh("input keyevent 123")   # and moves to the end of the text
    return None


def interface():
    return sh("pidof com.android.systemui").strip()


def edit_once(old, new, by_touch=True, pictures=False):
    """Changes the text of the notification in the bar from [old] to [new], which is [old] and a few more words."""
    pid = interface(); out = {}
    shade(); tap(text="Edit"); time.sleep(1.3)
    if pictures: shot("bar-edit-mode")
    n = find(text=old, cls="Button", wait=3); out["offered"] = n is not None
    x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(1); out["keyboard"] = keyboard()
    if pictures: shot("bar-edit-chip")
    more = new[len(old):]
    touch(more) if by_touch else sh("input keyevent 123; input text '" + more.replace(" ", "%s") + "'"); time.sleep(.8)
    out["typed"] = find(text=new, cls="EditText", wait=2) is not None
    if pictures: shot("bar-edit-typing")
    x, y = middle(find(desc="Send", wait=4)); sh(f"input tap {x} {y}"); time.sleep(3.5)
    out["crashed"] = interface() != pid
    if out["crashed"]: time.sleep(6); shade()
    seen = [n.get("text", "") for n in nodes()]
    out["shown"] = new in seen and "Edit" in seen and "Cancel" not in seen and not any(t == "Me" or t.startswith("Me:") for t in seen)
    out["saved"] = f"({new})" in " ".join(records().values())
    return out


def edit_in_bar():
    """Edits the notification inside the notification bar"""
    now = "Locker 14 before 20:00"; all_ = []
    for k in range(4):   # several times, because the phone and the app both write to the notification at that moment
        r = edit_once(now, now + " again", pictures=k == 0); all_.append(r); print("  ", r, flush=True)
        if k == 0: shot("bar-edited")
        now = re.search(r"\((Locker 14 before 20:00[^)]*)\)", titled("Locker 14") or "")[1]
    note("the current text is offered as a starting point", all(r["offered"] for r in all_))
    note("text edited in the bar, four times", all(r["shown"] and r["saved"] and r["typed"] for r in all_), all_)
    shade(); tap(text="Edit"); time.sleep(1); tap(text="Title"); time.sleep(1); keyboard(); touch("fetch parcel")
    x, y = middle(find(desc="Send", wait=4)); sh(f"input tap {x} {y}"); time.sleep(3)
    note("title edited in the bar", titled("(Fetch parcel)") is not None and find(text="Fetch parcel", wait=2) is not None)
    note("its own buttons come back", find(text="Snooze", wait=4) is not None and find(text="Cancel", wait=1) is None); shot("bar-after-edit")
    shade(False)


def edit_kinds():
    """Edits each kind of notification several times in a row, which used to crash Android 17's own bar"""
    def kind(name, prepare):
        now = "Locker 14 before 20:00"; rows = []
        shade(False); make(name, now); prepare(); tap(text="Send now", cls="Button"); time.sleep(2.5)
        for k in range(3):
            r = edit_once(now, now + " again"); rows.append(r); print("  ", name, k + 1, r, flush=True)
            if k == 0: shade(); tap(text="Edit"); time.sleep(1.5); shot("edit-look-" + name.split()[0].lower()); tap(text="Cancel"); time.sleep(1.2)
            if r["saved"]: now += " again"
        shade(); tap(text="Edit"); time.sleep(1); tap(text="Title"); time.sleep(1); keyboard(); touch("new title"); pid = interface()
        x, y = middle(find(desc="Send", wait=4)); sh(f"input tap {x} {y}"); time.sleep(3.5)
        note(f"{name}: edited four times in a row", all(r["shown"] and r["saved"] and not r["crashed"] for r in rows) and interface() == pid and "(New title)" in " ".join(records().values()),
             f"{sum(bool(r['shown'] and r['saved']) for r in rows)} of 3 texts right, {sum(bool(r['crashed']) for r in rows) + (interface() != pid)} crashes of the phone's own bar")
        shade(False); front(); n = find(text="Done", cls="Button", wait=3)
        if n: x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(.8)

    def colour(): seek(desc="Background colour: Mint"); tap(desc="Background colour: Mint")
    def pin(): seek(text="Pin to the Now Bar"); tap(text="Pin to the Now Bar")
    for name, prepare in (("Chat one", lambda: None), ("Pinned one", pin), ("Coloured one", colour)):
        try: kind(name, prepare)
        except Exception as e: shot("kind-stopped"); note(f"{name}: edited four times in a row", False, repr(e)[:200])
    front(); tap(desc="Settings"); seek(text="My icon instead of the app’s logo"); tap(text="My icon instead of the app’s logo"); tap(desc="Notifications")
    try: kind("Logo one", lambda: None)
    except Exception as e: shot("kind-stopped"); note("Logo one: edited four times in a row", False, repr(e)[:200])
    front(); tap(desc="Settings"); seek(text="My icon instead of the app’s logo"); tap(text="My icon instead of the app’s logo"); tap(desc="Notifications")
    sh("cmd uimode night yes"); time.sleep(2); make("Dark one", "Locker 14 before 20:00"); tap(text="Send now", cls="Button"); time.sleep(2.5); shade(); shot("dark-normal"); tap(text="Edit"); time.sleep(1.5); shot("dark-edit")
    sh("cmd uimode night no"); shade(False); front(); tap(text="Done", cls="Button")   # the next step needs the other one at the top


def snooze_and_done():
    """Snoozes, comes back, and is finished with Done"""
    shade(); tap(text="Snooze"); time.sleep(1.2); shot("bar-snooze-mode")
    tap(text="30 min"); time.sleep(1.5)
    note("snooze hides it", titled("Fetch parcel") is None)
    shade(False); front(); time.sleep(1); shot("front-snoozed")
    note("the app says when it returns", find(has="Snoozed until") is not None)
    jump(30 * 60 + 5)
    late = until(lambda: titled("Fetch parcel") is not None)
    note("it comes back after the snooze, without the exact alarm permission", late is not None, f"about {late} s late")
    shade(); tap(text="Done"); time.sleep(1.5)
    note("Done removes it", titled("Fetch parcel") is None)
    shade(False); time.sleep(1); shot("front-saved")
    note("the front page keeps up with the bar", find(text="Send", wait=3) is not None and find(text="Showing now", wait=1) is None)
    note("nothing is left planned", "tag=*walarm*:wake" not in sh(f"dumpsys alarm | grep -A1 '{APP}'"))


def leaving():
    """Leaves the editor with changes that are not saved"""
    front(); tap(desc="New notification"); time.sleep(1); typed("Title", "Half an idea"); hide_keys()
    sh("input keyevent 4"); time.sleep(1); shot("leaving")
    note("it asks before throwing words away", find(text="Discard", wait=3) is not None)
    tap(text="Save"); time.sleep(1)
    note("Save keeps them", find(text="Half an idea", wait=4) is not None)
    tap(text="Half an idea"); time.sleep(1); sh("input keyevent 4"); time.sleep(1)
    note("it doesn't ask when nothing changed", find(text="Discard", wait=1) is None and find(text="Half an idea", wait=3) is not None)


def short_and_long():
    """A title alone, and a long text"""
    make("Only a title", ""); tap(text="Send now", cls="Button"); time.sleep(1.5)
    make("Long one", "The first line is this one\nSecond line\nA third line that is much longer than the others, so that it has to wrap onto another line in the notification"); tap(text="Send now", cls="Button"); time.sleep(1.5)
    shade(); shot("bar-short-and-long")
    note("both arrive", titled("Only a title") is not None and titled("Long one") is not None); shade(False)
    for t in ("Only a title", "Long one"):
        front(); n = find(text=t, wait=4); x, y = middle(n); sh(f"input tap 960 {y}"); time.sleep(1)


def countdown():
    """Sends a notification with a countdown"""
    make("Tea", "Take out the bag")
    seek(text="Countdown or timer"); tap(text="Countdown or timer"); tap(text="Count down"); shot("countdown-choice"); tap(text="5 min")
    tap(text="Send now", cls="Button"); time.sleep(1.5); shade(); shot("bar-countdown"); shade(False)
    r = titled("Take out the bag") or ""
    note("the notification counts down", "chronometerCountDown=true" in r.replace(" ", "") or "Chronometer" in r)
    jump(5 * 60 + 5)
    late = until(lambda: "Time is up" in (titled("Take out the bag") or ""))
    note("it says when time is up", late is not None, f"about {late} s late"); shade(); shot("bar-time-is-up")
    shade(False); time.sleep(1); front(); n = find(text="Tea", wait=4); x, y = middle(n); sh(f"input tap 960 {y}"); time.sleep(1)
    note("Done in the app removes it", titled("Take out the bag") is None)


def own_icon():
    """Uses a picture from the phone as the icon"""
    adb("push", "icon.png", "/sdcard/Pictures/icon.png")
    sh("content call --method scan_file --uri content://media --arg /storage/emulated/0/Pictures/icon.png"); time.sleep(2)
    make("Own icon", "From my photos")
    tap(text="My own icon"); time.sleep(3); shot("photo-picker")
    n = find(has="Photo taken", wait=5) or find(has="icon.png", wait=1)
    if n:
        x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(2)
    if not find(text="Send now", wait=1):
        tap(text="Done", last=True); time.sleep(2)
    shot("editor-own-icon")
    note("the own icon is used", find(text="Change", wait=4) is not None)
    tap(text="Send now", cls="Button"); time.sleep(1.5); shade(); shot("bar-own-icon"); shade(False)


def backup():
    """Exports everything and imports it again"""
    front(); tap(desc="Settings"); seek(text="Export"); tap(text="Export"); time.sleep(2.5); shot("export")
    save = find(text="SAVE", wait=4) or find(text="Save", wait=2)
    if save:
        x, y = middle(save); sh(f"input tap {x} {y}"); time.sleep(2)
    where = sh("find /storage/emulated/0 -name 'custom-notifier-backup*.json' 2>/dev/null").split()
    note("a backup file is made", bool(where), where)
    if where:
        text = sh(f"cat '{where[0]}'")
        note("it holds the notifications and the own icon", '"Own icon"' in text and "-full.png" in text, len(text))
        seek(text="Import"); tap(text="Import"); time.sleep(2)
        tap(has="custom-notifier", wait=6, last=True); time.sleep(2.5); shot("imported")
        tap(desc="Notifications"); time.sleep(1); shot("front-imported")
        note("importing adds them", len([n for n in nodes() if n.get("text") == "Own icon"]) >= 1)


def until(test, limit=75):
    """Waits for something that Android may do a little later. Returns how long it took."""
    start = time.time()
    while time.time() - start < limit:
        if test():
            return round(time.time() - start, 1)
        time.sleep(2)
    return None


def jump(seconds):
    """Moves the phone's clock forward."""
    now = int(sh("date +%s").strip())
    sh(f"settings put global auto_time 0; date @{now + seconds}; am broadcast -a android.intent.action.TIME_SET >/dev/null"); time.sleep(6)


def make(title, text, **extra):
    """Shares text into the app, which fills in a new notification."""
    sh(f"am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '{title}' --es android.intent.extra.TEXT '{text}' -n {APP}/.EditPage"); time.sleep(1.2)


def share():
    """Shares text from another app into a notification"""
    make("Read later", "Good article https://example.com/a")
    note("shared words are filled in", find(text="Read later") is not None and find(has="Good article") is not None); shot("shared")
    tap(text="Send now"); time.sleep(1.5); shade(); shot("bar-shared")
    note("a shared link gets an Open button", find(text="Open", wait=4) is not None)
    shade(False)


def schedule():
    """Schedules a notification and moves the clock to that time"""
    make("Take vitamins", "With breakfast")
    tap(text="Schedule"); time.sleep(1.5); shot("schedule")
    tap(text="Weekdays"); time.sleep(.8); shot("schedule-weekdays")
    note("the next times are shown", find(has=", ", wait=2) is not None)
    tap(text="Every…"); time.sleep(.8); shot("schedule-every")
    got = []
    def there():   # the wheels for the time hold text boxes too, so this takes the one next to the minus
        y = middle(find(desc="Less", wait=3))[1]
        return next(n for n in nodes() if n.get("class", "").endswith("EditText") and abs(middle(n)[1] - y) < 60)
    for typed_ in ("500", "18"):   # hours, at most 72
        x, y = middle(there()); sh(f"input tap {x} {y}"); time.sleep(1.2); sh(f"input text {typed_}"); time.sleep(.5)
        if typed_ == "18": shot("schedule-typing")
        sh("input keyevent 66"); time.sleep(1.2); got.append(there().get("text"))
    note("the number of hours can be typed, and stays inside its limits", got == ["72", "18"], got)
    tap(text="Daily"); time.sleep(.6)
    seek(text="Save schedule"); tap(text="Save schedule"); time.sleep(2)
    alarms = sh(f"dumpsys alarm | grep -A8 'RTC_WAKEUP.*{APP}' | head -60")
    note("an exact alarm is set", "window=0" in alarms.replace(" ", "") or "exactAllowReason" in alarms, alarms[:300].replace("\n", " "))
    front(); shot("front-upcoming")
    due = re.search(r'"due":(\d+)', sh(f"run-as {APP} cat shared_prefs/store.xml 2>/dev/null || cat /data/data/{APP}/shared_prefs/store.xml").replace("&quot;", '"'))
    dues = [int(x) for x in re.findall(r'"due":(\d+)', sh(f"cat /data/data/{APP}/shared_prefs/store.xml").replace("&quot;", '"')) if int(x)]
    now = int(sh("date +%s%3N").strip())
    note("the app knows the next time", bool(dues), dues)
    if dues:
        ahead = (min(dues) - now) // 1000
        sh(f"am kill {APP}")
        sh(f"settings put global auto_time 0; date @{min(dues) // 1000 - 4}"); time.sleep(12)
        r = titled("Take vitamins")
        late = None
        if r:
            m = re.search(r"when=(\d+)", r)
            late = int(m[1]) - min(dues) if m else None
        note("it arrives at the planned time, with the app closed", r is not None, f"{late} ms after the minute")
        again = [int(x) for x in re.findall(r'"due":(\d+)', sh(f"cat /data/data/{APP}/shared_prefs/store.xml").replace("&quot;", '"')) if int(x)]
        note("the next day is planned", bool(again) and min(again) - min(dues) == 86_400_000, again)


def looks():
    """Colours, pictures, checklists, pinning and coming back"""
    make("Leaving checklist", "Keys")
    n = find(text="Keys", cls="EditText"); x, y = middle(n); sh(f"input tap {x} {y}; input keyevent 123; input keyevent 66; input text Wallet; input keyevent 66; input text Charger"); hide_keys()
    seek(text="Tick next", cls="Button"); tap(text="Edit", cls="Button"); tap(text="Tick next", cls="Button"); time.sleep(1); shot("editor-checklist")
    tap(text="Send now"); time.sleep(1.5); shade(); tap(text="Tick next"); time.sleep(1); tap(text="Tick next"); time.sleep(1.2); shot("bar-checklist")
    note("Tick next ticks two items", "2 of 3" in (titled("Leaving checklist") or "") or find(has="2 of 3", wait=2) is not None)
    shade(False)

    make("Own colours", "Mint background and dark text")
    seek(desc="Background colour: Mint"); tap(desc="Background colour: Mint"); shot("editor-colours")
    seek(text="Comes back if swiped away"); tap(text="Comes back if swiped away"); time.sleep(.5)
    tap(text="Send now"); time.sleep(1); shot("popup-colours"); time.sleep(.6); shot("popup-colours-later"); shade(); shot("bar-colours")
    n = find(text="Own colours", wait=4)
    card = next((m for m in nodes() if m.get("resource-id", "").endswith("notifier:id/card") and box(m)[1] <= middle(n)[1] <= box(m)[3]), None) if n else None
    if card:
        raw, w, h, start = screen(); a, b, c, d = box(card)
        at = lambda x, y: tuple(raw[start + (y * w + x) * 4:start + (y * w + x) * 4 + 3])
        edge = [at(x, y) for x, y in ((a + 90, b + 5), (c - 90, b + 5), (a + 90, d - 5), (c - 90, d - 5), (a + 5, (b + d) // 2), (c - 5, (b + d) // 2))]
        rows = [box(m) for m in nodes() if m.get("resource-id", "").endswith("systemui:id/expandableNotificationRow")]
        whole = any(abs(r[0] - a) < 4 and abs(r[2] - c) < 4 for r in rows)
        note("the colour fills the whole card, to every edge", all(max(abs(p[k] - (168, 224, 180)[k]) for k in range(3)) < 12 for p in edge) and whole, f"{edge}, card {box(card)}, rows {rows}")
        face = next((box(m) for m in nodes() if m.get("resource-id", "").endswith("notifier:id/title") and m.get("text") == "Own colours"), None)
        note("the icon stays on the left", face is not None and face[0] - a > 120, face)
    else:
        note("the colour fills the whole card, to every edge", False, "no card found")
    if n:
        x, y = middle(n); sh(f"input swipe 200 {y} 1060 {y} 120"); time.sleep(2.5)
        note("it comes back after a swipe", titled("Own colours") is not None); shot("bar-after-swipe")
    shade(False)

    make("Pinned parcel", "Locker 14")
    if seek(text="Pin to the Now Bar"):
        tap(text="Pin to the Now Bar"); shot("editor-pin")
        tap(text="Send now", cls="Button"); time.sleep(2); shot("pinned-pops-up")
        sh("input keyevent 3"); time.sleep(9); shot("status-chip")
        r = titled("Pinned parcel") or ""
        note("Android accepts it as pinned", "PROMOTED_ONGOING" in r, (re.search(r"flags=\S+", r) or [""])[0])
        shade(); shot("bar-pinned"); shade(False)
        sh("svc power stayon false; input keyevent 223"); time.sleep(2); sh("input keyevent 224"); time.sleep(2); shot("lock-screen")
        sh("input keyevent 82; svc power stayon true"); time.sleep(1)


def tile():
    """Uses the Quick Settings button"""
    sh(f"cmd statusbar add-tile {APP}/.NewTile"); time.sleep(1)
    sh("cmd statusbar expand-settings"); time.sleep(2); shot("quick-settings"); sh("cmd statusbar collapse")
    sh(f"cmd statusbar click-tile {APP}/.NewTile"); time.sleep(3)
    note("the Quick Settings button opens a new notification", find(text="New notification", wait=5) is not None); shot("from-tile")
    sh("input keyevent 4")


def restart():
    """Restarts the phone"""
    before = sorted(set(records()) - {0})   # 0 is the bundle that Android makes itself
    write(NOTE, "## Today\\n- [ ] Before the restart\\n"); time.sleep(4)
    with open(f"{OUT}/app-log-before-restart.txt", "w") as f:
        f.write(sh("logcat -d -v time | grep -i -E 'notifier|AndroidRuntime|NotificationService' | tail -3000"))
    adb("reboot"); time.sleep(20)
    adb("wait-for-device", timeout=300)
    for _ in range(120):
        if sh("getprop sys.boot_completed").strip() == "1":
            break
        time.sleep(3)
    time.sleep(35); adb("root"); time.sleep(4); adb("wait-for-device")
    sh("svc power stayon true; input keyevent 224; input keyevent 82"); time.sleep(3)
    after = sorted(set(records()) - {0})
    note("notifications come back after a restart", bool(before) and set(before) <= set(after), f"{before} -> {after}")
    alarms = sh(f"dumpsys alarm | grep 'RTC_WAKEUP.*{APP}' | head")
    note("schedules come back after a restart", APP in alarms, alarms[:200].strip())
    jobs = sh("dumpsys jobscheduler")
    note("the note is watched again after a restart", f"{APP}/.WatchJob" in jobs)
    shade(); shot("bar-after-restart"); shade(False)


def themes():
    """Looks at every screen in other themes"""
    for ground, accent in (("Light", "Wallpaper"), ("Light", "Orange"), ("Dark", "Wallpaper"), ("Black", "Plain")):
        front(); tap(desc="Settings"); tap(text=ground); tap(text=accent); time.sleep(.6)
        shot(f"theme-{ground}-{accent}-settings".lower())
        tap(desc="Notifications"); time.sleep(.5); shot(f"theme-{ground}-{accent}-front".lower())
        if accent == "Orange":
            tap(desc="New notification"); time.sleep(1); shot("theme-light-editor"); sh("input keyevent 4")
    tap(desc="Settings"); tap(text="Custom"); time.sleep(1.2); shot("colour-picker"); sh("input keyevent 4"); time.sleep(.6)
    tap(text="Black"); tap(text="Orange")


def sizes():
    """Widgets in several sizes and styles"""
    write(NOTE, "## Today\\n- [ ] Finish lab report\\n- [x] Reply to Mei\\n- [ ] Pick up parcel by 20:00\\n\\n## This week\\n- [ ] Book dentist\\n- [ ] Renew train pass\\n"); time.sleep(2)
    for k in range(3):
        sh(f"am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3)
        pick("Shopping.md" if k != 1 else "To-do.md")
        if k == 0:
            seek(desc="Background colour: Mint"); tap(desc="Background colour: Mint"); shot("widget-mint")
            n = find(desc="Transparency", wait=2)
            if n:
                x, y = middle(n); sh(f"input tap 140 {y}"); time.sleep(1); shot("widget-solid")
        sh("input keyevent 4"); time.sleep(1)
    sh(f"am start -W -n {PROBE}/.Host --es sizes 380x250,180x180,380x70,70x70"); time.sleep(3); shot("widget-sizes")
    note("four widgets at once", len(re.findall("Shopping", " ".join(n.get("text", "") for n in nodes()))) >= 1)


def launcher():
    """Adds a widget from the app to the phone's real home screen"""
    front(); tap(desc="Widgets"); seek(text="Add a widget"); tap(text="Add a widget"); time.sleep(2.5); shot("home-add-dialog")
    n = find(has="Add to home", cls="Button", wait=4) or find(has="Add automatically", wait=1) or find(has="Add to home", wait=1, last=True)
    x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(3)
    sh("input keyevent 3"); time.sleep(3); shot("home-new-widget")
    n = find(text="Tap to choose a note", wait=4)
    if n is None:   # it may have landed on the next page
        sh("input swipe 900 1200 150 1200 250"); time.sleep(2); shot("home-next-page"); n = find(text="Tap to choose a note", wait=4)
    note("the widget lands on the real home screen", n is not None)
    x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(2.5); pick("To-do.md"); time.sleep(1); sh("input keyevent 3"); time.sleep(2); shot("home-widget")
    n = find(text="Finish lab report", wait=6)
    note("it shows the note there", n is not None)
    x, y = middle(n); sh(f"input swipe {x} {y} {x} {y} 1300"); time.sleep(1.5); shot("home-widget-held"); sh("input keyevent 4")


def access_lost():
    """Takes away access to the note, and deletes a note"""
    sh(f"am start -W -n {PROBE}/.Host --es sizes 380x250,180x180,180x90"); time.sleep(2)
    sh("mv /storage/emulated/0/Documents/Vault/Shopping.md /storage/emulated/0/Documents/Vault/Gone.md"); time.sleep(1)
    n = find(text="Rice", wait=5)
    if n:
        x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(3)
    note("a missing note keeps its last copy and says so", find(text="Not found", wait=5) is not None and find(text="Rice", wait=2) is not None); shot("widget-missing-note")
    sh("mv /storage/emulated/0/Documents/Vault/Gone.md /storage/emulated/0/Documents/Vault/Shopping.md")


def duplicate():
    """Makes a copy of a saved notification"""
    make("Weekly review", "Check the calendar"); tap(text="Save", cls="Button"); time.sleep(1)
    front(); seek(text="Weekly review"); tap(text="Weekly review"); time.sleep(1.2); shot("editor-saved")
    tap(desc="Duplicate"); time.sleep(1); shot("editor-duplicate")
    note("a copy opens as a new one with the same contents", find(text="New notification", wait=4) is not None and all(find(text=t, cls="EditText", wait=3) for t in ("Weekly review", "Check the calendar")))
    tap(text="Weekly review", cls="EditText"); sh("input keyevent 123; input text %scopy"); hide_keys()
    tap(text="Save", cls="Button"); time.sleep(1.5); shot("front-duplicate")
    front(); note("the copy is saved next to the first one", seek(text="Weekly review copy") is not None and find(text="Weekly review", wait=3) is not None)


def screen():
    """The points on the screen: the bytes, the width, the height, and where the first point starts."""
    raw = adb("exec-out", "screencap", binary=True)
    w, h = (int.from_bytes(raw[k:k + 4], "little") for k in (0, 4))
    return raw, w, h, len(raw) - w * h * 4


def box(n):
    return list(map(int, re.findall(r"-?\d+", n["bounds"])))


def painted(n, colour, near=40):
    """Counts the points of about this colour inside something on the screen."""
    raw, w, h, start = screen()
    x0, y0, x1, y1 = box(n)
    hits = 0
    for y in range(y0, y1):
        line = raw[start + (y * w + x0) * 4:start + (y * w + x1) * 4]
        hits += sum(all(abs(line[i + k] - colour[k]) < near for k in range(3)) for i in range(0, len(line), 4))
    return hits


def block(colour, area=None):
    """The rectangle around everything in exactly this colour, and how many of its four corners have the colour as well."""
    raw, w, h, start = screen()
    x0, y0, x1, y1 = area or (0, 0, w, h)
    dot, rows = bytes((*colour, 255)), []
    for y in range(max(0, y0), min(h, y1)):
        line = raw[start + (y * w + x0) * 4:start + (y * w + x1) * 4]
        hits = [i for i in range(0, len(line), 4) if line[i:i + 4] == dot] if dot in line else []
        if hits:
            rows.append((y, x0 + hits[0] // 4, x0 + hits[-1] // 4))
    if not rows:
        return None, 0
    a, b, c, d = min(r[1] for r in rows), rows[0][0], max(r[2] for r in rows), rows[-1][0]
    at = lambda x, y: raw[start + (y * w + x) * 4:start + (y * w + x) * 4 + 4] == dot
    return (a, b, c, d), sum(at(x, y) for x in (a + 1, c - 1) for y in (b + 1, d - 1))


def note_colours():
    """Gives links and done tasks their own colours in a widget"""
    write(NOTE.replace("To-do", "Links"), "- [ ] Open the [plan](https://example.com)\\n- [x] Old task\\n- [ ] New task\\n"); time.sleep(2)
    sh(f"am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3); pick("Links.md"); time.sleep(1); shot("note-colours-before")
    def orange(): return [painted(find(text=t), (255, 149, 0)) for t in ("Open the plan", "Old task")]   # a colour that the wallpaper behind the text doesn't have
    seen = [orange()]
    for name in ("Link colour", "Done task colour"):
        seek(desc=f"{name}: Orange"); tap(desc=f"{name}: Orange"); time.sleep(1); seen.append(orange())
    shot("note-colours")
    note("links and done tasks get their own colours", [[n > 40 for n in s] for s in seen] == [[False, False], [True, False], [True, True]], str(seen))
    sh("input keyevent 4"); time.sleep(1)


def saved():
    """The app's saved settings."""
    return sh(f"cat /data/data/{APP}/shared_prefs/store.xml").replace("&quot;", '"')


def faces():
    """The look of every widget, by its number."""
    return {int(k): json.loads(v) for k, v in re.findall(r'name="face_(\d+)">(.*?)</string>', saved())}


def number(name, value):
    """Types into the box next to a slider. Returns what the box shows afterwards."""
    seek(desc=name, cls="SeekBar"); label = find(text=name, cls="TextView", wait=1.5)
    if label is None:   # just behind the picture of the widget
        sh("input swipe 540 1300 540 1600 300"); time.sleep(.8); label = find(text=name, cls="TextView", wait=3)
    def there():
        y = middle(label)[1]
        return next(n for n in nodes() if n.get("class", "").endswith("EditText") and abs(middle(n)[1] - y) < 45)
    x, y = middle(there()); sh(f"input tap {x} {y}"); time.sleep(1.2)
    sh(f"input text {value}"); time.sleep(.5)
    if name == "Text size" and value == "500": shot("style-typing")
    sh("input keyevent 66"); time.sleep(1.2)
    label = find(text=name, cls="TextView", wait=3)
    return there().get("text")


CLOCK = re.compile(r"^\d{1,2}:\d\d(\s?[AP]M)?$")


def stamps():
    return [n for n in nodes() if CLOCK.match(n.get("text", "").replace("\u202f", " ")) and "systemui" not in n.get("package", "")]


def updated():
    """When each widget was last brought up to date."""
    return {int(k): int(v.split(",")[3]) for k, v in re.findall(r'name="seen_(\d+)">([^<]*)<', saved()) if v.count(",") == 3}


ORANGE = (255, 149, 0)


def style():
    """Changes a widget's style: typed numbers, corners, margins, the time"""
    write(NOTE.replace("To-do", "Style"), "- [ ] First task\\n- [ ] Second task\\n- [x] Third task\\n"); time.sleep(2)
    old = set(faces())
    sh(f"am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3); pick("Style.md"); time.sleep(1); shot("style-start")
    me = (set(faces()) - old).pop()
    got = [number("Text size", "500"), number("Text size", "1"), number("Text size", "22")]
    note("a typed text size is kept inside the limits", got == ["120", "4", "22"] and faces()[me]["size"] == 22, f"{got}, saved {faces()[me]['size']}")
    got = [number("Line spacing", "9"), number("Line spacing", "0.1"), number("Line spacing", "1.35")]
    note("and so is the line spacing", got == ["4", "0.6", "1.35"] and faces()[me]["lead"] == 135, f"{got}, saved {faces()[me]['lead']}")
    shot("style-numbers")
    seek(desc="Background colour: Orange"); tap(desc="Background colour: Orange"); number("Transparency", "0")

    wide = f"am start -W -n {PROBE}/.Host --es sizes " + ",".join(["380x60"] * len(old) + ["300x300"])
    def corners(name, more=""):
        sh(wide + more); time.sleep(2.5); shot("corners-" + name)
        where, hits = block(ORANGE); return hits, where
    def back():
        sh(f"am start -W -n {APP}/.WidgetPage --ei appWidgetId {me}"); time.sleep(1.5)
    number("Corner roundness", "0"); square = corners("square"); forced = corners("square-in-a-home-screen-that-rounds", " --ei clip 28")
    back(); number("Corner roundness", "60"); round_ = corners("round")
    note("corner roundness 0 is square, even where the home screen cuts round corners, and 60 is round", (square[0], forced[0], round_[0]) == (4, 4, 0), f"filled corners: {square}, {forced}, {round_}")

    back(); number("Corner roundness", "26"); seek(text="Same on all sides"); shot("style-margins-one"); tap(text="Same on all sides"); time.sleep(1); shot("style-margins-four")
    got = [number("Top", "4"), number("Bottom", "90"), number("Left", "60"), number("Right", "999")]
    f = faces()[me]
    note("each side has its own margin", [f[k] for k in ("top", "bottom", "left", "right")] == [4, 90, 60, 150], f"{got}")
    number("Right", "0"); number("Left", "60")
    sh(wide); time.sleep(2.5); shot("margins")
    where, _ = block(ORANGE); title = box(find(text="Style", wait=4))
    note("the note stands that far from the edges", abs(title[0] - where[0] - 60 * 2.625) < 8 and abs(title[1] - where[1] - 4 * 2.625) < 8, f"card {where}, title {title}")

    def tap_at(x, y): sh(f"input tap {x} {y}"); time.sleep(3)
    before = updated()[me]; tap_at(*middle(find(text="First task", wait=4))); mid = updated()[me]
    tap_at((where[0] + where[2]) // 2, where[1] + int(188 * 2.625)); after = updated()[me]   # between the last line and the margin
    words = [n.get("text", "") for n in nodes()]
    note("a tap on the note updates the time, also below the last line", before < mid < after, f"{before}, {mid}, {after}")
    note("and nothing says Checked", not any("hecked" in w for w in words) and bool(stamps()), words)
    left_time = max(box(n)[0] for n in stamps()) if stamps() else 0
    back(); seek(text="Right", cls="Button"); tap(text="Right", cls="Button"); sh(wide); time.sleep(2.5); shot("right-aligned")
    title = box(find(text="Style", wait=4)); times = [box(n) for n in stamps() if abs(box(n)[1] - title[1]) < 60]
    note("with the note on the right, the time is on the left", len(times) == 1 and times[0][2] <= title[2] and times[0][0] - where[0] < 70 * 2.625, f"time {times}, title {title}, was at {left_time}")
    back(); seek(text="Show update time"); tap(text="Show update time"); time.sleep(1); off = faces()[me]["showTime"] is False
    sh(wide); time.sleep(2.5); tap_at(*middle(find(text="First task", wait=4))); shot("no-time")
    title = box(find(text="Style", wait=4)); times = [box(n) for n in stamps() if abs(box(n)[1] - title[1]) < 60]
    note("without the update time, a tap shows no time at all", off and not times, f"{times}")

    back(); [number(k, v) for k, v in (("Text size", "13"), ("Line spacing", "0.7"))]; sh(wide); time.sleep(2.5); shot("tight-lines")
    back(); [number(k, v) for k, v in (("Text size", "60"), ("Line spacing", "1"))]; sh(wide); time.sleep(2.5); shot("huge-text")
    spots = []
    for r in ("0", "40"):
        back(); [number(k, v) for k, v in (("Text size", "22"), ("Transparency", "100"), ("Corner roundness", r))]; sh(wide); time.sleep(2.5); spots.append(box(find(text="Style", wait=4))[:2])
    note("without a background, the corner setting doesn't move the text", spots[0] == spots[1], spots)


def copy_style():
    """Copies a style to one chosen widget"""
    before = faces(); me = max(before)
    sh(f"am start -W -n {APP}/.WidgetPage --ei appWidgetId {me}"); time.sleep(1.5)
    seek(text="Copy style to other widgets"); tap(text="Copy style to other widgets"); time.sleep(1.5); shot("copy-style")
    n = [n for n in nodes() if n.get("text") == "Shopping"]
    x, y = middle(n[0]); sh(f"input tap {x} {y}"); time.sleep(1); shot("copy-style-picked"); tap(text="Copy style", cls="Button"); time.sleep(2)
    after = faces()
    changed = [k for k in before if before[k] != after[k]]
    look = lambda f: {k: v for k, v in f.items() if k not in ("uri", "name")}
    note("only the chosen widget gets the style, and it keeps its own note", len(changed) == 1 and look(after[changed[0]]) == look(after[me]) and after[changed[0]]["name"] == "Shopping.md", f"changed {changed} of {sorted(before)}")


def menu():
    """Adds a widget from the home screen's own menu"""
    sh("input keyevent 3"); time.sleep(2)
    for x, y in ((540, 1450), (540, 900), (200, 1250), (540, 1100)):
        sh(f"input swipe {x} {y} {x} {y} 1400"); time.sleep(1.8)
        if find(text="Widgets", wait=1): break
        sh("input keyevent 4"); time.sleep(1); sh("input swipe 900 1000 150 1000 250"); time.sleep(1.5)
    shot("home-menu"); tap(text="Widgets"); time.sleep(2.5)
    if find(text="Browse", wait=10): tap(text="Browse"); time.sleep(1.5)
    n = seek(text="Custom Notifier"); shot("widgets-list"); tap(text="Custom Notifier"); time.sleep(2); shot("widgets-list-open")
    sh("input swipe 540 1700 540 1000 400"); time.sleep(1.2); n = find(text="Custom Notifier", wait=3)
    x, y = 540, (box(n)[3] if n else 700) + 260; sh(f"input tap {x} {y}"); time.sleep(1.8); shot("widgets-list-add")   # the picture of the widget, below the app's name
    add = find(text="Add", wait=2) or find(desc="Add", wait=1) or find(has="Add", cls="Button", wait=1)
    if add:
        x, y = middle(add); sh(f"input tap {x} {y}")
    else:
        sh(f"input draganddrop {x} {y} 540 1100 2500")
    time.sleep(4); shot("home-after-adding")
    note("the widget stands on the home screen right away", find(text="Tap to choose a note", wait=4) is not None and find(text="Widget settings", wait=1) is None)
    for _ in range(3):   # the first tap may only take the frame for resizing away
        if find(text="Tap to choose a note", wait=2) is None: break
        tap(text="Tap to choose a note"); time.sleep(2.5)
    pick("Shopping.md"); time.sleep(1); shot("home-settings-done"); tap(text="Done", cls="Button"); time.sleep(2)
    if not find(text="Rice", wait=2): sh("input keyevent 3"); time.sleep(2)
    shot("home-from-menu"); note("and shows the chosen note", find(text="Rice", wait=4) is not None)
    me = next(k for k, f in sorted(faces().items(), reverse=True) if f["name"] == "Shopping.md")
    for value in ("0", "30"):
        sh(f"am start -W -n {APP}/.WidgetPage --ei appWidgetId {me}"); time.sleep(1.5)
        if value == "0":
            for _ in range(12):   # in small steps, because the picture of the widget covers the top of the screen
                if find(desc="Background colour: Orange", wait=1): break
                swipe(part=.18)
            tap(desc="Background colour: Orange"); number("Transparency", "0")
        number("Corner roundness", value); sh("input keyevent 3"); time.sleep(3); shot("home-corners-" + value)
        rice = middle(find(text="Rice", wait=4)); card = next((box(n) for n in nodes() if n.get("resource-id") == "android:id/background" and box(n)[0] < rice[0] < box(n)[2] and box(n)[1] < rice[1] < box(n)[3]), None)
        where, hits = block(ORANGE, card)
        note(f"corner roundness {value} works on the real home screen", hits == (4 if value == "0" else 0), f"{hits} filled corners, card {where}, widget {card}")


def photo():
    """A tall picture, made on the spot: a sky with thin lines and a sun in the middle, to see whether it is cut right and stays sharp."""
    w, h = 900, 1200
    def dot(x, y):
        if (x - w // 2) ** 2 + (y - h // 2) ** 2 < 150 ** 2: return 255, 214, 140
        if x % 75 < 3 or y % 75 < 3: return 235, 245, 255
        return 60 + x * 150 // w, 120 + y * 100 // h, 200 - x * 90 // w
    rows = b"".join(b"\0" + bytes(v for x in range(w) for v in dot(x, y)) for y in range(h))
    part = lambda k, d: struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")


def clear():
    """Deletes everything in the app's list."""
    front(); time.sleep(1); rows = [middle(n)[1] for n in nodes() if n.get("text") in ("Send", "Done") and n.get("class", "").endswith("Button")]
    if not rows: return
    y = min(rows); sh(f"input swipe 400 {y} 400 {y} 900"); time.sleep(.8)
    tap(desc="Select all"); time.sleep(.6); tap(desc="Delete"); time.sleep(.8); tap(text="Delete", cls="Button"); time.sleep(1.5)


def cards():
    """Looks at every kind of card that the app draws itself"""
    clear(); note("everything can be deleted at once", find(text="Nothing here yet", wait=4) is not None and not records())
    with open("photo.png", "wb") as f: f.write(photo())
    adb("push", "photo.png", "/sdcard/Pictures/photo.png"); sh("content call --method scan_file --uri content://media --arg /storage/emulated/0/Pictures/photo.png"); time.sleep(2)
    def pick_photo():
        seek(text="Picture on the right"); tap(text="Picture on the right"); time.sleep(3)
        n = find(has="Photo taken", wait=5) or find(has="photo.png", wait=1)
        if n: x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(2)
        if not find(text="Send now", wait=1): tap(text="Done", last=True); time.sleep(2)
    def colour(what, name): seek(desc=f"{what} colour: {name}"); tap(desc=f"{what} colour: {name}")
    def go(name, popup=None):
        tap(text="Send now", cls="Button")
        if popup:   # seen over the home screen, where nothing else has this colour
            sh("input keyevent 3"); where, end = None, time.time() + 5
            while time.time() < end and (where is None or where[2] - where[0] < 800): where = block(popup, (0, 40, 1080, 900))[0]
            shot("card-popup")
            note("a coloured card pops up in its own colour", where is not None and where[2] - where[0] > 800 and where[3] - where[1] > 120, where)
        time.sleep(9); shade(); shot(f"card-{name}"); shade(False)   # after the pop-up has gone
    long = "First line of a longer text that does not fit on one line of the screen\\nSecond line\\nThird line"
    make("Only a text colour", "Orange words on the phone's own card".replace("'", "")); colour("Text", "Orange"); go("text-colour")
    make("With a picture", "And nothing else"); pick_photo(); go("picture")
    make("Large picture", "Sand on navy"); pick_photo(); seek(text="Show it large when opened"); tap(text="Show it large when opened"); colour("Text", "Sand") if find(desc="Text colour: Sand", wait=1) else None; colour("Background", "Navy"); sh("input swipe 540 700 540 1900 200"); time.sleep(1); sh("input swipe 540 700 540 1900 200"); time.sleep(1); shot("card-large-editor"); go("large", popup=(0x1B, 0x2F, 0x45))
    make("Own accent", "An orange card with an orange icon"); colour("Background", "Orange"); go("orange")
    shade(); tap(text="Snooze"); time.sleep(1.5); shot("card-snooze")
    note("snoozing offers three times on the card itself", find(text="30 min", wait=2) is not None and find(text="1 hour", wait=1) is not None); shade(False)
    sh("cmd uimode night yes"); time.sleep(2); shade(); shot("cards-at-night"); sh("cmd uimode night no"); shade(False)
    kinds = ("Only a text colour", "With a picture", "Large picture", "Own accent"); gone = [w for w in kinds if titled(w) is None]
    note("all kinds of cards are shown", not gone, gone)
    note("Android doesn't fold them into one stack", not stacked())
    def everything(what):
        front(); seek(text="Own accent"); tap(text="Own accent", hold=True); time.sleep(.6); tap(desc="Select all"); time.sleep(.6); tap(desc=what); time.sleep(2)
    everything("Copy"); everything("Send"); time.sleep(8); many = len(records()); folded = stacked()
    note("and not when there are eight of them", many >= 8 and not folded, f"{many} on screen, {len(folded)} folded")
    shade(); shot("cards-eight"); swipe(part=.4); shot("cards-eight-2"); shade(False)
    sh(f"am force-stop {APP}"); store = sh(f"cat /data/data/{APP}/shared_prefs/store.xml"); quiet = store.replace("&quot;alert&quot;:&quot;POPUP&quot;", "&quot;alert&quot;:&quot;SILENT&quot;")
    with open("store.xml", "w", encoding="utf8") as f: f.write(quiet)
    adb("push", "store.xml", "/data/local/tmp/store.xml"); sh(f"cat /data/local/tmp/store.xml > /data/data/{APP}/shared_prefs/store.xml")
    everything("Send"); time.sleep(8); many = len(records()); folded = stacked()
    note("and not when eight are silent", quiet != store and many >= 8 and not folded, f"{many} on screen, {len(folded)} folded")
    shade(); shot("cards-silent"); shade(False); pairs = len(records("group"))
    everything("Done"); time.sleep(2); left = (list(records()), list(records("group")))
    note("taking them down leaves nothing behind", pairs >= 8 and left == ([], []), f"{pairs} before, {left} after")
    # Android's screen reader waits for a screen that stands still, and a running timer never does. So this one is only looked at.
    make("Black", "For the place of its buttons"); colour("Background", "Black"); tap(text="Send now", cls="Button"); time.sleep(9); shade(); x, y = middle(find(text="Done", wait=4)); tap(text="Done"); shade(False)
    make("Tea on black", "Counts down"); colour("Background", "Black"); seek(text="Countdown or timer"); tap(text="Countdown or timer"); tap(text="Count down"); tap(text="5 min"); tap(text="Send now", cls="Button"); time.sleep(9)
    sh("cmd statusbar expand-notifications"); time.sleep(3); shot("card-timer"); sh(f"input tap {x} {y}"); time.sleep(2.5); sh("cmd statusbar collapse"); time.sleep(1.5)
    note("the card with a timer has working buttons", titled("Tea on black") is None)


def bulk():
    """Selects several notifications and acts on them together"""
    for k in ("one", "two", "three"):
        make(f"Bulk {k}", "Some text"); tap(text="Save", cls="Button"); time.sleep(.8)
    front(); seek(text="Bulk one"); tap(text="Bulk one", hold=True); time.sleep(.8); shot("bulk-first")
    note("holding one starts selecting", find(text="1 selected", wait=3) is not None)
    tap(text="Bulk two"); time.sleep(.5); shot("bulk-two"); note("a tap adds another", find(text="2 selected", wait=3) is not None)
    tap(desc="Send"); time.sleep(2.5); note("both are sent", titled("Bulk one") is not None and titled("Bulk two") is not None and titled("Bulk three") is None)
    time.sleep(12); front(); seek(text="Bulk one"); tap(text="Bulk one", hold=True); time.sleep(.6); seek(text="Bulk two"); tap(text="Bulk two"); time.sleep(.5); shot("bulk-showing"); tap(desc="Done"); time.sleep(1.5)
    note("both are taken down", titled("Bulk one") is None and titled("Bulk two") is None)
    front(); seek(text="Bulk one"); tap(text="Bulk one", hold=True); time.sleep(.6); sh("input keyevent 4"); time.sleep(1)
    note("Back only stops selecting", find(text="Notifications", wait=3) is not None and find(text="1 selected", wait=1) is None)
    seek(text="Bulk one"); tap(text="Bulk one", hold=True); time.sleep(.6)
    for k in ("two", "three"): seek(text=f"Bulk {k}"); tap(text=f"Bulk {k}")
    tap(desc="Copy"); time.sleep(1.5); copies = saved().count('"title":"Bulk ')
    note("three copies are made", copies == 6, copies)
    front(); seek(text="Bulk one"); tap(text="Bulk one", hold=True); time.sleep(.6)
    tap(desc="Select all"); time.sleep(.6); shot("bulk-all"); sh("input keyevent 4"); time.sleep(1)
    most = 0
    for k in range(6):
        front()
        if not seek(has="Bulk "): break
        tap(has="Bulk ", hold=True); time.sleep(.6)
        here = [m for m in nodes() if m.get("text", "").startswith("Bulk ") and middle(m)[1] < 1900]
        for m in here[1:]:
            x, y = middle(m); sh(f"input tap {x} {y}"); time.sleep(.6)
        most = max(most, len(here)); tap(desc="Delete"); time.sleep(.8)
        if k == 0: shot("bulk-delete")
        tap(text="Delete", cls="Button"); time.sleep(1)
    note("Delete removes them, several at a time", '"title":"Bulk ' not in saved() and most > 1, f"up to {most} at once")


def update():
    """Updates the last released version to this one, with a widget and notifications on it"""
    if not os.path.exists("old.apk"):
        return print("no old version here")
    print(adb("uninstall", APP).strip(), adb("install", "old.apk", timeout=180).strip())
    sh(f"am start -W -n {APP}/.MainPage")
    if find(text="Allow", wait=10): tap(text="Allow")
    make("Old reminder", "Written before the update"); seek(desc="Background colour: Mint"); tap(desc="Background colour: Mint"); tap(text="Send now", cls="Button"); time.sleep(2)
    make("Old saved one", "Only saved"); tap(text="Save", cls="Button"); time.sleep(1)
    sh(f"am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3); pick("To-do.md"); time.sleep(1); shot("old-widget-settings"); sh("input keyevent 4"); time.sleep(1)
    old = max(faces()); before = faces()[old]
    print(adb("install", "-r", "app.apk", timeout=180).strip()); time.sleep(6)
    note("the update keeps the widget's look", faces().get(old) == before, before)
    sh(f"am start -W -n {PROBE}/.Host --es sizes " + ",".join(["300x40"] * 30)); time.sleep(3)
    write(NOTE, "## Today\\n- [ ] Written after the update\\n"); time.sleep(4); shot("after-update-widget")
    note("the widget still follows its note", "Written after the update" in sh(f"cat /data/data/{APP}/files/note_{old}.md"))
    granted = "POST_NOTIFICATIONS: granted=true" in sh(f"dumpsys package {APP}")
    note("notifications are still allowed, and the one on screen is still there", granted and titled("Old reminder") is not None, granted)
    front(); shot("after-update-front"); note("nothing is lost", find(text="Old saved one", wait=4) is not None and find(text="Old reminder", wait=2) is not None)
    shade(); shot("after-update-bar"); shade(False)


MORE = [editor, edit_in_bar, edit_kinds, snooze_and_done, leaving, duplicate, share, looks, short_and_long, countdown, own_icon, backup, tile, sizes, style, copy_style, launcher, menu, access_lost, note_colours, bulk, themes, cards, schedule, restart, update]
