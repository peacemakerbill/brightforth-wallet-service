#!/usr/bin/env python3
"""Tests NOWPayments in its sandbox: notifications, crypto deposits, balance and a payout."""
import argparse
import hashlib
import hmac
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from decimal import Decimal

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "mpesa"))
sys.path.insert(0, os.path.join(HERE, "..", "stripe"))
sys.path.insert(0, os.path.join(HERE, "..", "flutterwave"))
import test_mpesa as base  # noqa: E402
from test_stripe import balance, data_of, set_env, wait_log  # noqa: E402
from test_flutterwave import request, why  # noqa: E402

API = "https://api-sandbox.nowpayments.io"
HOOK = "/payments/nowpayments/webhook"
CALLBACK = "NOWPAYMENTS_CALLBACK_URL"
NAMES = ("webhook", "deposit", "failed", "partial", "balance", "payout")
WAIT = int(os.environ.get("BF_WEBHOOK_WAIT", "150"))
say = base.say
STATE = {"hook": base.WALLET + HOOK, "secret": "", "key": "", "simulated": 0}


def nowpayments(path):
    """(status, body) of one read from the sandbox. A reply that is not JSON comes back as its first words."""
    # The service in front of NOWPayments turns away Python's own user agent with a 403.
    ask = urllib.request.Request(API + path, headers={
        "x-api-key": STATE["key"], "User-Agent": "brightforth-gateway-test/1.0", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(ask, timeout=60) as r:
            status, text = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, text = e.code, e.read()
    except Exception as e:
        return 0, {"message": str(e)}
    try:
        return status, json.loads(text)
    except ValueError:
        words = re.sub(r"<[^>]*>|\s+", " ", text.decode("utf-8", "replace").replace(STATE["key"], "***"))
        return status, {"message": " ".join(words.split())[:200]}


def notify(data, secret=None):
    """Sends the wallet a notification signed the way NOWPayments does it: HMAC SHA-512 over the sorted JSON."""
    body = json.dumps(data, sort_keys=True, separators=(",", ":")).encode()
    sign = hmac.new((secret or STATE["secret"]).encode(), body, hashlib.sha512).hexdigest()
    return request(STATE["hook"], body, {"Content-Type": "application/json", "x-nowpayments-sig": sign})[0]


def restore_callback(old):
    """Puts the callback setting back. If there was none, the line is commented out: an empty one would not be the same."""
    if old is not None:
        set_env(CALLBACK, old)
        return
    with open(base.ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    with open(base.ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(re.sub(rf"(?m)^{CALLBACK}=[^\r\n]*", lambda m: "# " + CALLBACK + "=", text))


def waited(mark, pattern, fallback):
    """(found, how): the log line a notification leads to, from NOWPayments or, after the wait, from this script."""
    print(f"  Waiting up to {WAIT} seconds for NOWPayments to send its notification...")
    if wait_log(mark, pattern, WAIT):
        return True, "from NOWPayments' notification"
    STATE["simulated"] += 1
    notify(fallback)
    return bool(wait_log(mark, pattern, 20)), "from a SIMULATED notification signed by this script"


def webhook_check():
    print("\n1. Notification address")
    probe = {"payment_id": 1, "order_id": "not-a-deposit", "payment_status": "waiting"}
    status = notify(probe, secret="not-the-ipn-secret")
    say("PASS" if status == 400 else "FAIL", "reachable, wrongly signed notification refused", f"answered {status}")
    status = notify(probe)
    say("PASS" if status == 200 else "FAIL", "correctly signed notification accepted",
        f"answered {status}" + ("" if status == 200 else ". The wallet has to use the NOWPAYMENTS_IPN_SECRET in .env"))


def start_deposit(user, case, amount, coin):
    """(orderId, paymentId) of a new sandbox payment that NOWPayments plays out as the given case, or None."""
    mark = base.log_size()
    status, reply = base.call(user, "POST", "/api/v1/wallet/deposit", {
        "amount": float(amount), "provider": "NOWPAYMENTS", "currency": coin,
        "nowPaymentsPriceCurrency": "usd", "nowPaymentsSandboxCase": case})
    data = data_of(reply) or {}
    found = wait_log(mark, r"NOWPayments payment created: paymentId=(\S+) orderId=(\S+)", 10) if data.get("success") else None
    say("PASS" if found else "FAIL", f"payment created ({case})", f"{status} {data.get('message') or base.message(reply)}"[:200])
    return (found.group(2), found.group(1)) if found else None


def note(order, payment, state):
    return {"payment_id": payment, "order_id": order, "payment_status": state}


def deposit(user, amount, coin):
    print(f"\n2. A crypto deposit of USD {amount} paid in {coin.upper()}")
    before = balance(user)
    mark = base.log_size()
    started = start_deposit(user, "success", amount, coin)
    if not started:
        return
    order, payment = started
    credited, how = waited(mark, rf"Wallet credited via NOWPayments: orderId={re.escape(order)}", note(order, payment, "finished"))
    say("PASS" if credited else "FAIL", "credited", how)
    if not credited:
        return
    once = balance(user)
    ok = before is not None and once is not None and once - before == amount
    say("PASS" if ok else "FAIL", "balance rose by the amount", f"USD {before} to {once}")
    notify(note(order, payment, "finished"))
    time.sleep(5)
    say("PASS" if balance(user) == once else "FAIL", "the same notification again credits nothing", f"USD {once}")


def not_credited(user, amount, coin, title, case, state, line, result):
    print(f"\n{title}")
    before = balance(user)
    mark = base.log_size()
    started = start_deposit(user, case, amount, coin)
    if not started:
        return
    order, payment = started
    seen, how = waited(mark, line + re.escape(order), note(order, payment, state))
    say("PASS" if seen else "FAIL", result, how)
    say("PASS" if balance(user) == before else "FAIL", "balance unchanged", f"USD {before}")


def gateway_balance(admin):
    print("\n5. NOWPayments balance")
    if not admin:
        say("SKIP", "gateway balance", "needs an admin")
        return
    code, body = base.call(admin, "GET", "/api/v1/admin/gateway-balances/nowpayments")
    data = data_of(body) or {}
    shown = data.get("balances") or []
    direct, answer = nowpayments("/v1/balance")
    held = {k.upper() for k, v in answer.items() if isinstance(v, (dict, int, float))} if direct == 200 else None
    good = code == 200 and held is not None and {str(b.get("currency")).upper() for b in shown} == held
    say("PASS" if good else "FAIL", "gateway balance",
        str(shown)[:120] if good else f"wallet {code} {data.get('message') or base.message(body)}; NOWPayments directly {direct} {why(answer)}")


def payout(user, env, coin, amount):
    print("\n6. Crypto payout")
    if not env.get("NOWPAYMENTS_PAYOUT_EMAIL") or not env.get("NOWPAYMENTS_PAYOUT_PASSWORD"):
        say("SKIP", "payout", "add NOWPAYMENTS_PAYOUT_EMAIL and NOWPAYMENTS_PAYOUT_PASSWORD to .env to test it")
        return
    address = input(f"A {coin.upper()} test address to pay (Enter to skip): ").strip()
    if not address:
        say("SKIP", "payout", "no address given")
        return
    before = balance(user)
    mark = base.log_size()
    status, reply = base.call(user, "POST", "/api/v1/disbursements", {
        "amount": float(amount), "provider": "NOWPAYMENTS", "currency": "USD",
        "destination": address, "nowPaymentsCurrency": coin})
    data = data_of(reply) or {}
    created = wait_log(mark, r"NOWPayments payout created: payoutId=(\S+)", 10)
    say("PASS" if created else "FAIL", "payout created", f"{status} {data.get('message') or base.message(reply)}"[:300])
    if not created:
        return
    payout_id = created.group(1)
    confirmed = bool(wait_log(mark, r"NOWPayments payout verified", 3))
    if not confirmed:
        code = input("Code from the authenticator of the NOWPayments account (Enter to skip): ").strip()
        if not code:
            say("SKIP", "payout confirmation", "not confirmed, so NOWPayments rejects it after an hour")
            return
        status, reply = base.call(user, "POST", f"/api/v1/disbursements/nowpayments/{data.get('disbursementId')}/verify",
                                  {"verificationCode": code})
        confirmed = status == 200
    say("PASS" if confirmed else "FAIL", "payout confirmed", "" if confirmed else f"{status} {base.message(reply)}"[:200])
    if not confirmed:
        return
    done = rf"NOWPayments disbursement (completed|failed): id=\S+ payoutId={re.escape(payout_id)}"
    seen, how = waited(mark, done, {"id": payout_id, "status": "FINISHED"})
    end = re.search(done, base.log_since(mark))
    good = seen and end is not None and end.group(1) == "completed"
    say("PASS" if good else "FAIL", "payout result", how if good else "not completed, see the wallet log")
    if good:
        after = balance(user)
        say("PASS" if before is not None and after is not None and before - after >= amount else "FAIL",
            "balance taken after success", f"USD {before} to {after}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", help="a tunnel you already run to port 9105")
    ap.add_argument("--only", help="comma separated: " + ", ".join(NAMES))
    ap.add_argument("--coin", default="btc", help="the coin deposits and the payout use")
    ap.add_argument("--amount", default="25", help="US dollars for each deposit")
    ap.add_argument("--payout", default="20", help="US dollars for the payout")
    args = ap.parse_args()
    only = {n.strip().lower() for n in args.only.split(",") if n.strip()} if args.only else set(NAMES)
    if not only or only - set(NAMES):
        sys.exit("x --only takes: " + ", ".join(NAMES))
    amount, coin = Decimal(args.amount), args.coin.lower()

    env = base.env_values()
    STATE.update(key=env.get("NOWPAYMENTS_API_KEY", ""), secret=env.get("NOWPAYMENTS_IPN_SECRET", ""))
    missing = [n for n in ("NOWPAYMENTS_API_KEY", "NOWPAYMENTS_IPN_SECRET") if not env.get(n)]
    if missing:
        sys.exit("x Add these sandbox values to the wallet .env first: " + ", ".join(missing))
    address = env.get("NOWPAYMENTS_BASE_URL", "")
    if address and "sandbox" not in address:
        sys.exit("x NOWPAYMENTS_BASE_URL is not the sandbox. This test moves money, so it stops here.")
    status, reply = nowpayments("/v1/merchant/coins")
    if status != 200:
        sys.exit(f"x The NOWPayments sandbox answered {status}: {why(reply) or reply}\n  The key in .env has to be one made at account-sandbox.nowpayments.io")
    say("PASS", "NOWPayments sandbox accepts the API key")

    old = env.get(CALLBACK)
    tunnel = None
    changed = False
    try:
        if args.url:
            public = args.url.rstrip("/")
        else:
            print("Starting zrok...")
            tunnel, public = base.start_tunnel()
        print("Public address:", public)
        STATE["hook"] = public + HOOK
        set_env(CALLBACK, STATE["hook"])
        changed = True
        print("Restarting the services so NOWPayments is told that address...")
        base.restart()

        if "webhook" in only:
            webhook_check()
        user = admin = None
        if only & {"deposit", "failed", "partial", "payout"}:
            user = base.sign_in("User", "SIGN IN 1: a normal, activated account with a wallet.")
        if "balance" in only:
            admin = base.sign_in("Admin", "SIGN IN 2: your ADMIN or FINANCE account (Enter to skip).", optional=True)
        if user and "deposit" in only:
            deposit(user, amount, coin)
        if user and "failed" in only:
            not_credited(user, amount, coin, "3. A payment that fails", "failed", "failed",
                         "NOWPayments deposit failed: orderId=", "marked as failed")
        if user and "partial" in only:
            not_credited(user, amount, coin, "4. A payment that is only partly paid", "partially_paid", "partially_paid",
                         "NOWPayments partial payment flagged for manual review: orderId=", "held for review")
        if "balance" in only:
            gateway_balance(admin)
        if user and "payout" in only:
            payout(user, env, coin, Decimal(args.payout))
        print(f"\nSteps where NOWPayments sent nothing and this script made the notification: {STATE['simulated']}")
    finally:
        if changed:
            restore_callback(old)
            print("The callback setting in .env is back to what it was. Restart the services when you are done testing.")
        if tunnel:
            base.stop_tunnel(tunnel)
            print("The tunnel is closed.")

    bad = [n for m, n in base.results if m == "FAIL"]
    print(f"\n{sum(m == 'PASS' for m, _ in base.results)} passed, {len(bad)} failed, {sum(m == 'SKIP' for m, _ in base.results)} skipped")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped.")
