<img src="docs/assets/banner.svg" width="100%" alt="Brightforth Wallet Service">

# Brightforth Wallet Service

[![CI](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml/badge.svg)](https://github.com/peacemakerbill/brightforth-wallet-service/actions/workflows/ci.yml)

Every movement of money on Brightforth goes through this service as a double-entry ledger transaction. It takes deposits through M-Pesa, either an STK push or a payment to the paybill with the customer's phone number as the account number. It holds campaign funds, and pays withdrawals out automatically through M-Pesa B2C or leaves them for a finance user to pay by hand.

Java 21, Spring Boot 4.2, MongoDB. Runs on port `9105`.

## Contents

- [What it does](#what-it-does)
- [Getting started](#getting-started)
- [Configuration](#configuration)
- [API](#api)
- [Project layout](#project-layout)
- [Testing](#testing)
- [Deployment](#deployment)
- [Troubleshooting](#troubleshooting)

## What it does

<img src="docs/assets/flow.svg" width="100%" alt="How the Wallet Service works">

- Balances in KES, stored as integer cents
- STK push deposits. A callback is treated as a hint and the result is confirmed with Safaricom before anything is credited
- Paybill deposits. The account number is the owner's phone number. Every payment is written down before anything else happens, held in a suspense account, and then moved to the wallet. A payment that matches no wallet stays in suspense for staff to assign or return
- Name check for paybill payments through the [C2B Hakikisha service](https://github.com/peacemakerbill/brightforth-c2b-hakikisha-service), which shows Safaricom the owner's name before the customer pays
- B2C Hakikisha is part of this service: with `MPESA_NAME_CHECK` on, a withdrawal first asks Safaricom whose name the phone number is registered to, and refuses it when that name does not fit the wallet owner. There is no B2B Hakikisha because the wallet pays out to phone numbers only
- Withdrawals hold the money the moment they are requested. They need a fresh password confirmation and are paid out by Safaricom (B2C) or by a finance user
- A payout whose result is unknown is never failed automatically. It waits as `UNCONFIRMED` until a person has looked at M-Pesa
- Finance tools: register the paybill addresses, ask for the account balance or the state of a payment, reverse a payment, and recover payments from a pull report
- Admin tools: freeze a wallet, correct a balance with a reason on record, and a ledger report that proves the books add up to zero
- Idempotent ledger operations, safe to retry, and a sweeper that finishes whatever a crash left half done
- Internal endpoints for contribution, release and refund, used by the funding service

## Getting started

To run the whole platform at once, start with the [root repository](https://github.com/peacemakerbill/brightforth). The steps below run this service by itself.

### 1. Install the requirements

- JDK 21 (`java -version` should say 21)
- MongoDB 7 or 8, as a replica set
- Git

Maven is not needed. The wrapper (`./mvnw`) downloads it.

### 2. Start MongoDB

Brightforth needs MongoDB running as a replica set (a single node is fine). If you do not have one, Docker is the quickest way:

```bash
docker run -d --name brightforth-mongo -p 27017:27017 -v brightforth-mongo:/data/db mongo:8 --replSet rs0
sleep 5
docker exec brightforth-mongo mongosh --quiet --eval 'rs.initiate()'
```

If you already run `mongod` yourself, add `replication: { replSetName: rs0 }` to `/etc/mongod.conf`, restart it and run `mongosh --eval 'rs.initiate()'` once.

### 3. Create the keys

```bash
git clone https://github.com/peacemakerbill/brightforth-wallet-service.git
cd brightforth-wallet-service
cp .env.example .env
```

Copy `JWT_PUBLIC_KEY` and `INTERNAL_API_KEY` from the auth service's `.env`. They must be identical. If you have not created them yet, the commands are in the [auth service setup](https://github.com/peacemakerbill/brightforth-auth-service#3-create-the-keys).

### 4. Point it at your database

In `.env`, set `JWT_PUBLIC_KEY` and `INTERNAL_API_KEY` as above. `MONGODB_URI` already points at the MongoDB from step 2:

```
MONGODB_URI=mongodb://localhost:27017/brightforth_wallet?replicaSet=rs0&directConnection=true
```

For local work, set `WALLET_DEV_TOPUP=true` and you can fund a wallet without M-Pesa.

To test real payments against the Daraja sandbox:

1. Create an app on the Daraja Developer Portal and copy its consumer key, consumer secret and passkey into `.env`.
2. Expose port 9105 over HTTPS (ngrok or Cloudflare Tunnel both work).
3. Set `MPESA_CALLBACK_SECRET` to the output of `openssl rand -hex 24`, and `MPESA_PUBLIC_URL` to the HTTPS address of the tunnel, with no path.
4. Restart the service. An STK push can now be started from the console.
5. To try paybill payments, sign in as an administrator, call `POST /api/v1/admin/mpesa/register-c2b`, then `POST /api/v1/admin/mpesa/simulate-c2b` with a phone number that belongs to a wallet. Open that wallet first, because a wallet receives paybill payments once its owner has opened it.

Safaricom refuses any callback address that contains the word `mpesa`. The addresses this service gives it are `/webhooks/stk/...`, `/webhooks/c2b/...`, `/webhooks/b2c/...` and `/webhooks/ops/...`, so they are accepted.

To pay withdrawals automatically, also set `MPESA_INITIATOR_NAME`, `MPESA_INITIATOR_PASSWORD` and `MPESA_CERTIFICATE`, then `MPESA_B2C_ENABLED=true`. Keep it `false` until the sandbox payout works end to end.

### 5. Run it

```bash
./mvnw spring-boot:run
```

On Windows use `mvnw.cmd spring-boot:run`. Check that it is up:

```bash
curl http://localhost:9105/health
```

Then open **http://localhost:9105/console** to try the API from the browser.

## Configuration

Settings are read from environment variables, or from `.env` in the project root. `.env` is git-ignored.

| Variable | Required | Default | Description |
|---|---|---|---|
| `MONGODB_URI` | yes | `mongodb://localhost:27017/brightforth_wallet?replicaSet=rs0&directConnection=true` | MongoDB connection string. Must be a replica set |
| `JWT_PUBLIC_KEY` | yes |  | RSA public key that verifies tokens. Base64 DER. Same value in all six services |
| `INTERNAL_API_KEY` | yes |  | Key for service-to-service calls. At least 32 characters. Same value in all six services |
| `SERVER_PORT` | no | `9105` | HTTP port |
| `ALLOWED_ORIGINS` | production | `http://localhost:*,http://127.0.0.1:*` | Origins allowed by CORS, comma separated |
| `CONSOLE_ENABLED` | no | `true` | Serves the test console at `/console`. **Set to `false` in production** |
| `AUTH_SERVICE_URL` | production | `http://localhost:9101` | Base URL of the auth service, polled for logged-out sessions |
| `WALLET_DEV_TOPUP` | no | `false` | Enables fake top-ups for local testing. **Never `true` in production** |
| `MPESA_BASE_URL` | no | `https://sandbox.safaricom.co.ke` | `https://api.safaricom.co.ke` in production |
| `MPESA_CONSUMER_KEY` | for M-Pesa |  | From the Daraja Developer Portal |
| `MPESA_CONSUMER_SECRET` | for M-Pesa |  | From the Daraja Developer Portal |
| `MPESA_SHORTCODE` | for M-Pesa | `174379` | The shortcode for STK push. The default is the sandbox shortcode |
| `MPESA_PASSKEY` | for STK push |  | Lipa na M-Pesa Online passkey |
| `MPESA_CALLBACK_SECRET` | for M-Pesa |  | Random text, 16 characters or more. It is part of every address Safaricom calls |
| `MPESA_PUBLIC_URL` | for M-Pesa |  | Public HTTPS address of this service, with no path. The callback addresses are built from it |
| `MPESA_CALLBACK_URL` | no |  | Full STK address, `<public address>/webhooks/stk/<MPESA_CALLBACK_SECRET>`. Built for you when `MPESA_PUBLIC_URL` is set |
| `MPESA_PAYBILL` | no | `MPESA_SHORTCODE` | The paybill customers pay by hand |
| `MPESA_C2B_RESPONSE_TYPE` | no | `Completed` | What Safaricom does with a paybill payment when we cannot be reached. `Cancelled` refuses it |
| `MPESA_INITIATOR_NAME` | for payouts |  | The API operator user from the M-PESA Organization Portal |
| `MPESA_INITIATOR_PASSWORD` | for payouts |  | That user's password |
| `MPESA_CERTIFICATE` | for payouts |  | Path to Safaricom's `.cer` file for your environment, or the certificate text. Sandbox and production use different files |
| `MPESA_B2C_ENABLED` | no | `false` | `true` pays withdrawals automatically. `false` keeps them manual |
| `MPESA_B2C_MIN`, `MPESA_B2C_MAX` | no | `10`, `150000` | Withdrawal limits in shillings while payouts are automatic |
| `MPESA_NAME_CHECK` | no | `false` | Checks that the name on the M-Pesa number fits the account name before a withdrawal |
| `MPESA_NAME_CHECKS_PER_HOUR` | no | `10` | Name checks one person can trigger in an hour |
| `MPESA_PULL_NOMINATED_NUMBER` | for pull reports |  | The phone that registered the paybill |
| `MPESA_CALLBACK_ALLOWED_IPS` | no |  | Comma separated addresses allowed to call the callbacks. Empty allows any caller with the right secret |
| `MPESA_TRUST_PROXY` | no | `false` | `true` when a trusted proxy sets `X-Forwarded-For` |
| `WALLET_ADJUSTMENT_MAX` | no | `100000` | Largest balance correction in shillings |

## API

All `/api/v1` endpoints expect `Authorization: Bearer <access token>` unless they are part of signing in. `/internal` endpoints are for other Brightforth services and must not be exposed to the internet.

The endpoints you will use most:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/wallet` | My balance, paybill number and account number |
| `GET` | `/api/v1/wallet/history` | My transactions |
| `POST` | `/api/v1/wallet/deposits/stk` | Start an STK push. The phone is optional and defaults to the one on the profile |
| `GET` | `/api/v1/wallet/deposits/{id}` | Check a deposit |
| `POST` | `/api/v1/wallet/withdrawals` | Request a withdrawal |
| `GET` | `/api/v1/wallet/withdrawals` | My withdrawals |
| `POST` | `/api/v1/admin/withdrawals/{id}/paid` | Record a completed payout (finance) |
| `POST` | `/api/v1/admin/mpesa/register-c2b` | Register the paybill addresses with Safaricom (finance) |
| `GET` | `/api/v1/admin/c2b/receipts?status=IN_SUSPENSE` | Paybill payments that matched no wallet (finance) |
| `POST` | `/api/v1/admin/wallets/{userId}/freeze` | Freeze a wallet (admin) |
| `GET` | `/api/v1/admin/ledger/report` | Do the books add up (finance) |

The old path `/api/v1/wallet/deposits/mpesa` still works, so apps built earlier keep running.

Every route is listed in [docs/api.md](docs/api.md). A Postman collection is in [`postman/`](postman/).

## Project layout

```text
src/main/java/com/brightforth/wallet/
├── controllers/     HTTP endpoints
├── services/        business logic
├── models/          MongoDB documents, with enums in models/enums/
├── repositories/    database access
├── dto/             request and response types
├── clients/         calls to other services
├── config/          Spring configuration
├── security/        token checks and access rules
├── exceptions/      error types and handlers
├── events/          application events
└── utils/           stateless helpers
```

A package appears only when the service has something to put in it.

- MongoDB must be a replica set. The ledger uses multi-document transactions.
- Payouts are manual until `MPESA_B2C_ENABLED=true`: a finance user sends the money and records the M-Pesa receipt.

## Testing

```bash
./mvnw verify
```

This is the same command CI runs on every push and pull request. It runs the unit tests for phone numbers, amounts and the name matcher, and checks that the service compiles and packages.

## Deployment

### Docker

```bash
docker build -t brightforth-wallet-service .
cp deploy/env/production.env.example production.env   # fill this in, do not commit it
docker run -d --name brightforth-wallet-service --restart unless-stopped \
  --env-file production.env -p 127.0.0.1:9105:9105 brightforth-wallet-service
```

The port is bound to `127.0.0.1` on purpose. Put a reverse proxy with TLS in front of it. The [root repository](https://github.com/peacemakerbill/brightforth#deploying-to-a-server) has a complete walkthrough for running all services on one server.

### Hosting platforms

Starting configurations are included. They have not all been exercised against the live platforms, so read them before you rely on them.

| Platform | File | Command or step |
|---|---|---|
| Render | [`deploy/render.yaml`](deploy/render.yaml) | New Blueprint, with blueprint path `deploy/render.yaml` |
| Fly.io | [`deploy/fly.toml`](deploy/fly.toml) | `fly deploy -c deploy/fly.toml` |
| Railway | [`deploy/railway.json`](deploy/railway.json) | Set the config file path to `deploy/railway.json` |
| Coolify or a VPS | [`deploy/docker-compose.coolify.yml`](deploy/docker-compose.coolify.yml) | Fill in `deploy/env/production.env`, then `docker compose -f deploy/docker-compose.coolify.yml up -d --build` |

### Before going live

- [ ] New keys and secrets, none reused from development
- [ ] `ALLOWED_ORIGINS` set to your real frontend address
- [ ] `CONSOLE_ENABLED=false`
- [ ] `/internal/**` blocked at the proxy
- [ ] MongoDB has authentication enabled and is backed up
- [ ] `WALLET_DEV_TOPUP=false`

## Troubleshooting

| Problem | What to check |
|---|---|
| Errors mentioning transactions or sessions | MongoDB is running standalone. Start it as a replica set |
| Deposit stays `PENDING` | Safaricom has not reported a final result yet. `GET /api/v1/wallet/deposits/{id}` asks again, and the service asks on its own for 24 hours |
| Registering the paybill addresses says `400.002.02` | Safaricom refuses any address that contains the word `mpesa`. These addresses never do, so check that `MPESA_PUBLIC_URL` is right |
| Registering says the addresses already exist | Safaricom allows one registration per paybill. On production, ask Safaricom to delete the old ones first |
| A customer paid the paybill and the money is not in the wallet | `GET /api/v1/admin/c2b/receipts?status=IN_SUSPENSE`. The reason is on the payment, usually that the account number matched no wallet |
| A payment never reached the wallet and is not in the list | `POST /api/v1/admin/mpesa/pull` for the period. Payments Safaricom never confirmed are recovered from its report |
| A withdrawal is `UNCONFIRMED` | Safaricom may or may not have paid it. Check the M-PESA Organization Portal, then mark it paid or failed |
| `428` on a withdrawal | The request needs a fresh password confirmation token in `X-Confirm-Token` |
| `401` on every request | The token has expired, or `JWT_PUBLIC_KEY` does not match the key pair the auth service signs with |
| CORS error in the browser | Add the frontend origin to `ALLOWED_ORIGINS` and restart |
| Port 9105 already in use | Find the process with `lsof -i :9105`, or set `SERVER_PORT` |

## Other repositories

| Repository | Contents |
|---|---|
| [brightforth](https://github.com/peacemakerbill/brightforth) | Start here: architecture, local setup, production deployment |
| [brightforth-auth-service](https://github.com/peacemakerbill/brightforth-auth-service) | Accounts, sign-in, 2FA, passkeys, KYC, roles |
| [brightforth-social-service](https://github.com/peacemakerbill/brightforth-social-service) | Profiles, feed, follows, reviews, reports |
| [brightforth-messenger-service](https://github.com/peacemakerbill/brightforth-messenger-service) | Chats, groups, statuses, files, voice and video calls |
| [brightforth-funding-service](https://github.com/peacemakerbill/brightforth-funding-service) | Campaigns, contributions, milestone releases, refunds |
| **brightforth-wallet-service** (this repository) | Double-entry ledger, M-Pesa deposits and payouts, paybill, withdrawals |
| [brightforth-c2b-hakikisha-service](https://github.com/peacemakerbill/brightforth-c2b-hakikisha-service) | Name lookup that Safaricom calls before a customer pays the paybill |
| [brightforth-ai-service](https://github.com/peacemakerbill/brightforth-ai-service) | Campaign coach, translation, scam screening |
| [brightforth-flutter-frontend](https://github.com/peacemakerbill/brightforth-flutter-frontend) | The app, for web, Android, iOS and desktop |

---

Built in Nairobi by [Bill Graham Peacemaker](https://github.com/peacemakerbill).
