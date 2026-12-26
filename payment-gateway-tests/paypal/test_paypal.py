#!/usr/bin/env python3
"""Tests PayPal in the sandbox end to end: webhook, deposit, payout, balance and account linking."""
import argparse
import base64
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import webbrowser
from decimal import Decimal, InvalidOperation
from urllib.parse import parse_qs, urlencode, urlparse

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "mpesa"))
import test_mpesa as base  # noqa: E402

SANDBOX = "https://api-m.sandbox.paypal.com"
NAMES = ("webhook", "deposit", "payout", "balance", "link")
EVENTS = ["CHECKOUT.ORDER.APPROVED", "PAYMENT.CAPTURE.COMPLETED", "VAULT.PAYMENT-TOKEN.CREATED"] + [
    "PAYMENT.PAYOUTS-ITEM." + s for s in
    ("SUCCEEDED", "FAILED", "DENIED", "BLOCKED", "RETURNED", "REFUNDED", "UNCLAIMED", "HELD", "CANCELED")]
PAYOUT_WAIT = int(os.environ.get("BF_PAYOUT_WAIT", "240"))
say = base.say


def token_reply(client_id, secret):
    """(status, body) of PayPal's sandbox sign in for these credentials."""
    request = urllib.request.Request(
        SANDBOX + "/v1/oauth2/token", data=urlencode({"grant_type": "client_credentials"}).encode(),
        headers={"Authorization": "Basic " + base64.b64encode(f"{client_id}:{secret}".encode()).decode()}, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=60) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, {}
    except Exception as e:
        return 0, {"error": str(e)}


def set_webhook_id(value):
    """Writes PAYPAL_WEBHOOK_ID in the wallet .env and leaves every other line as it is."""
    with open(base.ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    line = "PAYPAL_WEBHOOK_ID=" + value
    new, n = re.subn(r"(?m)^[ \t]*(?:export[ \t]+)?PAYPAL_WEBHOOK_ID[ \t]*=[^\r\n]*", lambda m: line, text)
    if not n:
        new = text + ("" if text.endswith("\n") or not text else "\n") + line + "\n"
    with open(base.ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(new)


def paypal(token, method, path, body=None):
    return base.http(method, SANDBOX + path, body, {"Authorization": "Bearer " + token})


def register_webhook(token, url):
    """(id, made here) of a sandbox webhook for url."""
    status, reply = paypal(token, "GET", "/v1/notifications/webhooks")
    for hook in (reply.get("webhooks", []) if status == 200 and isinstance(reply, dict) else []):
        if hook.get("url") == url:
            return hook["id"], False
    status, reply = paypal(token, "POST", "/v1/notifications/webhooks",
                           {"url": url, "event_types": [{"name": n} for n in EVENTS]})
    if status == 201:
        return reply["id"], True
    sys.exit(f"x PayPal would not register the webhook ({status}): {reply}")


def balance(user):
    status, reply = base.call(user, "GET", "/api/v1/wallet/balance")
    try:
        return Decimal(str(reply["data"]["balance"])) if status == 200 else None
    except (KeyError, TypeError, InvalidOperation):
        return None


def wait_log(mark, pattern, seconds):
    end = time.time() + seconds
    while True:
        found = re.search(pattern, base.log_since(mark))
        if found or time.time() > end:
            return found
        time.sleep(3)


def amount(question, default):
    typed = input(f"{question} in USD (Enter for {default}): ").strip() or default
    try:
        value = Decimal(typed)
    except InvalidOperation:
        value = Decimal(0)
    if value < 1:
        print("! The smallest amount is 1.00, so that is used.")
        value = Decimal("1.00")
    return value


def approve(url, what):
    print(f"\n{what}\n  {url}")
    print("Sign in there with your sandbox PERSONAL account (Testing tools, Sandbox accounts), never a real one.")
    print("After you approve, PayPal sends you to your app's address. It is fine if that page does not load.")
    webbrowser.open(url)
    input("Press Enter here once you have approved... ")


def deposit(user):
    print("\n2. Deposit")
    value = amount("Deposit amount", "10.00")
    before = balance(user)
    mark = base.log_size()
    status, reply = base.call(user, "POST", "/api/v1/wallet/deposit", {"amount": float(value), "provider": "PAYPAL", "currency": "USD"})
    data = reply.get("data") if isinstance(reply, dict) else None
    if status != 200 or not data or not data.get("success"):
        say("FAIL", "create PayPal order", f"{status} {base.message(reply)}")
        return
    target = str(data.get("transactionId"))
    if target.startswith("http"):
        order = parse_qs(urlparse(target).query).get("token", [""])[0]
        say("PASS", "create PayPal order", order)
        approve(target, "Approve the payment:")
        credited = wait_log(mark, rf"Wallet credited via PayPal: orderId={re.escape(order)}", 60)
        say("PASS" if credited else "FAIL", "credited by the webhook", "" if credited else "nothing came in 60 seconds")
        if not credited:
            run_ok = base.run(user, "credited by confirming", "POST", "/api/v1/wallet/deposit/paypal/confirm", {"orderId": order})
            if not run_ok:
                return
    else:
        say("PASS", "paid with the saved account", target)
    # Give any second notification time to arrive, so a double credit would show.
    time.sleep(15)
    after = balance(user)
    ok = before is not None and after is not None and after - before == value
    say("PASS" if ok else "FAIL", "balance rose once by the amount", f"USD {before} to {after}")


def payout(user, admin):
    print("\n3. Payout (withdrawal to a PayPal email)")
    email = input("Sandbox PERSONAL account email to pay (Enter to skip): ").strip()
    if not email:
        say("SKIP", "payout", "no email given")
        return
    value = amount("Payout amount", "1.00")
    status, reply = base.call(user, "GET", "/api/v1/wallet")
    wallet = reply.get("data") or {} if isinstance(reply, dict) else {}
    old = wallet.get("paypalEmail")
    status, reply = base.call(user, "PUT", "/api/v1/wallet/paypal-email", {"paypalEmail": email})
    if status != 200:
        say("FAIL", "save the PayPal email", f"{status} {base.message(reply)}")
        return
    try:
        before = balance(user)
        mark = base.log_size()
        if not base.run(user, "send the payout", "POST", "/api/v1/disbursements",
                        {"amount": float(value), "provider": "PAYPAL", "currency": "USD"}):
            return
        created = wait_log(mark, r"PayPal Payout created: batchId=(\S+)", 10)
        if not created:
            say("FAIL", "payout batch", "PayPal gave no batch id, see the wallet log")
            return
        batch = re.escape(created.group(1))
        done = rf"PayPal disbursement (completed|failed)[^\n]*payoutBatchId={batch}[^\n]*"
        print(f"  Waiting up to {PAYOUT_WAIT} seconds for PayPal to report the payout...")
        end = wait_log(mark, done, PAYOUT_WAIT)
        if not end and admin:
            print("  No notification yet, so the wallet is asked to check with PayPal itself.")
            base.call(admin, "POST", "/api/v1/admin/reconciliation/run?userId=" + str(wallet.get("userId")))
            end = wait_log(mark, done, 30)
        if not end:
            say("FAIL", "payout result", "still pending. Press Reconcile on it in the app later.")
            return
        say("PASS" if end.group(1) == "completed" else "FAIL", "payout result", end.group(0))
        after = balance(user)
        if end.group(1) == "completed":
            ok = before is not None and after is not None and before - after >= value
            say("PASS" if ok else "FAIL", "balance taken after success", f"USD {before} to {after}")
    finally:
        if old and old != email:
            base.call(user, "PUT", "/api/v1/wallet/paypal-email", {"paypalEmail": old})
        elif not old:
            print(f"! The wallet now has {email} as its PayPal email. Change it in the app if you want another.")


def link(user):
    print("\n5. Link a PayPal account")
    status, reply = base.call(user, "GET", "/api/v1/wallet/paypal/account")
    if status == 200 and (reply.get("data") or {}).get("linked"):
        say("SKIP", "link an account", "one is already linked, unlink it in the app to test this")
        return
    status, reply = base.call(user, "POST", "/api/v1/wallet/paypal/link")
    data = reply.get("data") if isinstance(reply, dict) else None
    if status != 200 or not data:
        say("FAIL", "start linking", f"{status} {base.message(reply)}")
        return
    say("PASS", "start linking")
    approve(data["approveUrl"], "Approve the link:")
    base.run(user, "save the linked account", "POST", "/api/v1/wallet/paypal/link/confirm", {"setupTokenId": data["setupTokenId"]})


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", help="a tunnel you already run to port 9105")
    ap.add_argument("--only", help="comma separated: " + ", ".join(NAMES))
    args = ap.parse_args()
    only = {n.strip().lower() for n in args.only.split(",") if n.strip()} if args.only else set(NAMES)
    if not only or only - set(NAMES):
        sys.exit("x --only takes: " + ", ".join(NAMES))

    env = base.env_values()
    address = env.get("PAYPAL_BASE_URL", "")
    if env.get("PAYPAL_ENV", "").lower() != "sandbox" or (address and "sandbox" not in address):
        sys.exit("x The wallet is not set to the PayPal sandbox. Set PAYPAL_ENV=sandbox in its .env.")
    client_id, secret = env.get("PAYPAL_CLIENT_ID", ""), env.get("PAYPAL_CLIENT_SECRET", "")
    if not client_id or not secret:
        sys.exit("x Add PAYPAL_CLIENT_ID and PAYPAL_CLIENT_SECRET to the wallet .env first.")
    status, reply = token_reply(client_id, secret)
    if status != 200:
        sys.exit(f"x PayPal refused the credentials in .env ({status}). Both must come from the same Sandbox app.")
    token = reply["access_token"]
    say("PASS", "PayPal accepts the credentials")
    for label, part in (("Payouts", "payments/payouts"), ("Save payment methods", "vault/payment-tokens"),
                        ("Transaction search", "reporting/search")):
        if part not in reply.get("scope", ""):
            print(f"! {label} looks switched off for this app. Turn it on in the PayPal dashboard.")

    old_hook = env.get("PAYPAL_WEBHOOK_ID", "")
    tunnel, hook, made = None, None, False
    if args.url:
        public = args.url.rstrip("/")
    else:
        print("Starting zrok...")
        tunnel, public = base.start_tunnel()
    print("Public address:", public)

    try:
        hook, made = register_webhook(token, public + "/payments/paypal/webhook")
        say("PASS", "webhook registered with PayPal")
        set_webhook_id(hook)
        print("Restarting the services so the wallet uses that webhook...")
        base.restart()

        if "webhook" in only:
            print("\n1. Webhook address")
            code = base.http("POST", public + "/payments/paypal/webhook", {"event_type": "TEST"}, timeout=60)[0]
            say("PASS" if code == 400 else "FAIL", "reachable, unsigned event refused", f"answered {code}, expected 400")

        user = admin = None
        if only & {"deposit", "payout", "link"}:
            user = base.sign_in("User", "SIGN IN 1: a normal, activated account. Its wallet is used for the deposit and payout.")
        if only & {"payout", "balance"}:
            admin = base.sign_in("Admin", "SIGN IN 2: your ADMIN or FINANCE account (Enter to skip).", optional=True)
        start = base.log_size()
        if user and "deposit" in only:
            deposit(user)
        if user and "payout" in only:
            payout(user, admin)
        if "balance" in only:
            print("\n4. PayPal balance")
            if not admin:
                say("SKIP", "gateway balance", "needs an admin")
            else:
                code, body = base.call(admin, "GET", "/api/v1/admin/gateway-balances/paypal")
                data = body.get("data") or {} if isinstance(body, dict) else {}
                shown = data.get("balances") or []
                direct, answer = paypal(token, "GET", "/v1/reporting/balances")
                held = answer.get("balances", []) if direct == 200 and isinstance(answer, dict) else None
                # An empty list is right when PayPal itself lists nothing, which happens with sandbox accounts.
                good = code == 200 and held is not None and bool(shown) == bool(held)
                detail = str(shown) if shown else "PayPal lists no balances for this sandbox account" if good else \
                    f"wallet {code} {data.get('message') or base.message(body)}; PayPal directly {direct}, {len(held or [])} balance(s)"
                say("PASS" if good else "FAIL", "gateway balance", detail)
        if user and "link" in only:
            link(user)

        log = base.log_since(start)
        events = re.findall(r"PayPal webhook received \(verified\): type=(\S+)", log)
        refused = len(re.findall(r"PayPal webhook signature verification returned", log))
        print("\nNotifications the wallet accepted:", ", ".join(events) or "none")
        if refused:
            say("FAIL", "webhook signatures", f"{refused} notification(s) failed PayPal's signature check")
    finally:
        set_webhook_id(old_hook)
        if made:
            paypal(token, "DELETE", "/v1/notifications/webhooks/" + hook)
        if tunnel:
            base.stop_tunnel(tunnel)
            print("\nThe tunnel is closed and the test webhook is removed.")
        print("PAYPAL_WEBHOOK_ID in .env is back to what it was. Restart the services when you are done testing.")

    bad = [n for m, n in base.results if m == "FAIL"]
    print(f"\n{sum(m == 'PASS' for m, _ in base.results)} passed, {len(bad)} failed, {sum(m == 'SKIP' for m, _ in base.results)} skipped")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped.")
