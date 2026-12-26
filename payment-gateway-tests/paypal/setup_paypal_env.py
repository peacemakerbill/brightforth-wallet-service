#!/usr/bin/env python3
"""Puts the PayPal sandbox settings into the wallet .env. Credentials are checked with PayPal first and never printed."""
import base64
import getpass
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "mpesa"))
from test_mpesa import ENV_FILE, env_values  # noqa: E402

SANDBOX = "https://api-m.sandbox.paypal.com"
WEBHOOK_NOTE = [
    '# Webhook ID: lets PayPal tell the wallet what happened. While empty, every PayPal notification is refused.',
    '# 1. developer.paypal.com/dashboard, choose Sandbox (or Live), Apps & Credentials, open your app, Add Webhook.',
    '# 2. URL: https://YOUR-PUBLIC-ADDRESS/payments/paypal/webhook  (public and permanent, localhost will not work)',
    '# 3. Events: Checkout order approved, Payment capture completed, Vault payment token created,',
    '#    and every Payment payouts-item event.',
    '# 4. Paste the Webhook ID that PayPal shows below and restart the wallet.',
    '# payment-gateway-tests/paypal does not need it: the test makes its own and removes it.',
]


def token_reply(client_id, secret):
    """(status, body) of PayPal's sandbox sign in for these credentials."""
    request = urllib.request.Request(
        SANDBOX + "/v1/oauth2/token", data=urllib.parse.urlencode({"grant_type": "client_credentials"}).encode(),
        headers={"Authorization": "Basic " + base64.b64encode(f"{client_id}:{secret}".encode()).decode()}, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=60) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, {}
    except Exception as e:
        return 0, {"error": str(e)}


def set_values(values, comment_if_empty):
    """One line for each name: the live line is rewritten, else the commented one is used, else it is added."""
    with open(ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    end = "\r\n" if "\r\n" in text else "\n"
    lines = text.splitlines()
    for name, value in values.items():
        live = re.compile(rf"\s*(?:export\s+)?{name}\s*=")
        commented = re.compile(rf"\s*#\s*(?:export\s+)?{name}\s*=")
        at = [i for i, line in enumerate(lines) if live.match(line)] or [i for i, line in enumerate(lines) if commented.match(line)]
        if at:
            lines[at[0]] = f"{name}={value}"
            for i in reversed(range(len(lines))):
                if i != at[0] and (live.match(lines[i]) or commented.match(lines[i])):
                    del lines[i]
        else:
            lines.append(f"{name}={value}")
    for name in comment_if_empty:
        # An empty line here would replace the wallet's own default with nothing.
        lines = [f"# {name}=" if re.fullmatch(rf"\s*(?:export\s+)?{name}\s*=\s*", line) else line for line in lines]
    with open(ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(end.join(lines) + end)


def add_webhook_note():
    """Puts the instructions above PAYPAL_WEBHOOK_ID in .env, once. Adds the empty setting if there is none."""
    with open(ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    end = "\r\n" if "\r\n" in text else "\n"
    lines = text.splitlines()
    if WEBHOOK_NOTE[0] in lines:
        return False
    at = next((i for i, line in enumerate(lines) if re.match(r"\s*(?:#\s*)?(?:export\s+)?PAYPAL_WEBHOOK_ID\s*=", line)), None)
    if at is None:
        at = len(lines)
        lines.append("PAYPAL_WEBHOOK_ID=")
    lines[at:at] = WEBHOOK_NOTE
    with open(ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(end.join(lines) + end)
    return True


def main():
    if not os.path.isfile(ENV_FILE):
        sys.exit(f"x No wallet .env at {ENV_FILE}")
    if subprocess.run(["git", "-C", os.path.dirname(ENV_FILE), "check-ignore", "-q", ".env"], check=False).returncode:
        sys.exit("x git does not ignore the wallet .env, so nothing was written.")
    if "--comments" in sys.argv[1:]:
        print("ok  Added the webhook instructions to .env." if add_webhook_note() else "ok  The instructions are already there.")
        return
    env = env_values()
    print("PayPal sandbox setup. Copy both values from developer.paypal.com, Apps & Credentials, with Sandbox selected.")
    print("They stay hidden as you paste. Press Enter to keep a value that is already saved.\n")
    client_id = getpass.getpass("Client ID: ").strip() or env.get("PAYPAL_CLIENT_ID", "")
    secret = getpass.getpass("Secret: ").strip() or env.get("PAYPAL_CLIENT_SECRET", "")
    if not client_id or not secret:
        sys.exit("x Both values are needed. Nothing was written.")

    status, reply = token_reply(client_id, secret)
    if status == 0:
        sys.exit(f"x PayPal could not be reached: {reply.get('error')}. Nothing was written.")
    if status != 200:
        sys.exit(f"x PayPal refused these credentials ({status}). Check that both come from the same Sandbox app. Nothing was written.")

    values = {"PAYPAL_ENV": "sandbox", "PAYPAL_CLIENT_ID": client_id, "PAYPAL_CLIENT_SECRET": secret}
    # An override left from a test would send the wallet elsewhere, so it is emptied. It is not added where there is none.
    if env.get("PAYPAL_BASE_URL"):
        values["PAYPAL_BASE_URL"] = ""
    set_values(values, ["PAYPAL_RETURN_URL", "PAYPAL_CANCEL_URL"])
    add_webhook_note()
    print("\nok  PayPal accepted the credentials.")
    print("ok  Saved PAYPAL_ENV, PAYPAL_CLIENT_ID and PAYPAL_CLIENT_SECRET.")
    print("\nWhat this app is allowed to do:")
    scopes = reply.get("scope", "")
    for label, part in (("Payouts (withdrawals)", "payments/payouts"), ("Save payment methods (deposits and linking)", "vault/payment-tokens"),
                        ("Transaction search (balance)", "reporting/search")):
        print(f"  {'on ' if part in scopes else 'OFF'}  {label}")
    if any(part not in scopes for part in ("payments/payouts", "vault/payment-tokens", "reporting/search")):
        print("Turn on anything marked OFF under your app's features in the dashboard, then run this again.")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped. Nothing was written.")
