package ru.chillmine.bank;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.ChatColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class BankManager {
    enum Currency {
        VAULT, POINTS
    }

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private final ChillMineBank plugin;
    private final Economy economy;
    private final PointsWallet playerPoints;
    private final File dataFile;
    private final Map<UUID, Account> accounts = new HashMap<>();

    BankManager(ChillMineBank plugin, Economy economy, PointsWallet playerPoints) {
        this.plugin = plugin;
        this.economy = economy;
        this.playerPoints = playerPoints;
        this.dataFile = new File(plugin.getDataFolder(), "balances.yml");
        load();
    }

    boolean hasPoints() {
        return playerPoints != null;
    }

    BigDecimal balance(UUID playerId, Currency currency) {
        Account account = accounts.get(playerId);
        if (account == null) return ZERO;
        return currency == Currency.VAULT ? account.vault : BigDecimal.valueOf(account.points);
    }

    String format(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    void showBalances(Player player) {
        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "Vault: "
                + ChatColor.GOLD + format(balance(player.getUniqueId(), Currency.VAULT))
                + plugin.currencySymbol());
        if (hasPoints()) {
            player.sendMessage(plugin.prefix() + ChatColor.GREEN + "PlayerPoints: "
                    + ChatColor.GOLD + format(balance(player.getUniqueId(), Currency.POINTS))
                    + " " + plugin.pointsSymbol());
        }
    }

    boolean deposit(Player player, Currency currency, BigDecimal amount) {
        BigDecimal nextBalance = balance(player.getUniqueId(), currency).add(amount);
        if (currency == Currency.VAULT
                && nextBalance.compareTo(BigDecimal.valueOf(Double.MAX_VALUE)) > 0) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Превышен лимит банковского баланса.");
            return false;
        }
        if (currency == Currency.POINTS
                && nextBalance.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Превышен лимит банковского баланса PlayerPoints.");
            return false;
        }
        if (currency == Currency.VAULT) {
            EconomyResponse debit = economy.withdrawPlayer(player, amount.doubleValue());
            if (!debit.transactionSuccess()) {
                player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось списать деньги: " + debit.errorMessage);
                return false;
            }
            BigDecimal previous = balance(player.getUniqueId(), currency);
            setBalance(player.getUniqueId(), currency, nextBalance);
            if (!save()) {
                setBalance(player.getUniqueId(), currency, previous);
                EconomyResponse refund = economy.depositPlayer(player, amount.doubleValue());
                reportVaultRollback(player, refund, "пополнения");
                player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить операцию; пополнение отменено.");
                return false;
            }
        } else {
            int points = amount.intValueExact();
            if (!playerPoints.take(player.getUniqueId(), points)) {
                player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось списать PlayerPoints.");
                return false;
            }
            BigDecimal previous = balance(player.getUniqueId(), currency);
            setBalance(player.getUniqueId(), currency, nextBalance);
            if (!save()) {
                setBalance(player.getUniqueId(), currency, previous);
                if (!playerPoints.give(player.getUniqueId(), points)) {
                    reportPointsRollback(player, "возврата PlayerPoints после пополнения");
                }
                player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить операцию; пополнение отменено.");
                return false;
            }
        }

        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "Внесено "
                + ChatColor.GOLD + format(amount) + symbol(currency)
                + ChatColor.GREEN + ". Баланс: " + ChatColor.GOLD
                + format(balance(player.getUniqueId(), currency)) + symbol(currency));
        return true;
    }

    boolean withdraw(Player player, Currency currency, BigDecimal amount) {
        BigDecimal previous = balance(player.getUniqueId(), currency);
        if (previous.compareTo(amount) < 0) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "На счёте недостаточно средств.");
            return false;
        }

        if (currency == Currency.VAULT) {
            EconomyResponse credit = economy.depositPlayer(player, amount.doubleValue());
            if (!credit.transactionSuccess()) {
                player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось выдать деньги: " + credit.errorMessage);
                return false;
            }
        } else if (!playerPoints.give(player.getUniqueId(), amount.intValueExact())) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось выдать PlayerPoints.");
            return false;
        }

        setBalance(player.getUniqueId(), currency, previous.subtract(amount));
        if (!save()) {
            setBalance(player.getUniqueId(), currency, previous);
            if (currency == Currency.VAULT) {
                EconomyResponse rollback = economy.withdrawPlayer(player, amount.doubleValue());
                reportVaultRollback(player, rollback, "снятия");
            } else if (!playerPoints.take(player.getUniqueId(), amount.intValueExact())) {
                reportPointsRollback(player, "возврата PlayerPoints после снятия");
            }
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить операцию; снятие отменено.");
            return false;
        }

        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "Снято "
                + ChatColor.GOLD + format(amount) + symbol(currency)
                + ChatColor.GREEN + ". Баланс: " + ChatColor.GOLD
                + format(balance(player.getUniqueId(), currency)) + symbol(currency));
        return true;
    }

    boolean transfer(Player sender, Player recipient, Currency currency, BigDecimal amount) {
        if (sender.getUniqueId().equals(recipient.getUniqueId())) {
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "Нельзя перевести средства самому себе.");
            return false;
        }

        UUID senderId = sender.getUniqueId();
        UUID recipientId = recipient.getUniqueId();
        BigDecimal senderPrevious = balance(senderId, currency);
        BigDecimal recipientPrevious = balance(recipientId, currency);
        if (senderPrevious.compareTo(amount) < 0) {
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "На счёте недостаточно средств.");
            return false;
        }
        BigDecimal recipientNext = recipientPrevious.add(amount);
        BigDecimal maximum = currency == Currency.VAULT
                ? BigDecimal.valueOf(Double.MAX_VALUE) : BigDecimal.valueOf(Integer.MAX_VALUE);
        if (recipientNext.compareTo(maximum) > 0) {
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "У получателя достигнут лимит банковского баланса.");
            return false;
        }

        setBalance(senderId, currency, senderPrevious.subtract(amount));
        setBalance(recipientId, currency, recipientNext);
        if (!save()) {
            setBalance(senderId, currency, senderPrevious);
            setBalance(recipientId, currency, recipientPrevious);
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить перевод; операция отменена.");
            return false;
        }

        String formatted = format(amount) + symbol(currency);
        sender.sendMessage(plugin.prefix() + ChatColor.GREEN + "Переведено "
                + ChatColor.GOLD + formatted + ChatColor.GREEN + " игроку "
                + ChatColor.GOLD + recipient.getName() + ChatColor.GREEN + ".");
        recipient.sendMessage(plugin.prefix() + ChatColor.GREEN + "Получен перевод "
                + ChatColor.GOLD + formatted + ChatColor.GREEN + " от "
                + ChatColor.GOLD + sender.getName() + ChatColor.GREEN + ".");
        return true;
    }

    private String symbol(Currency currency) {
        return currency == Currency.VAULT ? plugin.currencySymbol() : " " + plugin.pointsSymbol();
    }

    private void setBalance(UUID playerId, Currency currency, BigDecimal amount) {
        Account account = accounts.computeIfAbsent(playerId, ignored -> new Account());
        if (currency == Currency.VAULT) account.vault = amount;
        else account.points = amount.intValueExact();
        if (account.vault.signum() == 0 && account.points == 0) accounts.remove(playerId);
    }

    private void reportVaultRollback(Player player, EconomyResponse response, String operation) {
        if (!response.transactionSuccess()) {
            plugin.getLogger().severe("Failed to roll back " + operation + " for "
                    + player.getUniqueId() + ": " + response.errorMessage);
            player.sendMessage(plugin.prefix() + ChatColor.DARK_RED
                    + "ВНИМАНИЕ: возврат денег не прошёл. Свяжись с администрацией.");
        }
    }

    private void reportPointsRollback(Player player, String operation) {
        plugin.getLogger().severe("Failed " + operation + " for " + player.getUniqueId());
        player.sendMessage(plugin.prefix() + ChatColor.DARK_RED
                + "ВНИМАНИЕ: возврат PlayerPoints не прошёл. Свяжись с администрацией.");
    }

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : data.getKeys(false)) {
            try {
                UUID playerId = UUID.fromString(key);
                ConfigurationSection section = data.getConfigurationSection(key);
                Account account = new Account();
                if (section == null) {
                    account.vault = new BigDecimal(data.getString(key, "0")).setScale(2);
                } else {
                    account.vault = new BigDecimal(section.getString("vault", "0")).setScale(2);
                    account.points = section.getInt("points", 0);
                }
                if (account.vault.signum() < 0 || account.points < 0) {
                    plugin.getLogger().warning("Ignoring negative bank balance for " + key);
                    continue;
                }
                if (account.vault.signum() > 0 || account.points > 0) accounts.put(playerId, account);
            } catch (IllegalArgumentException | ArithmeticException exception) {
                plugin.getLogger().warning("Ignoring invalid bank balance entry '" + key + "': "
                        + exception.getMessage());
            }
        }
    }

    private boolean save() {
        File temporary = new File(dataFile.getParentFile(), dataFile.getName() + ".tmp");
        YamlConfiguration data = new YamlConfiguration();
        accounts.forEach((id, account) -> {
            ConfigurationSection section = data.createSection(id.toString());
            section.set("vault", account.vault.toPlainString());
            section.set("points", account.points);
        });
        try {
            if (!dataFile.getParentFile().exists() && !dataFile.getParentFile().mkdirs()) {
                throw new IOException("Could not create plugin data directory");
            }
            data.save(temporary);
            try {
                Files.move(temporary.toPath(), dataFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save bank balances: " + exception.getMessage());
            if (temporary.exists() && !temporary.delete()) {
                plugin.getLogger().warning("Could not delete temporary bank data file: " + temporary);
            }
            return false;
        }
    }

    private static final class Account {
        private BigDecimal vault = ZERO;
        private int points;
    }
}
