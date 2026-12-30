package ru.chillmine.chillsupershop;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

public final class ChillSuperShop extends JavaPlugin {
    private Economy economy;
    private ItemManager itemManager;
    private ShopManager shopManager;
    private AbilityManager abilityManager;

    @Override public void onEnable() {
        saveDefaultConfig();
        if (!setupEconomy()) {
            getLogger().severe("Vault economy не найден. Магазин отключён.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        itemManager = new ItemManager(this);
        shopManager = new ShopManager(this);
        abilityManager = new AbilityManager(this);
        BaseUpgradeManager baseUpgradeManager = new BaseUpgradeManager(this);
        getCommand("shop_super").setExecutor(new ShopCommand(this));
        getServer().getPluginManager().registerEvents(shopManager, this);
        getServer().getPluginManager().registerEvents(abilityManager, this);
        getServer().getPluginManager().registerEvents(baseUpgradeManager, this);
        getLogger().info("ChillSuperShop v1.3.0 включён. Предметов: " + itemManager.getItemIds().size());
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) return false;
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }
    public Economy economy() { return economy; }
    public ItemManager items() { return itemManager; }
    public ShopManager shop() { return shopManager; }
}
