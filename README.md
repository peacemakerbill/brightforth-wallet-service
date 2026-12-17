<a id="top"></a>
<p align="center">
  <img src="docs/assets/banner.svg" width="100%" alt="Brightforth Wallet Service"/>
</p>

<div align="center">

![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white) ![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F?style=for-the-badge&logo=springboot&logoColor=white) ![MongoDB 8](https://img.shields.io/badge/MongoDB-8-47A248?style=for-the-badge&logo=mongodb&logoColor=white) ![Docker ready](https://img.shields.io/badge/Docker-ready-2496ED?style=for-the-badge&logo=docker&logoColor=white)

![Port 9105](https://img.shields.io/badge/Port-9105-FF5A36?style=flat-square) ![Console built in](https://img.shields.io/badge/Console-built_in-101014?style=flat-square) ![Postman collection](https://img.shields.io/badge/Postman-collection-FF6C37?style=flat-square&logo=postman&logoColor=white) ![Auth JWT](https://img.shields.io/badge/Auth-JWT-2A2A33?style=flat-square&logo=jsonwebtokens&logoColor=white)

[Quick start](#quick-start)  ·  [Console](#console)  ·  [API reference](#api-reference)  ·  [Configuration](#configuration)  ·  [Deployment](#deployment)

</div>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## Project structure

The code follows MVC, under `src/main/java/com/brightforth/wallet/`:

| Package | What goes in it |
|---|---|
| `controllers` | HTTP endpoints. They read the request, call a service or model and return the response |
| `services` | Business logic |
| `models` | Data stored in MongoDB |
| `clients` | Calls to other services and providers |
| `config` | Spring configuration |
| `security` | Authentication, tokens and access checks |

## <img src="docs/assets/icons/target.svg" width="30" height="30" align="top" alt=""/> At a glance

The only service allowed to change a balance. Every movement is a balanced journal entry with a unique key, written inside a MongoDB transaction.

|  |  |
|---|---|
| **Port** | `9105` |
| **Console** | `http://localhost:9105/console` |
| **Health** | `http://localhost:9105/health` |
| **Database** | MongoDB, database `brightforth_wallet` |
| **Stack** | Java 21, Spring Boot 4.2, Spring Security, jjwt 0.12.6 |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/bolt.svg" width="30" height="30" align="top" alt=""/> Features

| Feature | Details |
|---|---|
| **Double entry ledger** | Every posting sums to zero and is applied atomically |
| **Idempotent postings** | Posting the same key twice moves the money once |
| **No overdrafts** | A debit only succeeds if the account holds enough |
| **M-Pesa deposits** | Daraja STK Push, confirmed with the STK query API |
| **Withdrawals** | Funds are held on request, then an admin records the M-Pesa receipt or returns them |
| **Escrow accounts** | Contribute, release and refund endpoints for the funding service |
| **Test money** | A dev-only top up, off unless explicitly enabled |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/route.svg" width="30" height="30" align="top" alt=""/> How it works

<img src="docs/assets/flow.svg" width="100%" alt="How an M-Pesa deposit is credited"/>

```mermaid
sequenceDiagram
    participant U as User
    participant W as Wallet service
    participant S as Safaricom Daraja
    participant L as Ledger
    U->>W: POST /api/v1/wallet/deposits/mpesa
    W->>S: STK Push
    S-->>U: PIN prompt
    S->>W: callback
    W->>S: STK query
    S-->>W: ResultCode 0
    W->>L: external:mpesa-in to user wallet, keyed by CheckoutRequestID
```

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/layers.svg" width="30" height="30" align="top" alt=""/> Architecture

This service is the highlighted node.

<img src="docs/assets/platform.svg" width="100%" alt="The Brightforth platform with the Wallet Service highlighted"/>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/rocket.svg" width="30" height="30" align="top" alt=""/> Quick start

**You need:** Java 21, MongoDB on your machine running as a replica set on port 27017, and the [brightforth](https://github.com/peacemakerbill/brightforth) repository cloned next to this one. LiveKit for calls runs in Docker from that repository.

```bash
# 1. Clone
git clone git@github.com:peacemakerbill/brightforth-wallet-service.git
cd brightforth-wallet-service

# 2. Make sure MongoDB is running
sudo systemctl start mongod

# 3. Create your .env and fill it in
cp .env.example .env

# 4. Run
./mvnw spring-boot:run
```

To start all six services together instead:

```bash
cd ../brightforth && ./dev.sh start && ./dev.sh status
```

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/monitor.svg" width="30" height="30" align="top" alt=""/> Console

Every Brightforth service ships with its own browser console. Start the service and open **http://localhost:9105/console**. It does what the app does for this service, and shows each API request and response as it happens.

<img src="docs/assets/console.png" width="100%" alt="The Wallet Service console, shown with sample data"/>

<p align="center"><sub>The wallet console, shown with sample data.</sub></p>

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/sliders.svg" width="30" height="30" align="top" alt=""/> Configuration

Values are read from the environment or from a `.env` file in the project root. `.env` is git-ignored.

| Variable | Purpose |
|---|---|
| `SERVER_PORT` | HTTP port of the service |
| `MONGODB_URI` | MongoDB connection string. Must point at a replica set |
| `JWT_PUBLIC_KEY` | RSA public key that verifies tokens (Base64 DER). Identical in all six services |
| `INTERNAL_API_KEY` | Key for service to service calls, 32+ characters. Identical in all six services |
| `ALLOWED_ORIGINS` | Browser origins allowed by CORS, comma separated |
| `WALLET_DEV_TOPUP` | `true` enables fake test money. Keep `false` in production |
| `MPESA_BASE_URL` | Daraja host. Sandbox or production |
| `MPESA_CONSUMER_KEY` | Daraja app consumer key |
| `MPESA_CONSUMER_SECRET` | Daraja app consumer secret |
| `MPESA_SHORTCODE` | Paybill shortcode for STK Push |
| `MPESA_PASSKEY` | Lipa na M-Pesa Online passkey |
| `MPESA_CALLBACK_URL` | Public HTTPS URL ending in `/webhooks/mpesa/<MPESA_CALLBACK_SECRET>` |
| `MPESA_CALLBACK_SECRET` | Unguessable path segment protecting the callback, 16+ characters |
| `CONSOLE_ENABLED` | Serves the browser console at `/console`. Defaults to `true`, set `false` in production |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/route.svg" width="30" height="30" align="top" alt=""/> API reference

| Method | Path | What it does | Access |
|---|---|---|---|
| `GET` | `/health` | Health check | Public |
| `GET` | `/api/v1/wallet` | Balance | Signed in |
| `GET` | `/api/v1/wallet/history` | History | Signed in |
| `POST` | `/api/v1/wallet/dev/topup` | Dev top up | Signed in |
| `POST` | `/api/v1/wallet/deposits/mpesa` | M-Pesa STK deposit | Signed in |
| `GET` | `/api/v1/wallet/deposits/{depositId}` | Check deposit | Signed in |
| `POST` | `/api/v1/wallet/withdrawals` | Request withdrawal | Signed in |
| `GET` | `/api/v1/admin/withdrawals` | open withdrawals | Admin |
| `POST` | `/api/v1/admin/withdrawals/{withdrawalId}/paid` | mark paid | Admin |
| `POST` | `/api/v1/admin/withdrawals/{withdrawalId}/failed` | mark failed | Admin |
| `POST` | `/api/v1/admin/creditor-payouts/{campaignId}` | creditor payout | Admin |
| `POST` | `/internal/ledger/contribute` | ledger contribute | Internal key |
| `POST` | `/internal/ledger/release` | ledger release | Internal key |
| `POST` | `/internal/ledger/refund` | ledger refund | Internal key |
| `POST` | `/webhooks/mpesa/{mpesaCallbackSecret}` | M-Pesa callback | Callback secret |

Example:

```bash
curl -X POST "http://localhost:9105/api/v1/wallet/dev/topup" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"amount": 10000000, "key": "{{$guid}}"}'
```

Errors come back as JSON with a readable message:

```json
{ "message": "What went wrong" }
```

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/flask.svg" width="30" height="30" align="top" alt=""/> Testing with Postman

1. Import `postman/Brightforth-Wallet.postman_collection.json`
2. Set the `email` and `password` collection variables
3. Run **Login (run this first)**. The token is stored for every other request
4. Admin requests need you to log in with an admin account

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/database.svg" width="30" height="30" align="top" alt=""/> Data model

| Collection | Contents |
|---|---|
| `accounts` | Balance per account: `user:<id>`, `escrow:<campaignId>`, `creditor:<campaignId>`, `external:*` |
| `journal` | Immutable postings, keyed by idempotency key |
| `deposits` | STK checkout id, user, amount, status |
| `withdrawals` | User, phone, amount, status, receipt |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/shield.svg" width="30" height="30" align="top" alt=""/> Security

- A forged callback cannot credit a wallet. Money is credited only after Safaricom confirms it on an STK query.
- `/internal/ledger/**` requires the internal API key.
- A withdrawal cannot be marked both paid and failed: the outcome is claimed atomically.
- All amounts are integer KES cents, except `shillings` on the STK request.

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/cloud.svg" width="30" height="30" align="top" alt=""/> Deployment

A `Dockerfile` is in the root and platform configs are in [`deploy/`](deploy/README.md) for Render, Fly.io, Railway and Coolify. They are starting points and have not been run against those platforms yet.

```bash
docker build -t brightforth-wallet-service .
docker run --rm -p 9105:9105 --env-file .env --network host brightforth-wallet-service
```

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/folder.svg" width="30" height="30" align="top" alt=""/> Project structure

```text
brightforth-wallet-service
├── src/main/java/com/brightforth/wallet
│   ├── config/          security, JWT filter, errors, console endpoint
│   └── ...              controllers, documents and domain logic
├── src/main/resources
│   └── application.yml
├── console/             browser console (HTML, CSS, JS)
├── postman/             Postman collection
├── deploy/              Render, Fly.io, Railway, Coolify
├── docs/assets/         images used by this README
├── Dockerfile
├── .env.example
└── pom.xml
```

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/bug.svg" width="30" height="30" align="top" alt=""/> Troubleshooting

| Symptom | What to check |
|---|---|
| Service exits on startup | `.env` exists and `JWT_PUBLIC_KEY` and `INTERNAL_API_KEY` are filled in. Read the last lines of the log |
| Cannot connect to MongoDB | `systemctl status mongod` shows it running, and `mongosh --eval "rs.status().ok"` prints `1` |
| 401 on every request | The token expired (15 minutes, clients refresh it), or `JWT_PUBLIC_KEY` differs from the auth service |
| CORS error in the browser | Your frontend origin is listed in `ALLOWED_ORIGINS` |
| Port already in use | Find the process with `lsof -i :9105`, or set `SERVER_PORT` |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/map.svg" width="30" height="30" align="top" alt=""/> Roadmap

Brightforth is an early version. Not built yet in this service:

- [ ] Automated B2C payouts
- [ ] Cards, PayPal and crypto
- [ ] Multi-currency balances
- [ ] Scheduled reconciliation

<img src="docs/assets/divider.svg" width="100%" alt=""/>

## <img src="docs/assets/icons/link.svg" width="30" height="30" align="top" alt=""/> The Brightforth family

| Repository | What lives there |
|---|---|
| [brightforth](https://github.com/peacemakerbill/brightforth) | Docs, Docker Compose and the dev script |
| [brightforth-auth-service](https://github.com/peacemakerbill/brightforth-auth-service) | Accounts, profiles, KYC |
| [brightforth-social-service](https://github.com/peacemakerbill/brightforth-social-service) | Feed, follows, reviews |
| [brightforth-messenger-service](https://github.com/peacemakerbill/brightforth-messenger-service) | Chat, calls, meetings |
| [brightforth-funding-service](https://github.com/peacemakerbill/brightforth-funding-service) | Campaigns, escrow, milestones |
| **brightforth-wallet-service** (you are here) | Ledger, M-Pesa, withdrawals |
| [brightforth-ai-service](https://github.com/peacemakerbill/brightforth-ai-service) | Coach, translation, scam check |
| [brightforth-flutter-frontend](https://github.com/peacemakerbill/brightforth-flutter-frontend) | The Flutter app |


<img src="docs/assets/divider.svg" width="100%" alt=""/>

<div align="center">

**Brightforth**: your future doesn't have to look like your past.

Built in Nairobi by [Bill Graham Peacemaker](https://github.com/peacemakerbill)

[Back to top](#top)

</div>
