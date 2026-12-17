# Wallet Service: all routes

Generated from the controllers. Request and response bodies are in the Postman collection and the source.

## ConsoleController

| Method | Path |
|---|---|
| `GET` | `/console` |
| `GET` | `/console/` |
| `GET` | `/console/{name}` |

## DataExportController

| Method | Path |
|---|---|
| `GET` | `/api/v1/privacy/export` |

## DepositController

| Method | Path |
|---|---|
| `POST` | `/api/v1/wallet/deposits/mpesa` |
| `GET` | `/api/v1/wallet/deposits/{id}` |
| `POST` | `/webhooks/mpesa/{secret}` |

## WalletController

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet` |
| `GET` | `/api/v1/wallet/history` |
| `POST` | `/api/v1/wallet/dev/topup` |
| `POST` | `/internal/ledger/contribute` |
| `POST` | `/internal/ledger/settle` |
| `POST` | `/internal/ledger/release` |
| `POST` | `/internal/ledger/refund` |
| `POST` | `/api/v1/admin/creditor-payouts/{campaignId}` |

## WebConfig

| Method | Path |
|---|---|
| `GET` | `/health` |

## WithdrawalController

| Method | Path |
|---|---|
| `POST` | `/api/v1/wallet/withdrawals` |
| `GET` | `/api/v1/admin/withdrawals` |
| `POST` | `/api/v1/admin/withdrawals/{id}/paid` |
| `POST` | `/api/v1/admin/withdrawals/{id}/failed` |
