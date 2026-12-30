# ChillMineBank 0.1.0

Bank accounts for Purpur/Spigot 1.16.5 and Java 16.

## Requirements

- Vault
- An economy plugin that provides Vault Economy

## Commands

- `/bank` — open the bank menu.
- `/bank balance` — show your bank balance.
- `/bank deposit <amount>` — move money from your wallet to the bank.
- `/bank withdraw <amount>` — move money from the bank to your wallet.
- `/bank transfer <player> <amount>` — transfer bank funds to an online player.

Transfers have no fee. Balances are stored in `plugins/ChillMineBank/balances.yml`.

## Build

Run `mvn clean package`; the plugin JAR is written to `target/ChillMineBank-0.1.0.jar`.
