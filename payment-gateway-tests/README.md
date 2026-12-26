# Payment gateway tests

Scripts that test the wallet's payment integrations against each provider's sandbox. They are run by hand, not by the Maven build.

| Gateway | Folder | Guide |
|---|---|---|
| M-Pesa (Daraja) | `mpesa/` | [How to run it and what has been verified](mpesa/README.md) |
| PayPal | `paypal/` | [Credentials, setup and tests](paypal/README.md) |

Each gateway gets its own folder with its script and guide. No keys, passwords or personal numbers belong here: the scripts read settings from the wallet `.env`, which git ignores, and ask for sign-in details when they run.
