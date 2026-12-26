#!/usr/bin/env python3
"""Tests Flutterwave in its sandbox: credentials, notifications, mobile money deposits, balance and a withdrawal."""
import argparse
import base64
import hashlib
import hmac
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import uuid
import webbrowser
from decimal import Decimal
from urllib.parse import urlencode

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "mpesa"))
sys.path.insert(0, os.path.join(HERE, "..", "stripe"))
import test_mpesa as base  # noqa: E402
from test_stripe import balance, data_of, set_env, wait_log  # noqa: E402

API = "https://developersandbox-api.flutterwave.com"
TOKEN_URL = "https://idp.flutterwave.com/realms/flutterwave/protocol/openid-connect/token"
HOOK = "/payments/flutterwave/webhook"
NAMES = ("webhook", "deposit", "declined", "balance", "payout")
SCENARIO = "FLUTTERWAVE_SANDBOX_SCENARIO_KEY"
WAIT = int(os.environ.get("BF_WEBHOOK_WAIT", "60"))
say = base.say
CLIENT = {}
STATE = {"hook": base.WALLET + HOOK, "real": False, "secret": "", "scenario": None, "simulated": 0}


def request(url, data=None, headers=None):
    """(status, body) of one call. data is bytes."""
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=headers or {}), timeout=60) as r:
            status, text = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, text = e.code, e.read()
    except Exception as e:
        return 0, {"message": str(e)}
    try:
        return status, json.loads(text)
    except ValueError:
        return status, {}


def why(reply):
    if not isinstance(reply, dict):
        return str(reply)
    error = reply.get("error")
    if isinstance(error, dict) and error.get("message"):
        return error["message"]
    return reply.get("error_description") or reply.get("message") or (error if isinstance(error, str) else "")


def flutterwave(path):
    """A read from Flutterwave's sandbox with a fresh token."""
    status, reply = request(TOKEN_URL, urlencode(dict(CLIENT, grant_type="client_credentials")).encode(),
                            {"Content-Type": "application/x-www-form-urlencoded"})
    if status != 200 or not reply.get("access_token"):
        return status, reply
    if not path:
        return 200, reply
    return request(API + path, headers={"Authorization": "Bearer " + reply["access_token"], "X-Trace-Id": str(uuid.uuid4())})


def notify(kind, data, secret=None):
    """Sends the wallet a notification shaped and signed the way Flutterwave does it."""
    body = json.dumps({"webhook_id": "wbk_test", "timestamp": int(time.time()), "type": kind, "data": data}).encode()
    sign = base64.b64encode(hmac.new((secret or STATE["secret"]).encode(), body, hashlib.sha256).digest()).decode()
    return request(STATE["hook"], body, {"Content-Type": "application/json", "flutterwave-signature": sign})[0]


def scenario(value):
    """The wallet reads the scenario from its .env at start, so changing it restarts the services."""
    if STATE["scenario"] == value:
        return
    set_env(SCENARIO, value)
    STATE["scenario"] = value
    print(f"\nRestarting the services for the sandbox scenario {value}...")
    base.restart()


def webhook_check():
    print("\n1. Notification address")
    status = notify("charge.completed", {}, secret="not-the-secret-hash")
    say("PASS" if status == 400 else "FAIL", "reachable, wrongly signed notification refused", f"answered {status}")
    status = notify("charge.completed", {"id": "chg_none", "status": "pending"})
    say("PASS" if status == 200 else "FAIL", "correctly signed notification accepted",
        f"answered {status}" + ("" if status == 200 else ". The wallet has to use the FLUTTERWAVE_WEBHOOK_SECRET_HASH in .env"))


def start_charge(user, label, phone):
    """(txRef, chargeId, page) of a new GHS mobile money charge, or None."""
    mark = base.log_size()
    status, reply = base.call(user, "POST", "/api/v1/wallet/deposit", {
        "amount": 50.0, "provider": "FLUTTERWAVE", "currency": "GHS", "customerName": "Test Payer",
        "customerPhone": phone, "flutterwaveCountryCode": "233", "flutterwaveMobileNetwork": "MTN"})
    data = data_of(reply) or {}
    found = wait_log(mark, r"Flutterwave charge created: userId=\S+ txRef=(\S+) chargeId=(\S+)", 10) if data.get("success") else None
    say("PASS" if found else "FAIL", label, f"{status} {data.get('message') or base.message(reply)}"[:200])
    if not found:
        return None
    target = str(data.get("transactionId"))
    return found.group(1), found.group(2), target if target.startswith("http") else None


def confirm(user, ref):
    status, reply = base.call(user, "POST", "/api/v1/wallet/deposit/flutterwave/confirm", {"txRef": ref})
    data = data_of(reply) or {}
    return bool(data.get("success")), f"{status} {data.get('message') or base.message(reply)}"


def deposit(user, phone):
    print("\n2. Mobile money deposit (GHS 50 from a Ghana MTN test number)")
    before = balance(user)
    mark = base.log_size()
    charge = start_charge(user, "charge started", phone)
    if not charge:
        return
    ref, charge_id, page = charge
    done, told = confirm(user, ref)
    early = not done and "not approved this charge yet" in told
    if not done:
        say("PASS" if early else "FAIL", "asking too early leaves it pending", told[:160])
    if page:
        print(f"\nApprove the test payment on this Flutterwave page (the code is 123456 if it asks):\n  {page}")
        webbrowser.open(page)
        input("Press Enter once you have finished there... ")
    credited = wait_log(mark, rf"Wallet credited via Flutterwave: txRef={re.escape(ref)}", WAIT if STATE["real"] else 3)
    how = "by Flutterwave's notification"
    if not credited:
        done, told = confirm(user, ref)
        how = "by asking Flutterwave"
        if not done:
            status, answer = flutterwave("/charges/" + charge_id)
            print(f"  Flutterwave says this charge is: {(answer.get('data') or {}).get('status') or why(answer)}")
            STATE["simulated"] += 1
            notify("charge.completed", {"id": charge_id, "reference": ref, "status": "succeeded"})
            how = "by a SIMULATED notification signed by this script"
        credited = wait_log(mark, rf"Wallet credited via Flutterwave: txRef={re.escape(ref)}", 20)
    say("PASS" if credited else "FAIL", "credited", how if credited else "not credited, see the wallet log")
    if not credited:
        return
    once = balance(user)
    say("PASS" if before is not None and once is not None and once > before else "FAIL",
        "balance rose by the value in dollars", f"USD {before} to {once}")
    notify("charge.completed", {"id": charge_id, "reference": ref, "status": "succeeded"})
    time.sleep(5)
    say("PASS" if balance(user) == once else "FAIL", "the same notification again credits nothing", f"USD {once}")


def declined(user, phone):
    print("\n3. A charge that fails")
    before = balance(user)
    charge = start_charge(user, "second charge for the same person started", phone)
    if not charge:
        return
    ref, charge_id, _ = charge
    mark = base.log_size()
    notify("charge.completed", {"id": charge_id, "reference": ref, "status": "failed"})
    marked = wait_log(mark, rf"Flutterwave deposit failed: txRef={re.escape(ref)}", 15)
    say("PASS" if marked else "FAIL", "marked as failed (simulated notification)")
    say("PASS" if balance(user) == before else "FAIL", "balance unchanged", f"USD {before}")


def gateway_balance(admin):
    print("\n4. Flutterwave balance")
    if not admin:
        say("SKIP", "gateway balance", "needs an admin")
        return
    code, body = base.call(admin, "GET", "/api/v1/admin/gateway-balances/flutterwave")
    data = data_of(body) or {}
    shown = data.get("balances") or []
    direct, answer = flutterwave("/wallets/balances")
    held = {str(e.get("currency")).upper() for e in answer.get("data", [])} if direct == 200 else None
    good = code == 200 and held is not None and {str(b.get("currency")).upper() for b in shown} == held
    say("PASS" if good else "FAIL", "gateway balance",
        str(shown)[:120] if good else f"wallet {code} {data.get('message') or base.message(body)}; Flutterwave directly {direct} {why(answer)}")


def payout(user, network, number):
    print("\n5. Withdrawal to mobile money (KES 100)")
    code, answer = flutterwave("/mobile-networks?country=KE")
    listed = [f"{n.get('network')} ({n.get('name')})" for n in answer.get("data", [])] if code == 200 else []
    print("  Flutterwave's networks for Kenya:", ", ".join(listed) or f"could not be read ({code} {why(answer)})")
    before = balance(user)
    mark = base.log_size()
    status, reply = base.call(user, "POST", "/api/v1/disbursements", {
        "amount": 100.0, "provider": "FLUTTERWAVE", "currency": "KES", "destination": number,
        "flutterwaveTransferType": "MOBILE_MONEY", "flutterwaveAccountBank": network,
        "flutterwaveAccountNumber": number, "flutterwaveBeneficiaryName": "Test Person"})
    data = data_of(reply) or {}
    sent = wait_log(mark, r"Flutterwave transfer initiated: reference=\S+ transferId=(\S+)", 10)
    say("PASS" if sent else "FAIL", "send the withdrawal", f"{status} {data.get('message') or base.message(reply)}"[:200])
    if not sent:
        return
    transfer = sent.group(1)
    done = rf"Flutterwave disbursement (completed|failed): id=\S+ transferId={re.escape(transfer)}[^\n]*"
    end = wait_log(mark, done, WAIT if STATE["real"] else 3)
    how = "Flutterwave's notification"
    if not end:
        STATE["simulated"] += 1
        notify("transfer.disburse", {"id": transfer, "status": "SUCCESSFUL"})
        how = "a SIMULATED notification signed by this script"
        end = wait_log(mark, done, 20)
    good = bool(end) and end.group(1) == "completed"
    say("PASS" if good else "FAIL", "payout result", f"from {how}" if good else (end.group(0)[:150] if end else "still pending"))
    if good:
        after = balance(user)
        say("PASS" if before is not None and after is not None and after < before else "FAIL",
            "balance taken after success", f"USD {before} to {after}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", help="a tunnel you already run to port 9105")
    ap.add_argument("--only", help="comma separated: " + ", ".join(NAMES))
    ap.add_argument("--phone", default="241234567", help="Ghana test number without 233 or the leading 0")
    ap.add_argument("--network", default="MPS", help="Flutterwave's network code for the Kenyan withdrawal")
    ap.add_argument("--to", default="254708374149", help="number for the withdrawal, with 254")
    args = ap.parse_args()
    only = {n.strip().lower() for n in args.only.split(",") if n.strip()} if args.only else set(NAMES)
    if not only or only - set(NAMES):
        sys.exit("x --only takes: " + ", ".join(NAMES))

    env = base.env_values()
    CLIENT.update(client_id=env.get("FLUTTERWAVE_CLIENT_ID", ""), client_secret=env.get("FLUTTERWAVE_CLIENT_SECRET", ""))
    STATE["secret"] = env.get("FLUTTERWAVE_WEBHOOK_SECRET_HASH", "")
    missing = [n for n in ("FLUTTERWAVE_CLIENT_ID", "FLUTTERWAVE_CLIENT_SECRET", "FLUTTERWAVE_WEBHOOK_SECRET_HASH") if not env.get(n)]
    if missing:
        sys.exit("x Add these to the wallet .env first: " + ", ".join(missing) + "\n  See payment-gateway-tests/flutterwave/README.md")
    if env.get("FLUTTERWAVE_ENV", "sandbox").lower() not in ("", "sandbox"):
        sys.exit("x FLUTTERWAVE_ENV is not sandbox. This test moves money, so it stops here.")
    status, reply = flutterwave("")
    if status != 200:
        sys.exit(f"x Flutterwave refused the client id and secret ({status}): {why(reply)}")
    status, reply = flutterwave("/wallets/balances")
    if status != 200:
        sys.exit(f"x The Flutterwave SANDBOX refused these credentials ({status}): {why(reply)}\n  Use the sandbox (test) client id and secret.")
    say("PASS", "Flutterwave sandbox accepts the credentials")

    old = env.get(SCENARIO, "")
    tunnel = None
    try:
        if args.url:
            public = args.url.rstrip("/")
        else:
            print("Starting zrok...")
            tunnel, public = base.start_tunnel()
        print("\nIn the Flutterwave SANDBOX dashboard open Settings, then Webhooks. Set the address to")
        print(f"  {public}{HOOK}")
        print("and the secret hash to the value of FLUTTERWAVE_WEBHOOK_SECRET_HASH from your .env. Tick the boxes and save.")
        typed = input("Press Enter when saved, or type s to skip (this script then sends the notifications itself)... ")
        STATE["real"] = typed.strip().lower() != "s"
        if STATE["real"]:
            STATE["hook"] = public + HOOK
        scenario("scenario:auth_redirect")

        if "webhook" in only:
            webhook_check()
        user = admin = None
        if only & {"deposit", "declined", "payout"}:
            user = base.sign_in("User", "SIGN IN 1: a normal, activated account with a wallet.")
        if "balance" in only:
            admin = base.sign_in("Admin", "SIGN IN 2: your ADMIN or FINANCE account (Enter to skip).", optional=True)
        start = base.log_size()
        if user and "deposit" in only:
            deposit(user, args.phone)
        if user and "declined" in only:
            declined(user, args.phone)
        if "balance" in only:
            gateway_balance(admin)
        if user and "payout" in only:
            scenario("scenario:successful")
            payout(user, args.network, args.to)

        print(f"\nSteps where Flutterwave sent nothing and this script made the notification: {STATE['simulated']}")
        if STATE["real"] and "Flutterwave webhook rejected" in base.log_since(start):
            print("! The wallet refused a notification. Check that the dashboard and .env hold the same secret hash.")
    finally:
        if STATE["scenario"] is not None:
            set_env(SCENARIO, old)
            print("The sandbox scenario in .env is back to what it was. Restart the services when you are done testing.")
        if tunnel:
            base.stop_tunnel(tunnel)
            print("The tunnel is closed. You can clear the address in the Flutterwave dashboard.")

    bad = [n for m, n in base.results if m == "FAIL"]
    print(f"\n{sum(m == 'PASS' for m, _ in base.results)} passed, {len(bad)} failed, {sum(m == 'SKIP' for m, _ in base.results)} skipped")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped.")
