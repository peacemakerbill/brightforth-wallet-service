<img src="../../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;M-Pesa sandbox tests

![M-Pesa Daraja](https://img.shields.io/badge/M--Pesa-Daraja-1F7A4D?labelColor=101014) ![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![Mode sandbox only](https://img.shields.io/badge/Mode-sandbox%20only-1F7A4D?labelColor=101014)

`test_mpesa.py` checks the wallet's M-Pesa integration from end to end. It calls the wallet's own API, the wallet calls Safaricom's Daraja sandbox, and Safaricom posts the results back through a zrok tunnel.

![The test script running: callback checks, sign-in, a B2B paybill payment and its result](run.svg)

The animation is an illustration of a B2B run with a placeholder address and account.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/bolt.svg" width="22" height="22" alt="">&nbsp;Contents

1. [Before you start](#before-you-start)
2. [Run it](#run-it)
3. [What happens during a run](#what-happens-during-a-run)
4. [Reading the output](#reading-the-output)
5. [Results](#results)
6. [Each API explained](#each-api-explained)
7. [Problems found and fixed](#problems-found-and-fixed)
8. [Not verified yet](#not-verified-yet)
9. [Troubleshooting](#troubleshooting)

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/target.svg" width="22" height="22" alt="">&nbsp;Before you start

You need:

- The Brightforth repos side by side in one folder, with `brightforth/dev.sh` able to start them (Docker and Java 21).
- Python 3. The script uses the standard library only.
- [zrok](https://zrok.io), enabled once on your machine with `zrok2 enable <your token>` (`zrok enable` on version 1).
- A Daraja sandbox app, with its keys and test credentials in `brightforth-wallet-service/.env`.
- An admin or finance account, and a second account with the plain user role. Staff accounts hold no wallet, so STK push, B2C and B2Pochi need the normal user. That user also needs a balance for B2C and B2Pochi.

Settings the tests read. `.env.example` lists all of them. Keep the values in `.env`, never in this folder.

| Setting | Used by |
|---|---|
| `MPESA_ENV=sandbox` | All tests. The script refuses to run against anything else |
| `MPESA_CONSUMER_KEY`, `MPESA_CONSUMER_SECRET` | All tests |
| `MPESA_SHORTCODE`, `MPESA_PASSKEY` | STK push. The shortcode is also used to pull transactions |
| `MPESA_PULL_SHORTCODE` | Only if the registered pull shortcode differs from `MPESA_SHORTCODE` |
| `MPESA_C2B_SHORTCODE` | C2B |
| `MPESA_INITIATOR_NAME`, `MPESA_INITIATOR_PASSWORD` | The shared initiator for payouts and queries |
| `MPESA_<API>_INITIATOR_NAME` and `_PASSWORD` | Override the shared initiator for `B2C`, `B2B`, `BALANCE`, `STATUS`, `REVERSAL` or `POCHI` |
| `MPESA_B2C_SHORTCODE`, `MPESA_B2B_SHORTCODE` | B2C, B2B |
| `MPESA_BALANCE_PARTY_A`, `MPESA_STATUS_PARTY_A` | Account balance, transaction status |
| `MPESA_REVERSAL_RECEIVER_PARTY`, `MPESA_POCHI_PARTY_A` | Reversal, B2Pochi (the sandbox run used `600992` for Pochi) |

Set `EMAIL_ASSETS_URL=embed` in the wallet `.env` and `EMAIL_LOGO_URL=embed` in the auth `.env`. Without them, an email sent during a run links its logo to the temporary tunnel, and the logo is missing once the tunnel closes.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/rocket.svg" width="22" height="22" alt="">&nbsp;Run it

From the folder that holds the repos:

```
python3 brightforth-wallet-service/payment-gateway-tests/mpesa/test_mpesa.py
```

| Option | What it does |
|---|---|
| `--only balance,status` | Runs only the named tests |
| `--url https://your-address` | Uses a tunnel you already run to port 9105 instead of starting zrok. Replace the address with your own |

Test names: `stk`, `c2b`, `balance`, `status`, `b2b`, `hakikisha`, `b2pochi`, `b2c`, `reversal`, `pull`.

The script stops and starts your whole local stack. When you have finished testing, restart it so the wallet stops using the closed tunnel address:

```
cd brightforth && ./dev.sh stop && ./dev.sh start
```

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/rocket.svg" width="22" height="22" alt="">&nbsp;What happens during a run

1. It checks that the wallet is set to the sandbox.
2. It starts a zrok tunnel to the wallet on port 9105.
3. It writes the tunnel address into `PUBLIC_URL` and restarts the services.
4. It sends a `GET` to each callback address, directly and through the tunnel. Both should answer 200. A `GET` changes nothing.
5. It asks you to sign in. Passwords stay hidden and are not saved. Accounts with an authenticator are asked for a code.
6. It runs each test through the wallet's API. Where the wallet asks for the password again before moving money, it confirms it.
7. It waits up to 90 seconds for Safaricom's callbacks, then shows the result codes and the wallet's record of each operation.
8. It puts `PUBLIC_URL` back and closes the tunnel.

B2C and B2Pochi pay a number saved on the user's wallet. The script saves the sandbox number there for that one payment (`254708374149` for B2C, `254705912645` for B2Pochi), then restores what was there.

B2B asks whether to pay a till or a paybill, takes the number and, for a paybill, the account number. It shows the business name Safaricom returns before paying.

Set `BF_WAIT` to wait longer for callbacks, in seconds. Set `BRIGHTFORTH_ROOT` if the repos are somewhere the script cannot find them.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/monitor.svg" width="22" height="22" alt="">&nbsp;Reading the output

| Line | Meaning |
|---|---|
| `PASS` on an API call | The wallet and Safaricom accepted the request. The payment is not finished yet |
| `PASS` on a callback | It arrived and the wallet answered 200. It says nothing about the outcome |
| `code 0` under result callbacks | The operation succeeded |
| Any other code | The operation failed. The text beside it says why |
| `SKIP` | A setting or account is missing. The line names it |

Codes seen during testing:

| Code | Message | What it meant | What fixed it |
|---|---|---|---|
| 0 | The service request is processed successfully | Success | |
| 2001 | The initiator information is invalid | Wrong initiator name or password | Using the working initiator for that API |
| 2032 | The transaction receipt number does not exist | The receipt checked was made up | Checking a receipt read with Pull Transactions |
| 8006 | The security credential is locked | The initiator was locked | Using a working initiator. Do not keep retrying a locked one |

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/target.svg" width="22" height="22" alt="">&nbsp;Results

Daraja sandbox, 26 December 2026, through zrok.

| API | Result | Evidence |
|---|---|---|
| Callback addresses (16) | Passed | 200 locally and through the tunnel |
| STK push | Passed | Callback answered 200, deposit confirmed and credited |
| C2B register URLs | Passed | Accepted by Safaricom |
| C2B simulate | Passed | Confirmation callback answered 200 |
| B2C | Passed | Result code 0 |
| B2Pochi, from a user's wallet | Passed | Result code 0 |
| B2B to a paybill | Passed | Result code 0 |
| B2B Hakikisha (business name) | Passed | A name came back for paybill `600000` |
| Account balance | Passed | Result code 0 |
| Transaction status | Passed | Result code 0 for a pulled receipt |
| Reversal | Passed | Result code 0 for a pulled KES 1 payment |
| Pull Transactions query | Passed | Listed 4 transactions from the last 48 hours |
| B2B to a till | Not verified | No sandbox till number was available |

A sample of the output, with addresses and accounts removed:

```
2. M-Pesa APIs (sandbox)
  PASS  Pull transactions                  200 4 transaction(s) in the last 48 hours
  PASS  B2Pochi                            200 Accept the service request successfully.
  PASS  Reversal <receipt>                 200 Accept the service request successfully.

3. Callbacks from Safaricom (waiting up to 90 seconds)
  PASS  B2Pochi result                     /payments/mpesa/b2pochi/result answered 200
  PASS  Reversal result                    /payments/mpesa/reversal/result answered 200

Result callbacks, as the wallet logged them (code 0 is success)
  B2Pochi              code 0      The service request is processed successfully.
  Reversal             code 0      The service request is processed successfully.
```

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/route.svg" width="22" height="22" alt="">&nbsp;Each API explained

Paths are on the wallet service. "Callback" is where Safaricom posts the outcome.

| API | What it is for | Wallet endpoint the test calls | Callback |
|---|---|---|---|
| STK push | A user tops up. A PIN prompt appears on their phone | `POST /api/v1/wallet/deposit` | `/payments/stk-callback` |
| STK query | Asks what happened to a prompt whose callback is missing | `POST /api/v1/admin/reconciliation/run` | None |
| C2B register URLs | Tells Safaricom where to send paybill payments | `POST /payments/mpesa/c2b/register-urls` | None |
| C2B simulate | Sandbox stand-in for a customer paying the paybill | `POST /payments/mpesa/c2b/simulate` | `/payments/c2b-validation`, `/payments/c2b-confirmation` |
| B2C | A user withdraws to M-Pesa | `POST /api/v1/disbursements` | `/payments/mpesa/b2c/result` |
| B2Pochi | A user withdraws to Pochi la Biashara | `POST /api/v1/disbursements/b2pochi` | `/payments/mpesa/b2pochi/result` |
| B2B | The company pays a till or a paybill | `POST /api/v1/admin/wallet/b2b/pay` | `/payments/mpesa/b2b/result` |
| B2B Hakikisha | Shows a business name before paying it | `POST /api/v1/admin/wallet/b2b/query-org-info` | None, the answer is immediate |
| Account balance | Reads the shortcode's balances | `POST /api/v1/admin/wallet/mpesa/balance/query` | `/payments/mpesa/balance/result` |
| Transaction status | Looks up one M-Pesa receipt | `POST /api/v1/admin/wallet/mpesa/transaction-status/query` | `/payments/mpesa/transactionstatus/result` |
| Reversal | Sends a payment back | `POST /api/v1/admin/wallet/mpesa/reversal` | `/payments/mpesa/reversal/result` |
| Pull Transactions | Lists the last 48 hours of payments and credits any the wallet missed | `POST /api/v1/admin/wallet/mpesa/pull/query` | `/payments/mpesa/pull/callback` |

Payout, balance, status and reversal results also have a `/timeout` address beside `/result`, used when Safaricom could not finish in time.

Two tests change data. The pull query credits a listed payment that matches a wallet and was missed. A successful reversal of a credited payment debits that wallet.

The sandbox shortcode is already registered for Pull Transactions, so no registration or nominated number is needed to query it. A new shortcode still needs one registration, which does need `MPESA_PULL_NOMINATED_NUMBER`.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/bug.svg" width="22" height="22" alt="">&nbsp;Problems found and fixed

| Problem | Fix |
|---|---|
| A `GET` on a callback address answered 500 | It now answers 200, and a wrong method elsewhere answers 405 |
| Pull Transactions sent a blank shortcode when `MPESA_PULL_SHORTCODE` was empty | It falls back to `MPESA_SHORTCODE` |
| The background pull would not run without a nominated number | It now needs only the keys and a shortcode |
| Email logos broke after a run | Pictures are embedded with the two settings above |

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/shield.svg" width="22" height="22" alt="">&nbsp;Not verified yet

- **B2B to a till.** It has not had a successful run. Also confirm the receiver identifier type: the wallet sends `2` for a till, while published sample requests for Business Buy Goods show `4`. Check the current Daraja documentation and test with a real till before opening it to users.
- **Admin B2Pochi** (`POST /api/v1/admin/wallet/mpesa/b2pochi/pay`). It still charges the signed-in person's wallet, which staff accounts do not have. The user route works.
- **STK query.** The reconciliation run finished, which does not show that a query was sent to Safaricom.
- **C2B validation callback** and whether the simulated C2B payment was credited.
- **Timeout callbacks**, B2C Hakikisha and Pull Transactions registration were not exercised.
- **Production.** Everything here ran in the sandbox.

<img src="../../docs/assets/divider.svg" width="100%" alt="">

## <img src="../../docs/assets/icons/bug.svg" width="22" height="22" alt="">&nbsp;Troubleshooting

| Symptom | What to check |
|---|---|
| `zrok did not give an address` | Run `zrok2 enable` once, and check your network |
| Callbacks do not arrive | `MPESA_CALLBACK_ALLOWED_IPS` should be empty while testing. Any `MPESA_*_URL` must use `${PUBLIC_URL}` |
| `428 Confirm your password first` | Use the current copy of the script |
| `You haven't added an M-Pesa phone number` | Use the current copy of the script, or add one on the user's wallet |
| `Insufficient funds` | Credit the normal user's wallet |
| `Already registered to another account` | Another wallet holds the sandbox number. Remove it there |
| Something else | Read `brightforth/logs/wallet.log` before restarting, because a restart overwrites it |
