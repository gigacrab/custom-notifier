#!/bin/bash
# Signs the app that GitHub built, so that it installs over the version on the phone, and checks the result.
#   tools/release.sh <commit> <folder with custom-notifier.jks and password.txt> <output.apk>
# The key is not in this repository, and it must never be: the repository is public.
set -e
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
key=$(realpath "$2"); out=$(realpath -m "$3")
D=$(mktemp -d); git clone -q --depth 1 -b v2-results https://github.com/gigacrab/custom-notifier "$D/r"; cd "$D/r/apks"
[ "$(cut -c1-7 COMMIT)" = "${1:0:7}" ] || { echo "the newest build is from $(cat COMMIT), not $1"; exit 1; }
zipalign -c 4 unsigned.apk || { zipalign -f 4 unsigned.apk a.apk && mv a.apk unsigned.apk; }
apksigner sign --ks "$key/custom-notifier.jks" --ks-key-alias custom-notifier --ks-pass "file:$key/password.txt" --v2-signing-enabled true --v3-signing-enabled true --out "$out" unsigned.apk
rm -f "$out.idsig"
apksigner verify --print-certs --min-sdk-version 31 "$out" | grep "SHA-256 digest"   # must be FA:2B:FD:0B..., the same as every version before it
aapt2 dump badging "$out" 2>/dev/null | grep -E "^package|dkVersion|uses-permission"
python3 -I - "$out" unsigned.apk app.apk <<'PY'
import sys, zipfile
def parts(p): return {i.filename: i.CRC for i in zipfile.ZipFile(p).infolist() if not i.filename.startswith("META-INF/")}
a, b, t = map(parts, sys.argv[1:4])
print(len(a), "files; same as the build:", a == b, "; same as the app the phones tried:", a == t)
PY
ls -la "$out"
