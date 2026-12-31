"""Prints the checks of one test job:  python3 -I tools/results.py <folder from collect.sh>"""
import json, sys
r = json.load(open(sys.argv[1] + "/report.json"))
print(sum(x["ok"] for x in r), "of", len(r))
for x in r:
    print("  ", "ok  " if x["ok"] else "FAIL", x["check"], "|", x["detail"].replace("\n", " ")[:260])
