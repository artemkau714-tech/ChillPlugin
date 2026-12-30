# ChillMineBank 0.2.0

Bank accounts, a clickable bank GUI, and placeable ATMs for Purpur/Spigot 1.16.5 and Java 16.

## Requirements

- Vault and an economy plugin that provides Vault Economy.
- PlayerPoints is optional. Its separate bank account is shown when PlayerPoints is installed.

## Player commands

- `/bank` — open the bank GUI; right-click a placed ATM for the same menu.
- `/bank balance` — show Vault and PlayerPoints bank balances.
- `/bank deposit <vault|points> <amount>` — deposit wallet currency to its bank account.
- `/bank withdraw <vault|points> <amount>` — withdraw from that bank account to the wallet.
- `/bank transfer <vault|points> <player> <amount>` — transfer bank funds to an online player.

Vault amounts support two decimal places. PlayerPoints amounts must be whole numbers. Transfers have no fee.

## Admin commands

- `/bankadmin giveatm <player> [amount]` — give marked ATM blocks to an online player.
- `/bankadmin reload` — reload `config.yml`.

ATM blocks use `ENDER_CHEST` by default and can be changed with `atm.material`. Only admins can break a placed ATM.

Bank balances are stored in `plugins/ChillMineBank/balances.yml`. Existing Vault balances from ChillMineBank 0.1.0 are migrated on load.

## Build

Run `mvn clean package`; the plugin JAR is written to `target/ChillMineBank-0.2.0.jar`.
