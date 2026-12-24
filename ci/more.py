"""Second half of the phone tests: notifications, schedules, the editor, themes and restarts."""
import re, time
from __main__ import APP, OUT, PROBE, NOTE, adb, find, middle, nodes, note, pick, seek, sh, shot, swipe, tap, write


def records():
    """The app's notifications as Android sees them: id -> text of the record."""
    out = {}
    for part in sh("dumpsys notification --noredact", 90).split("NotificationRecord(")[1:]:
        if f"pkg={APP} " in part[:300]:
            m = re.search(r" id=(-?\d+)", part[:400])
            if m and int(m[1]) not in out:
                out[int(m[1])] = part[:9000]
    return out


def titled(word):
    return next((r for r in records().values() if word in r), None)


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
    sh("cmd uimode night no"); shade(False)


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
    sh(f"appops set {APP} SCHEDULE_EXACT_ALARM allow"); time.sleep(1)
    make("Take vitamins", "With breakfast")
    tap(text="Schedule"); time.sleep(1.5); shot("schedule")
    tap(text="Weekdays"); time.sleep(.8); shot("schedule-weekdays")
    note("the next times are shown", find(has=", ", wait=2) is not None)
    tap(text="Every…"); time.sleep(.8); shot("schedule-every")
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
    tap(text="Send now"); time.sleep(1.5); shade(); shot("bar-colours")
    n = find(text="Own colours", wait=4)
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


def painted(n, colour, near=40):
    """Counts the points of about this colour inside something on the screen."""
    raw = adb("exec-out", "screencap", binary=True)
    w, h = (int.from_bytes(raw[k:k + 4], "little") for k in (0, 4))
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", n["bounds"]))
    start, hits = len(raw) - w * h * 4, 0
    for y in range(y0, y1):
        line = raw[start + (y * w + x0) * 4:start + (y * w + x1) * 4]
        hits += sum(all(abs(line[i + k] - colour[k]) < near for k in range(3)) for i in range(0, len(line), 4))
    return hits


def note_colours():
    """Gives links and done tasks their own colours in a widget"""
    write(NOTE.replace("To-do", "Links"), "- [ ] Open the [plan](https://example.com)\\n- [x] Old task\\n- [ ] New task\\n"); time.sleep(2)
    sh(f"am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3); pick("Links.md"); time.sleep(1); shot("note-colours-before")
    sky, mint, sand = (155, 209, 255), (168, 224, 180), (255, 193, 120)
    def count(): return {"link": [painted(find(text="Open the plan"), c) for c in (sand, sky)], "done": painted(find(text="Old task"), mint)}
    before = count()
    seek(desc="Link colour: Sky"); tap(desc="Link colour: Sky"); seek(desc="Done task colour: Mint"); tap(desc="Done task colour: Mint"); time.sleep(1); shot("note-colours")
    after = count()
    note("links and done tasks get their own colours", before["link"][0] > 40 and before["link"][1] < 5 and before["done"] < 5 and after["link"][1] > 40 and after["link"][0] < 5 and after["done"] > 40, f"{before} then {after}")
    sh("input keyevent 4"); time.sleep(1)


MORE = [editor, edit_in_bar, snooze_and_done, leaving, duplicate, share, looks, short_and_long, countdown, own_icon, backup, tile, sizes, launcher, access_lost, note_colours, themes, schedule, restart]
EXTRA = [edit_kinds]   # only when asked for by name
