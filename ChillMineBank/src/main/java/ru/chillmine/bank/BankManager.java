package ru.chillmine.bank;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.ChatColor;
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
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private final ChillMineBank plugin;
    private final Economy economy;
    private final File dataFile;
    private final Map<UUID, BigDecimal> balances = new HashMap<>();

    BankManager(ChillMineBank plugin, Economy economy) {
        this.plugin = plugin;
        this.economy = economy;
        this.dataFile = new File(plugin.getDataFolder(), "balances.yml");
        load();
    }

    BigDecimal balance(Player player) {
        return balances.getOrDefault(player.getUniqueId(), ZERO);
    }

    String format(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    void showBalance(Player player) {
        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "На банковском счёте: "
                + ChatColor.GOLD + format(balance(player)) + plugin.currencySymbol());
    }

    boolean deposit(Player player, BigDecimal amount) {
        EconomyResponse debit = economy.withdrawPlayer(player, amount.doubleValue());
        if (!debit.transactionSuccess()) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось списать деньги: " + debit.errorMessage);
            return false;
        }

        UUID id = player.getUniqueId();
        BigDecimal previous = balance(player);
        balances.put(id, previous.add(amount));
        if (!save()) {
            restoreBalance(id, previous);
            EconomyResponse refund = economy.depositPlayer(player, amount.doubleValue());
            reportRollback(player, refund, "пополнения");
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить операцию; пополнение отменено.");
            return false;
        }

        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "Внесено "
                + ChatColor.GOLD + format(amount) + plugin.currencySymbol()
                + ChatColor.GREEN + ". Баланс: " + ChatColor.GOLD
                + format(balance(player)) + plugin.currencySymbol());
        return true;
    }

    boolean withdraw(Player player, BigDecimal amount) {
        UUID id = player.getUniqueId();
        BigDecimal previous = balance(player);
        if (previous.compareTo(amount) < 0) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "На счёте недостаточно средств.");
            return false;
        }

        EconomyResponse credit = economy.depositPlayer(player, amount.doubleValue());
        if (!credit.transactionSuccess()) {
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось выдать деньги: " + credit.errorMessage);
            return false;
        }

        balances.put(id, previous.subtract(amount));
        if (!save()) {
            restoreBalance(id, previous);
            EconomyResponse rollback = economy.withdrawPlayer(player, amount.doubleValue());
            reportRollback(player, rollback, "снятия");
            player.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить операцию; снятие отменено.");
            return false;
        }

        player.sendMessage(plugin.prefix() + ChatColor.GREEN + "Снято "
                + ChatColor.GOLD + format(amount) + plugin.currencySymbol()
                + ChatColor.GREEN + ". Баланс: " + ChatColor.GOLD
                + format(balance(player)) + plugin.currencySymbol());
        return true;
    }

    boolean transfer(Player sender, Player recipient, BigDecimal amount) {
        if (sender.getUniqueId().equals(recipient.getUniqueId())) {
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "Нельзя перевести деньги самому себе.");
            return false;
        }

        UUID senderId = sender.getUniqueId();
        UUID recipientId = recipient.getUniqueId();
        BigDecimal senderPrevious = balance(sender);
        BigDecimal recipientPrevious = balances.getOrDefault(recipientId, ZERO);
        if (senderPrevious.compareTo(amount) < 0) {
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "На счёте недостаточно средств.");
            return false;
        }

        balances.put(senderId, senderPrevious.subtract(amount));
        balances.put(recipientId, recipientPrevious.add(amount));
        if (!save()) {
            restoreBalance(senderId, senderPrevious);
            restoreBalance(recipientId, recipientPrevious);
            sender.sendMessage(plugin.prefix() + ChatColor.RED + "Не удалось сохранить перевод; операция отменена.");
            return false;
        }

        String formatted = format(amount) + plugin.currencySymbol();
        sender.sendMessage(plugin.prefix() + ChatColor.GREEN + "Переведено "
                + ChatColor.GOLD + formatted + ChatColor.GREEN + " игроку "
                + ChatColor.GOLD + recipient.getName() + ChatColor.GREEN + ".");
        recipient.sendMessage(plugin.prefix() + ChatColor.GREEN + "Получен перевод "
                + ChatColor.GOLD + formatted + ChatColor.GREEN + " от "
                + ChatColor.GOLD + sender.getName() + ChatColor.GREEN + ".");
        return true;
    }

    private void restoreBalance(UUID id, BigDecimal amount) {
        if (amount.signum() == 0) balances.remove(id);
        else balances.put(id, amount);
    }

    private void reportRollback(Player player, EconomyResponse response, String operation) {
        if (!response.transactionSuccess()) {
            plugin.getLogger().severe("Failed to roll back " + operation + " for "
                    + player.getUniqueId() + ": " + response.errorMessage);
            player.sendMessage(plugin.prefix() + ChatColor.DARK_RED
                    + "ВНИМАНИЕ: автоматический возврат не прошёл. Свяжись с администрацией.");
        }
    }

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : data.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                BigDecimal amount = new BigDecimal(data.getString(key, "0")).setScale(2);
                if (amount.signum() < 0) {
                    plugin.getLogger().warning("Ignoring negative bank balance for " + key);
                    continue;
                }
                if (amount.signum() > 0) balances.put(id, amount);
            } catch (IllegalArgumentException | ArithmeticException exception) {
                plugin.getLogger().warning("Ignoring invalid bank balance entry '" + key + "': "
                        + exception.getMessage());
            }
        }
    }

    private boolean save() {
        File temporary = new File(dataFile.getParentFile(), dataFile.getName() + ".tmp");
        YamlConfiguration data = new YamlConfiguration();
        balances.forEach((id, amount) -> {
            if (amount.signum() > 0) data.set(id.toString(), amount.toPlainString());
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
}
