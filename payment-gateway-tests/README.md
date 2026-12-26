<img src="../docs/assets/banner.svg" width="100%" alt="Brightforth">

# <img src="../docs/assets/icons/flask.svg" width="28" height="28" alt="">&nbsp;Payment gateway tests

![Python 3](https://img.shields.io/badge/Python-3-2563EB?labelColor=101014) ![Mode sandbox only](https://img.shields.io/badge/Mode-sandbox%20only-1F7A4D?labelColor=101014)

<img src="../docs/assets/divider.svg" width="100%" alt="">

Scripts that test the wallet's payment integrations against each provider's sandbox. They are run by hand, not by the Maven build.

| Gateway | Folder | Guide |
|---|---|---|
| M-Pesa (Daraja) | `mpesa/` | [How to run it and what has been verified](mpesa/README.md) |
| PayPal | `paypal/` | [Credentials, setup and tests](paypal/README.md) |
| Stripe | `stripe/` | [Keys and tests](stripe/README.md) |
| Flutterwave | `flutterwave/` | [Sandbox settings and tests](flutterwave/README.md) |
| NOWPayments | `nowpayments/` | [Sandbox settings and tests](nowpayments/README.md) |

Each gateway gets its own folder with its script and guide. No keys, passwords or personal numbers belong here: the scripts read settings from the wallet `.env`, which git ignores, and ask for sign-in details when they run.
