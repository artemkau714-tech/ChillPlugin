package ru.chillmine.exchange;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class ChillMineExchange extends JavaPlugin implements CommandExecutor {
    private DataManager data;
    private PriceManager prices;
    private ShareManager shares;
    private ExchangeManager exchange;
    private Economy economy;

    @Override public void onEnable() {
        saveDefaultConfig();
        data = new DataManager(this);
        data.load();
        prices = new PriceManager(this, data);
        shares = new ShareManager(this, data, prices);
        setupEconomy();
        exchange = new ExchangeManager(this, prices, shares, economy);
        getCommand("exchange").setExecutor(this);
        Bukkit.getPluginManager().registerEvents(exchange, this);
        getLogger().info("[ChillMineExchange] Плагин включён.");
    }

    @Override public void onDisable() { if (data != null) data.save(); }

    private void setupEconomy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) economy = rsp.getProvider();
        if (economy == null) getLogger().warning("[ChillMineExchange] Vault Economy не найден. Продажа отключена.");
    }

    public Economy getEconomy() { return economy; }
    public PriceManager getPrices() { return prices; }
    public ShareManager getShares() { return shares; }
    public DataManager getData() { return data; }
    public ExchangeManager getExchange() { return exchange; }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player p) exchange.openMain(p);
            else sender.sendMessage("Эта команда доступна игроку.");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "admin" -> {
                if (!sender.hasPermission("exchange.admin")) { sender.sendMessage("§cНет прав."); return true; }
                if (sender instanceof Player p) exchange.openAdmin(p);
                else sender.sendMessage("Только игрок.");
            }
            case "reload" -> {
                if (!sender.hasPermission("exchange.reload")) { sender.sendMessage("§cНет прав."); return true; }
                reloadConfig(); data.load();
                sender.sendMessage("§aКонфигурация и данные перезагружены.");
            }
            case "setprice" -> {
                if (!sender.hasPermission("exchange.admin")) { sender.sendMessage("§cНет прав."); return true; }
                if (args.length != 3) { sender.sendMessage("§e/exchange setprice <MATERIAL> <price>"); return true; }
                try {
                    double value = Double.parseDouble(args[2]);
                    if (!prices.setPrice(args[1], value)) sender.sendMessage("§cНеизвестный материал или неверная цена.");
                    else sender.sendMessage("§aЦена обновлена. Используйте /exchange notify.");
                } catch (NumberFormatException ex) { sender.sendMessage("§cЦена должна быть числом."); }
            }
            case "notify" -> {
                if (!sender.hasPermission("exchange.admin")) { sender.sendMessage("§cНет прав."); return true; }
                prices.notifyChanges(); sender.sendMessage("§aУведомления отправлены.");
            }
            case "history" -> {
                if (args.length > 1 && !sender.hasPermission("exchange.admin")) { sender.sendMessage("§cНет прав."); return true; }
                UUID id = sender instanceof Player p ? p.getUniqueId() : null;
                if (args.length > 1) {
                    Player target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) { sender.sendMessage("§cИгрок должен быть онлайн."); return true; }
                    id = target.getUniqueId();
                }
                if (id == null) { sender.sendMessage("§cУкажите онлайн-игрока."); return true; }
                for (String line : data.getHistory(id, 20)) sender.sendMessage(line);
            }
            default -> sender.sendMessage("§e/exchange | admin | reload | setprice <MATERIAL> <price> | notify | history [player]");
        }
        return true;
    }
}
