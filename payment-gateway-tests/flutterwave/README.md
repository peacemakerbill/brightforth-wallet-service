<img src="../../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;Flutterwave sandbox test

![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![API v4](https://img.shields.io/badge/Flutterwave-v4-FF5A36?labelColor=101014) ![Mode sandbox only](https://img.shields.io/badge/Mode-sandbox%20only-1F7A4D?labelColor=101014)

<img src="run.svg" width="100%" alt="The test script, the wallet and Flutterwave">

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## Settings

In the Flutterwave dashboard, switch to the v4 sandbox and copy the client id, client secret and encryption key. Put them in the wallet `.env`, which git ignores.

```
FLUTTERWAVE_ENV=sandbox
FLUTTERWAVE_CLIENT_ID=
FLUTTERWAVE_CLIENT_SECRET=
FLUTTERWAVE_ENCRYPTION_KEY=
FLUTTERWAVE_WEBHOOK_SECRET_HASH=
```

The secret hash is a long random value that you choose. `openssl rand -hex 32` makes one. The same value goes in the dashboard under Settings, then Webhooks.

The full steps, including going live, are written in the Flutterwave section of `.env.example`. To add them to your own `.env`, keeping your values:

```
python3 payment-gateway-tests/flutterwave/add_env_notes.py
```

## Run it

```
cd brightforth-wallet-service
python3 payment-gateway-tests/flutterwave/test_flutterwave.py
```

zrok has to be enabled on your computer. The script prints the address to paste into the dashboard, because it changes on every run. It asks for a user sign in and, for the balance step, an admin or finance sign in.

## What it checks

| Step | What happens |
|---|---|
| Notification address | A wrongly signed notification is refused and a correct one accepted |
| Deposit | A GHS mobile money charge, asking too early, approval, one credit only |
| Failed charge | A second charge for the same person is marked failed and credits nothing |
| Balance | The wallet shows the same currencies Flutterwave reports |
| Withdrawal | A KES mobile money payout is debited only after it succeeds |

A line that says SIMULATED means Flutterwave sent nothing in time and the script signed the notification itself. That proves the wallet handles it, not that Flutterwave delivers it.

To run some steps only: `--only deposit,balance`. The names are webhook, deposit, declined, balance and payout.
