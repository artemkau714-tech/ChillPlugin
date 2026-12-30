package ru.chillmine.bank;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class ChillMineBank extends JavaPlugin implements CommandExecutor, Listener {
    private static final String PREFIX = ChatColor.AQUA + "[ChillMineBank] " + ChatColor.RESET;
    private BankManager bank;
    private BankAtmManager atms;
    private NamespacedKey actionKey;
    private final Map<UUID, BankManager.Currency> pendingTransfers = new ConcurrentHashMap<>();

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

        PointsWallet pointsWallet = null;
        if (getServer().getPluginManager().isPluginEnabled("PlayerPoints")) {
            try {
                Class<?> hook = Class.forName("ru.chillmine.bank.PlayerPointsWallet", true, getClassLoader());
                pointsWallet = (PointsWallet) hook.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException exception) {
                getLogger().severe("Could not initialize PlayerPoints integration: " + exception.getMessage());
                getServer().getPluginManager().disablePlugin(this);
                return;
            }
        }
        if (pointsWallet == null) getLogger().warning("PlayerPoints is not enabled; its account will be unavailable.");

        bank = new BankManager(this, registration.getProvider(), pointsWallet);
        atms = new BankAtmManager(this);
        actionKey = new NamespacedKey(this, "menu_action");
        Objects.requireNonNull(getCommand("bank"), "Missing /bank command in plugin.yml").setExecutor(this);
        Objects.requireNonNull(getCommand("bankadmin"), "Missing /bankadmin command in plugin.yml")
                .setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(atms, this);
        getLogger().info("ChillMineBank 0.3.0 enabled. PlayerPoints: " + bank.hasPoints());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("bankadmin")) return adminCommand(sender, args);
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

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if (subcommand.equals("balance")) {
            bank.showBalances(player);
            return true;
        }
        if (subcommand.equals("deposit") || subcommand.equals("withdraw")) {
            if (args.length != 3) {
                sendUsage(player);
                return true;
            }
            BankManager.Currency currency = parseCurrency(args[1]);
            BigDecimal amount = currency == null ? null : parseAmount(args[2], currency);
            if (!checkCurrency(player, currency) || amount == null) {
                if (amount == null && currency != null)
                    player.sendMessage(PREFIX + ChatColor.RED + amountError(currency));
                return true;
            }
            if (subcommand.equals("deposit")) bank.deposit(player, currency, amount);
            else bank.withdraw(player, currency, amount);
            return true;
        }
        if (subcommand.equals("transfer")) {
            if (args.length != 4) {
                sendUsage(player);
                return true;
            }
            BankManager.Currency currency = parseCurrency(args[1]);
            BigDecimal amount = currency == null ? null : parseAmount(args[3], currency);
            if (!checkCurrency(player, currency) || amount == null) {
                if (amount == null && currency != null)
                    player.sendMessage(PREFIX + ChatColor.RED + amountError(currency));
                return true;
            }
            Player recipient = Bukkit.getPlayerExact(args[2]);
            if (recipient == null) {
                player.sendMessage(PREFIX + ChatColor.RED + "Получатель должен быть в сети.");
                return true;
            }
            bank.transfer(player, recipient, currency, amount);
            return true;
        }
        sendUsage(player);
        return true;
    }

    private boolean adminCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("chillminebank.admin")) {
            sender.sendMessage(PREFIX + ChatColor.RED + "Нет прав.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(PREFIX + ChatColor.GREEN + "Конфигурация перезагружена.");
            return true;
        }
        if (args.length >= 2 && args[0].equalsIgnoreCase("giveatm")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(PREFIX + ChatColor.RED + "Игрок должен быть в сети.");
                return true;
            }
            int amount = 1;
            if (args.length == 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage(PREFIX + ChatColor.RED + "Количество должно быть от 1 до 64.");
                    return true;
                }
            } else if (args.length > 3) {
                sender.sendMessage(PREFIX + ChatColor.YELLOW + "Использование: /bankadmin giveatm <игрок> [количество]");
                return true;
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage(PREFIX + ChatColor.RED + "Количество должно быть от 1 до 64.");
                return true;
            }
            ItemStack atmItem;
            try {
                atmItem = atms.createAtmItem(amount);
            } catch (IllegalStateException exception) {
                sender.sendMessage(PREFIX + ChatColor.RED + exception.getMessage());
                getLogger().severe(exception.getMessage());
                return true;
            }
            target.getInventory().addItem(atmItem).values()
                    .forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
            sender.sendMessage(PREFIX + ChatColor.GREEN + "Выдано банкоматов: "
                    + amount + " игроку " + target.getName() + ".");
            target.sendMessage(PREFIX + ChatColor.GREEN + "Администратор выдал тебе банкомат. Поставь его, чтобы открыть банк.");
            return true;
        }
        sender.sendMessage(PREFIX + ChatColor.YELLOW + "Команды: /bankadmin giveatm <игрок> [количество], /bankadmin reload");
        return true;
    }

    private BankManager.Currency parseCurrency(String input) {
        switch (input.toLowerCase(Locale.ROOT)) {
            case "vault":
            case "coins":
            case "coin":
            case "монеты":
                return BankManager.Currency.VAULT;
            case "points":
            case "playerpoints":
            case "pp":
            case "rubles":
            case "ruble":
            case "рубли":
            case "руб":
                return BankManager.Currency.POINTS;
            default:
                return null;
        }
    }

    private boolean checkCurrency(Player player, BankManager.Currency currency) {
        if (currency == null) {
            player.sendMessage(PREFIX + ChatColor.RED + "Укажи валюту: coins или rubles.");
            return false;
        }
        if (currency == BankManager.Currency.POINTS && !bank.hasPoints()) {
            player.sendMessage(PREFIX + ChatColor.RED + "Счёт рублей недоступен: PlayerPoints не установлен или отключён.");
            return false;
        }
        return true;
    }

    private BigDecimal parseAmount(String input, BankManager.Currency currency) {
        try {
            BigDecimal amount = new BigDecimal(input);
            if (amount.signum() <= 0 || amount.compareTo(BigDecimal.valueOf(Double.MAX_VALUE)) > 0) return null;
            if (currency == BankManager.Currency.POINTS) {
                int points = amount.intValueExact();
                return points > 0 ? BigDecimal.valueOf(points) : null;
            }
            if (amount.scale() > 2) return null;
            return amount.setScale(2);
        } catch (NumberFormatException | ArithmeticException exception) {
            return null;
        }
    }

    private String amountError(BankManager.Currency currency) {
        return currency == BankManager.Currency.POINTS
                ? "Укажи целое положительное количество рублей."
                : "Укажи положительную сумму монет, максимум 2 знака после запятой.";
    }

    private void sendUsage(Player player) {
        player.sendMessage(PREFIX + ChatColor.YELLOW + "Команды банка:");
        player.sendMessage(ChatColor.GRAY + "/bank — открыть меню");
        player.sendMessage(ChatColor.GRAY + "/bank balance");
        player.sendMessage(ChatColor.GRAY + "/bank deposit <coins|rubles> <сумма>");
        player.sendMessage(ChatColor.GRAY + "/bank withdraw <coins|rubles> <сумма>");
        player.sendMessage(ChatColor.GRAY + "/bank transfer <coins|rubles> <игрок> <сумма>");
    }

    private void openMenu(Player player) {
        String title = color(getConfig().getString("settings.menu-title", "&8&lCHILLMINE BANK"));
        Inventory inventory = Bukkit.createInventory(null, 54, title);
        ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) inventory.setItem(slot, filler);
        }
        inventory.setItem(4, item(Material.GOLD_BLOCK, "&6&lCHILLMINE BANK",
                "&8━━━━━━━━━━━━━━━━━━━━",
                "&7Твои банковские счета:",
                "&6Монеты: &e" + bank.format(bank.balance(player.getUniqueId(), BankManager.Currency.VAULT))
                        + getConfig().getString("settings.currency-symbol", " ⛃"),
                bank.hasPoints() ? "&dРубли: &f"
                        + bank.format(bank.balance(player.getUniqueId(), BankManager.Currency.POINTS))
                        + " " + getConfig().getString("settings.points-symbol", "₽")
                        : "&cРубли: PlayerPoints не подключён",
                "&8━━━━━━━━━━━━━━━━━━━━"));

        addCurrencyControls(player, inventory, BankManager.Currency.VAULT, 11, 19, 20, 21, 22, 23,
                Material.GOLD_INGOT, "&6Монеты • Внести", "&eМонеты • Снять", "&6Перевод монет");
        if (bank.hasPoints()) {
            addCurrencyControls(player, inventory, BankManager.Currency.POINTS, 15, 28, 29, 30, 31, 32,
                    Material.EMERALD, "&dРубли • Внести", "&5Рубли • Снять", "&dПеревод рублей");
        } else {
            inventory.setItem(29, item(Material.BARRIER, "&cРубли недоступны",
                    "&7Для этой валюты нужен PlayerPoints."));
        }
        inventory.setItem(49, item(Material.REDSTONE, "&cЗакрыть меню", "&7Вернуться в игру"));
        player.openInventory(inventory);
    }

    private void addCurrencyControls(Player player, Inventory inventory, BankManager.Currency currency,
                                     int headerSlot, int depositSlotOne, int depositSlotTwo,
                                     int withdrawSlotOne, int withdrawSlotTwo, int transferSlot,
                                     Material depositIcon, String depositTitle, String withdrawTitle,
                                     String transferTitle) {
        String name = currency == BankManager.Currency.VAULT ? "Монеты" : "Рубли";
        String symbol = currency == BankManager.Currency.VAULT
                ? getConfig().getString("settings.currency-symbol", " ⛃")
                : " " + getConfig().getString("settings.points-symbol", "₽");
        inventory.setItem(headerSlot, item(currency == BankManager.Currency.VAULT
                        ? Material.GOLD_INGOT : Material.PRISMARINE_CRYSTALS,
                "&e&l" + name,
                "&7Баланс: &6" + bank.format(bank.balance(player.getUniqueId(), currency)) + symbol));
        List<Integer> values = getConfig().getIntegerList(currency == BankManager.Currency.VAULT
                ? "settings.vault-buttons" : "settings.points-buttons");
        int[] depositSlots = {depositSlotOne, depositSlotTwo};
        int[] withdrawSlots = {withdrawSlotOne, withdrawSlotTwo};
        for (int i = 0; i < Math.min(values.size(), depositSlots.length); i++) {
            int amount = values.get(i);
            if (amount <= 0) continue;
            String value = currency == BankManager.Currency.VAULT ? amount + symbol : amount + symbol;
            inventory.setItem(depositSlots[i], actionItem(depositIcon,
                    depositTitle + " " + value, "&7Нажми, чтобы внести.", "deposit:" + currency.name() + ":" + amount));
            inventory.setItem(withdrawSlots[i], actionItem(Material.GOLD_INGOT,
                    withdrawTitle + " " + value, "&7Нажми, чтобы снять.", "withdraw:" + currency.name() + ":" + amount));
        }
        inventory.setItem(transferSlot, actionItem(Material.WRITABLE_BOOK, transferTitle,
                "&7Нажми, чтобы ввести игрока и сумму.",
                "transfer:" + currency.name()));
    }

    private ItemStack actionItem(Material material, String name, String lore, String action) {
        ItemStack stack = item(material, name, lore);
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onAtmInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null
                || !atms.isAtm(event.getClickedBlock())) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("chillminebank.use")) {
            player.sendMessage(PREFIX + ChatColor.RED + "У тебя нет доступа к банку.");
            return;
        }
        openMenu(player);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        if (!isBankMenu(event.getView().getTitle())) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        Player player = (Player) event.getWhoClicked();
        if (event.getRawSlot() == 49) {
            player.closeInventory();
            return;
        }
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        String action = clicked.getItemMeta().getPersistentDataContainer()
                .get(actionKey, PersistentDataType.STRING);
        if (action == null) return;
        String[] parts = action.split(":");
        BankManager.Currency currency = parts.length > 1
                ? parseCurrency(parts[1]) : null;
        if (action.startsWith("transfer:")) {
            BankManager.Currency transferCurrency = parseCurrency(parts[1]);
            if (!checkCurrency(player, transferCurrency)) return;
            pendingTransfers.put(player.getUniqueId(), transferCurrency);
            player.closeInventory();
            player.sendMessage(PREFIX + ChatColor.YELLOW
                    + "Введи в чат: <игрок> <сумма> для перевода "
                    + (transferCurrency == BankManager.Currency.VAULT ? "монет" : "рублей") + ". Для отмены введи cancel.");
            return;
        }
        if (parts.length != 3 || currency == null || !checkCurrency(player, currency)) return;
        BigDecimal amount = parseAmount(parts[2], currency);
        if (amount == null) return;
        if (parts[0].equals("deposit")) bank.deposit(player, currency, amount);
        else if (parts[0].equals("withdraw")) bank.withdraw(player, currency, amount);
        openMenu(player);
    }

    @EventHandler
    public void onMenuDrag(InventoryDragEvent event) {
        if (isBankMenu(event.getView().getTitle())) event.setCancelled(true);
    }

    @EventHandler
    public void onTransferChat(AsyncPlayerChatEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        BankManager.Currency currency = pendingTransfers.remove(playerId);
        if (currency == null) return;
        event.setCancelled(true);
        String input = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> {
            Player sender = Bukkit.getPlayer(playerId);
            if (sender == null) return;
            if (input.equalsIgnoreCase("cancel")) {
                sender.sendMessage(PREFIX + ChatColor.YELLOW + "Перевод отменён.");
                return;
            }
            String[] parts = input.split("\\s+");
            if (parts.length != 2) {
                sender.sendMessage(PREFIX + ChatColor.RED + "Формат: <игрок> <сумма>. Перевод отменён.");
                return;
            }
            Player recipient = Bukkit.getPlayerExact(parts[0]);
            if (recipient == null) {
                sender.sendMessage(PREFIX + ChatColor.RED + "Получатель должен быть в сети.");
                return;
            }
            BigDecimal amount = parseAmount(parts[1], currency);
            if (amount == null) {
                sender.sendMessage(PREFIX + ChatColor.RED + amountError(currency));
                return;
            }
            bank.transfer(sender, recipient, currency, amount);
        });
    }

    private boolean isBankMenu(String title) {
        return title.equals(color(getConfig().getString("settings.menu-title", "&8ChillMine Bank")));
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(color(name));
        if (lore.length > 0) {
            meta.setLore(Arrays.stream(lore).map(this::color).collect(Collectors.toList()));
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

    String pointsSymbol() {
        return getConfig().getString("settings.points-symbol", "PP");
    }
}
