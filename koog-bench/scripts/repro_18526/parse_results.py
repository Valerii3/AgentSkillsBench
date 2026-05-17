#!/usr/bin/env python3
"""Read every result.json under out/ and print a comparison table."""
import json, os, sys, glob

root = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "out")

rows = []
for path in sorted(glob.glob(os.path.join(root, "*", "*", "result.json"))):
    with open(path) as f:
        rows.append(json.load(f))

if not rows:
    print(f"(no result.json files under {root})")
    sys.exit(0)

header = ["version", "model", "input", "cached", "fresh_in", "output", "reason", "total", "steps", "rc"]
def get(r, k, default=0):
    return r.get(k, default)
fmt_rows = []
for r in rows:
    fmt_rows.append([
        get(r, "version", "?"),
        get(r, "model", "?"),
        f"{get(r,'input_tokens'):>8,}",
        f"{get(r,'cached_input_tokens'):>8,}",
        f"{get(r,'fresh_input_tokens'):>8,}",
        f"{get(r,'output_tokens'):>6,}",
        f"{get(r,'reasoning_output_tokens'):>6,}",
        f"{get(r,'total_tokens'):>8,}",
        f"{get(r,'function_call_steps'):>4}",
        str(get(r, "exit_code", "?")),
    ])

widths = [max(len(h), max(len(row[i]) for row in fmt_rows)) for i, h in enumerate(header)]
def line(cells):
    return "  ".join(c.ljust(w) for c, w in zip(cells, widths))
print(line(header))
print("  ".join("-" * w for w in widths))
for row in fmt_rows:
    print(line(row))