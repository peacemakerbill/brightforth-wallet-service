<img src="docs/assets/banner.svg" width="100%" alt="Brightforth Wallet Service">

# <img src="docs/assets/icons/target.svg" width="28" height="28" alt="">&nbsp;Brightforth Wallet Service

[![CI](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml/badge.svg)](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml) ![Java 21](https://img.shields.io/badge/Java-21-FF5A36?labelColor=101014) ![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-1F7A4D?labelColor=101014) ![MongoDB database](https://img.shields.io/badge/MongoDB-database-1F7A4D?labelColor=101014) ![Port 9105](https://img.shields.io/badge/Port-9105-4B4B57?labelColor=101014)

One US dollar wallet for every person on Brightforth. Money comes in and goes out through five providers: M-Pesa, Stripe, PayPal, Flutterwave and NOWPayments. The funding service moves sponsor money through this service into campaign escrow and out to creators and creditors.

Java 21, Spring Boot 4.2, MongoDB. Runs on port `9105`.

## <img src="docs/assets/icons/bolt.svg" width="22" height="22" alt="">&nbsp;Contents

- [What it does](#what-it-does)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
- [Configuration](#configuration)
- [Providers](#providers)
- [API](#api)
- [The console and Postman](#the-console-and-postman)
- [Project layout](#project-layout)
- [Testing](#testing)
- [Deployment](#deployment)
- [Troubleshooting](#troubleshooting)

## <img src="docs/assets/icons/target.svg" width="22" height="22" alt="">&nbsp;What it does

<img src="docs/assets/flow.svg" width="100%" alt="How the Wallet Service works">

- Every wallet is in US dollars. The first visit to `GET /api/v1/wallet` opens it. Staff accounts (ADMIN and FINANCE) hold no wallet
- Deposits and withdrawals through M-Pesa (STK push, paybill, B2C, B2B, Pochi), Stripe (cards, Connect bank payouts), PayPal, Flutterwave (mobile money charges, bank and mobile money transfers) and NOWPayments (crypto), all in the app
- A wallet is debited for a withdrawal only when the provider confirms it. Withdrawals that are still waiting are held, so the same money cannot be spent twice
- Any pending payment can be checked with its provider from the app. A sweeper does the same for payments nobody checks
- Providers that charge in another currency, such as M-Pesa in shillings, are converted at the live Frankfurter rate and the rate is kept on the record
- Wallet to wallet transfers with a configurable fee, saved cards and linked payout accounts, and a preferred display currency that never changes the stored balance
- Name check on the phone number before an M-Pesa payout, using the Safaricom B2C Hakikisha product
- Paybill payments are matched to a wallet by the owner's M-Pesa number. The [C2B Hakikisha service](https://github.com/peacemakerbill/brightforth-c2b-hakikisha-service) reads the wallet list from `/internal/accounts` and shows the owner's name before the customer pays
- Reconciliation: stuck deposits and withdrawals are listed for staff, and a sweeper settles what a provider callback never reported
- Finance tools: reports, gateway balances, manual credits and debits with a reason on record, exchange rates, and M-Pesa balance, status, reversal and pull queries
- Settings that staff change at runtime are stored encrypted in MongoDB and applied before `.env`
- Internal ledger routes used by the funding service for contributions, releases, refunds and creditor payouts

<img src="docs/assets/divider.svg" width="100%" alt="">

## <img src="docs/assets/icons/map.svg" width="22" height="22" alt="">&nbsp;How it works

Every person has one wallet, held in US dollars. Money comes in through a provider, may be held in escrow for a campaign, and goes out through a provider again. Staff in the `ADMIN` and `FINANCE` roles do not hold wallets.

All five providers work the same way at the edges, so the app does not need to know which one is behind a payment:

| Step | What happens |
|---|---|
| Start | The app sends one request, with the provider name and the amount. The wallet saves a record as `PENDING` and asks the provider |
| Wait | The person finishes the payment on their phone, in their browser or from their crypto wallet |
| Settle | The provider calls the wallet back (a webhook). The wallet checks the signature, then credits or debits and marks the record `SUCCESS` or `FAILED` |
| Check | If a callback is late or lost, the person taps the payment in the Activity tab, and a sweeper in the service does the same on a timer. Both ask the provider what happened |

### Providers at a glance

| Provider | Deposit | Withdrawal | The money is settled by |
|---|---|---|---|
| M-Pesa | STK push to a phone, or a paybill payment | B2C to a phone number, after a name check | `/payments/stk-callback`, `/payments/c2b-confirmation`, `/payments/mpesa/b2c/result` |
| Stripe | Card form on Stripe, or a saved card | Bank account through Stripe Connect | `/payments/stripe/webhook`, `/payments/stripe/connect/webhook` |
| PayPal | PayPal approval page, or a linked account | Payout to a PayPal email | `/payments/paypal/webhook` |
| Flutterwave | Mobile money charge | Bank transfer or mobile money transfer | `/payments/flutterwave/webhook` |
| NOWPayments | Pay to a crypto address | Payout to a crypto address | `/payments/nowpayments/webhook` |

`GET /api/v1/wallet/providers` tells the app which of these this server can use right now, from the keys that are set, so the app offers only what will work. The server also prints the same list at start up.

### Depositing with M-Pesa

<img src="docs/assets/seq-stk.svg" width="100%" alt="Sequence: deposit with an M-Pesa STK push">

A deposit is `PENDING` until the provider says otherwise, then `SUCCESS` or `FAILED`. Safaricom sometimes never sends its callback, so every ten minutes the service checks pending payments with their providers and settles what they say. Each run that found something is saved, and finance can start a run by hand from the Reconciliation tab. A payment that cannot be matched on its own goes to the finance reconciliation list for a person to approve or reject.

Currency conversion uses the Frankfurter rate, and the rate that was used stays on the deposit so the books can always be checked later.

### Depositing with a card

<img src="docs/assets/seq-card.svg" width="100%" alt="Sequence: deposit with a card">

The card form is a page of this service (`/pay/stripe.html`), built on Stripe's own fields, so card numbers go straight to Stripe. It is used both to pay and to save a card, follows the style and light or dark mode chosen in the app, and offers one-tap test cards when the publishable key is a test key. A saved card is charged without a form.

#### Adding a card, and test cards in a sandbox

The app (Wallet, then Cards) and this service's console (Cards) list the saved cards, set the default, remove one, and add a new one on the card page. The default card is the one a deposit charges.

When the service runs in a sandbox (`APP_ENV` is `sandbox`, `development` or similar, or `MPESA_ENV` is `sandbox` with `APP_ENV` empty) and `STRIPE_SECRET_KEY` starts with `sk_test_`, the same screens also list Stripe's test cards. Tapping one saves it with no typing. In production, or with a live key, the list is empty and `POST /api/v1/wallet/stripe/card-setup/simulate` refuses.

| Test card | What happens |
|---|---|
| Visa, Visa debit, Mastercard, American Express | Saves, and deposits with it succeed |
| Declined card | Stripe refuses it, so nothing is saved. Use it to see the error |
| Saves, then fails when charged | Saves, but every deposit with it is declined |

On the card page in test mode you can also type `4242 4242 4242 4242` with any future expiry and any security code. `4000 0000 0000 9995` is declined for insufficient funds and `4000 0000 0000 0002` is declined outright. Stripe lists more at https://docs.stripe.com/testing.

### History, receipts and statements

The app's History tab and the console's History page list every movement of the wallet, newest first, with the balance each one left behind. They filter by type, status, period and a search for a note, reference or amount, and a row opens a receipt that can be copied. A statement for any period shows the exact opening balance, money in, money out and closing balance, and downloads as a CSV file. The opening and closing figures are worked back from the balance the wallet holds now, so a statement for one month closes on exactly the figure the next month opens with.

| Endpoint | What it does |
|---|---|
| `GET /api/v1/transactions/search` | `type` (one, or several separated by commas), `status`, `from`, `to`, `q`, `page`, `size` |
| `GET /api/v1/transactions/{id}` | One transaction for a receipt. Someone else's is not found |
| `GET /api/v1/wallet/statement/export` | `from` and optional `to`. Returns the statement and the CSV text |
| `POST /api/v1/wallet/statement` | The older statement call. It now uses the same exact figures |

### Price check before you confirm

Before money moves, the app asks `POST /api/v1/wallet/quote` with the type (`DEPOSIT`, `WITHDRAWAL` or `TRANSFER`), the provider, the amount and the currency. The answer uses the same rates and commission as the real payment: what the other side receives, the fee, what the wallet pays in total, the rate, when it arrives, and whether the balance is enough. Nothing is saved or moved by asking.

### Display currency

A person can choose a currency to see their balance in (`PUT /api/v1/wallet/preferred-currency`, rates from `GET /api/v1/wallet/rates`). It is only a view. Every balance and record stays in US dollars.

<img src="docs/assets/seq-paypal.svg" width="100%" alt="Sequence: deposit with PayPal">

### Recipients

A person keeps the people they pay often (`/api/v1/wallet/payees`). A recipient is a name and the details one kind of payment needs: the email of another wallet, a bank account or mobile money number for Flutterwave, or a coin and address for crypto. Only those fields are accepted, a name is unique within its kind, and up to 25 can be kept. In the app, sending or withdrawing offers the saved recipients and then asks only for the amount. After a payment to someone new, the app asks whether to keep them.

### Payment requests and links

Someone can ask another person to pay them (`/api/v1/wallet/requests`). A request has an amount from USD 0.50 to 100,000, an optional note, an optional payer email and a ten character code. It stays open for 7 days, and a person can have 20 open at a time. The link is `/pay/request.html?c=CODE` on this service. It shows the amount, the note and the asker's email with most of it hidden, and tells the payer to open Brightforth and pay with the code. Paying is a normal wallet transfer, so the usual fee, limits and frozen wallet checks apply, and the transfer uses `REQ-` and the code as its reference so a request cannot be paid twice. If the transfer fails, the request is open again. A request made for one email can be paid only by that wallet, and nobody can pay their own. The asker can cancel an open request, and the payer can decline it.

### Scheduled top-ups

A scheduled top-up charges the default saved card every week or every month (`/api/v1/wallet/topups`), from USD 1 to 500, with five at most per person. The first charge is a day after it is set, and a job that runs every 15 minutes charges the ones that are due. Each charge is claimed in the database first, so two servers never charge the same one, and a service that was down catches up to the next date in the future instead of charging several times. Three failures in a row pause the top-up. A card that needs the owner's approval for each payment (3-D Secure) cannot be charged while nobody is there, so it counts as a failure. Deposits switched off in the settings stop the charge without changing the schedule.

### Spending limits

Two limits apply to withdrawals, wallet transfers and paid requests, counted with the fee included. One caps a single payment (USD 2,000 by default). The other caps everything that leaves the wallet in any 24 hours (USD 5,000 by default), counting completed withdrawals and transfers and the withdrawals still waiting to be confirmed. The 24 hours roll, so there is no midnight at which the allowance resets. A person can also set a lower daily limit of their own with `POST /api/v1/wallet/limits`, which is a cheap protection if someone else ever gets into their session. It can never be above the platform's. `GET /api/v1/wallet/limits` shows the limits, what was used and what is left. A payment over a limit is refused before anything moves, with a message that says which limit and how much is left. Deposits, payments into campaigns and the service to service routes are not limited.

### Password confirmation

Withdrawals and transfers have always needed a fresh password confirmation. The same now applies to paying a request, creating a scheduled top-up (it charges the person's card) and changing the daily limit. The app and the console ask for the password and retry on their own when the service answers `428`.

### Notifications

Each person has a list of what happened on their wallet: money received and sent by transfer, a request made for them, declined or paid, the result of a scheduled top-up, and a change of limit. `GET /api/v1/wallet/notifications` returns the last 50 with the unread count, `GET /api/v1/wallet/notifications/unread` only the count, and `POST` to `/{id}/read` or `/read-all` marks them. The database removes each one after 90 days. Saving a notification never holds up or fails a payment. Withdrawal results are not in this list yet. They are in the Activity and History tabs and arrive by email.

### Balance adjustments and alerts

Finance staff can change a wallet balance by hand, for a duplicate charge or a wrong top-up. Up to `WALLET_ADJUSTMENTS_DIRECT_LIMIT_USD` (USD 100 by default) one person can do it straight away through `POST /api/v1/admin/wallet/wallets/{userId}/credit` or `debit`. Above that, and always in the app, a staff member creates an adjustment request with a reason, and a different staff member approves or rejects it. Only the approval changes the balance, and the record names both people. The owner of the wallet gets a notification with the reason. Approving and the direct routes ask for a fresh password confirmation. A request that cannot be applied, for example because the balance is too low, is marked failed and nothing changes.

`GET /api/v1/admin/wallet/alerts` lists what needs attention: deposits and withdrawals still pending after `WALLET_ALERTS_STUCK_MINUTES` (60 by default), adjustments waiting for a second person, frozen wallets, and provider balance checks that failed or are over a day old. The app shows them in the Alerts tab, next to Wallets (find, freeze, ask for an adjustment), Adjustments and Providers (what each provider holds, with a Check now button).

### Ledger check and provider statistics

A wallet starts at zero, so its balance should equal the sum of its finished transactions. The ledger check adds them up for every wallet and lists the ones that differ by a cent or more, largest first, and the ones below zero. It only reads. It runs every night at 03:30 (`WALLET_LEDGER_CHECK_CRON`) and when finance presses Run the check now, and the alerts mention the last result. A difference is something to look at, not something the service repairs: it can mean a balance changed without a matching transaction, or an older record stored differently.

`GET /api/v1/admin/finance/provider-stats?days=7` counts, for each provider and for deposits and withdrawals separately, how many started, succeeded, failed and are still pending, the success rate of those that finished, how long the oldest pending one has waited, and the most common failure reason. It counts records, not money, because deposits and withdrawals are kept in different currencies.

Pending deposits and withdrawals are also asked about with their provider automatically every 10 minutes. M-Pesa withdrawals answer by callback, so those are only flagged in the log and listed under Alerts.

### Depositing with mobile money

<img src="docs/assets/seq-flutterwave.svg" width="100%" alt="Sequence: deposit with mobile money through Flutterwave">

Flutterwave charges mobile money in the local currency of the country, never in US dollars. The app offers the networks Flutterwave supports with the right country code and currency already filled in, and the wallet keeps the amount in US dollars on the deposit. Your Flutterwave account must have those networks switched on.

### Depositing with crypto

<img src="docs/assets/seq-crypto.svg" width="100%" alt="Sequence: deposit with crypto through NOWPayments">

The price is set in US dollars (or another currency) and the person pays the matching amount in the coin they chose. Only the `finished` status credits the wallet. A payment that is only part paid is kept for staff to look at instead of being credited.

### Withdrawing

Every withdrawal follows the same rules, whatever the provider:

- The person confirms their password again before anything moves
- The fee (`COMMISSION_GATEWAY_RATE`, 3 percent by default) is added on top, so the receiver gets exactly the amount asked for and the wallet pays the fee
- The wallet is debited only when the provider confirms the payment. If the provider refuses, nothing was taken and nothing needs to be given back
- While a withdrawal waits for its provider, its amount is held. A second withdrawal or a transfer is checked against the balance minus every held amount, so quick requests one after another cannot spend the same money twice

#### To an M-Pesa number

<img src="docs/assets/seq-withdraw.svg" width="100%" alt="Sequence: withdraw to M-Pesa with a name check">

The registered name for the M-Pesa number is shown beside the box (B2C Hakikisha), so a mistyped number is caught before it costs anything.

#### To a bank account with Stripe

<img src="docs/assets/seq-payout-stripe.svg" width="100%" alt="Sequence: withdraw to a bank account with Stripe">

The bank account is set up once, on Stripe's own pages, and the wallet only ever pays out to the account Stripe verified. Stripe pays out in two steps (a transfer to the person's connected account, then a payout to their bank). If the second step fails, the money has already left the platform balance and sits in the connected account, so the service logs it as an error for staff to retry.

#### To PayPal

<img src="docs/assets/seq-payout-paypal.svg" width="100%" alt="Sequence: withdraw to PayPal">

#### To a bank or a mobile money number with Flutterwave

<img src="docs/assets/seq-payout-flutterwave.svg" width="100%" alt="Sequence: withdraw with Flutterwave">

The amount is typed in the currency of the destination account. For a bank transfer the person gives the account number, the bank code and the account holder's name. For mobile money they give the number with its country code and the network.

#### To a crypto address

<img src="docs/assets/seq-payout-crypto.svg" width="100%" alt="Sequence: withdraw to a crypto address">

NOWPayments will not release a payout until it is confirmed with a code from the authenticator app of the NOWPayments account. Set `NOWPAYMENTS_PAYOUT_TOTP_SECRET` (the secret shown when two step sign in was set up, as text) and the wallet makes that code itself, so payouts need no person. Without the secret, a payout waits for a code sent to `POST /api/v1/disbursements/nowpayments/{id}/verify` by the person who made the withdrawal, within an hour, or NOWPayments rejects it. Only the holder of the authenticator can read that code, so in practice set the secret.

### Checking and cancelling

A deposit or withdrawal that is still `PENDING` can be checked by the person who made it, from the Activity tab of the app or with the routes below. A check asks the provider what happened and settles the record if it can. A deposit that was never paid can also be cancelled.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}` | Ask the provider about a deposit |
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}/cancel` | Close a deposit that was never paid |
| `POST` | `/api/v1/wallet/reconcile/withdrawal/{id}` | Ask the provider about a withdrawal |

Payments that nobody can settle go to the finance reconciliation list, where staff approve or reject them.

### Paying a paybill number

<img src="docs/assets/seq-paybill.svg" width="100%" alt="Sequence: a paybill payment and the name check">

### How the funding service uses the wallet

<img src="docs/assets/seq-ledger.svg" width="100%" alt="Sequence: contribute, settle, release and refund through the internal ledger">

Campaign money sits in an escrow account of its own and never mixes with anyone's wallet. Only the funding service calls these routes, with the shared internal key. They must never be exposed to the internet.

### Statuses

| Record | Statuses |
|---|---|
| Deposit | `PENDING`, `SUCCESS`, `FAILED` |
| Disbursement (withdrawal) | `PENDING`, `SUCCESS`, `FAILED` |
| Transfer between wallets | `PENDING`, `SUCCESS`, `FAILED` |

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> SUCCESS : provider confirms
    PENDING --> FAILED : provider refuses, or nobody paid in time
    PENDING --> SUCCESS : finance approves after review
    PENDING --> FAILED : finance rejects after review
```

### Callbacks

Every callback address is built from `PUBLIC_URL`, and each can be set on its own.

| Address | Called by |
|---|---|
| `/payments/stk-callback` | Safaricom, with the result of an STK push |
| `/payments/c2b-validation` and `/payments/c2b-confirmation` | Safaricom, for paybill payments |
| `/payments/mpesa/b2c/result` and `/payments/mpesa/b2c/timeout` | Safaricom, with the result of a withdrawal |
| `/payments/stripe/webhook` | Stripe, for card payments and saved cards |
| `/payments/stripe/connect/webhook` | Stripe, for bank accounts and payouts (a second signing secret) |
| `/payments/paypal/webhook` | PayPal, for orders, captures, linked accounts and payouts |
| `/payments/flutterwave/webhook` | Flutterwave, for charges and transfers |
| `/payments/nowpayments/webhook` | NOWPayments, for payments and payouts |

The STK push and paybill callbacks avoid the word `mpesa` in their address, because Safaricom refuses it there. Provider settings are kept encrypted in MongoDB and are changed through `/internal/settings`.

## <img src="docs/assets/icons/rocket.svg" width="22" height="22" alt="">&nbsp;Getting started

To run the whole platform at once, start with the [root repository](https://github.com/peacemakerbill/brightforth). The steps below run this service by itself.

### 1. Install the requirements

- JDK 21 (`java -version` should say 21)
- MongoDB 7 or 8, as a replica set
- Git

Maven is not needed. The wrapper (`./mvnw`) downloads it.

### 2. Start MongoDB

The ledger uses multi-document transactions, so MongoDB must run as a replica set. A single node is fine:

```bash
docker run -d --name brightforth-mongo -p 27017:27017 -v brightforth-mongo:/data/db mongo:8 --replSet rs0
sleep 5
docker exec brightforth-mongo mongosh --quiet --eval 'rs.initiate()'
```

### 3. Create the keys

```bash
git clone https://github.com/peacemakerbill/brightforth-wallet-service.git
cd brightforth-wallet-service
cp .env.example .env
```

Copy `JWT_PUBLIC_KEY` and `INTERNAL_API_KEY` from the auth service's `.env`. They must be identical in every service.

### 4. Connect the providers you want

Everything works without any provider keys, except the deposits and withdrawals of that provider. Add the keys for the ones you want to try, then expose port 9105 over HTTPS (ngrok or Cloudflare Tunnel both work) and set `PUBLIC_URL` to that address with no path. Every callback address is built from it.

### 5. Run it

```bash
./mvnw spring-boot:run
```

On Windows use `mvnw.cmd spring-boot:run`. Check that it is up:

```bash
curl http://localhost:9105/health
```

Then open **http://localhost:9105/console** to try the API from the browser. The same page is also served on its own at **http://localhost:9205** by `./dev.sh start` (Python's `http.server` on the console folder).

## <img src="docs/assets/icons/sliders.svg" width="22" height="22" alt="">&nbsp;Configuration

Settings are read from environment variables, or from `.env` in the project root. `.env` is git-ignored. Every variable has a safe default, so the service starts with only the keys in the table below.

| Variable | Required | Default | Description |
|---|---|---|---|
| `MONGODB_URI` | yes | `mongodb://localhost:27017/brightforth_wallet_usd?replicaSet=rs0&directConnection=true` | MongoDB connection string. Must be a replica set |
| `JWT_PUBLIC_KEY` | yes |  | RSA public key that verifies tokens. Base64 DER. Same value in all six services |
| `INTERNAL_API_KEY` | yes |  | Key for service to service calls. At least 32 characters. Same value in all six services |
| `AUTH_SERVICE_URL` | no | `http://localhost:9101` | The auth service, asked for emails, names and logged out sessions |
| `SERVER_PORT` | no | `9105` | HTTP port |
| `PUBLIC_URL` | for providers |  | Public HTTPS address of this service. Callback addresses are built from it |
| `EMAIL_ASSETS_URL` | no | `PUBLIC_URL` | Where the pictures in emails are linked from. This service serves them at `/email-assets/`, so Gmail shows no attachment chip. A local or private address cannot be reached by a mail reader, so the pictures travel inside the email then. `embed` always does that |
| `FRONTEND_URL` | no | `http://localhost:2000` | The app. Allowed by CORS and used for provider return pages |
| `CORS_ALLOWED_ORIGINS` | production |  | More browser origins, comma separated. Any localhost port is always allowed |
| `CONSOLE_ENABLED` | no | `true` | Serves the test console at `/console`. Set to `false` in production |
| `MPESA_CALLBACK_ALLOWED_IPS` | production |  | Addresses allowed to call the M-Pesa callbacks, comma separated. Safaricom does not sign them, so set this before going live |
| `COMMISSION_INTERNAL_TRANSFER_RATE` | no | `0.01` | Fee on wallet to wallet transfers, as a fraction |
| `COMMISSION_GATEWAY_RATE` | no | `0.03` | Fee on withdrawals through a provider, as a fraction |
| `WALLET_LIMITS_PER_TRANSACTION_USD` | no | `2000` | The most one withdrawal, transfer or paid request may cost, fee included, in US dollars |
| `WALLET_LIMITS_DAILY_USD` | no | `5000` | The most that may leave one wallet in any 24 hours, in US dollars. A person's own limit can only be lower |
| `WALLET_ADJUSTMENTS_DIRECT_LIMIT_USD` | no | `100` | The most one staff member may add to or take from a balance alone. Above it a second person must approve. Set `0` to require approval for every change |
| `WALLET_ALERTS_STUCK_MINUTES` | no | `60` | How long a deposit or withdrawal may stay pending before it is listed as an alert |
| `WALLET_LEDGER_CHECK_CRON` | no | `0 30 3 * * *` | When the nightly ledger check runs, as a Spring cron expression |

The provider variables are listed in [`.env.example`](.env.example), grouped by provider. Each callback address can be set on its own (for example `MPESA_B2C_RESULT_URL`) when it must differ from the one built from `PUBLIC_URL`.

## <img src="docs/assets/icons/link.svg" width="22" height="22" alt="">&nbsp;Providers

| Provider | Deposits | Withdrawals | Needs |
|---|---|---|---|
| M-Pesa | STK push, paybill | B2C, Pochi, B2B (staff) | Daraja keys, shortcode, passkey, initiator and certificate |
| Stripe | Card checkout, saved cards | Connect bank payout | Secret and publishable keys, webhook secrets |
| PayPal | Order and capture | Payout to a PayPal email | Client id and secret, webhook id |
| Flutterwave | Card, bank, mobile money | Bank transfer, mobile money | Client id and secret, encryption key, webhook hash |
| NOWPayments | Pay to a crypto address | Crypto payout, confirmed by the service | API key, IPN secret, payout login, payout authenticator secret |

Safaricom refuses a callback address that contains the word `mpesa` for STK push and paybill. This service gives it `/payments/stk-callback`, `/payments/c2b-validation` and `/payments/c2b-confirmation`, so they are accepted.

## <img src="docs/assets/icons/route.svg" width="22" height="22" alt="">&nbsp;API

All 180 routes are in [docs/api.md](docs/api.md), with who may call each one and the fields of its request body. Each can also be tried from the **All endpoints** tab of the [console](#the-console-and-postman), and a Postman collection with a request for every route is in [`postman/`](postman/). The routes you will use most:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/wallet` | My wallet, opened on first use |
| `GET` | `/api/v1/wallet/providers` | Which providers work on this server, for deposits and for withdrawals |
| `POST` | `/api/v1/wallet/deposit` | Start a deposit with any provider |
| `GET` | `/api/v1/deposits/history` | My deposits |
| `POST` | `/api/v1/disbursements` | Request a withdrawal. Needs a fresh password confirmation |
| `GET` | `/api/v1/disbursements/history` | My withdrawals |
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}` | Ask the provider what happened to a pending deposit. `/withdrawal/{id}` does the same for a withdrawal |
| `POST` | `/api/v1/wallet/transfer` | Send money to another wallet by email |
| `GET` | `/api/v1/transactions/history` | Everything that moved on my wallet |
| `GET` | `/api/v1/wallet/payees` | The recipients I keep. `POST` adds one, `DELETE /{id}` removes one |
| `POST` | `/api/v1/wallet/requests` | Ask someone to pay me. `GET` lists mine and the ones made for me |
| `POST` | `/api/v1/wallet/requests/{code}/pay` | Pay a request by its code |
| `GET` | `/api/v1/wallet/limits` | My limits and what is left. `POST` sets my own daily limit |
| `GET` | `/api/v1/wallet/notifications` | My notifications and the unread count |
| `GET` | `/api/v1/wallet/topups` | My scheduled card top-ups. `POST` adds one |
| `GET` | `/api/v1/admin/finance/reports/summary` | Totals (finance) |
| `GET` | `/api/v1/admin/wallet/alerts` | What needs attention (finance) |
| `GET` | `/api/v1/admin/finance/provider-stats` | How each provider has been doing (finance) |
| `GET` | `/api/v1/admin/finance/settings` | The wallet's fees, limits and switches. `PUT` or `DELETE` on `/{key}` changes one or goes back to its `.env` value. Only an administrator can change a key or a password (finance) |
| `POST` | `/api/v1/admin/finance/ledger-check/run` | Check that every balance matches its transactions. `GET /ledger-check` returns the last result (finance) |
| `POST` | `/api/v1/admin/wallet/adjustment-requests` | Ask for a balance change. `GET` lists them, `/{id}/approve` and `/{id}/reject` decide (finance) |
| `GET` | `/api/v1/admin/reconciliation/pending` | Payments waiting for a decision (finance) |
| `POST` | `/api/v1/admin/reconciliation/run` | Check every pending deposit and withdrawal with its provider now and compare every balance with its transactions. Query `userId` limits it to one person (finance) |
| `GET` | `/api/v1/admin/reconciliation/runs` | The saved runs, newest first (finance) |
| `GET` | `/api/v1/admin/reconciliation/unmatched` | M-Pesa payments that belong to no wallet (finance) |
| `GET` | `/api/v1/admin/reconciliation/name-checks` | The names M-Pesa gave for phones, tills and paybills that were checked (finance) |

`/internal` routes are for other Brightforth services and carry the shared key. The funding service uses `/internal/ledger/contribute`, `settle`, `release` and `refund`, in whole cents.

## <img src="docs/assets/icons/monitor.svg" width="22" height="22" alt="">&nbsp;The console and Postman

There are two ways to try this service without the app.

### The console

The console is a small web page that talks to the service the way the app does. `./dev.sh start` serves it on its own at **http://localhost:9205**, and the service serves the same files at **http://localhost:9105/console** unless `CONSOLE_ENABLED=false`. It is for development only. Do not publish it.

**Signing in and signing up.** Every step is its own page with its own address, the same steps as the app: sign in (`#/signin`), create account in two steps (`#/signup`, then `#/signup/details`), check your email (`#/sent`), forgot password (`#/forgot`), set a new password with the 6 digit code (`#/reset`), resend the activation link (`#/resend`) and the second step for accounts that use an authenticator app, an OTP or a prompt (`#/verify`). The sign in page also offers a passkey. Google, GitHub and Facebook appear under sign in and under create account with their own logos, which follow the light or dark look. A provider works when its client ID and secret are in the auth service `.env` and the administrator has switched it on. Until then pressing it explains what is missing. Signing in with a provider for the first time creates the account, so it is also the way to sign up. If the auth service on port 9101 is not running, the page says so.

**Appearance.** The palette button in the top bar opens the same choices as the app: light, dark or the device setting, four styles (Gallery, Ledger, Stream and Network, each with a light and a dark version), eight fonts and four text sizes. The change applies at once and is remembered by the browser for that console's address, so each console on its own port keeps its own choice. Fonts are loaded from Google Fonts when chosen; without a connection a system font is used.

**Tabs.** Balance, Deposit, Deposits, Withdraw, Withdrawals, Send money, History, Providers, Cards, Recipients, Requests, Top-ups, Limits, Notifications, Finance summary, Alerts, Wallets, Adjustments, Gateway balances, To reconcile, Platform and Creditor payouts.

**All endpoints.** The last tab, under the Developer heading, lists every route of this service (180 in all), grouped by area and searchable. Each route shows who may call it, then a form with its path values, query parameters, a sample JSON body or a file picker, and a Send button. The answer appears under the form and in the traffic panel on the right. Deleting and money-moving routes ask first. Routes that need the internal API key have a field for it. Nothing is saved in the page; the list is generated from the controllers when the console is built.

### Postman

[`postman/Brightforth-Wallet.postman_collection.json`](postman/Brightforth-Wallet.postman_collection.json) holds a request for every route of the service, in folders that follow the paths. Import it, then:

1. Open the collection variables. Set `email` and `password` to an account that exists. `baseUrl` is `http://localhost:9105` and `authUrl` is `http://localhost:9101`.
2. Run **Login (run this first)**. Its test script stores `token` and `userId` for the other requests.
3. Call anything. A request's description says who may call it. Admin requests need an account with that role.

Path values such as `{{postId}}` are collection variables too: fill them in from earlier answers. Keep `internalApiKey` in your own copy of the collection and never commit it.

## <img src="docs/assets/icons/folder.svg" width="22" height="22" alt="">&nbsp;Project layout

```text
src/main/java/com/brightforth/wallet/
  controllers/     HTTP endpoints
  services/        business logic, one service per provider and direction
  models/          MongoDB documents, with request types in models/dto and enums in models/enums
  repositories/    database access
  clients/         calls to the auth service
  config/          Spring configuration, one class per provider
  security/        token checks
  settings/        settings staff can change at runtime
  exceptions/      error types and handlers
  utils/           stateless helpers
```

## <img src="docs/assets/icons/flask.svg" width="22" height="22" alt="">&nbsp;Testing

```bash
./mvnw verify
```

This is the same command CI runs on every push and pull request. It runs the unit tests and checks that the service compiles and packages.

The integration tests start the real service against MongoDB, with a stand-in for the auth service, and are skipped unless you give them a throwaway database. The database must be a replica set, because the ledger writes in transactions:

```bash
BRIGHTFORTH_TEST_MONGODB_URI="mongodb://localhost:27017/brightforth_test?replicaSet=rs0&directConnection=true" ./mvnw verify
```

The tests use a database of their own, named after the one you give with `_wallet` added. CI starts a MongoDB replica set and sets the variable, so these tests run on every push.

They cover the funding ledger end to end: contributions that apply once, keys that cannot be reused, escrow, releases, refunds and creditor payouts.

## <img src="docs/assets/icons/cloud.svg" width="22" height="22" alt="">&nbsp;Deployment

The `Dockerfile` builds a runnable image. Examples for Fly.io, Render, Railway and Coolify are in [`deploy/`](deploy/). Set `CONSOLE_ENABLED=false`, give the service a real `PUBLIC_URL`, use the production provider environments, and keep `/internal` behind your network.

## <img src="docs/assets/icons/bug.svg" width="22" height="22" alt="">&nbsp;Troubleshooting

| Symptom | Fix |
|---|---|
| The service stops at start with `INTERNAL_API_KEY must be at least 32 characters` | Copy the key from the auth service's `.env` |
| `release version 21 not supported` | Run Maven with JDK 21, not a newer default |
| A payment is refused as over a limit | The message says which one and what is left. The platform limits come from `WALLET_LIMITS_PER_TRANSACTION_USD` and `WALLET_LIMITS_DAILY_USD`. A person's own daily limit is under Spending limits in the app |
| A scheduled top-up paused itself | Three charges in a row failed. The card was declined, was removed, or needs approval for each payment. Fix the card and resume the top-up in the app or the console |
| A statement total looks different from an older one | Statements now count a payment into a campaign as money out and work the opening balance back from the real balance, so older figures that counted it as money in were wrong |
| The Cards screen shows no test cards | Test cards need a sandbox deployment and a Stripe test key. Check `APP_ENV` and that `STRIPE_SECRET_KEY` starts with `sk_test_`. `GET /api/v1/wallet/stripe/card-setup/mode` says what the service decided |
| A provider answers 400 on deposit | That provider's keys or callback address are missing. Check `.env` and `PUBLIC_URL`. `GET /api/v1/wallet/providers` and the log at start up show which providers are ready |
| A crypto withdrawal stays `PENDING` | NOWPayments is waiting for its confirmation code. Set `NOWPAYMENTS_PAYOUT_TOTP_SECRET` so the service sends it, and check the payout login in `.env` |
| A withdrawal says part of the balance is held | An earlier withdrawal is still waiting for its provider. Check it in the Activity tab, or wait for it to settle |
| Rates fail | The wallet could not reach Frankfurter. Check the network, or set `EXCHANGE_RATE_BASE_URL` |
| Transactions fail with a transaction error | MongoDB is not a replica set |
| You need to see what a provider sent to a callback | Set `logging.level.com.brightforth.wallet.filter.CallbackRequestLoggingFilter=DEBUG`. The body is logged with secrets, emails and long numbers masked, and cut short. The logs never hold raw provider replies |

## <img src="docs/assets/icons/flask.svg" width="22" height="22" alt="">&nbsp;Payment gateway tests

Sandbox test scripts for the payment integrations are in [`payment-gateway-tests/`](payment-gateway-tests/README.md).
