#!/bin/bash
# Puts a folder of test results on the temporary branch v2-results, where they are easy to look at.
# keep.sh <name> <folder>      Needs REPO, TOKEN and SHA.
from=$(realpath "$2"); url="https://x-access-token:$TOKEN@github.com/$REPO"
for try in 1 2 3 4 5 6; do
  cd /; rm -rf /tmp/kept; git clone -q --depth 1 -b v2-results "$url" /tmp/kept 2>/dev/null || { git init -q -b v2-results /tmp/kept; git -C /tmp/kept remote add origin "$url"; }
  cd /tmp/kept; rm -rf "$1"; mkdir -p "$1"; cp -r "$from"/. "$1"/; echo "$SHA" > "$1/COMMIT"
  git config user.name 'github-actions[bot]'; git config user.email '41898282+github-actions[bot]@users.noreply.github.com'
  git add -A; git commit -q -m "Results of $1 for ${SHA:0:7}"; git push -q origin v2-results && exit 0
  sleep $((RANDOM % 9 + 3))
done
exit 1
