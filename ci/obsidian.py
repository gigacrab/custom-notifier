"""Checks against the real Obsidian app: which link opens a note, and how fast an edit made there reaches the widget."""
import re, sys, time, zipfile
import phone
from phone import APP, NOTE, adb, add_widget, find, middle, nodes, note, setup, sh, shot
from urllib.parse import quote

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


def code():
    """How Obsidian itself reads such a link: the lines around its handler."""
    with zipfile.ZipFile("obsidian.apk") as z:
        names = [n for n in z.namelist() if n.endswith("app.js")]
        print(names, flush=True)
        for n in names[:1]:
            js = z.read(n).decode("utf-8", "replace")
            for key in ("appUrlOpen", '"open"', "getLaunchUrl", ".resolveVault", "paneType"):
                for m in list(re.finditer(re.escape(key), js))[:4]:
                    print(f"[{key} @{m.start()}]", js[max(0, m.start() - 350):m.start() + 450].replace("\n", " "), "\n", flush=True)


def begin():
    """Gives Obsidian the test vault"""
    print(adb("install", "-g", "obsidian.apk", timeout=240).strip()[-200:])
    sh(f"mkdir -p {VAULT}/.obsidian {VAULT}/Projects; echo {{}} > {VAULT}/.obsidian/app.json; echo 'Another note' > {VAULT}/Other.md; echo 'Deep note' > '{VAULT}/Projects/Deep plan.md'")
    sh(f"monkey -p {OBS} -c android.intent.category.LAUNCHER 1"); time.sleep(18)
    press("Use my existing vault", 20); press("On this device"); press("Choose folder"); time.sleep(2)
    if not find(text="Files in Vault", wait=2):
        press("Vault")
    press("USE THIS FOLDER"); press("ALLOW"); time.sleep(12); look("vault-open")
    print(sh(f"dumpsys package {OBS} | grep -E 'EXTERNAL_STORAGE|READ_MEDIA' | head -5; appops get {OBS} MANAGE_EXTERNAL_STORAGE; dumpsys activity permissions | grep -A3 '{OBS}' | head -8"))


FORMS = {
    "path": lambda f: "obsidian://open?path=" + quote(f"{VAULT}/{f}.md", safe=""),
    "path-plain": lambda f: "obsidian://open?path=" + quote(f"{VAULT}/{f}.md", safe="/"),
    "path-relative": lambda f: "obsidian://open?path=" + quote(f"Documents/Vault/{f}.md", safe=""),
    "path-short": lambda f: "obsidian://" + quote(f"{VAULT}/{f}", safe="/"),
    "vault-and-file": lambda f: "obsidian://open?vault=Vault&file=" + quote(f, safe=""),
    "vault-and-name": lambda f: "obsidian://open?vault=Vault&file=" + quote(f.split("/")[-1], safe=""),
    "file-only": lambda f: "obsidian://open?file=" + quote(f, safe=""),
}


def links():
    """Tries every kind of link, with Obsidian open and closed"""
    for name, form in FORMS.items():
        got = {}
        for state in ("running", "closed"):
            sh(f"am force-stop {OBS}")
            if state == "running":   # with another note open
                sh(f"am start -W -a android.intent.action.VIEW -d '{FORMS['vault-and-file']('Other')}'"); time.sleep(9)
            link = form("Projects/Deep plan").replace("&", "\\&")
            sh(f"am start -W -a android.intent.action.VIEW -d {link}"); time.sleep(6 if state == "running" else 11)
            w = words(); got[state] = any("Deep plan" in x or "Deep note" in x for x in w); shot(f"{name}-{state}")
            print(name, state, [x[:40] for x in w][:25], flush=True)
        note(f"link {name}", all(got.values()), f"{got} {form('Projects/Deep plan')}")


def seen():
    """What the app wrote down when it last drew the widget."""
    return re.findall(r'name="seen_\d+">([^<]*)<', sh(f"cat /data/data/{APP}/shared_prefs/store.xml"))


def typing():
    """Types into the note in Obsidian, and times the widget"""
    sh(f"am start -W -a android.intent.action.VIEW -d {FORMS['vault-and-file']('To-do')}".replace("&", "\\&")); time.sleep(10); look("to-do-open")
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


code()
for f in (setup, begin, add_widget, links, typing):
    phone.step(f)
