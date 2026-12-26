#!/usr/bin/env python3
"""Puts the provider notes from .env.example into your .env. Your values are kept and never printed."""
import os
import re
import subprocess
import sys

SERVICE = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
ENV = os.path.join(SERVICE, ".env")
EXAMPLE = os.path.join(SERVICE, ".env.example")
SECTIONS = ("FLUTTERWAVE", "NOWPAYMENTS")


def setting(name):
    return re.compile(rf"^\s*(?:#\s*)?(?:export\s+)?({name}_[A-Z_]+)\s*=")

# Comments earlier versions of .env.example carried in this section.
OLD = {"# Optional. Cards, bank transfer and mobile money.", "# Where Flutterwave sends the browser afterwards.",
       "# The currency your Flutterwave balance holds. Payouts are taken from it. Empty means KES.",
       "# Only a test sets this.", "# Optional. Crypto payments and payouts.",
       "# The address NOWPayments calls with payment updates."}

# The longer notes this section had for a while.
LONGER = {
    '# Optional. Takes mobile money deposits and pays out to mobile money and bank accounts. Uses the v4 API.',
    '# While the client id and secret are empty, Flutterwave stays off.',
    '#',
    '# GET YOUR TEST (SANDBOX) KEYS',
    '# 1. Sign in at https://app.flutterwave.com (create an account first if you have none).',
    '# 2. Switch the dashboard to test mode, the v4 sandbox.',
    '# 3. Copy the client id, client secret and encryption key from the dashboard.',
    '#    A screen that shows a public key and a secret key is v3. Switch to v4; v3 keys do not work here.',
    '# 4. Make a secret hash yourself:  openssl rand -hex 32',
    '#    Put it in FLUTTERWAVE_WEBHOOK_SECRET_HASH below, and put the SAME value in the dashboard (step 5).',
    '# 5. Dashboard, Settings, Webhooks. URL: https://YOUR-PUBLIC-ADDRESS/payments/flutterwave/webhook',
    '#    Paste the secret hash, tick the boxes, turn retries on, save. localhost is refused by Flutterwave.',
    '#    For local testing run payment-gateway-tests/flutterwave/test_flutterwave.py: it gives you the address.',
    '#',
    '# GO FROM SANDBOX TO PRODUCTION (real money)',
    "# 1. Finish Flutterwave's business verification so the account is approved for live payments.",
    '# 2. Switch the dashboard to live. Settings, then API Keys (under Developers), v4 live keys.',
    '#    Copy them when shown; live keys are masked afterwards.',
    '# 3. Set FLUTTERWAVE_ENV=production and replace the client id, client secret and encryption key with the live ones.',
    '#    Test keys are refused in production and live keys are refused in the sandbox.',
    '# 4. Make a NEW secret hash. Set the live webhook to your permanent https address and save the same hash there.',
    "# 5. Ask Flutterwave to whitelist your server's public IP address (Settings). Live payouts need it.",
    '# 6. Set FLUTTERWAVE_SOURCE_CURRENCY to the currency of your live balance, and fund that balance before paying out.',
    '# 7. Leave FLUTTERWAVE_SANDBOX_SCENARIO_KEY empty.',
    '# 8. Restart the wallet, then make one small real deposit and withdrawal and check both arrive.',
    '#',
    '# sandbox or production. This chooses the Flutterwave address the wallet calls.',
    '# Client id and client secret: the wallet signs in to Flutterwave with these. Never commit them or share them.',
    '# Only direct card charges use it. The wallet takes mobile money, so nothing reads it yet.',
    '# The hash you made. Proves a notification really came from Flutterwave. While empty, every notification is refused.',
    "# Page Flutterwave returns the browser to after approval. Empty shows Flutterwave's own page.",
    '# The currency your Flutterwave balance holds (see the dashboard, Balances). Payouts are taken from it. Empty means KES.',
    '# Sandbox only: forces a test outcome, for example scenario:successful. The test script sets and restores it itself.',
}


def read(path):
    with open(path, encoding="utf-8", newline="") as f:
        return f.read()


def section(text, name):
    lines = text.splitlines()
    start = lines.index("# " + name)
    last = max(i for i, line in enumerate(lines) if setting(name).match(line))
    return lines[start:last + 1]


def merged(lines, block, name):
    own = setting(name)
    ours = {}
    for line in lines:
        found = own.match(line)
        # A line that is set wins over a commented one.
        if found and (not line.lstrip().startswith("#") or found.group(1) not in ours
                      or ours[found.group(1)].lstrip().startswith("#")):
            ours[found.group(1)] = line
    known = OLD | LONGER | {line for line in block if line.startswith("#") and not own.match(line)}
    drop = {i for i, line in enumerate(lines) if own.match(line) or line.strip() == "# " + name}
    for i in sorted(drop):
        j = i - 1
        while j >= 0 and lines[j] in known:
            drop.add(j)
            j -= 1
    at = min(drop, default=len(lines))
    used, new = set(), []
    for line in block:
        found = own.match(line)
        if found:
            used.add(found.group(1))
            new.append(ours.get(found.group(1), line))
        else:
            new.append(line)
    new += [line for key, line in ours.items() if key not in used]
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
    example = read(EXAMPLE)
    lines = text.splitlines()
    for name in SECTIONS:
        lines = merged(lines, section(example, name), name)
    new = end.join(lines) + end
    if new == text:
        print("ok  The notes are already in .env.")
        return
    with open(ENV, "w", encoding="utf-8", newline="") as f:
        f.write(new)
    print("ok  Updated the Flutterwave and NOWPayments notes in .env. Your values are unchanged.")


if __name__ == "__main__":
    main()
