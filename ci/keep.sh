#!/bin/bash
# keep.sh <name> <folder>: puts a folder on the temporary branch filter-results. Needs REPO, TOKEN and SHA.
from=$(realpath "$2"); url="https://x-access-token:$TOKEN@github.com/$REPO"
for try in 1 2 3 4 5 6; do
  cd /; rm -rf /tmp/kept; git clone -q --depth 1 -b filter-results "$url" /tmp/kept 2> /dev/null || { git init -q -b filter-results /tmp/kept; git -C /tmp/kept remote add origin "$url"; }
  cd /tmp/kept; rm -rf "$1"; mkdir -p "$1"; cp -r "$from"/. "$1"/; echo "$SHA" > "$1/COMMIT"
  git add -A; git -c user.name=test -c user.email=test@localhost commit -q -m "$1 ${SHA:0:7}"; git push -q origin filter-results && exit 0
  sleep $((RANDOM % 8 + 3))
done
exit 1
