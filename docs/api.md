# Wallet Service: all routes

180 routes, read from the controllers of this service. The same list is in the Postman collection in [`postman/`](../postman/) and, with a request form for each route, in the **All endpoints** tab of the console at `http://localhost:9105/console`.

How to read the tables:

- **Access** says who may call the route. *Public* needs no sign-in. *Signed in* needs a bearer token from the auth service. A role name (for example `ADMIN` or `MODERATOR`) needs a token that carries it. *Internal* is for other Brightforth services and needs the `X-Internal-Api-Key` header.
- **Body** lists the top-level fields of a JSON request. Routes that take a file use `multipart/form-data` and say so.
- A path part in braces, such as `{userId}`, is replaced by an id. A query parameter shows its default in brackets, and optional ones say so.

## Contents

- [Admin creditor payouts](#admin-creditor-payouts) (1)
- [Admin exchange rates](#admin-exchange-rates) (2)
- [Admin finance](#admin-finance) (11)
- [Admin finance settings](#admin-finance-settings) (3)
- [Admin gateway balances](#admin-gateway-balances) (8)
- [Admin reconciliation](#admin-reconciliation) (13)
- [Admin wallet](#admin-wallet) (28)
- [Balance](#balance) (1)
- [Create](#create) (1)
- [Deposit](#deposit) (4)
- [Deposits](#deposits) (1)
- [Disbursements](#disbursements) (5)
- [Flutterwave](#flutterwave) (4)
- [Freeze](#freeze) (1)
- [Health](#health) (1)
- [Internal (service to service)](#internal-service-to-service) (8)
- [Limits](#limits) (2)
- [Mpesa phone](#mpesa-phone) (2)
- [Notifications](#notifications) (4)
- [Org owner](#org-owner) (1)
- [Payees](#payees) (3)
- [Payment callbacks](#payment-callbacks) (24)
- [Paypal](#paypal) (4)
- [Paypal email](#paypal-email) (1)
- [People](#people) (1)
- [Phone owner](#phone-owner) (1)
- [Pochi phone](#pochi-phone) (2)
- [Preferred currency](#preferred-currency) (1)
- [Privacy](#privacy) (1)
- [Providers](#providers) (1)
- [Quote](#quote) (1)
- [Rates](#rates) (1)
- [Reconcile](#reconcile) (3)
- [Requests](#requests) (6)
- [Statement](#statement) (2)
- [Stripe](#stripe) (15)
- [Topups](#topups) (5)
- [Transactions](#transactions) (3)
- [Transfer](#transfer) (2)
- [Unfreeze](#unfreeze) (1)
- [Wallet](#wallet) (1)

## Admin creditor payouts

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/admin/creditor-payouts/{campaignId}` | ADMIN or FINANCE | Creditor paid. | `reference`, `amount` |

## Admin exchange rates

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/exchange-rates` | ADMIN or FINANCE | Get all rates. |  |
| `POST` | `/api/v1/admin/exchange-rates/fetch` | ADMIN or FINANCE | Fetches EVERY available rate for the given base currency directly from Frankfurter in one call and saves all of them - the array comes from Frankfurter itself, no manual entry possible anymore. Query `base`. |  |

## Admin finance

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/finance/deposits` | ADMIN or FINANCE | userId/status/provider/fromDate/toDate all optional - omitting all of them returns the same full, unfiltered result as before this filtering was added. Query `userId` (optional). Query `status` (optional). Query `provider` (optional). |  |
| `GET` | `/api/v1/admin/finance/disbursements` | ADMIN or FINANCE | userId/status/provider/fromDate/toDate all optional - omitting all of them returns the same full, unfiltered result as before this filtering was added. Query `userId` (optional). Query `status` (optional). Query `provider` (optional). |  |
| `GET` | `/api/v1/admin/finance/ledger` | ADMIN or FINANCE | The company profit/loss ledger - every commission entry recorded from transfers and gateway disbursements since this system existed, previously visible only via direct MongoDB query. Query `userId` (optional). Query `type` (optional). |  |
| `GET` | `/api/v1/admin/finance/ledger-check` | ADMIN or FINANCE | The result of the last check, or no data when none has run since the service started. |  |
| `POST` | `/api/v1/admin/finance/ledger-check/run` | ADMIN or FINANCE | Runs the check now. |  |
| `GET` | `/api/v1/admin/finance/payments` | ADMIN or FINANCE | Get all payments. |  |
| `GET` | `/api/v1/admin/finance/provider-stats` | ADMIN or FINANCE | The last 7 days by default. Query `days` [7] (optional). |  |
| `GET` | `/api/v1/admin/finance/reports/balance-overview` | ADMIN or FINANCE | Detailed platform balance snapshot - total/active/frozen balances, provider-linkage adoption counts, all-time commission revenue, and the top N wallets by balance. Query `topN` [10] (optional). |  |
| `GET` | `/api/v1/admin/finance/reports/daily` | ADMIN or FINANCE | Comprehensive daily financial report - built fresh against every entity from tonight's work (Deposit/Disbursement/Transfer/Payment/ CompanyLedgerEntry), not an extension of AdminWalletController's existing getDailyReport, whose real. |  |
| `GET` | `/api/v1/admin/finance/reports/summary` | ADMIN or FINANCE | All-time platform summary - total volume ever processed across every entity, status breakdowns, provider breakdowns, and all-time commission revenue. |  |
| `GET` | `/api/v1/admin/finance/transfers` | ADMIN or FINANCE | Get all transfers. |  |

## Admin finance settings

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/finance/settings` | ADMIN or FINANCE | Every setting of the wallet with its value, where the value comes from and whether a change needs a restart. A key or a password shows only whether it is set. |  |
| `PUT` | `/api/v1/admin/finance/settings/{settingKey}` | ADMIN or FINANCE | Changes one setting. Only an administrator can change a key or a password. | `value` |
| `DELETE` | `/api/v1/admin/finance/settings/{settingKey}` | ADMIN or FINANCE | Goes back to the value in the `.env` file. Only an administrator can do this for a key or a password. |  |

## Admin gateway balances

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/gateway-balances` | ADMIN or FINANCE | All five providers in one call. |  |
| `GET` | `/api/v1/admin/gateway-balances/flutterwave` | ADMIN or FINANCE | Get flutterwave balance. |  |
| `GET` | `/api/v1/admin/gateway-balances/mpesa` | ADMIN or FINANCE | Submits an M-Pesa Account Balance query - does NOT return an actual balance in this response. |  |
| `GET` | `/api/v1/admin/gateway-balances/nowpayments` | ADMIN or FINANCE | Get now payments balance. |  |
| `GET` | `/api/v1/admin/gateway-balances/paypal` | ADMIN or FINANCE | Get paypal balance. |  |
| `GET` | `/api/v1/admin/gateway-balances/saved` | ADMIN or FINANCE | The latest saved check for each provider - "what do we currently believe our balance is, and when did we last actually check" - with no live gateway call involved. |  |
| `GET` | `/api/v1/admin/gateway-balances/saved/{provider}` | ADMIN or FINANCE | Full history of every check ever performed for one provider - genuinely useful for spotting a sudden balance drop or confirming a top-up landed, not just "the current number." Wrapped in PagedModel explicitly, not returned as a raw. |  |
| `GET` | `/api/v1/admin/gateway-balances/stripe` | ADMIN or FINANCE | Get stripe balance. |  |

## Admin reconciliation

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/admin/reconciliation/deposits/{depositId}/approve` | ADMIN or FINANCE | Deposit resolution |  |
| `POST` | `/api/v1/admin/reconciliation/deposits/{depositId}/reject` | ADMIN or FINANCE | Reject deposit. Query `reason`. |  |
| `POST` | `/api/v1/admin/reconciliation/disbursements/{disbursementId}/approve` | ADMIN or FINANCE | Disbursement resolution Moved from AdminWalletController - same underlying DisbursementService methods, unchanged logic, new location only. |  |
| `POST` | `/api/v1/admin/reconciliation/disbursements/{disbursementId}/reject` | ADMIN or FINANCE | Reject disbursement. Query `reason`. |  |
| `GET` | `/api/v1/admin/reconciliation/mpesa-operations` | ADMIN or FINANCE | Admin-only: every M-Pesa operation (Account Balance, Transaction Status, Reversal, B2Pochi) ever recorded, paginated - the actual "fetch all M-Pesa operations from the DB" this was built for. Query `type` (optional). Query `status` (optional). |  |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/approve-reversal` | ADMIN or FINANCE | M-Pesa Reversal resolution Only Reversal genuinely affects a wallet - see ReconciliationService/MpesaOperationsService javadocs. |  |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/close` | ADMIN or FINANCE | Generic close - any non-Reversal M-Pesa operation Account Balance, Transaction Status, or any future non-Reversal type - no wallet-affecting outcome, so no approve/reject distinction; this just stops flagStuckOperations' repeated log. Query `note` (optional). |  |
| `POST` | `/api/v1/admin/reconciliation/mpesa-operations/{operationId}/reject-reversal` | ADMIN or FINANCE | Reject reversal. Query `reason`. |  |
| `GET` | `/api/v1/admin/reconciliation/unmatched` | ADMIN or FINANCE | M-Pesa payments that reached the paybill or till but belong to no wallet, newest first. |  |
| `GET` | `/api/v1/admin/reconciliation/name-checks` | ADMIN or FINANCE | The names M-Pesa gave for phones, tills and paybills that were checked, most recently checked first. Query `kind` (optional): PHONE, TILL or PAYBILL. |  |
| `POST` | `/api/v1/admin/reconciliation/run` | ADMIN or FINANCE | Checks every pending deposit and withdrawal with its payment provider now, and compares every balance with its transactions. The run is saved and returned. Query `userId` (optional) limits it to one person. |  |
| `GET` | `/api/v1/admin/reconciliation/runs` | ADMIN or FINANCE | The saved reconciliation runs, newest first. Automatic runs are saved when they had something to check. |  |
| `GET` | `/api/v1/admin/reconciliation/pending` | ADMIN or FINANCE | Everything currently PENDING, across Deposit/Disbursement/Transfer/Payment/M-Pesa operations, oldest first. |  |

## Admin wallet

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/admin/wallet/adjustment-requests` | ADMIN or FINANCE | ?status=PENDING (the default), APPLIED, REJECTED, FAILED or ALL. Query `status` (optional). |  |
| `POST` | `/api/v1/admin/wallet/adjustment-requests` | ADMIN or FINANCE | Body: {"email": "who@example.com", "type": "CREDIT", "amount": 250, "reason": "Duplicate charge on 14 Dec"}. | `amount`, `email`, `type`, `reason` |
| `POST` | `/api/v1/admin/wallet/adjustment-requests/{id}/approve` | ADMIN or FINANCE | Needs a fresh password confirmation, and a different staff member than the one who asked. |  |
| `POST` | `/api/v1/admin/wallet/adjustment-requests/{id}/reject` | ADMIN or FINANCE | Body: {"note": "Why it is rejected"}. | `note` |
| `GET` | `/api/v1/admin/wallet/adjustments` | ADMIN or FINANCE | Every manual adjustment (credit and debit), optionally filtered to one user via ?userId=. Query `userId` (optional). |  |
| `GET` | `/api/v1/admin/wallet/alerts` | ADMIN or FINANCE | Alerts. |  |
| `POST` | `/api/v1/admin/wallet/b2b/pay` | ADMIN or FINANCE | ==================== B2B (BUSINESS TO BUSINESS) ==================== | `amount`, `receiverShortcode`, `commandId`, `accountReference`, `remarks`, `reference`, `verifyRecipient`, `receiverIdentifierTypeForVerification`, `currency`, `receiverIdentifierType` |
| `POST` | `/api/v1/admin/wallet/b2b/query-org-info` | ADMIN or FINANCE | Query org info. | `identifierType`, `identifier` |
| `GET` | `/api/v1/admin/wallet/disbursements/pending` | ADMIN or FINANCE | ==================== DISBURSEMENTS ==================== |  |
| `POST` | `/api/v1/admin/wallet/mpesa/b2pochi/pay` | ADMIN or FINANCE | ==================== B2POCHI (BUSINESS TO POCHI LA BIASHARA) ==================== | `amount`, `phoneNumber`, `remarks`, `occasion`, `reference`, `currency` |
| `POST` | `/api/v1/admin/wallet/mpesa/balance/query` | ADMIN or FINANCE | ==================== M-PESA ACCOUNT BALANCE ==================== |  |
| `GET` | `/api/v1/admin/wallet/mpesa/operations/{conversationId}` | ADMIN or FINANCE | ==================== M-PESA OPERATIONS LOOKUP ==================== |  |
| `POST` | `/api/v1/admin/wallet/mpesa/pull/query` | ADMIN or FINANCE | Query pull transactions. |  |
| `POST` | `/api/v1/admin/wallet/mpesa/pull/register` | ADMIN or FINANCE | ==================== M-PESA PULL TRANSACTIONS (C2B RECONCILIATION) ==================== |  |
| `POST` | `/api/v1/admin/wallet/mpesa/reversal` | ADMIN or FINANCE | ==================== M-PESA REVERSAL ==================== | `transactionId`, `amount`, `remarks`, `reference` |
| `POST` | `/api/v1/admin/wallet/mpesa/transaction-status/query` | ADMIN or FINANCE | ==================== M-PESA TRANSACTION STATUS ==================== | `transactionId`, `originalConversationId`, `remarks`, `occasion` |
| `GET` | `/api/v1/admin/wallet/reports/balance-overview` | ADMIN or FINANCE | Get total balance overview. |  |
| `GET` | `/api/v1/admin/wallet/reports/daily` | ADMIN or FINANCE | Get daily report. Query `date`. |  |
| `GET` | `/api/v1/admin/wallet/reports/summary` | ADMIN or FINANCE | ==================== REPORTS & ANALYTICS ==================== |  |
| `GET` | `/api/v1/admin/wallet/transactions` | ADMIN or FINANCE | Same fix as getAllWallets above. Query `userId` (optional). Query `type` (optional). Query `status` (optional). Query `fromDate` (optional). Query `toDate` (optional). |  |
| `GET` | `/api/v1/admin/wallet/transactions/{transactionId}` | ADMIN or FINANCE | Get transaction by id. |  |
| `GET` | `/api/v1/admin/wallet/wallets` | ADMIN or FINANCE | Wrapped in PagedModel explicitly - same PageImpl serialization fix confirmed necessary in AdminFinanceController; this endpoint just never got it applied. |  |
| `GET` | `/api/v1/admin/wallet/wallets/search` | ADMIN or FINANCE | Search wallets. Query `query`. |  |
| `GET` | `/api/v1/admin/wallet/wallets/{userId}` | ADMIN or FINANCE | Get wallet by user id. |  |
| `POST` | `/api/v1/admin/wallet/wallets/{userId}/credit` | ADMIN or FINANCE | Now takes Authentication (previously didn't at all) - resolved as performedBy and passed through to AdminWalletService.creditWallet, which records it on the new ManualAdjustment entity. | `amount`, `reason`, `reference` |
| `POST` | `/api/v1/admin/wallet/wallets/{userId}/debit` | ADMIN or FINANCE | Same change as creditWallet above. | `amount`, `reason`, `reference` |
| `PUT` | `/api/v1/admin/wallet/wallets/{userId}/freeze` | ADMIN or FINANCE | Freeze wallet. |  |
| `PUT` | `/api/v1/admin/wallet/wallets/{userId}/unfreeze` | ADMIN or FINANCE | Unfreeze wallet. |  |

## Balance

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/balance` | signed in | Get balance. |  |

## Create

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/create` | signed in | Endpoints keyed by real userId - |  |

## Deposit

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/deposit` | signed in | Deposit. | `amount`, `provider`, `phoneNumber`, `payerTillNumber`, `currency`, `flutterwavePaymentOptions`, `customerName`, `customerPhone`, `flutterwaveCountryCode`, `flutterwaveMobileNetwork`, `nowPaymentsSandboxCase`, `nowPaymentsPriceCurrency` |
| `POST` | `/api/v1/wallet/deposit/flutterwave/confirm` | signed in | Confirm flutterwave deposit. | `txRef` |
| `POST` | `/api/v1/wallet/deposit/paypal/confirm` | signed in | Confirm paypal deposit. | `orderId` |
| `POST` | `/api/v1/wallet/deposit/stripe/confirm` | signed in | Confirm stripe deposit. | `paymentIntentId` |

## Deposits

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/deposits/history` | signed in | Every deposit for the authenticated user, across all five providers, newest first. Query `status` (optional). Query `provider` (optional). |  |

## Disbursements

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/disbursements` | signed in | Disburse. | `amount`, `destination`, `provider`, `currency`, `reference`, `remarks`, `flutterwaveAccountBank`, `flutterwaveAccountNumber`, `flutterwaveTransferType`, `flutterwaveBeneficiaryName`, `nowPaymentsCurrency`, `nowPaymentsPriceCurrency` |
| `POST` | `/api/v1/disbursements/b2b` | signed in | Pays a till or a paybill out of the caller's own wallet. | `amount`, `currency`, `kind`, `number`, `accountReference`, `remarks`, `reference` |
| `POST` | `/api/v1/disbursements/b2pochi` | signed in | Withdraws from the caller's own brightforth wallet directly into their own Pochi la Biashara business account (CommandID BusinessPayToPochi) instead of their main M-Pesa balance. | `amount`, `phoneNumber`, `remarks`, `occasion`, `reference`, `currency` |
| `GET` | `/api/v1/disbursements/history` | signed in | Every disbursement for the authenticated user, across all five providers, newest first. Query `status` (optional). Query `provider` (optional). |  |
| `POST` | `/api/v1/disbursements/nowpayments/{disbursementId}/verify` | signed in | Verify now payments disbursement. | `verificationCode` |

## Flutterwave

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/flutterwave/account` | signed in | Get flutterwave account. |  |
| `DELETE` | `/api/v1/wallet/flutterwave/link` | signed in | Unlink flutterwave account. |  |
| `POST` | `/api/v1/wallet/flutterwave/link` | signed in | Link flutterwave account. |  |
| `POST` | `/api/v1/wallet/flutterwave/link/confirm` | signed in | Confirm flutterwave link. | `customerId`, `paymentMethodId`, `network`, `phone` |

## Freeze

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `PUT` | `/api/v1/wallet/freeze` | signed in | Freeze. |  |

## Health

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/health` | public | Health. |  |

## Internal (service to service)

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/internal/accounts` | internal | A wallet is listed under the M-Pesa number its owner attached, because that number is what a customer types as the account number. Query `page` [0] (optional). Query `size` [200] (optional). |  |
| `POST` | `/internal/ledger/contribute` | internal | Contribute. | `key`, `campaignId`, `userId`, `amount`, `destination` |
| `POST` | `/internal/ledger/refund` | internal | Refund. | `key`, `campaignId`, `userId`, `amount`, `destination` |
| `POST` | `/internal/ledger/release` | internal | Release. | `key`, `campaignId`, `userId`, `amount`, `destination` |
| `POST` | `/internal/ledger/settle` | internal | Says whether a contribution was taken from the sponsor. | `key` |
| `DELETE` | `/internal/settings` | internal | Reset. |  |
| `GET` | `/internal/settings` | internal | List. |  |
| `PUT` | `/internal/settings` | internal | Update. | `value` |

## Limits

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/limits` | signed in | Get. |  |
| `POST` | `/api/v1/wallet/limits` | signed in | Body: {"dailyUsd": 300}. | `dailyUsd` |

## Mpesa phone

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `DELETE` | `/api/v1/wallet/mpesa-phone` | signed in | Remove mpesa phone. |  |
| `PUT` | `/api/v1/wallet/mpesa-phone` | signed in | Update mpesa phone. | `mpesaPhoneNumber` |

## Notifications

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/notifications` | signed in | List. |  |
| `POST` | `/api/v1/wallet/notifications/read-all` | signed in | Read all. |  |
| `GET` | `/api/v1/wallet/notifications/unread` | signed in | Just the number, so a screen can show a badge without loading the list. |  |
| `POST` | `/api/v1/wallet/notifications/{id}/read` | signed in | Read. |  |

## Org owner

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/org-owner/check` | signed in | Check. | `kind`, `number` |

## Payees

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/payees` | signed in | List. |  |
| `POST` | `/api/v1/wallet/payees` | signed in | Body: {"name": "Mum", "provider": "WALLET", "details": {"email": "mum@example.com"}}. | `details`, `name`, `provider` |
| `DELETE` | `/api/v1/wallet/payees/{id}` | signed in | Remove. |  |

## Payment callbacks

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/payments/c2b-confirmation` | public | Safaricom calls this AFTER payment is confirmed on their side. | `transactionType`, `transID`, `transTime`, `transAmount`, `businessShortCode`, `billRefNumber`, `invoiceNumber`, `orgAccountBalance`, `thirdPartyTransID`, `MSISDN`, `firstName`, `middleName` and more |
| `POST` | `/payments/c2b-validation` | public | Safaricom calls this BEFORE processing payment to ask: "is this account valid?" We check whether a wallet exists for the M-Pesa number (BillRefNumber). | `transactionType`, `transID`, `transTime`, `transAmount`, `businessShortCode`, `billRefNumber`, `invoiceNumber`, `orgAccountBalance`, `thirdPartyTransID`, `MSISDN`, `firstName`, `middleName` and more |
| `POST` | `/payments/flutterwave/webhook` | public | v4 sends "charge.completed" (deposits) and "transfer.disburse" (disbursements) to the same endpoint - note "transfer.disburse", NOT the old v3 "transfer.completed". |  |
| `POST` | `/payments/mpesa/b2b/result` | public | M-Pesa B2B Result | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/b2b/timeout` | public | Mpesa b2b timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/b2c/result` | public | M-Pesa B2C Result (disbursement outcome) | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/b2c/timeout` | public | Mpesa b2c timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/b2pochi/result` | public | M-Pesa B2Pochi Result | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/b2pochi/timeout` | public | Mpesa b2 pochi timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/balance/result` | public | M-Pesa Account Balance Result | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/balance/timeout` | public | Mpesa balance timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/c2b/register-urls` | ADMIN or FINANCE | One-time registration - call this endpoint manually (or on startup) to register your validation + confirmation URLs with Safaricom. |  |
| `POST` | `/payments/mpesa/c2b/simulate` | ADMIN or FINANCE | Simulate. | `amount`, `msisdn`, `billRefNumber`, `message` |
| `POST` | `/payments/mpesa/pull/callback` | public | M-Pesa Pull Transactions Callback |  |
| `POST` | `/payments/mpesa/reversal/result` | public | M-Pesa Reversal Result | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/reversal/timeout` | public | Mpesa reversal timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/transactionstatus/result` | public | M-Pesa Transaction Status Result | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/mpesa/transactionstatus/timeout` | public | Mpesa transaction status timeout. | `result`, `resultType`, `resultCode`, `resultDesc`, `originatorConversationID`, `conversationID`, `transactionID`, `resultParameters`, `resultParameter`, `key`, `value` |
| `POST` | `/payments/nowpayments/webhook` | public | Now payments webhook. |  |
| `POST` | `/payments/paypal/webhook` | public | Paypal webhook. |  |
| `POST` | `/payments/stk-callback` | public | Receives M-Pesa STK Push callback from Safaricom Daraja. | `body`, `stkCallback`, `merchantRequestID`, `checkoutRequestID`, `resultCode`, `resultDesc`, `callbackMetadata`, `item`, `name`, `value` |
| `GET` | `/payments/stripe/config` | public | Config. |  |
| `POST` | `/payments/stripe/connect/webhook` | public | Stripe connect webhook. |  |
| `POST` | `/payments/stripe/webhook` | public | Stripe Webhook (platform - deposits, saved cards) |  |

## Paypal

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/paypal/account` | signed in | Get paypal account. |  |
| `PUT` | `/api/v1/wallet/paypal/disconnect` | signed in | Disconnect paypal. |  |
| `POST` | `/api/v1/wallet/paypal/link` | signed in | Create paypal link. |  |
| `POST` | `/api/v1/wallet/paypal/link/confirm` | signed in | Confirm paypal link. | `setupTokenId` |

## Paypal email

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `PUT` | `/api/v1/wallet/paypal-email` | signed in | Update paypal email. | `paypalEmail` |

## People

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/people/resolve` | signed in | Body: {"userIds": ["...", "..."]}. | `userIds` |

## Phone owner

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/phone-owner/check` | signed in | Check. | `phoneNumber`, `expectedName` |

## Pochi phone

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `DELETE` | `/api/v1/wallet/pochi-phone` | signed in | Remove pochi phone. |  |
| `PUT` | `/api/v1/wallet/pochi-phone` | signed in | Update pochi phone. | `pochiPhoneNumber` |

## Preferred currency

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `PUT` | `/api/v1/wallet/preferred-currency` | signed in | The user's default currency: what the app pre-selects when they type an amount and what it shows equivalents in. | `currency` |

## Privacy

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/privacy/export` | signed in | Export. |  |

## Providers

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/providers` | signed in | List. |  |

## Quote

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/quote` | signed in | What a deposit, withdrawal or transfer will cost and deliver. | `amount`, `type`, `provider`, `currency` |

## Rates

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/rates` | signed in | Every rate from USD, for the currency picker and the live equivalent under an amount. |  |

## Reconcile

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}` | signed in | Deposit. |  |
| `POST` | `/api/v1/wallet/reconcile/deposit/{id}/cancel` | signed in | Closes a deposit the person started but does not want to finish. |  |
| `POST` | `/api/v1/wallet/reconcile/withdrawal/{id}` | signed in | Withdrawal. |  |

## Requests

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/requests` | signed in | The requests you made, and the open ones made for you. |  |
| `POST` | `/api/v1/wallet/requests` | signed in | Body: {"amount": 12.5, "note": "Dinner", "payerEmail": "optional@example.com"}. | `amount`, `payerEmail`, `payerUserId`, `note` |
| `GET` | `/api/v1/wallet/requests/public/{code}` | public | Open to anyone holding the code. |  |
| `POST` | `/api/v1/wallet/requests/{code}/pay` | signed in | Pay. |  |
| `POST` | `/api/v1/wallet/requests/{id}/cancel` | signed in | Cancel. |  |
| `POST` | `/api/v1/wallet/requests/{id}/decline` | signed in | Decline. |  |

## Statement

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/statement` | signed in | Get statement. | `fromDate`, `toDate`, `type` |
| `GET` | `/api/v1/wallet/statement/export` | signed in | The statement and the same statement as a spreadsheet file's text, ready to be saved as statement.csv. |  |

## Stripe

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/stripe/card-setup/checkout` | signed in | Opens Stripe's card page. |  |
| `GET` | `/api/v1/wallet/stripe/card-setup/checkout/{sessionId}` | signed in | Waiting, saved or expired. |  |
| `GET` | `/api/v1/wallet/stripe/card-setup/mode` | signed in | Whether test cards are on, and which ones, so the app shows the right options. |  |
| `POST` | `/api/v1/wallet/stripe/card-setup/simulate` | signed in | Sandbox only. | `card` |
| `DELETE` | `/api/v1/wallet/stripe/cards` | signed in | Catches DELETE /wallet/stripe/cards or /wallet/stripe/cards/ - i.e. |  |
| `GET` | `/api/v1/wallet/stripe/cards` | signed in | Lists every saved card for this wallet, newest first. |  |
| `PUT` | `/api/v1/wallet/stripe/cards/default` | signed in | Same reasoning as removeStripeSavedCardMissingId above - catches PUT /wallet/stripe/cards/default (paymentMethodId segment collapsed away entirely) with a clear validation error instead of a 500. |  |
| `DELETE` | `/api/v1/wallet/stripe/cards/{paymentMethodId}` | signed in | Removes one specific saved card. |  |
| `PUT` | `/api/v1/wallet/stripe/cards/{paymentMethodId}/default` | signed in | Switches which saved card future deposits charge. |  |
| `GET` | `/api/v1/wallet/stripe/connect/account` | signed in | Read-only cached status (linked/payoutsEnabled/bank display info), kept in sync by the account.updated Connect webhook - same "cached, webhook-synced" pattern as getPaypalAccount/getFlutterwaveAccount. |  |
| `DELETE` | `/api/v1/wallet/stripe/connect/link` | signed in | Unlinks the wallet's Stripe Connect account. |  |
| `POST` | `/api/v1/wallet/stripe/connect/link` | signed in | Starts (or resumes) Stripe Connect onboarding. |  |
| `POST` | `/api/v1/wallet/stripe/connect/refresh` | signed in | Actively queries Stripe for this account's current status rather than waiting on the webhook - call right after the user returns from onboarding (Stripe's return_url) so the UI reflects reality immediately instead of showing stale "not. |  |
| `POST` | `/api/v1/wallet/stripe/setup-intent` | signed in | Create stripe setup intent. |  |
| `POST` | `/api/v1/wallet/stripe/setup-intent/confirm` | signed in | Confirm stripe setup intent. | `setupIntentId` |

## Topups

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet/topups` | signed in | List. |  |
| `POST` | `/api/v1/wallet/topups` | signed in | Body: {"amount": 20, "frequency": "WEEKLY"}. | `amount`, `frequency` |
| `DELETE` | `/api/v1/wallet/topups/{id}` | signed in | Remove. |  |
| `POST` | `/api/v1/wallet/topups/{id}/pause` | signed in | Pause. |  |
| `POST` | `/api/v1/wallet/topups/{id}/resume` | signed in | Resume. |  |

## Transactions

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/transactions/history` | signed in | Get history. |  |
| `GET` | `/api/v1/transactions/search` | signed in | Every filter is optional. Query `type` (optional). Query `status` (optional). Query `q` (optional). Query `page` [0] (optional). Query `size` [30] (optional). |  |
| `GET` | `/api/v1/transactions/{id}` | signed in | Receipt. |  |

## Transfer

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `POST` | `/api/v1/wallet/transfer` | signed in | Transfer. | `amount`, `recipientAccountNumber`, `recipientUserId`, `description`, `reference` |
| `GET` | `/api/v1/wallet/transfer/history` | signed in | Every transfer where the authenticated user is EITHER the sender or the recipient, newest first - each record's "direction" field ("SENT"/"RECEIVED") tells you which side you're looking at. Query `status` (optional). Query `direction` (optional). |  |

## Unfreeze

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `PUT` | `/api/v1/wallet/unfreeze` | signed in | Unfreeze. |  |

## Wallet

| Method | Path | Access | What it does | Body |
|---|---|---|---|---|
| `GET` | `/api/v1/wallet` | signed in | Endpoints keyed by accountNumber (email) |  |
