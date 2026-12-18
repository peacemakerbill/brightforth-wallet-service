# API

Generated from the controllers. Every `/api/v1` route expects `Authorization: Bearer <access token>`. Amounts are US dollars as decimals, except the `/internal/ledger` routes and creditor payouts, which use whole cents. Provider callbacks under `/payments` carry no token and check each provider's own signature or secret. `/internal` routes need the shared `X-Internal-Api-Key` and must not be exposed to the internet.

## Adjustment Request Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/admin/wallet/adjustment-requests` |
| `GET` | `/api/v1/admin/wallet/adjustment-requests` |
| `POST` | `/api/v1/admin/wallet/adjustment-requests/{id}/approve` |
| `POST` | `/api/v1/admin/wallet/adjustment-requests/{id}/reject` |
| `GET` | `/api/v1/admin/wallet/alerts` |

## Admin Exchange Rate Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/admin/exchange-rates/fetch` |
| `GET` | `/api/v1/admin/exchange-rates` |

## Admin Finance Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/finance/reports/daily` |
| `GET` | `/api/v1/admin/finance/reports/balance-overview` |
| `GET` | `/api/v1/admin/finance/reports/summary` |
| `GET` | `/api/v1/admin/finance/deposits` |
| `GET` | `/api/v1/admin/finance/disbursements` |
| `GET` | `/api/v1/admin/finance/transfers` |
| `GET` | `/api/v1/admin/finance/payments` |
| `GET` | `/api/v1/admin/finance/ledger` |

## Admin Reconciliation Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/reconciliation/pending` |
| `GET` | `/api/v1/admin/reconciliation/mpesa-operations` |
| `POST` | `/api/v1/admin/reconciliation/deposits/{depositId}/approve` |
| `POST` | `/api/v1/admin/reconciliation/deposits/{depositId}/reject` |
| `POST` | `/api/v1/admin/reconciliation/disbursements/{disbursementId}/approve` |
| `POST` | `/api/v1/admin/reconciliation/disbursements/{disbursementId}/reject` |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/approve-reversal` |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/reject-reversal` |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/close` |

## Admin Wallet Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/wallet/wallets` |
| `GET` | `/api/v1/admin/wallet/wallets/search` |
| `GET` | `/api/v1/admin/wallet/wallets/{userId}` |
| `PUT` | `/api/v1/admin/wallet/wallets/{userId}/freeze` |
| `PUT` | `/api/v1/admin/wallet/wallets/{userId}/unfreeze` |
| `POST` | `/api/v1/admin/wallet/wallets/{userId}/credit` |
| `POST` | `/api/v1/admin/wallet/wallets/{userId}/debit` |
| `GET` | `/api/v1/admin/wallet/adjustments` |
| `GET` | `/api/v1/admin/wallet/transactions` |
| `GET` | `/api/v1/admin/wallet/transactions/{transactionId}` |
| `GET` | `/api/v1/admin/wallet/disbursements/pending` |
| `POST` | `/api/v1/admin/wallet/b2b/pay` |
| `POST` | `/api/v1/admin/wallet/b2b/query-org-info` |
| `POST` | `/api/v1/admin/wallet/mpesa/b2pochi/pay` |
| `POST` | `/api/v1/admin/wallet/mpesa/balance/query` |
| `POST` | `/api/v1/admin/wallet/mpesa/transaction-status/query` |
| `POST` | `/api/v1/admin/wallet/mpesa/reversal` |
| `GET` | `/api/v1/admin/wallet/mpesa/operations/{conversationId}` |
| `POST` | `/api/v1/admin/wallet/mpesa/pull/register` |
| `POST` | `/api/v1/admin/wallet/mpesa/pull/query` |
| `GET` | `/api/v1/admin/wallet/reports/summary` |
| `GET` | `/api/v1/admin/wallet/reports/daily` |
| `GET` | `/api/v1/admin/wallet/reports/balance-overview` |

## Console Controller

| Method | Path |
|---|---|
| `GET` | `/console` |
| `GET` | `/console/{name}` |

## Data Export Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/privacy/export` |

## Deposit Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/deposits/history` |

## Disbursement Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/disbursements` |
| `POST` | `/api/v1/disbursements/b2pochi` |
| `POST` | `/api/v1/disbursements/nowpayments/{disbursementId}/verify` |
| `GET` | `/api/v1/disbursements/history` |

## Health Controller

| Method | Path |
|---|---|
| `GET` | `/health` |

## Internal Accounts Controller

| Method | Path |
|---|---|
| `GET` | `/internal/accounts` |

## Internal Settings Controller

| Method | Path |
|---|---|
| `GET` | `/internal/settings` |
| `PUT` | `/internal/settings/{settingKey:.+}` |
| `DELETE` | `/internal/settings/{settingKey:.+}` |

## Ledger Controller

| Method | Path |
|---|---|
| `POST` | `/internal/ledger/contribute` |
| `POST` | `/internal/ledger/settle` |
| `POST` | `/internal/ledger/release` |
| `POST` | `/internal/ledger/refund` |
| `POST` | `/api/v1/admin/creditor-payouts/{campaignId}` |

## Mpesa C2 B Callback Controller

| Method | Path |
|---|---|
| `POST` | `/payments/c2b-validation` |
| `POST` | `/payments/c2b-confirmation` |

## Mpesa C2 B Controller

| Method | Path |
|---|---|
| `POST` | `/payments/mpesa/c2b/register-urls` |
| `POST` | `/payments/mpesa/c2b/simulate` |

## Payment Bridge Controller

| Method | Path |
|---|---|
| `GET` | `/payments/stripe/config` |

## Payment Callback Controller

| Method | Path |
|---|---|
| `POST` | `/payments/stk-callback` |
| `POST` | `/payments/mpesa/b2c/result` |
| `POST` | `/payments/mpesa/b2c/timeout` |
| `POST` | `/payments/mpesa/b2b/result` |
| `POST` | `/payments/mpesa/b2b/timeout` |
| `POST` | `/payments/mpesa/balance/result` |
| `POST` | `/payments/mpesa/balance/timeout` |
| `POST` | `/payments/mpesa/transactionstatus/result` |
| `POST` | `/payments/mpesa/transactionstatus/timeout` |
| `POST` | `/payments/mpesa/reversal/result` |
| `POST` | `/payments/mpesa/reversal/timeout` |
| `POST` | `/payments/mpesa/b2pochi/result` |
| `POST` | `/payments/mpesa/b2pochi/timeout` |
| `POST` | `/payments/mpesa/pull/callback` |
| `POST` | `/payments/stripe/webhook` |
| `POST` | `/payments/stripe/connect/webhook` |
| `POST` | `/payments/paypal/webhook` |
| `POST` | `/payments/flutterwave/webhook` |
| `POST` | `/payments/nowpayments/webhook` |

## Phone Owner Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/wallet/phone-owner/check` |

## Platform Health Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/finance/provider-stats` |
| `GET` | `/api/v1/admin/finance/ledger-check` |
| `POST` | `/api/v1/admin/finance/ledger-check/run` |

## Provider Balance Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/admin/gateway-balances` |
| `GET` | `/api/v1/admin/gateway-balances/stripe` |
| `GET` | `/api/v1/admin/gateway-balances/paypal` |
| `GET` | `/api/v1/admin/gateway-balances/flutterwave` |
| `GET` | `/api/v1/admin/gateway-balances/nowpayments` |
| `GET` | `/api/v1/admin/gateway-balances/mpesa` |
| `GET` | `/api/v1/admin/gateway-balances/saved` |
| `GET` | `/api/v1/admin/gateway-balances/saved/{provider}` |

## Stripe Card Setup Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/stripe/card-setup/mode` |
| `POST` | `/api/v1/wallet/stripe/card-setup/checkout` |
| `GET` | `/api/v1/wallet/stripe/card-setup/checkout/{sessionId}` |
| `POST` | `/api/v1/wallet/stripe/card-setup/simulate` |

## Statement Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/transactions/search` |
| `GET` | `/api/v1/transactions/{id}` |
| `GET` | `/api/v1/wallet/statement/export` |
| `POST` | `/api/v1/wallet/quote` |

## Payee Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/payees` |
| `POST` | `/api/v1/wallet/payees` |
| `DELETE` | `/api/v1/wallet/payees/{id}` |

## Payment Request Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/wallet/requests` |
| `GET` | `/api/v1/wallet/requests` |
| `GET` | `/api/v1/wallet/requests/public/{code}` (open to anyone with the code) |
| `POST` | `/api/v1/wallet/requests/{code}/pay` |
| `POST` | `/api/v1/wallet/requests/{id}/decline` |
| `POST` | `/api/v1/wallet/requests/{id}/cancel` |

## Scheduled Top-up Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/topups` |
| `POST` | `/api/v1/wallet/topups` |
| `POST` | `/api/v1/wallet/topups/{id}/pause` |
| `POST` | `/api/v1/wallet/topups/{id}/resume` |
| `DELETE` | `/api/v1/wallet/topups/{id}` |

## Limit Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/limits` |
| `POST` | `/api/v1/wallet/limits` |

## Notification Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/notifications` |
| `GET` | `/api/v1/wallet/notifications/unread` |
| `POST` | `/api/v1/wallet/notifications/read-all` |
| `POST` | `/api/v1/wallet/notifications/{id}/read` |

## Transaction Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/transactions/history` |

## Provider Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet/providers` |

## User Reconcile Controller

| Method | Path |
|---|---|
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}` |
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}/cancel` |
| `POST` | `/api/v1/wallet/reconcile/withdrawal/{id}` |

## Wallet Controller

| Method | Path |
|---|---|
| `GET` | `/api/v1/wallet` |
| `GET` | `/api/v1/wallet/balance` |
| `POST` | `/api/v1/wallet/statement` |
| `POST` | `/api/v1/wallet/create` |
| `POST` | `/api/v1/wallet/deposit` |
| `POST` | `/api/v1/wallet/transfer` |
| `GET` | `/api/v1/wallet/transfer/history` |
| `PUT` | `/api/v1/wallet/freeze` |
| `PUT` | `/api/v1/wallet/unfreeze` |
| `PUT` | `/api/v1/wallet/paypal-email` |
| `PUT` | `/api/v1/wallet/paypal/disconnect` |
| `POST` | `/api/v1/wallet/paypal/link` |
| `POST` | `/api/v1/wallet/paypal/link/confirm` |
| `GET` | `/api/v1/wallet/paypal/account` |
| `PUT` | `/api/v1/wallet/preferred-currency` |
| `GET` | `/api/v1/wallet/rates` |
| `PUT` | `/api/v1/wallet/mpesa-phone` |
| `DELETE` | `/api/v1/wallet/mpesa-phone` |
| `DELETE` | `/api/v1/wallet/pochi-phone` |
| `PUT` | `/api/v1/wallet/pochi-phone` |
| `POST` | `/api/v1/wallet/stripe/setup-intent` |
| `POST` | `/api/v1/wallet/stripe/setup-intent/confirm` |
| `GET` | `/api/v1/wallet/stripe/cards` |
| `DELETE` | `/api/v1/wallet/stripe/cards/{paymentMethodId}` |
| `DELETE` | `/api/v1/wallet/stripe/cards` |
| `PUT` | `/api/v1/wallet/stripe/cards/{paymentMethodId}/default` |
| `PUT` | `/api/v1/wallet/stripe/cards/default` |
| `POST` | `/api/v1/wallet/stripe/connect/link` |
| `DELETE` | `/api/v1/wallet/stripe/connect/link` |
| `GET` | `/api/v1/wallet/stripe/connect/account` |
| `POST` | `/api/v1/wallet/stripe/connect/refresh` |
| `POST` | `/api/v1/wallet/deposit/paypal/confirm` |
| `POST` | `/api/v1/wallet/deposit/stripe/confirm` |
| `POST` | `/api/v1/wallet/deposit/flutterwave/confirm` |
| `POST` | `/api/v1/wallet/flutterwave/link` |
| `POST` | `/api/v1/wallet/flutterwave/link/confirm` |
| `DELETE` | `/api/v1/wallet/flutterwave/link` |
| `GET` | `/api/v1/wallet/flutterwave/account` |
