"""Checks that "Open in Obsidian" opens the right note in the real Obsidian app."""
import re, sys, time
import phone
from phone import NOTE, OUT, adb, find, middle, nodes, note, setup, sh, shot

OBS = "md.obsidian"


def look(name):
    shot(name)
    print(f"--- {name}:", [((n.get("text") or n.get("content-desc"))[:60], n["bounds"]) for n in nodes() if n.get("text") or n.get("content-desc")][:45], flush=True)


ORDER = [r"Use my existing vault", r"On this device", r"(Open|Select|Choose|Connect|Use|Pick|Browse)\b.*(folder|device|storage).*", r"Device storage", r"Documents", r"Vault",
         r"USE THIS FOLDER", r"Use this folder", r"ALLOW", r"Allow", r"Trust author.*", r"Continue", r"Get started"]


def press(done):
    """Presses the most useful thing on the first-start screens that was not pressed on the same screen before."""
    seen = [(t.strip(), n) for n in nodes() for t in [n.get("text") or n.get("content-desc") or ""] if t.strip()]
    screen = "|".join(t for t, _ in seen)[:300]
    for want in ORDER:
        for t, n in seen:
            if re.fullmatch(want, t) and "Obsidian Sync" not in t and (screen, t) not in done:
                done.add((screen, t)); x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(5); print("pressed", t, flush=True)
                return t


setup()
print(adb("install", "-g", "obsidian.apk", timeout=240).strip()[-200:])
print(sh(f"dumpsys package {OBS} | grep -E 'versionName|scheme|Scheme' | head"))
sh(f"appops set {OBS} MANAGE_EXTERNAL_STORAGE allow")
sh("mkdir -p /storage/emulated/0/Documents/Vault/.obsidian; echo {} > /storage/emulated/0/Documents/Vault/.obsidian/app.json; echo 'Another note' > /storage/emulated/0/Documents/Vault/Other.md")
sh(f"monkey -p {OBS} -c android.intent.category.LAUNCHER 1"); time.sleep(20); look("obsidian-start")
done = set()
for k in range(14):
    w = press(done)
    look(f"obsidian-{k + 1}")
    if not w:
        break


def link(name, uri, words):
    sh(f"am force-stop {OBS}") if name.endswith("closed") else None
    print(sh(f"am start -W -a android.intent.action.VIEW -d '{uri}'").strip()[:300]); time.sleep(14 if name.endswith("closed") else 6); look(name)
    seen = " ".join((n.get("text") or "") + " " + (n.get("content-desc") or "") for n in nodes())
    note(name, words in seen, uri)


from urllib.parse import quote
link("path-open", "obsidian://open?path=" + quote("/storage/emulated/0/Documents/Vault/Other.md", safe=""), "Another note")
link("path-switch", "obsidian://open?path=" + quote(NOTE, safe=""), "Finish lab report")
link("path-closed", "obsidian://open?path=" + quote("/storage/emulated/0/Documents/Vault/Other.md", safe=""), "Another note")
link("name-closed", "obsidian://open?vault=Vault&file=To-do", "Finish lab report")
