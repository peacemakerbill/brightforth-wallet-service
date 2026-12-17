# Wallet Service: all routes

Generated from the controllers. Request and response bodies are in the Postman collection and the source.

## CallbackController

Called by Safaricom. The secret is part of the path, and a wrong one gets a 404.

| Method | Path |
|---|---|
| `POST` | `/webhooks/c2b/{secret}/validation` |
| `POST` | `/webhooks/c2b/{secret}/confirmation` |
| `POST` | `/webhooks/pull/{secret}` |
| `POST` | `/webhooks/b2c/{secret}/result` |
| `POST` | `/webhooks/b2c/{secret}/timeout` |
| `POST` | `/webhooks/ops/{secret}/result` |
| `POST` | `/webhooks/ops/{secret}/timeout` |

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
| `POST` | `/api/v1/wallet/deposits/stk` |
| `POST` | `/api/v1/wallet/deposits/mpesa` |
| `GET` | `/api/v1/wallet/deposits/{id}` |
| `POST` | `/webhooks/stk/{secret}` |
| `POST` | `/webhooks/mpesa/{secret}` |

## MpesaAdminController

Finance and admin staff.

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/mpesa/status` |
| `POST` | `/api/v1/admin/mpesa/register-c2b` |
| `POST` | `/api/v1/admin/mpesa/simulate-c2b` |
| `POST` | `/api/v1/admin/mpesa/balance` |
| `POST` | `/api/v1/admin/mpesa/transaction-status` |
| `GET` | `/api/v1/admin/mpesa/operations` |
| `GET` | `/api/v1/admin/mpesa/operations/{id}` |
| `GET` | `/api/v1/admin/mpesa/callbacks` |
| `POST` | `/api/v1/admin/mpesa/pull/register` |
| `POST` | `/api/v1/admin/mpesa/pull` |
| `GET` | `/api/v1/admin/c2b/receipts` |
| `POST` | `/api/v1/admin/c2b/receipts/{id}/assign` |
| `POST` | `/api/v1/admin/c2b/receipts/{id}/return` |
| `POST` | `/api/v1/admin/c2b/receipts/{id}/reversal` |

## WalletAdminController

Administrators, except the ledger report, which finance staff can also read.

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/wallets` |
| `GET` | `/api/v1/admin/wallets/{userId}` |
| `POST` | `/api/v1/admin/wallets/{userId}/freeze` |
| `POST` | `/api/v1/admin/wallets/{userId}/unfreeze` |
| `POST` | `/api/v1/admin/wallets/{userId}/adjust` |
| `GET` | `/api/v1/admin/wallets/{userId}/adjustments` |
| `GET` | `/api/v1/admin/ledger/report` |

## WalletController

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet` |
| `GET` | `/api/v1/wallet/history` |
| `POST` | `/api/v1/wallet/dev/topup` |
| `GET` | `/internal/accounts` |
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
| `GET` | `/api/v1/wallet/withdrawals` |
| `GET` | `/api/v1/admin/withdrawals` |
| `POST` | `/api/v1/admin/withdrawals/{id}/paid` |
| `POST` | `/api/v1/admin/withdrawals/{id}/failed` |
