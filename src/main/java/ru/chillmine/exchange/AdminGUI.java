package ru.chillmine.exchange;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.Arrays;

public class AdminGUI {
    public static final String TITLE = "§8ChillMine §7| §cАдмин биржи";
    public static final String EDIT = "§8Биржа §7| §cЦена ресурса";
    private final ChillMineExchange plugin;
    public AdminGUI(ChillMineExchange plugin) { this.plugin = plugin; }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta(); meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore)); stack.setItemMeta(meta); return stack;
    }

    public void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE);
        int slot = 0;
        for (var entry : plugin.getPrices().getPrices().entrySet()) {
            Material material = Material.matchMaterial(entry.getKey());
            if (material != null && slot < 45)
                inv.setItem(slot++, item(material, "§f" + entry.getKey(), "§7Цена: §e" + entry.getValue(), "§aНажмите для настройки"));
        }
        inv.setItem(49, item(Material.BELL, "§eУведомить игроков"));
        player.openInventory(inv);
    }

    public void edit(Player player, String resource) {
        Inventory inv = Bukkit.createInventory(null, 54, EDIT);
        inv.setItem(4, item(Material.PAPER, "§b" + resource, "§7Текущая цена: §e" + plugin.getPrices().getPrice(resource)));
        inv.setItem(20, item(Material.LIME_DYE, "§aПовысить на 10%"));
        inv.setItem(22, item(Material.RED_DYE, "§cПонизить на 10%"));
        inv.setItem(24, item(Material.WRITABLE_BOOK, "§eУстановить вручную", "§7Введите цену в чат"));
        inv.setItem(40, item(Material.EMERALD, "§aСохранить"));
        inv.setItem(49, item(Material.ARROW, "§cНазад"));
        player.openInventory(inv);
    }
}
