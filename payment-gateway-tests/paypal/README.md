# PayPal tests

Sandbox only. No real money moves.

## 1. Get the credentials

1. Sign in at https://developer.paypal.com/dashboard/ and switch to **Sandbox**.
2. Open **Apps & Credentials**, then **Create App** (type: Merchant). Pick a sandbox business account. A United States one is the safest choice for payouts.
3. In the app's features, turn on **Payouts**, **Save payment methods** (vault) and **Transaction search**.
4. Keep the Client ID and Secret on screen for the next step.
5. Under **Testing tools**, **Sandbox accounts**, note a **Personal** account: its email and password act as the buyer and the person being paid.

You do not need to add a webhook. The test registers one for its temporary address and removes it afterwards.

## 2. Save them

    cd ~/MyProjects/brightforth/brightforth-wallet-service/payment-gateway-tests/paypal
    python3 setup_paypal_env.py

The values go only into the wallet's `.env`, after PayPal has accepted them.

For normal use the wallet also needs `PAYPAL_WEBHOOK_ID`. The steps are written above it in `.env.example`. To add the same comment to your `.env`:

    python3 setup_paypal_env.py --comments

## 3. Run the tests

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

## When something fails

| What you see | What to do |
|---|---|
| credentials refused | Both values must come from the same Sandbox app |
| `NOT_AUTHORIZED` or `PERMISSION_DENIED` | Turn the feature on in the app, wait a few minutes, run the setup again |
| payout stays pending | PayPal's sandbox can be slow. Press Reconcile on the withdrawal later |
| payout `UNCLAIMED` | The email is not a sandbox account |
| signature check failed | Make sure nothing else changed `PAYPAL_WEBHOOK_ID` while the test ran |
