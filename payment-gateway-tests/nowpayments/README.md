<img src="../../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;NOWPayments sandbox test

![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![Crypto](https://img.shields.io/badge/NOWPayments-crypto-FF5A36?labelColor=101014) ![Mode sandbox only](https://img.shields.io/badge/Mode-sandbox%20only-1F7A4D?labelColor=101014)

<img src="run.svg" width="100%" alt="The test script, the wallet and NOWPayments">

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## Settings

Make a sandbox account at `https://account-sandbox.nowpayments.io`, create an API key and an IPN secret, and put them in the wallet `.env`:

```
NOWPAYMENTS_BASE_URL=https://api-sandbox.nowpayments.io
NOWPAYMENTS_API_KEY=
NOWPAYMENTS_IPN_SECRET=
```

For the payout step also set `NOWPAYMENTS_PAYOUT_EMAIL` and `NOWPAYMENTS_PAYOUT_PASSWORD` to that account's sign in, and `NOWPAYMENTS_PAYOUT_TOTP_SECRET` to its two step sign in secret. NOWPayments may also ask for your IP address to be whitelisted.

## Run it

```
cd brightforth-wallet-service
python3 payment-gateway-tests/nowpayments/test_nowpayments.py
```

zrok has to be enabled on your computer. There is nothing to paste into the dashboard: the wallet sends NOWPayments the address with each payment.

## What it checks

| Step | What happens |
|---|---|
| Notification address | A wrongly signed notification is refused and a correct one accepted |
| Deposit | A sandbox payment that succeeds credits the wallet once |
| Failed payment | It is marked failed and credits nothing |
| Partial payment | It is held for review and credits nothing |
| Balance | The wallet shows the same coins NOWPayments reports |
| Payout | A payout is confirmed, then debited only after it succeeds |

No coins are sent: the sandbox plays each case itself. A line that says SIMULATED means NOWPayments sent nothing in time and the script signed the notification itself.

Options: `--coin eth`, `--amount 50`, and `--only deposit,balance`. The names are webhook, deposit, failed, partial, balance and payout.
