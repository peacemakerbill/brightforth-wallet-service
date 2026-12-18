<img src="docs/assets/banner.svg" width="100%" alt="Brightforth Wallet Service">

# Brightforth Wallet Service

[![CI](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml/badge.svg)](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml)

One US dollar wallet for every person on Brightforth. Money comes in and goes out through five providers: M-Pesa, Stripe, PayPal, Flutterwave and NOWPayments. The funding service moves sponsor money through this service into campaign escrow and out to creators and creditors.

Java 21, Spring Boot 4.2, MongoDB. Runs on port `9105`.

## Contents

- [What it does](#what-it-does)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
- [Configuration](#configuration)
- [Providers](#providers)
- [API](#api)
- [Project layout](#project-layout)
- [Testing](#testing)
- [Deployment](#deployment)
- [Troubleshooting](#troubleshooting)

## What it does

<img src="docs/assets/flow.svg" width="100%" alt="How the Wallet Service works">

- Every wallet is in US dollars. The first visit to `GET /api/v1/wallet` opens it. Staff accounts (ADMIN and FINANCE) hold no wallet
- Deposits and withdrawals through M-Pesa (STK push, paybill, B2C, B2B, Pochi), Stripe (cards, Connect payouts), PayPal, Flutterwave (cards, bank, mobile money) and NOWPayments (crypto)
- Providers that charge in another currency, such as M-Pesa in shillings, are converted at the live Frankfurter rate and the rate is kept on the record
- Wallet to wallet transfers with a configurable fee, saved cards and linked payout accounts, and a preferred display currency that never changes the stored balance
- Name check on the phone number before an M-Pesa payout, using the Safaricom B2C Hakikisha product
- Paybill payments are matched to a wallet by the owner's M-Pesa number. The [C2B Hakikisha service](https://github.com/peacemakerbill/brightforth-c2b-hakikisha-service) reads the wallet list from `/internal/accounts` and shows the owner's name before the customer pays
- Reconciliation: stuck deposits and withdrawals are listed for staff, and a sweeper settles what a provider callback never reported
- Finance tools: reports, gateway balances, manual credits and debits with a reason on record, exchange rates, and M-Pesa balance, status, reversal and pull queries
- Settings that staff change at runtime are stored encrypted in MongoDB and applied before `.env`
- Internal ledger routes used by the funding service for contributions, releases, refunds and creditor payouts

<img src="docs/assets/divider.svg" width="100%" alt="">

## How it works

Every person has one wallet, held in US dollars. Money comes in through a provider, may be held in escrow for a campaign, and goes out through a provider again. Staff in the `ADMIN` and `FINANCE` roles do not hold wallets.

### Depositing with M-Pesa

<img src="docs/assets/seq-stk.svg" width="100%" alt="Sequence: deposit with an M-Pesa STK push">

A deposit is `PENDING` until the provider says otherwise, then `SUCCESS` or `FAILED`. Safaricom sometimes never sends its callback, so a sweeper checks pending payments and asks Safaricom what happened. A payment that cannot be matched on its own goes to the finance reconciliation list for a person to approve or reject.

Currency conversion uses the Frankfurter rate, and the rate that was used stays on the deposit so the books can always be checked later.

### Withdrawing

<img src="docs/assets/seq-withdraw.svg" width="100%" alt="Sequence: withdraw to M-Pesa with a name check">

Before any money leaves, the person confirms their password again. The registered name for the M-Pesa number is shown beside the box (B2C Hakikisha), so a mistyped number is caught before it costs anything. The wallet is debited first and credited back if the payment fails.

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
    PENDING --> FAILED : provider refuses or times out
    PENDING --> SUCCESS : finance approves after review
    PENDING --> FAILED : finance rejects after review
```

### Callbacks

| Address | Called by |
|---|---|
| `/payments/stk-callback` | Safaricom, with the result of an STK push |
| `/payments/c2b-validation` and `/payments/c2b-confirmation` | Safaricom, for paybill payments |
| `/payments/mpesa/b2c/result` | Safaricom, with the result of a withdrawal |
| `/payments/stripe/webhook`, `/payments/paypal/webhook` | Stripe and PayPal |

The STK push and paybill callbacks avoid the word `mpesa` in their address, because Safaricom refuses it there. Provider settings are kept encrypted in MongoDB and are changed through `/internal/settings`.

## Getting started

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

## Configuration

Settings are read from environment variables, or from `.env` in the project root. `.env` is git-ignored. Every variable has a safe default, so the service starts with only the keys in the table below.

| Variable | Required | Default | Description |
|---|---|---|---|
| `MONGODB_URI` | yes | `mongodb://localhost:27017/brightforth_wallet_usd?replicaSet=rs0&directConnection=true` | MongoDB connection string. Must be a replica set |
| `JWT_PUBLIC_KEY` | yes |  | RSA public key that verifies tokens. Base64 DER. Same value in all six services |
| `INTERNAL_API_KEY` | yes |  | Key for service to service calls. At least 32 characters. Same value in all six services |
| `AUTH_SERVICE_URL` | no | `http://localhost:9101` | The auth service, asked for emails, names and logged out sessions |
| `SERVER_PORT` | no | `9105` | HTTP port |
| `PUBLIC_URL` | for providers |  | Public HTTPS address of this service. Callback addresses are built from it |
| `FRONTEND_URL` | no | `http://localhost:2000` | The app. Allowed by CORS and used for provider return pages |
| `CORS_ALLOWED_ORIGINS` | production |  | More browser origins, comma separated. Any localhost port is always allowed |
| `CONSOLE_ENABLED` | no | `true` | Serves the test console at `/console`. Set to `false` in production |
| `MPESA_CALLBACK_ALLOWED_IPS` | production |  | Addresses allowed to call the M-Pesa callbacks, comma separated. Safaricom does not sign them, so set this before going live |
| `COMMISSION_INTERNAL_TRANSFER_RATE` | no | `0.01` | Fee on wallet to wallet transfers, as a fraction |
| `COMMISSION_GATEWAY_RATE` | no | `0.03` | Fee on withdrawals through a provider, as a fraction |

The provider variables are listed in [`.env.example`](.env.example), grouped by provider. Each callback address can be set on its own (for example `MPESA_B2C_RESULT_URL`) when it must differ from the one built from `PUBLIC_URL`.

## Providers

| Provider | Deposits | Withdrawals | Needs |
|---|---|---|---|
| M-Pesa | STK push, paybill | B2C, Pochi, B2B (staff) | Daraja keys, shortcode, passkey, initiator and certificate |
| Stripe | Card checkout, saved cards | Connect bank payout | Secret and publishable keys, webhook secrets |
| PayPal | Order and capture | Payout to a PayPal email | Client id and secret, webhook id |
| Flutterwave | Card, bank, mobile money | Bank transfer, mobile money | Client id and secret, encryption key, webhook hash |
| NOWPayments | Crypto invoice | Crypto payout with email code | API key, IPN secret, payout login |

Safaricom refuses a callback address that contains the word `mpesa` for STK push and paybill. This service gives it `/payments/stk-callback`, `/payments/c2b-validation` and `/payments/c2b-confirmation`, so they are accepted.

## API

Every route is listed in [docs/api.md](docs/api.md). A Postman collection is in [`postman/`](postman/). The routes you will use most:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/wallet` | My wallet, opened on first use |
| `POST` | `/api/v1/wallet/deposit` | Start a deposit with any provider |
| `GET` | `/api/v1/deposits/history` | My deposits |
| `POST` | `/api/v1/disbursements` | Request a withdrawal. Needs a fresh password confirmation |
| `GET` | `/api/v1/disbursements/history` | My withdrawals |
| `POST` | `/api/v1/wallet/transfer` | Send money to another wallet by email |
| `GET` | `/api/v1/transactions/history` | Everything that moved on my wallet |
| `GET` | `/api/v1/admin/finance/reports/summary` | Totals (finance) |
| `GET` | `/api/v1/admin/reconciliation/pending` | Payments waiting for a decision (finance) |

`/internal` routes are for other Brightforth services and carry the shared key. The funding service uses `/internal/ledger/contribute`, `settle`, `release` and `refund`, in whole cents.

## Project layout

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

## Testing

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

## Deployment

The `Dockerfile` builds a runnable image. Examples for Fly.io, Render, Railway and Coolify are in [`deploy/`](deploy/). Set `CONSOLE_ENABLED=false`, give the service a real `PUBLIC_URL`, use the production provider environments, and keep `/internal` behind your network.

## Troubleshooting

| Symptom | Fix |
|---|---|
| The service stops at start with `INTERNAL_API_KEY must be at least 32 characters` | Copy the key from the auth service's `.env` |
| `release version 21 not supported` | Run Maven with JDK 21, not a newer default |
| A provider answers 400 on deposit | That provider's keys or callback address are missing. Check `.env` and `PUBLIC_URL` |
| Rates fail | The wallet could not reach Frankfurter. Check the network, or set `EXCHANGE_RATE_BASE_URL` |
| Transactions fail with a transaction error | MongoDB is not a replica set |
| You need to see what a provider sent to a callback | Set `logging.level.com.brightforth.wallet.filter.CallbackRequestLoggingFilter=DEBUG`. The body is logged with secrets, emails and long numbers masked, and cut short. The logs never hold raw provider replies |
