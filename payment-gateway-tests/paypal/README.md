<img src="../../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;PayPal tests

![PayPal REST](https://img.shields.io/badge/PayPal-REST-2563EB?labelColor=101014) ![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![Mode sandbox only](https://img.shields.io/badge/Mode-sandbox%20only-1F7A4D?labelColor=101014)

Sandbox only. No real money moves.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/shield.svg" width="22" height="22" alt="">&nbsp;1. Get the credentials

1. Sign in at https://developer.paypal.com/dashboard/ and switch to **Sandbox**.
2. Open **Apps & Credentials**, then **Create App** (type: Merchant). Pick a sandbox business account. A United States one is the safest choice for payouts.
3. In the app's features, turn on **Payouts**, **Save payment methods** (vault) and **Transaction search**.
4. Keep the Client ID and Secret on screen for the next step.
5. Under **Testing tools**, **Sandbox accounts**, note a **Personal** account: its email and password act as the buyer and the person being paid.

You do not need to add a webhook. The test registers one for its temporary address and removes it afterwards.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/sliders.svg" width="22" height="22" alt="">&nbsp;2. Add them to the wallet `.env`

    PAYPAL_ENV=sandbox
    PAYPAL_CLIENT_ID=your client id
    PAYPAL_CLIENT_SECRET=your secret

For normal use the wallet also needs `PAYPAL_WEBHOOK_ID`. The steps are written above it in `.env.example`.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/flask.svg" width="22" height="22" alt="">&nbsp;3. Run the tests

    cd ~/MyProjects/brightforth/brightforth-wallet-service/payment-gateway-tests/paypal
    python3 test_paypal.py
    python3 test_paypal.py --only deposit

zrok must be installed and enabled, as for the M-Pesa test. Use `--url https://your-tunnel` to use one of your own.

| Name | What it checks |
|---|---|
| webhook | The address is reachable and an unsigned notification is refused |
| deposit | An order is made, you approve it, and the balance rises exactly once |
| payout | A withdrawal to a PayPal email is sent, confirmed and then taken from the balance |
| balance | The PayPal balance shown to staff (PayPal can be up to 3 hours behind) |
| link | A PayPal account is saved for later payments |

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/bug.svg" width="22" height="22" alt="">&nbsp;When something fails

| What you see | What to do |
|---|---|
| credentials refused | Both values must come from the same Sandbox app |
| `NOT_AUTHORIZED` or `PERMISSION_DENIED` | Turn the feature on in the app, wait a few minutes, run the test again |
| payout stays pending | PayPal's sandbox can be slow. Press Reconcile on the withdrawal later |
| payout `UNCLAIMED` | The email is not a sandbox account |
| signature check failed | Make sure nothing else changed `PAYPAL_WEBHOOK_ID` while the test ran |
