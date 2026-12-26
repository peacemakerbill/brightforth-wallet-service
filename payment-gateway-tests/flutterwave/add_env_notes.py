#!/usr/bin/env python3
"""Puts the Flutterwave instructions from .env.example into your .env. Your values are kept and never printed."""
import os
import re
import subprocess
import sys

SERVICE = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
ENV = os.path.join(SERVICE, ".env")
EXAMPLE = os.path.join(SERVICE, ".env.example")
SETTING = re.compile(r"^\s*(?:#\s*)?(?:export\s+)?(FLUTTERWAVE_[A-Z_]+)\s*=")
# Comments earlier versions of .env.example carried in this section.
OLD = {"# Optional. Cards, bank transfer and mobile money.", "# Where Flutterwave sends the browser afterwards.",
       "# The currency your Flutterwave balance holds. Payouts are taken from it. Empty means KES.",
       "# Only a test sets this."}


def read(path):
    with open(path, encoding="utf-8", newline="") as f:
        return f.read()


def section(text):
    lines = text.splitlines()
    start = lines.index("# FLUTTERWAVE")
    last = max(i for i, line in enumerate(lines) if SETTING.match(line))
    return lines[start:last + 1]


def merged(env_text, block):
    lines = env_text.splitlines()
    ours = {}
    for line in lines:
        found = SETTING.match(line)
        # A line that is set wins over a commented one.
        if found and (not line.lstrip().startswith("#") or found.group(1) not in ours
                      or ours[found.group(1)].lstrip().startswith("#")):
            ours[found.group(1)] = line
    known = OLD | {line for line in block if line.startswith("#") and not SETTING.match(line)}
    drop = {i for i, line in enumerate(lines) if SETTING.match(line) or line.strip() == "# FLUTTERWAVE"}
    for i in sorted(drop):
        j = i - 1
        while j >= 0 and lines[j] in known:
            drop.add(j)
            j -= 1
    at = min(drop, default=len(lines))
    used, new = set(), []
    for line in block:
        found = SETTING.match(line)
        if found:
            used.add(found.group(1))
            new.append(ours.get(found.group(1), line))
        else:
            new.append(line)
    new += [line for name, line in ours.items() if name not in used]
    before = [line for i, line in enumerate(lines) if i < at and i not in drop]
    after = [line for i, line in enumerate(lines) if i > at and i not in drop]
    if before and before[-1].strip():
        before.append("")
    if after and after[0].strip():
        after.insert(0, "")
    return before + new + after


def main():
    if not os.path.isfile(ENV):
        sys.exit("x There is no .env here yet. Copy .env.example to .env first.")
    if subprocess.run(["git", "check-ignore", "-q", ".env"], cwd=SERVICE).returncode != 0:
        sys.exit("x git does not ignore the wallet .env, so nothing was written.")
    text = read(ENV)
    end = "\r\n" if "\r\n" in text else "\n"
    new = end.join(merged(text, section(read(EXAMPLE)))) + end
    if new == text:
        print("ok  The Flutterwave instructions are already in .env.")
        return
    with open(ENV, "w", encoding="utf-8", newline="") as f:
        f.write(new)
    print("ok  Added the Flutterwave instructions to .env. Your values are unchanged.")


if __name__ == "__main__":
    main()
