#!/usr/bin/env python3
"""Tests Stripe in test mode end to end: webhooks, card deposits, declined cards, bank withdrawal and balance."""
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
from urllib.parse import urlencode

sys.dont_write_bytecode = True
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "mpesa"))
import test_mpesa as base  # noqa: E402

API = "https://api.stripe.com"
NAMES = ("webhook", "currency", "deposit", "saved", "declined", "balance", "payout")
EVENTS = ["payment_intent.succeeded", "payment_intent.payment_failed", "setup_intent.succeeded"]
CONNECT_EVENTS = ["payout.paid", "payout.failed"]
PAYOUT_WAIT = int(os.environ.get("BF_PAYOUT_WAIT", "180"))
KEY = ""
say = base.say


def stripe(method, path, params=None):
    """(status, body) from Stripe's API. params is a list of pairs, sent as a form."""
    data = urlencode(params).encode() if params else None
    request = urllib.request.Request(API + path, data=data, method=method,
                                     headers={"Authorization": "Basic " + base64.b64encode((KEY + ":").encode()).decode()})
    try:
        with urllib.request.urlopen(request, timeout=60) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read())
        except ValueError:
            return e.code, {}
    except Exception as e:
        return 0, {"error": {"message": str(e)}}


def why(reply):
    return (reply.get("error") or {}).get("message", "") if isinstance(reply, dict) else str(reply)


def set_env(name, value):
    """Writes one setting in the wallet .env and leaves every other line as it is."""
    with open(base.ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    line = name + "=" + value
    new, n = re.subn(rf"(?m)^[ \t]*(?:export[ \t]+)?{name}[ \t]*=[^\r\n]*", lambda m: line, text)
    if not n:
        new = text + ("" if text.endswith("\n") or not text else "\n") + line + "\n"
    with open(base.ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(new)


def add_webhook(url, events, connected):
    """(id, signing secret) of a new test webhook. Stripe shows the secret only when the webhook is made."""
    status, reply = stripe("GET", "/v1/webhook_endpoints?limit=100")
    for hook in reply.get("data", []) if status == 200 else []:
        if hook.get("url") == url:
            stripe("DELETE", "/v1/webhook_endpoints/" + hook["id"])
    params = [("url", url)] + [("enabled_events[]", e) for e in events] + ([("connect", "true")] if connected else [])
    status, reply = stripe("POST", "/v1/webhook_endpoints", params)
    if status != 200:
        sys.exit(f"x Stripe would not register the webhook ({status}): {why(reply)}")
    return reply["id"], reply["secret"]


def data_of(reply):
    return reply.get("data") if isinstance(reply, dict) else None


def balance(user):
    status, reply = base.call(user, "GET", "/api/v1/wallet/balance")
    try:
        return Decimal(str(reply["data"]["balance"])) if status == 200 else None
    except (KeyError, TypeError, InvalidOperation):
        return None


def cards(user):
    status, reply = base.call(user, "GET", "/api/v1/wallet/stripe/cards")
    return (data_of(reply) or []) if status == 200 else []


def default_of(found):
    return next((c["paymentMethodId"] for c in found if c.get("default") or c.get("isDefault")), None)


def wait_log(mark, pattern, seconds):
    end = time.time() + seconds
    while True:
        found = re.search(pattern, base.log_since(mark))
        if found or time.time() > end:
            return found
        time.sleep(3)


def rose_once(user, before, value):
    # Give the webhook time to arrive, so a second credit would show.
    time.sleep(12)
    after = balance(user)
    ok = before is not None and after is not None and after - before == value
    say("PASS" if ok else "FAIL", "balance rose once by the amount", f"USD {before} to {after}")


def make_deposit(user, value, currency="USD"):
    return base.call(user, "POST", "/api/v1/wallet/deposit", {"amount": float(value), "provider": "STRIPE", "currency": currency})


def currency_guard(user):
    print("\n2. A deposit in another currency must be refused (the wallet is in USD)")
    before = balance(user)
    status, reply = make_deposit(user, Decimal("100"), "KES")
    data = data_of(reply)
    refused = status == 400 or (isinstance(data, dict) and data.get("success") is False)
    say("PASS" if refused else "FAIL", "KES card deposit refused", f"{status} {base.message(reply)}")
    say("PASS" if balance(user) == before else "FAIL", "balance unchanged", f"USD {before}")


def deposit(user):
    print("\n3. Card deposit")
    value = Decimal("10.00")
    before = balance(user)
    mark = base.log_size()
    status, reply = make_deposit(user, value)
    data = data_of(reply)
    if status != 200 or not data or not data.get("success"):
        say("FAIL", "start the deposit", f"{status} {base.message(reply)}")
        return
    target = str(data.get("transactionId"))
    if "_secret_" not in target:
        say("PASS", "charged the card already saved", target)
    else:
        intent = target.split("_secret_")[0]
        say("PASS", "payment started", intent)
        url = base.WALLET + "/pay/stripe.html#cs=" + target
        print(f"\nPay on the wallet's card page:\n  {url}")
        print("Tap a test card on the page, or type 4242 4242 4242 4242 with any future date and code. Never a real card.")
        webbrowser.open(url)
        typed = input("Press Enter once the page says Payment received (or type s to let Stripe's test card pay)... ")
        if typed.strip().lower() == "s":
            status, answer = stripe("POST", f"/v1/payment_intents/{intent}/confirm", [("payment_method", "pm_card_visa")])
            say("PASS" if status == 200 else "FAIL", "paid with a test card", answer.get("status", "") or why(answer))
        credited = wait_log(mark, rf"Wallet credited via Stripe: [^\n]*piId={intent}", 60)
        say("PASS" if credited else "FAIL", "credited by the webhook", "" if credited else "nothing came in 60 seconds")
        if not credited:
            if not base.run(user, "credited by confirming", "POST", "/api/v1/wallet/deposit/stripe/confirm", {"paymentIntentId": intent}):
                return
    rose_once(user, before, value)


def save_test_card(user, card, label):
    status, reply = base.call(user, "POST", "/api/v1/wallet/stripe/card-setup/simulate", {"card": card})
    data = data_of(reply)
    say("PASS" if status == 200 and data else "FAIL", label, f"{status} {base.message(reply)}")
    return data.get("paymentMethodId") if status == 200 and data else None


def saved(user):
    print("\n4. Save a card, then deposit with it without typing anything")
    if not save_test_card(user, "visa", "save a test Visa"):
        return
    value = Decimal("5.00")
    before = balance(user)
    status, reply = make_deposit(user, value)
    data = data_of(reply)
    ok = status == 200 and data and data.get("success") and "_secret_" not in str(data.get("transactionId"))
    say("PASS" if ok else "FAIL", "charge the saved card", f"{status} {base.message(reply)}")
    if ok:
        rose_once(user, before, value)


def declined(user):
    print("\n5. A card that is refused when charged")
    if not save_test_card(user, "charge_fails", "save a card that always declines"):
        return
    before = balance(user)
    status, reply = make_deposit(user, Decimal("5.00"))
    data = data_of(reply)
    refused = not (status == 200 and data and data.get("success"))
    say("PASS" if refused else "FAIL", "deposit refused", f"{status} {base.message(reply)}")
    time.sleep(5)
    say("PASS" if balance(user) == before else "FAIL", "balance unchanged", f"USD {before}")


def gateway_balance(admin):
    print("\n6. Stripe balance")
    if not admin:
        say("SKIP", "gateway balance", "needs an admin")
        return
    code, body = base.call(admin, "GET", "/api/v1/admin/gateway-balances/stripe")
    data = data_of(body) or {}
    shown = data.get("balances") or []
    direct, answer = stripe("GET", "/v1/balance")
    held = {e["currency"].upper() for kind in ("available", "pending") for e in answer.get(kind, [])} if direct == 200 else None
    good = code == 200 and held is not None and {str(b.get("currency")).upper() for b in shown} == held
    say("PASS" if good else "FAIL", "gateway balance", str(shown)[:120] if good else f"wallet {code} {data.get('message') or base.message(body)}; Stripe directly {direct}")


def payout(user, admin):
    print("\n7. Withdrawal to a bank account (Stripe Connect)")
    if input("Run it? It needs Connect switched on in your Stripe test dashboard. (y/N): ").strip().lower() != "y":
        say("SKIP", "bank withdrawal", "not asked for")
        return
    status, reply = base.call(user, "GET", "/api/v1/wallet/stripe/connect/account")
    account = data_of(reply) or {}
    if not account.get("payoutsEnabled"):
        status, reply = base.call(user, "POST", "/api/v1/wallet/stripe/connect/link")
        data = data_of(reply)
        if status != 200 or not data:
            say("FAIL", "start bank linking", f"{status} {base.message(reply)}")
            return
        say("PASS", "start bank linking", data.get("accountId", ""))
        url = data["onboardingUrl"]
        print(f"\nFill in Stripe's form with TEST details only:\n  {url}")
        print("Phone 000 000 0000, texted code 000000, date of birth 01/01/1901, address line address_full_match,")
        print("last four of SSN 0000, routing number 110000000, account number 000123456789.")
        print("It is fine if the page you land on at the end does not load.")
        webbrowser.open(url)
        input("Press Enter here once you have finished the form... ")
        for _ in range(12):
            status, reply = base.call(user, "POST", "/api/v1/wallet/stripe/connect/refresh")
            account = data_of(reply) or {}
            if account.get("payoutsEnabled"):
                break
            time.sleep(5)
    if not account.get("payoutsEnabled"):
        say("FAIL", "payouts enabled on the account", "Stripe still wants details. Run again with --only payout to finish.")
        return
    say("PASS", "payouts enabled on the account", f"{account.get('bankName') or ''} {account.get('bankLast4') or ''}".strip())

    # A transfer needs money in the platform's own test balance, and this test card adds it at once.
    status, answer = stripe("POST", "/v1/payment_intents", [("amount", "2000"), ("currency", "usd"), ("confirm", "true"),
                            ("payment_method", "pm_card_bypassPending"), ("payment_method_types[]", "card")])
    say("PASS" if status == 200 else "FAIL", "top up the test platform balance", "USD 20" if status == 200 else why(answer))

    value = Decimal("2.00")
    before = balance(user)
    mark = base.log_size()
    if not base.run(user, "send the withdrawal", "POST", "/api/v1/disbursements",
                    {"amount": float(value), "provider": "STRIPE", "currency": "USD"}):
        return
    created = wait_log(mark, r"Stripe Connect payout: [^\n]*payoutId=(\S+)", 10)
    if not created:
        say("FAIL", "payout created", "no payout id, see the wallet log")
        return
    done = rf"Stripe Connect (disbursement completed|payout FAILED)[^\n]*payoutId={re.escape(created.group(1))}[^\n]*"
    print(f"  Waiting up to {PAYOUT_WAIT} seconds for Stripe to report the payout...")
    end = wait_log(mark, done, PAYOUT_WAIT)
    if not end and admin:
        print("  No notification yet, so the wallet is asked to check with Stripe itself.")
        base.call(admin, "POST", "/api/v1/admin/reconciliation/run?userId=" + str(account.get("userId") or wallet_user(user)))
        end = wait_log(mark, done, 30)
    if not end:
        say("FAIL", "payout result", "still pending. Press Reconcile on it in the app later.")
        return
    good = end.group(1) == "disbursement completed"
    say("PASS" if good else "FAIL", "payout result", end.group(0)[:150])
    if good:
        after = balance(user)
        ok = before is not None and after is not None and before - after >= value
        say("PASS" if ok else "FAIL", "balance taken after success", f"USD {before} to {after}")


def wallet_user(user):
    status, reply = base.call(user, "GET", "/api/v1/wallet")
    return (data_of(reply) or {}).get("userId")


def tidy(user, before):
    """Removes the cards this run saved and puts the earlier default card back."""
    keep = {c["paymentMethodId"] for c in before}
    for card in cards(user):
        if card["paymentMethodId"] not in keep:
            base.call(user, "DELETE", "/api/v1/wallet/stripe/cards/" + card["paymentMethodId"])
    old = default_of(before)
    if old and default_of(cards(user)) != old:
        base.call(user, "PUT", f"/api/v1/wallet/stripe/cards/{old}/default")
    print("The test cards saved by this run are removed.")


def main():
    global KEY
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", help="a tunnel you already run to port 9105")
    ap.add_argument("--only", help="comma separated: " + ", ".join(NAMES))
    args = ap.parse_args()
    only = {n.strip().lower() for n in args.only.split(",") if n.strip()} if args.only else set(NAMES)
    if not only or only - set(NAMES):
        sys.exit("x --only takes: " + ", ".join(NAMES))

    env = base.env_values()
    KEY = env.get("STRIPE_SECRET_KEY", "")
    if not KEY or not env.get("STRIPE_PUBLISHABLE_KEY"):
        sys.exit("x Add STRIPE_SECRET_KEY and STRIPE_PUBLISHABLE_KEY (test keys) to the wallet .env first.")
    if not KEY.startswith(("sk_test_", "rk_test_")) or not env["STRIPE_PUBLISHABLE_KEY"].startswith("pk_test_"):
        sys.exit("x Those are not Stripe TEST keys. This test moves money, so it stops here.")
    status, reply = stripe("GET", "/v1/balance")
    if status != 200:
        sys.exit(f"x Stripe refused the secret key ({status}): {why(reply)}")
    say("PASS", "Stripe accepts the secret key")

    old = {n: env.get(n, "") for n in ("STRIPE_WEBHOOK_SECRET", "STRIPE_CONNECT_WEBHOOK_SECRET")}
    tunnel, hooks = None, []
    if args.url:
        public = args.url.rstrip("/")
    else:
        print("Starting zrok...")
        tunnel, public = base.start_tunnel()
    print("Public address:", public)

    try:
        for name, path, events, connected in (
                ("STRIPE_WEBHOOK_SECRET", "/payments/stripe/webhook", EVENTS, False),
                ("STRIPE_CONNECT_WEBHOOK_SECRET", "/payments/stripe/connect/webhook", CONNECT_EVENTS, True)):
            if connected and "payout" not in only:
                continue
            hook, secret = add_webhook(public + path, events, connected)
            hooks.append(hook)
            set_env(name, secret)
            say("PASS", "connected accounts webhook added" if connected else "webhook added")
        print("Restarting the services so the wallet uses those webhooks...")
        base.restart()

        if "webhook" in only:
            print("\n1. Webhook address")
            code = base.http("POST", public + "/payments/stripe/webhook", {"object": "event"},
                             {"Stripe-Signature": "t=1,v1=bad"}, timeout=60)[0]
            say("PASS" if code in (400, 401) else "FAIL", "reachable, unsigned event refused", f"answered {code}")

        user = admin = None
        if only & {"currency", "deposit", "saved", "declined", "payout"}:
            user = base.sign_in("User", "SIGN IN 1: a normal, activated account with a wallet.")
        if only & {"payout", "balance"}:
            admin = base.sign_in("Admin", "SIGN IN 2: your ADMIN or FINANCE account (Enter to skip).", optional=True)
        start = base.log_size()
        if user:
            had = cards(user)
            try:
                for name, step in (("currency", currency_guard), ("deposit", deposit), ("saved", saved), ("declined", declined)):
                    if name in only:
                        step(user)
            finally:
                if only & {"deposit", "saved", "declined"}:
                    tidy(user, had)
        if "balance" in only:
            gateway_balance(admin)
        if user and "payout" in only:
            payout(user, admin)

        log = base.log_since(start)
        events = re.findall(r"Stripe (?:Connect )?webhook received: type=(\S+)", log)
        print("\nNotifications the wallet accepted:", ", ".join(events) or "none")
        if "SignatureVerification" in log and "webhook" not in only:
            say("FAIL", "webhook signatures", "a notification failed Stripe's signature check, see the wallet log")
    finally:
        for name, value in old.items():
            set_env(name, value)
        for hook in hooks:
            stripe("DELETE", "/v1/webhook_endpoints/" + hook)
        if tunnel:
            base.stop_tunnel(tunnel)
            print("\nThe tunnel is closed and the test webhooks are removed.")
        print("The webhook secrets in .env are back to what they were. Restart the services when you are done testing.")

    bad = [n for m, n in base.results if m == "FAIL"]
    print(f"\n{sum(m == 'PASS' for m, _ in base.results)} passed, {len(bad)} failed, {sum(m == 'SKIP' for m, _ in base.results)} skipped")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped.")
