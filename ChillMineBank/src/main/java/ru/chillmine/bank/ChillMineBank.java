package ru.chillmine.bank;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class ChillMineBank extends JavaPlugin implements CommandExecutor, Listener {
    private static final String PREFIX = ChatColor.AQUA + "[ChillMineBank] " + ChatColor.RESET;
    private BankManager bank;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        RegisteredServiceProvider<Economy> registration =
                getServer().getServicesManager().getRegistration(Economy.class);
        if (registration == null || registration.getProvider() == null) {
            getLogger().severe("Vault Economy provider not found; disabling ChillMineBank.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        bank = new BankManager(this, registration.getProvider());
        Objects.requireNonNull(getCommand("bank"), "Missing /bank command in plugin.yml")
                .setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("ChillMineBank 0.1.0 enabled.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("This command is only available to players.");
            return true;
        }

        Player player = (Player) sender;
        if (!player.hasPermission("chillminebank.use")) {
            player.sendMessage(PREFIX + ChatColor.RED + "У тебя нет доступа к банку.");
            return true;
        }

        if (args.length == 0) {
            openMenu(player);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "balance":
                bank.showBalance(player);
                return true;
            case "deposit":
            case "withdraw":
                if (args.length != 2) {
                    sendUsage(player);
                    return true;
                }
                BigDecimal amount = parseAmount(args[1]);
                if (amount == null) {
                    player.sendMessage(PREFIX + ChatColor.RED + "Укажи положительную сумму, максимум 2 знака после запятой.");
                    return true;
                }
                if (args[0].equalsIgnoreCase("deposit")) {
                    bank.deposit(player, amount);
                } else {
                    bank.withdraw(player, amount);
                }
                return true;
            case "transfer":
                if (args.length != 3) {
                    sendUsage(player);
                    return true;
                }
                Player recipient = Bukkit.getPlayerExact(args[1]);
                if (recipient == null) {
                    player.sendMessage(PREFIX + ChatColor.RED + "Получатель должен быть в сети.");
                    return true;
                }
                BigDecimal transferAmount = parseAmount(args[2]);
                if (transferAmount == null) {
                    player.sendMessage(PREFIX + ChatColor.RED + "Укажи положительную сумму, максимум 2 знака после запятой.");
                    return true;
                }
                bank.transfer(player, recipient, transferAmount);
                return true;
            default:
                sendUsage(player);
                return true;
        }
    }

    private BigDecimal parseAmount(String input) {
        try {
            BigDecimal amount = new BigDecimal(input);
            if (amount.scale() > 2 || amount.signum() <= 0
                    || amount.compareTo(BigDecimal.valueOf(Double.MAX_VALUE)) > 0) {
                return null;
            }
            return amount.setScale(2);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void sendUsage(Player player) {
        player.sendMessage(PREFIX + ChatColor.YELLOW + "Команды банка:");
        player.sendMessage(ChatColor.GRAY + "/bank — открыть меню");
        player.sendMessage(ChatColor.GRAY + "/bank balance");
        player.sendMessage(ChatColor.GRAY + "/bank deposit <сумма>");
        player.sendMessage(ChatColor.GRAY + "/bank withdraw <сумма>");
        player.sendMessage(ChatColor.GRAY + "/bank transfer <игрок> <сумма>");
    }

    private void openMenu(Player player) {
        String title = color(getConfig().getString("settings.menu-title", "&8ChillMine Bank"));
        Inventory inventory = Bukkit.createInventory(null, 27, title);
        String symbol = getConfig().getString("settings.currency-symbol", "$");
        inventory.setItem(4, item(Material.GOLD_INGOT, "&6&lБАНКОВСКИЙ СЧЁТ",
                "&7Баланс: &e" + bank.format(bank.balance(player)) + symbol,
                "&7Деньги хранятся отдельно от кошелька."));

        List<Integer> deposits = getConfig().getIntegerList("settings.deposit-buttons");
        List<Integer> withdrawals = getConfig().getIntegerList("settings.withdraw-buttons");
        int[] depositSlots = {11, 12};
        int[] withdrawSlots = {14, 15};
        for (int i = 0; i < Math.min(deposits.size(), depositSlots.length); i++) {
            int value = deposits.get(i);
            inventory.setItem(depositSlots[i], item(Material.EMERALD,
                    "&aПоложить " + value + symbol, "&7Нажми, чтобы внести деньги."));
        }
        for (int i = 0; i < Math.min(withdrawals.size(), withdrawSlots.length); i++) {
            int value = withdrawals.get(i);
            inventory.setItem(withdrawSlots[i], item(Material.GOLD_INGOT,
                    "&eСнять " + value + symbol, "&7Нажми, чтобы снять деньги."));
        }
        inventory.setItem(22, item(Material.WRITABLE_BOOK, "&bПеревод игроку",
                "&7Используй: &f/bank transfer <игрок> <сумма>",
                "&7Переводы между онлайн-игроками без комиссии."));
        inventory.setItem(26, item(Material.BARRIER, "&cЗакрыть"));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        String title = color(getConfig().getString("settings.menu-title", "&8ChillMine Bank"));
        if (!title.equals(event.getView().getTitle())) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        if (event.getRawSlot() == 26) {
            event.getWhoClicked().closeInventory();
            return;
        }

        Player player = (Player) event.getWhoClicked();
        if (event.getRawSlot() == 11 || event.getRawSlot() == 12) {
            List<Integer> values = getConfig().getIntegerList("settings.deposit-buttons");
            int index = event.getRawSlot() - 11;
            if (index < values.size() && values.get(index) > 0)
                bank.deposit(player, BigDecimal.valueOf(values.get(index)).setScale(2));
        } else if (event.getRawSlot() == 14 || event.getRawSlot() == 15) {
            List<Integer> values = getConfig().getIntegerList("settings.withdraw-buttons");
            int index = event.getRawSlot() - 14;
            if (index < values.size() && values.get(index) > 0)
                bank.withdraw(player, BigDecimal.valueOf(values.get(index)).setScale(2));
        }
        openMenu(player);
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(color(name));
        if (lore.length > 0) {
            meta.setLore(Arrays.asList(lore).stream().map(this::color).collect(java.util.stream.Collectors.toList()));
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private String color(String value) {
        return ChatColor.translateAlternateColorCodes('&', value);
    }

    String prefix() {
        return PREFIX;
    }

    String currencySymbol() {
        return getConfig().getString("settings.currency-symbol", "$");
    }
}
