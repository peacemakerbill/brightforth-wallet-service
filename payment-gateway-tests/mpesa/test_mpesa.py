#!/usr/bin/env python3
"""Tests the M-Pesa integration against the Daraja sandbox through a zrok tunnel.

    python3 test_mpesa.py                   starts zrok itself
    python3 test_mpesa.py --url https://..  uses a tunnel you already run to port 9105
    python3 test_mpesa.py --only balance,status   runs just those tests

Test names: stk, c2b, balance, status, b2b, hakikisha, b2pochi, b2c, reversal, pull.

It refuses to run unless the wallet is set to the sandbox. Passwords are asked for here, used to sign in and not saved.

See README.md beside this file for setup, the meaning of each result and what has been verified.
"""
import argparse, getpass, json, os, re, shutil, subprocess, sys, tempfile, time, uuid
import urllib.error, urllib.request



def find_root():
    """The folder that holds the Brightforth repos: BRIGHTFORTH_ROOT, else one above this file, else the usual place."""
    if os.environ.get("BRIGHTFORTH_ROOT"):
        return os.environ["BRIGHTFORTH_ROOT"]
    folder = os.path.dirname(os.path.abspath(__file__))
    while os.path.dirname(folder) != folder:
        if os.path.isdir(os.path.join(folder, "brightforth-wallet-service")) and os.path.isdir(os.path.join(folder, "brightforth")):
            return folder
        folder = os.path.dirname(folder)
    return os.path.expanduser("~/MyProjects/brightforth")


ROOT = find_root()
AUTH = os.environ.get("BF_AUTH_URL", "http://localhost:9101")
WALLET = os.environ.get("BF_WALLET_URL", "http://localhost:9105")
ENV_FILE = os.path.join(ROOT, "brightforth-wallet-service", ".env")
DEV = os.path.join(ROOT, "brightforth")
LOG = os.path.join(DEV, "logs", "wallet.log")
WAIT = int(os.environ.get("BF_WAIT", "90"))
TEST_PHONE = "254708374149"
POCHI_PHONE = "254705912645"

NAMES = ("stk", "c2b", "balance", "status", "b2b", "hakikisha", "b2pochi", "b2c", "reversal", "pull")
results = []
only = set(NAMES)


def say(mark, name, detail=""):
    results.append((mark, name))
    print(f"  {mark:5s} {name:34s} {detail}"[:230])


def http(method, url, body=None, headers=None, timeout=60):
    """Returns (status, parsed body or text). Status 0 means nothing answered."""
    head = {"User-Agent": "brightforth-mpesa-test", "skip_zrok_interstitial": "1"}
    head.update(headers or {})
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        head["Content-Type"] = "application/json"
    try:
        with urllib.request.urlopen(urllib.request.Request(url, data=data, headers=head, method=method), timeout=timeout) as r:
            status, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read()
    except Exception as e:
        return 0, str(e)
    try:
        return status, json.loads(raw)
    except ValueError:
        return status, raw.decode(errors="replace")[:200]


def message(body):
    if isinstance(body, dict):
        data = body.get("data")
        inner = data.get("message") or data.get("responseMessage") or data.get("responseDescription") if isinstance(data, dict) else None
        return str(inner or body.get("message") or body.get("error") or "")
    return str(body)


def env_values():
    out = {}
    with open(ENV_FILE, encoding="utf-8") as f:
        for line in f:
            m = re.match(r"\s*(?:export\s+)?([A-Z][A-Z0-9_]*)\s*=(.*)$", line)
            if m:
                out[m.group(1)] = m.group(2).strip().strip("\"'")
    return out


def set_public_url(value):
    with open(ENV_FILE, encoding="utf-8", newline="") as f:
        text = f.read()
    line = "PUBLIC_URL=" + value
    new, n = re.subn(r"(?m)^[ \t]*(?:export[ \t]+)?PUBLIC_URL[ \t]*=[^\r\n]*", lambda m: line, text)
    if not n:
        new = line + "\n" + text
    with open(ENV_FILE, "w", encoding="utf-8", newline="") as f:
        f.write(new)


def check_sandbox(env):
    mode, base = env.get("MPESA_ENV", "").lower(), env.get("MPESA_BASE_URL", "")
    if mode not in ("", "sandbox") or (base and "sandbox" not in base and "localhost" not in base):
        sys.exit("x The wallet is not set to the M-Pesa sandbox. This test moves money, so it stops here.")


def missing(env, *names):
    """The names that hold nothing. An initiator name or password may come from the shared pair."""
    return [n for n in names if not env.get(n)]


def start_tunnel():
    tool = shutil.which("zrok2") or shutil.which("zrok")
    if not tool:
        sys.exit("x zrok is not installed. Install it, run 'zrok2 enable <your token>' once, then run this again.")
    log = tempfile.NamedTemporaryFile(prefix="bf-zrok-", suffix=".log", delete=False)
    proc = subprocess.Popen([tool, "share", "public", "localhost:9105", "--headless"], stdout=log, stderr=subprocess.STDOUT)
    for _ in range(60):
        time.sleep(0.5)
        with open(log.name, errors="replace") as f:
            # zrok2 logs the address as JSON and without https://, so escaped line breaks are cleared first.
            found = re.search(r"[a-z0-9-]+\.shares?\.zrok\.io", f.read().replace("\\n", " "))
        if found:
            return proc, "https://" + found.group(0)
        if proc.poll() is not None:
            break
    stop_tunnel(proc)
    with open(log.name, errors="replace") as f:
        print(f.read()[-800:])
    sys.exit("x zrok did not give an address. Check that you have run 'zrok2 enable <your token>'.")


def warnings(env):
    if env.get("MPESA_CALLBACK_ALLOWED_IPS") and env.get("MPESA_TRUST_PROXY", "").lower() != "true":
        print("! MPESA_CALLBACK_ALLOWED_IPS is set, so callbacks through the tunnel may be refused. Empty it while testing.")
    fixed = [n for n, v in env.items() if n.startswith("MPESA_") and n.endswith("_URL") and n != "MPESA_BASE_URL"
             and v and "PUBLIC_URL" not in v]
    if fixed:
        print("! These do not follow PUBLIC_URL, so their callbacks will not come through this tunnel: " + ", ".join(fixed))


def operations(admin):
    """The wallet's latest M-Pesa operations, newest first."""
    status, reply = call(admin, "GET", "/api/v1/admin/reconciliation/mpesa-operations?size=30&sort=createdAt,desc")
    try:
        return reply["data"]["content"] if status == 200 else []
    except (KeyError, TypeError):
        return []


def stop_tunnel(proc):
    proc.terminate()
    try:
        proc.wait(timeout=10)
    except subprocess.TimeoutExpired:
        proc.kill()


def restart():
    env = dict(os.environ)
    java = "/usr/lib/jvm/java-21-openjdk-amd64"
    if os.path.isdir(java):
        env["JAVA_HOME"] = java
        env["PATH"] = java + "/bin:" + env["PATH"]
    subprocess.run(["./dev.sh", "stop"], cwd=DEV, env=env, check=False)
    for url in (AUTH, WALLET):
        # The old process has to let go of its port before the new one starts.
        for _ in range(60):
            if not http("GET", url + "/health", timeout=2)[0]:
                break
            time.sleep(1)
    subprocess.run(["./dev.sh", "start"], cwd=DEV, env=env, check=True)
    for url in (AUTH, WALLET):
        for _ in range(180):
            if http("GET", url + "/health", timeout=5)[0]:
                break
            time.sleep(1)
        else:
            sys.exit(f"x Nothing answered at {url}. See {DEV}/logs.")


def sign_in(label, about, optional=False):
    """Asks again after a wrong password or a mistyped email. Failing for good counts as a failed test."""
    print()
    print(about)
    for left in (2, 1, 0):
        who = sign_in_once(label, optional)
        if who is not False:
            return who
        if left:
            print(f"  Try again ({left} left).")
    say("FAIL", label + " sign in", "not signed in, so its tests did not run")
    return None


def sign_in_once(label, optional):
    """The signed in person, None when skipped, False when the sign in was refused."""
    who = input(f"{label} email: ").strip()
    if not who:
        return None
    password = getpass.getpass(f"{label} password (stays hidden as you type): ")
    body = {"email": who, "password": password}
    for _ in range(3):
        status, reply = http("POST", AUTH + "/api/v1/auth/login", body)
        if status == 200 and isinstance(reply, dict) and reply.get("token"):
            return {"token": reply["token"], "password": password, "role": (reply.get("user") or {}).get("role")}
        if status == 428:
            print(" ", message(reply))
            code = input("Code (Enter to give up): ").strip()
            if not code:
                return False
            body["code"] = code
            continue
        print("  x Sign in failed:", message(reply))
        return False
    return False


def call(who, method, path, body=None):
    head = {"Authorization": "Bearer " + who["token"], "Idempotency-Key": str(uuid.uuid4())}
    status, reply = http(method, WALLET + path, body, head, timeout=90)
    if status == 428:
        # Moving money out asks for the password again, and for an authenticator code if the account uses one.
        url = AUTH + "/api/v1/auth/security/confirm"
        auth = {"Authorization": "Bearer " + who["token"]}
        proof = {"password": who["password"]}
        s, answer = http("POST", url, proof, auth)
        if s == 400 and "authenticator" in message(answer):
            proof["code"] = input("Authenticator code to approve this payment (a new one): ").strip()
            s, answer = http("POST", url, proof, auth)
        if s != 200:
            return s, {"message": "Password confirmation failed: " + message(answer)}
        head["X-Confirm-Token"] = answer["token"]
        status, reply = http(method, WALLET + path, body, head, timeout=90)
    return status, reply


def run(who, name, method, path, body=None):
    status, reply = call(who, method, path, body)
    data = reply.get("data") if isinstance(reply, dict) else None
    good = 200 <= status < 300 and not (isinstance(reply, dict) and reply.get("success") is False)
    if isinstance(data, dict):
        good = good and data.get("success") is not False and data.get("found") is not False and str(data.get("status")).upper() != "FAILED"
    say("PASS" if good else "FAIL", name, f"{status} {message(reply)}")
    return good


def pay_to_saved_number(user, name, field, number, path, body):
    """Saves a test number on the wallet for one payout, then puts back what was there."""
    status, reply = call(user, "GET", "/api/v1/wallet")
    try:
        before = reply["data"].get(field)
    except (KeyError, TypeError, AttributeError):
        say("FAIL", name, f"could not read the wallet: {status} {message(reply)}")
        return False
    save = "/api/v1/wallet/mpesa-phone" if field == "mpesaPhoneNumber" else "/api/v1/wallet/pochi-phone"
    changed = before != number
    if changed:
        status, reply = call(user, "PUT", save, {field: number})
        if status != 200:
            say("FAIL", name, f"could not save the test number: {status} {message(reply)}")
            return False
    try:
        return run(user, name, "POST", path, body)
    finally:
        if changed:
            status, _ = call(user, "PUT", save, {field: before}) if before else call(user, "DELETE", save)
            if status != 200:
                print(f"! The wallet still has the test number {number}. Change it back in the app.")


def pull_transactions(admin, retry):
    """The payments Safaricom lists for the last 48 hours, newest first. The shortcode is already registered for this."""
    for attempt in (1, 2):
        status, reply = call(admin, "POST", "/api/v1/admin/wallet/mpesa/pull/query")
        data = reply.get("data") if isinstance(reply, dict) else None
        if status != 200 or not isinstance(data, dict) or not data.get("success"):
            say("FAIL", "Pull transactions", f"{status} {message(reply)}")
            return []
        found = [t for t in data.get("transactions") or [] if t.get("transactionId")]
        if found or not retry or attempt == 2:
            break
        print("  Nothing listed yet. A payment just simulated takes a moment, so asking again in 30 seconds...")
        time.sleep(30)
    found.sort(key=lambda t: str(t.get("trxDate") or ""), reverse=True)
    say("PASS", "Pull transactions", f"{status} {len(found)} transaction(s) in the last 48 hours")
    for t in found[:5]:
        print(f"        {t['transactionId']}  KES {t.get('amount')}  {t.get('trxDate')}  {t.get('transactiontype') or ''}")
    return found


def log_size():
    return os.path.getsize(LOG) if os.path.exists(LOG) else 0


def log_since(mark):
    if not os.path.exists(LOG):
        return ""
    with open(LOG, "rb") as f:
        f.seek(mark if mark <= log_size() else 0)
        return f.read().decode(errors="replace")


def callbacks_since(mark):
    text = log_since(mark)
    return re.findall(r"Callback received: path=(\S+) status=(\d+)", text)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", help="a tunnel you already run to port 9105")
    ap.add_argument("--only", help="comma separated: " + ", ".join(NAMES))
    args = ap.parse_args()
    if args.only:
        chosen = {n.strip().lower() for n in args.only.split(",") if n.strip()}
        if not chosen or chosen - set(NAMES):
            sys.exit("x --only takes: " + ", ".join(NAMES))
        only.intersection_update(chosen)
    if not os.path.isfile(ENV_FILE):
        sys.exit(f"x No wallet .env at {ENV_FILE}")
    env = env_values()
    check_sandbox(env)
    before = env.get("PUBLIC_URL", "")

    keys = missing(env, "MPESA_CONSUMER_KEY", "MPESA_CONSUMER_SECRET")
    if keys:
        print("! No Daraja keys yet (" + ", ".join(keys) + "). Only the tunnel and callback addresses will be tested.")

    tunnel = None
    if args.url:
        public = args.url.rstrip("/")
    else:
        print("Starting zrok...")
        tunnel, public = start_tunnel()
    print("Public address:", public)

    try:
        warnings(env)
        set_public_url(public)
        print("Restarting the services so the wallet uses that address...")
        restart()

        print("\n1. Callback addresses through the tunnel")
        paths = ["stk-callback", "c2b-validation", "c2b-confirmation", "mpesa/pull/callback"]
        for kind in ("b2c", "b2b", "b2pochi", "transactionstatus", "balance", "reversal"):
            paths += [f"mpesa/{kind}/result", f"mpesa/{kind}/timeout"]
        for p in paths:
            # A GET changes nothing. The wallet answers these with 200 when the address is reachable.
            here = http("GET", f"{WALLET}/payments/{p}", timeout=20)[0]
            there = http("GET", f"{public}/payments/{p}", timeout=30)[0]
            say("PASS" if here == there == 200 else "FAIL", "/payments/" + p, f"local {here}, public {there}")

        if not keys:
            admin = sign_in("Admin", "SIGN IN 1: your ADMIN or FINANCE account. Leave the email empty to stop.")
            if admin:
                known = {o.get("id") for o in operations(admin)}
                wait_for(tests(admin, env))
                answers = re.findall(r"M-Pesa (.+?) (?:result|callback received): .*?resultCode=(\S+) resultDesc=(.*)", log_since(mark))
                if answers:
                    print("\nResult callbacks, as the wallet logged them (code 0 is success)")
                    for kind, code, desc in answers:
                        print(f"  {kind:20s} code {code:6s} {desc.strip()}"[:200])
                        if code != "0":
                            results.append(("FAIL", kind + " result"))
                new = [o for o in operations(admin) if o.get("id") not in known]
                if new:
                    print("\n4. What Safaricom answered (the wallet's record of each operation)")
                    for o in reversed(new):
                        print(f"  {str(o.get('type')):20s} {str(o.get('status')):10s} {o.get('resultDesc') or 'no result yet'}"[:200])
    finally:
        set_public_url(before)
        if tunnel:
            stop_tunnel(tunnel)
            print("\nThe tunnel is closed.")
        print("PUBLIC_URL in .env is back to what it was. Restart the services when you are done testing.")

    bad = [n for m, n in results if m == "FAIL"]
    print(f"\n{sum(m == 'PASS' for m, _ in results)} passed, {len(bad)} failed, {sum(m == 'SKIP' for m, _ in results)} skipped")
    sys.exit(1 if bad else 0)


mark = 0


def choose_business():
    """Who the B2B test pays: a till or a paybill, and its number. None when skipped."""
    print("\nB2B: who should receive the money?")
    print("  1  Till number (Buy Goods)")
    print("  2  Paybill number")
    while True:
        pick = input("Type 1 or 2 (Enter to skip B2B): ").strip()
        if pick in ("", "1", "2"):
            break
    if not pick:
        return None
    kind = "TILL" if pick == "1" else "PAYBILL"
    label = kind.lower() + " number"
    default = "600000" if kind == "PAYBILL" else ""
    while True:
        number = input(f"Receiving {label} " + (f"[{default}]: " if default else "(Enter to skip): ")).strip() or default
        if not number:
            return None
        if re.fullmatch(r"\d{5,7}", number):
            break
        print("  A till or paybill number is 5 to 7 digits.")
    account = input("Account number at that paybill [Test]: ").strip() or "Test" if kind == "PAYBILL" else "Test"
    return kind, number, account


def business_name(admin, kind, number):
    """B2B Hakikisha: shows the name Safaricom holds for the number."""
    status, reply = call(admin, "POST", "/api/v1/admin/wallet/b2b/query-org-info",
                         {"identifierType": "2" if kind == "TILL" else "4", "identifier": number})
    data = reply.get("data") if isinstance(reply, dict) else None
    name = data.get("organizationName") if isinstance(data, dict) else None
    good = status == 200 and bool(name) and data.get("success") is not False
    say("PASS" if good else "FAIL", "B2B Hakikisha (business name)",
        f"{kind.lower()} {number} is {name}" if good else f"{status} {message(reply)}")
    return good


def tests(admin, env):
    global mark
    mark = log_size()
    expected = []
    api = "/api/v1/admin/wallet"
    user, phone = None, TEST_PHONE
    if only & {"stk", "b2c", "b2pochi"}:
        user = sign_in("Normal user", "SIGN IN 2: a NORMAL USER account, not the admin one. STK push, B2C and B2Pochi use this user's wallet.\n"
                       "Leave the email empty to skip those tests.", optional=True)
    if only & {"stk", "c2b"}:
        phone = input(f"M-Pesa phone for STK push and C2B [{TEST_PHONE}]: ").strip() or TEST_PHONE

    def need(name, *settings):
        gone = missing(env, *settings)
        if gone:
            say("SKIP", name, "empty in .env: " + ", ".join(gone))
        return not gone

    def initiator(prefix, part):
        own, shared = f"MPESA_{prefix}_INITIATOR_{part}", f"MPESA_INITIATOR_{part}"
        return own if env.get(own) else shared

    def ready(name, prefix, *more):
        return need(name, initiator(prefix, "NAME"), initiator(prefix, "PASSWORD"), *more)

    def reference():
        return "test-" + uuid.uuid4().hex[:12]

    def result(label, kind):
        expected.append((label, [f"/payments/mpesa/{kind}/result", f"/payments/mpesa/{kind}/timeout"]))

    print("\n2. M-Pesa APIs (sandbox)")
    if "stk" not in only:
        pass
    elif user:
        if need("STK push", "MPESA_SHORTCODE", "MPESA_PASSKEY"):
            call(user, "POST", "/api/v1/wallet/create")
            if run(user, "STK push", "POST", "/api/v1/wallet/deposit",
                   {"amount": 10, "provider": "MPESA", "phoneNumber": phone, "currency": "KES"}):
                expected.append(("STK push result", ["/payments/stk-callback"]))
                time.sleep(15)
                run(admin, "STK query (reconciliation run)", "POST", "/api/v1/admin/reconciliation/run")
    else:
        say("SKIP", "STK push", "no normal user signed in")

    simulated = False
    if "c2b" in only and (env.get("MPESA_PAYBILL") or need("C2B register URLs", "MPESA_C2B_SHORTCODE")):
        run(admin, "C2B register URLs", "POST", "/payments/mpesa/c2b/register-urls")
        account = input(f"M-Pesa number saved on a user's wallet, for C2B [{phone}]: ").strip() or phone
        simulated = run(admin, "C2B simulate", "POST", "/payments/mpesa/c2b/simulate",
                        {"amount": "10", "msisdn": phone, "billRefNumber": account, "message": "Brightforth test"})
        if simulated:
            expected.append(("C2B confirmation", ["/payments/c2b-confirmation"]))

    # Transaction status and reversal both need real receipts, so they are read with Pull Transactions first.
    pulled = []
    if only & {"pull", "status", "reversal"}:
        if env.get("MPESA_PULL_SHORTCODE") or need("Pull transactions", "MPESA_SHORTCODE"):
            pulled = pull_transactions(admin, simulated)

    if "balance" in only and ready("Account balance", "BALANCE", "MPESA_BALANCE_PARTY_A"):
        if run(admin, "Account balance", "POST", api + "/mpesa/balance/query"):
            result("Account balance result", "balance")

    newest = pulled[0] if pulled else None
    if "status" in only and ready("Transaction status", "STATUS", "MPESA_STATUS_PARTY_A"):
        receipt = newest["transactionId"] if newest else input("No receipt was pulled. Type one to check (Enter to skip): ").strip()
        if not receipt:
            say("SKIP", "Transaction status", "no receipt to check")
        elif run(admin, f"Transaction status {receipt}", "POST", api + "/mpesa/transaction-status/query",
                 {"transactionId": receipt, "remarks": "Brightforth test"}):
            result("Transaction status result", "transactionstatus")

    chosen_business = choose_business() if only & {"b2b", "hakikisha"} else None
    if not chosen_business:
        for key, name in (("b2b", "B2B payment"), ("hakikisha", "B2B Hakikisha")):
            if key in only:
                say("SKIP", name, "no till or paybill chosen")
    else:
        kind, number, account = chosen_business
        # The name is checked first, as the app does, so money is not sent to a number nobody owns.
        known = business_name(admin, kind, number)
        label = "B2B " + kind.lower()
        if "b2b" in only and ready(label, "B2B", "MPESA_B2B_SHORTCODE"):
            if not known and input("The name was not found. Pay anyway? [y/N]: ").strip().lower() != "y":
                say("SKIP", label, "name not confirmed")
            elif run(admin, f"{label} {number}", "POST", api + "/b2b/pay",
                     {"kind": kind, "receiverShortcode": number, "accountReference": account, "amount": 10, "currency": "KES",
                      "remarks": "Brightforth test", "reference": reference(), "verifyRecipient": False}):
                result(label + " result", "b2b")

    if "b2c" not in only:
        pass
    elif not user:
        say("SKIP", "B2C withdrawal", "no normal user signed in")
    elif ready("B2C withdrawal", "B2C", "MPESA_B2C_SHORTCODE"):
        if pay_to_saved_number(user, "B2C withdrawal", "mpesaPhoneNumber", TEST_PHONE, "/api/v1/disbursements",
                               {"amount": 10, "currency": "KES", "provider": "MPESA", "reference": reference()}):
            result("B2C result", "b2c")

    if "b2pochi" not in only:
        pass
    elif not user:
        say("SKIP", "B2Pochi", "no normal user signed in. It is paid from a user's wallet")
    elif ready("B2Pochi", "POCHI", "MPESA_POCHI_PARTY_A"):
        if pay_to_saved_number(user, "B2Pochi", "pochiPhoneNumber", POCHI_PHONE, "/api/v1/disbursements/b2pochi",
                               {"amount": 10, "currency": "KES", "phoneNumber": POCHI_PHONE, "remarks": "Brightforth test",
                                "occasion": "Test", "reference": reference()}):
            result("B2Pochi result", "b2pochi")

    if "reversal" in only:
        # A different payment from the one whose status was asked, when there is one.
        chosen = pulled[1] if len(pulled) > 1 else newest
        if not chosen:
            say("SKIP", "Reversal", "no pulled transaction. Run it with c2b: --only c2b,reversal")
        elif ready("Reversal", "REVERSAL", "MPESA_REVERSAL_RECEIVER_PARTY"):
            amount = int(float(chosen.get("amount") or 0))
            if run(admin, f"Reversal {chosen['transactionId']}", "POST", api + "/mpesa/reversal",
                   {"transactionId": chosen["transactionId"], "amount": amount, "remarks": "Brightforth test", "reference": reference()}):
                result("Reversal result", "reversal")

    return expected


def wait_for(expected):
    if not expected:
        return
    print(f"\n3. Callbacks from Safaricom (waiting up to {WAIT} seconds)")
    end = time.time() + WAIT
    while True:
        seen = [p for p, _ in callbacks_since(mark)]
        need = {}
        for _, paths in expected:
            need[paths[0]] = need.get(paths[0], 0) + 1
        if all(sum(seen.count(p) for p in paths) >= need[paths[0]] for _, paths in expected) or time.time() > end:
            break
        time.sleep(3)
    used = {}
    for label, paths in expected:
        hits = [(p, s) for p, s in callbacks_since(mark) if p in paths]
        i = used.get(paths[0], 0)
        used[paths[0]] = i + 1
        if i >= len(hits):
            say("FAIL", label, "nothing arrived")
        else:
            path, status = hits[i]
            say("PASS" if status == "200" and not path.endswith("timeout") else "FAIL", label, f"{path} answered {status}")


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        sys.exit("\nStopped.")
