"""Checks against the real Obsidian app: which link opens a note, and how fast an edit made there reaches the widget."""
import re, time
import phone
from phone import APP, NOTE, adb, add_widget, find, middle, nodes, note, setup, sh, shot, tap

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
    sh(f"am force-stop {OBS}; am start -W -n {APP}/.MainPage"); time.sleep(2)
    if find(text="Allow", wait=4): tap(text="Allow")
    tap(desc="Widgets"); tap(text="To-do"); time.sleep(1.5); tap(text="Open in Obsidian"); time.sleep(1); shot("which-vault")
    note("it asks which folder is the vault", find(has="Which folder", wait=3) is not None)
    tap(text="Vault"); time.sleep(12); look("opened-from-the-app")
    note("the button opens the note in Obsidian, from closed", any("Finish lab report" in w for w in words()))
    sh(f"am start -W -a android.intent.action.VIEW -d 'obsidian://open?vault=Vault\\&file=Other'"); time.sleep(6); look("another-note")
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


for f in (setup, begin, add_widget, button, typing):
    phone.step(f)
