"""Checks against the real Obsidian app: which link opens a note, and how fast an edit made there reaches the widget."""
import re, time
import phone
from phone import APP, NOTE, PROBE, adb, add_widget, find, middle, nodes, note, setup, sh, shot, tap

OBS = "md.obsidian"
VAULT = "/storage/emulated/0/Documents/Vault"


def words():
    return [t.strip() for n in nodes() for t in (n.get("text", ""), n.get("content-desc", "")) if t.strip()]


def look(name):
    shot(name); print(f"--- {name}:", [w[:50] for w in words()][:40], flush=True)


def press(name, wait=8):
    n = find(text=name, wait=wait) or find(desc=name, wait=1)
    if n is None:
        look("missing-" + re.sub(r"\W+", "-", name)); raise RuntimeError("not on screen: " + name)
    x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(3)


def begin():
    """Gives Obsidian the test vault"""
    print(adb("install", "-g", "obsidian.apk", timeout=240).strip()[-200:])
    sh(f"appops set {OBS} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"mkdir -p {VAULT}/.obsidian {VAULT}/Projects; echo {{}} > {VAULT}/.obsidian/app.json; echo 'Another note' > {VAULT}/Other.md; echo 'Deep note' > '{VAULT}/Projects/Deep plan.md'")
    sh(f"monkey -p {OBS} -c android.intent.category.LAUNCHER 1"); time.sleep(18)
    press("Use my existing vault", 20); press("On this device"); press("Choose folder"); time.sleep(2)
    if not find(text="Files in Vault", wait=2):
        press("Vault")
    press("USE THIS FOLDER"); press("ALLOW"); time.sleep(12); look("vault-open")
    print(sh(f"dumpsys package {OBS} | grep -E 'EXTERNAL_STORAGE|READ_MEDIA' | head -5; appops get {OBS} MANAGE_EXTERNAL_STORAGE; dumpsys activity permissions | grep -A3 '{OBS}' | head -8"))


def button():
    """Presses "Open in Obsidian" in the app"""
    sh(f"am force-stop {OBS}; am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.MainPage"); time.sleep(2)
    if find(text="Allow", wait=4): tap(text="Allow")
    tap(desc="Widgets"); tap(text="To-do"); time.sleep(1.5); tap(text="Open in Obsidian"); time.sleep(1); shot("which-vault")
    note("it asks which folder is the vault", find(has="Which folder", wait=3) is not None)
    tap(text="Vault"); time.sleep(12); look("opened-from-the-app")
    note("the button opens the note in Obsidian, from closed", any("Finish lab report" in w for w in words()))
    sh(f"am start -W -a android.intent.action.VIEW -d 'obsidian://open?vault=Vault&file=Other'"); time.sleep(6); look("another-note")
    sh(f"am start -W -n {APP}/.MainPage"); time.sleep(2); tap(desc="Widgets"); tap(text="To-do"); time.sleep(1.5); shot("vault-remembered"); tap(text="Open in Obsidian"); time.sleep(6); look("opened-again")
    note("and it does so again without asking", any("Finish lab report" in w for w in words()))


def seen():
    """What the app wrote down when it last drew the widget."""
    return re.findall(r'name="seen_\d+">([^<]*)<', sh(f"cat /data/data/{APP}/shared_prefs/store.xml"))


def typing():
    """Types into the note in Obsidian, and times the widget"""
    for k in range(4):
        before, old = sh(f"cat '{NOTE}'"), seen()
        n = find(has="Finish lab report", wait=4)
        x, y = middle(n) if n else (540, 700)
        sh(f"input tap {x} {y}"); time.sleep(1.5); sh(f"input keyevent 123; input text 'x{k}'"); t0 = time.time()
        if k == 0: look("typing")
        while time.time() - t0 < 30 and sh(f"cat '{NOTE}'") == before: time.sleep(.2)
        saved = time.time()
        while time.time() - saved < 100 and seen() == old: time.sleep(.2)
        done = time.time()
        a, b = sh(f"stat -c %y '{NOTE}'").split()[1][:12], sh(f"stat -c %y /data/data/{APP}/shared_prefs/store.xml").split()[1][:12]
        note(f"edit in Obsidian {k + 1}", seen() != old and sh(f"cat '{NOTE}'") != before, f"note saved {a}, widget updated {b}, noticed after {done - saved:.1f} s")
        time.sleep(3)
    look("typed")


def without_vault():
    """Opens a note by its name alone, with Obsidian closed and with it open"""
    for name, first in (("closed", f"am force-stop {OBS}; "), ("open", "")):
        file, inside = ("Other", "Another note") if first else ("To-do", "Finish lab report")
        sh(first + f"am start -W -a android.intent.action.VIEW -d 'obsidian://open?file={file}'"); time.sleep(14 if first else 6); look(f"by-name-{name}")
        note(f"a note opens by its name alone, with Obsidian {name}", any(inside in w for w in words()))


def recent():
    """Picks notes from the lists that hide their folder, and opens them in Obsidian"""
    for place, file, inside in (("Recent", "Other.md", "Another note"), ("Documents", "Deep plan.md", "Deep note")):
        sh(f"am force-stop {OBS}; am start -W -n {PROBE}/.Host --ez add true"); time.sleep(3)
        tap(desc="Show roots"); time.sleep(1.2); shot(f"roots-{place}"); tap(text=place); time.sleep(3); look(f"list-{place}")
        if find(text=file, wait=3) is None:
            note(f"the note is in the list {place}", False, "not listed, so it can't be picked there"); sh("input keyevent 4; input keyevent 4"); time.sleep(1); continue
        tap(text=file); time.sleep(2.5); look(f"picked-from-{place}")
        uri = re.findall(r'"uri":"([^"]*)"', sh(f"cat /data/data/{APP}/shared_prefs/store.xml").replace("&quot;", '"').replace("\\/", "/"))
        note(f"a note from {place} shows its folder", any("Documents/Vault" in w for w in words()), sorted(set(u.split("/")[2] + " " + u.split("/")[-1] for u in uri if u)))
        tap(text="Open in Obsidian"); time.sleep(1.5)
        if find(has="Which folder", wait=2): shot(f"vault-for-{place}"); tap(text="Vault")
        time.sleep(12); look(f"opened-from-{place}")
        note(f"and opens in Obsidian", any(inside in w for w in words()), place)


for f in (setup, begin, add_widget, button, typing, without_vault, recent):
    phone.step(f)
