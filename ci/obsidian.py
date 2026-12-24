"""Checks that "Open in Obsidian" opens the right note in the real Obsidian app."""
import sys, time
import phone
from phone import NOTE, OUT, adb, find, middle, nodes, note, setup, sh, shot

OBS = "md.obsidian"


def look(name):
    shot(name)
    print(f"--- {name}:", [((n.get("text") or n.get("content-desc"))[:60], n["bounds"]) for n in nodes() if n.get("text") or n.get("content-desc")][:45], flush=True)


def press(*names, wait=5):
    for w in names:
        n = find(text=w, wait=wait) or find(has=w, wait=1)
        if n:
            x, y = middle(n); sh(f"input tap {x} {y}"); time.sleep(4); print("pressed", w, flush=True)
            return w


setup()
print(adb("install", "-g", "obsidian.apk", timeout=240).strip()[-200:])
print(sh(f"dumpsys package {OBS} | grep -E 'versionName|scheme|Scheme' | head"))
sh(f"appops set {OBS} MANAGE_EXTERNAL_STORAGE allow")
sh("mkdir -p /storage/emulated/0/Documents/Vault/.obsidian; echo {} > /storage/emulated/0/Documents/Vault/.obsidian/app.json; echo 'Another note' > /storage/emulated/0/Documents/Vault/Other.md")
sh(f"monkey -p {OBS} -c android.intent.category.LAUNCHER 1"); time.sleep(20); look("obsidian-start")
for k in range(9):
    w = press("Use my existing vault", "Open folder as vault", "Use existing vault", "Get started", "Device storage", "USE THIS FOLDER", "Use this folder", "ALLOW", "Allow", "Vault", "Documents", "Trust author and enable plugins", "Skip", "Continue", wait=1)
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
