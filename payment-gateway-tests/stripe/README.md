<img src="../../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;Stripe tests

![Stripe API](https://img.shields.io/badge/Stripe-API-4B4B57?labelColor=101014) ![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![Mode test only](https://img.shields.io/badge/Mode-test%20only-1F7A4D?labelColor=101014)

Test mode only. No real money moves, and the script stops if the keys are not test keys.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/shield.svg" width="22" height="22" alt="">&nbsp;1. Get the keys

1. Sign in at https://dashboard.stripe.com and switch to **Test mode** (or a sandbox).
2. Open **Developers**, then **API keys**. Copy the publishable key (`pk_test_`) and the secret key (`sk_test_`).
3. Only for the bank withdrawal test: open **Connect** and finish its setup, with Express accounts allowed in the United States.

## <img src="../../docs/assets/icons/sliders.svg" width="22" height="22" alt="">&nbsp;2. Add them to the wallet `.env`

```
STRIPE_SECRET_KEY=
STRIPE_PUBLISHABLE_KEY=
```

Type the values into the file yourself. Leave the two webhook secrets alone: the script makes its own test webhooks, puts their secrets in `.env` while it runs, and puts the old values back.

## <img src="../../docs/assets/icons/rocket.svg" width="22" height="22" alt="">&nbsp;3. Run the tests

The services must be running and zrok enabled, as for the M-Pesa tests.

```
cd ~/MyProjects/brightforth/brightforth-wallet-service
python3 payment-gateway-tests/stripe/test_stripe.py
```

It restarts the services once, so the wallet picks up the webhook secrets. Run some tests only with `--only deposit,saved`.

| Test | What it proves |
|---|---|
| `webhook` | Stripe's address is reachable and an unsigned event is refused |
| `currency` | A deposit in another currency is refused |
| `deposit` | A card typed on the wallet's card page is credited once |
| `saved` | A saved card is charged and credited once |
| `declined` | A refused card credits nothing |
| `balance` | The admin balance agrees with Stripe |
| `payout` | A withdrawal to a test bank account completes and is taken from the wallet |

Cards saved by the run are removed at the end.

## <img src="../../docs/assets/icons/bug.svg" width="22" height="22" alt="">&nbsp;When something fails

| Message | What to do |
|---|---|
| Stripe refused the secret key | Copy it again from the test mode API keys page |
| Could not start bank linking | Finish the Connect setup in the dashboard |
| Transfer to connected account failed | The platform's country must be able to send USD to a United States account |
| Nothing came in 60 seconds | Check `brightforth/logs/wallet.log` and that zrok is still running |
