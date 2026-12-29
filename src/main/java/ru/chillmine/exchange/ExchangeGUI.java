package ru.chillmine.exchange;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.Arrays;

public class ExchangeGUI {
    public static final String MAIN = "§8ChillMine §7| §bБиржа";
    public static final String RESOURCES = "§8Биржа §7| §bРесурсы";
    public static final String SHARES = "§8Биржа §7| §bМои акции";
    public static final String TRADE = "§8Биржа §7| §bОперация";
    private final ChillMineExchange plugin;
    public ExchangeGUI(ChillMineExchange plugin) { this.plugin = plugin; }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name); meta.setLore(Arrays.asList(lore));
        stack.setItemMeta(meta); return stack;
    }

    public void main(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, MAIN);
        inv.setItem(20, item(Material.DIAMOND, "§bРесурсы", "§7Котировки и выпуск акций"));
        inv.setItem(22, item(Material.PAPER, "§eМои акции", "§7Ваш инвестиционный портфель"));
        inv.setItem(24, item(Material.BOOK, "§aИстория", "§7Последние сделки"));
        player.openInventory(inv);
    }

    public void resources(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, RESOURCES);
        int slot = 0;
        for (var entry : plugin.getPrices().getPrices().entrySet()) {
            Material material = Material.matchMaterial(entry.getKey());
            if (material == null || slot >= 45) continue;
            inv.setItem(slot++, item(material, "§f" + entry.getKey(),
                "§7Цена за 1 шт: §e" + entry.getValue(),
                "§7Динамика: " + plugin.getPrices().arrow(entry.getKey()),
                "§aНажмите для выпуска акций"));
        }
        inv.setItem(49, item(Material.ARROW, "§cНазад"));
        player.openInventory(inv);
    }

    public void shares(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, SHARES);
        int slot = 0;
        for (var entry : plugin.getShares().all(player.getUniqueId()).entrySet()) {
            if (slot >= 45) break;
            inv.setItem(slot++, item(Material.PAPER, "§b" + entry.getKey(),
                "§7Количество: §e" + entry.getValue(),
                "§7Стоимость: §a" + plugin.getPrices().getPrice(entry.getKey()) * entry.getValue(),
                "§eНажмите для продажи"));
        }
        inv.setItem(49, item(Material.ARROW, "§cНазад"));
        player.openInventory(inv);
    }

    public void trade(Player player, String resource) {
        Inventory inv = Bukkit.createInventory(null, 54, TRADE);
        Material material = Material.matchMaterial(resource);
        if (material != null) inv.setItem(4, item(material, "§b" + resource,
            "§7Цена за единицу: §e" + plugin.getPrices().getPrice(resource)));
        inv.setItem(13, item(Material.BARRIER, "§eСлот ресурсов", "§7Положите сюда ресурс"));
        inv.setItem(31, item(Material.EMERALD, "§aВыпустить акции", "§7Нажмите после внесения ресурсов"));
        inv.setItem(49, item(Material.ARROW, "§cНазад"));
        player.openInventory(inv);
    }
}
