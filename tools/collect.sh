#!/bin/bash
# Waits for the results of one test job, and prints the folder they are in.
#   tools/collect.sh <commit> <apks|phone-36.1|phone-37.0|obsidian> <seconds>
# GitHub puts results on the branch v2-results, because files attached to a run can't always be downloaded.
end=$((SECONDS + ${3:-500}))
while [ $SECONDS -lt $end ]; do
  D=$(mktemp -d); git clone -q --depth 1 -b v2-results https://github.com/gigacrab/custom-notifier "$D/r" 2>/dev/null
  [ "$(cut -c1-7 "$D/r/$2/COMMIT" 2>/dev/null)" = "${1:0:7}" ] && { echo "$D/r/$2"; exit 0; }
  sleep 25
done
echo "not yet"; exit 1
