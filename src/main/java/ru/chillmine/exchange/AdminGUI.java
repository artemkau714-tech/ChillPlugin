package ru.chillmine.exchange;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Arrays;
import java.util.Map;

public class AdminGUI {
    public static final String TITLE = "§0ChillMine §8» §cПанель администратора";
    public static final String EDIT = "§0Биржа §8» §cУправление ценой";
    private static final int[] SLOTS = {
        10,11,12,13,14,15,16,19,20,21,22,23,24,25,
        28,29,30,31,32,33,34,37,38,39,40,41,42,43
    };
    private final ChillMineExchange plugin;
    public AdminGUI(ChillMineExchange plugin) { this.plugin = plugin; }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name); meta.setLore(Arrays.asList(lore));
        stack.setItemMeta(meta); return stack;
    }

    private void frame(Inventory inv) {
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, item(Material.GRAY_STAINED_GLASS_PANE, "§8 "));
            inv.setItem(45 + i, item(Material.GRAY_STAINED_GLASS_PANE, "§8 "));
        }
        for (int row = 1; row < 5; row++) {
            inv.setItem(row * 9, item(Material.GRAY_STAINED_GLASS_PANE, "§8 "));
            inv.setItem(row * 9 + 8, item(Material.GRAY_STAINED_GLASS_PANE, "§8 "));
        }
    }

    public void open(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE);
        frame(inv);
        inv.setItem(4, item(Material.REDSTONE, "§c§lУПРАВЛЕНИЕ БИРЖЕЙ",
            "§7Выберите ресурс для настройки цены."));
        int index = 0;
        for (Map.Entry<String, Double> entry : plugin.getPrices().getPrices().entrySet()) {
            if (index >= SLOTS.length) break;
            Material material = Material.matchMaterial(entry.getKey());
            if (material != null) inv.setItem(SLOTS[index++], item(material, "§f§l" + entry.getKey(),
                "§7Текущая цена: §e" + entry.getValue(),
                "§a➜ Нажмите для редактирования"));
        }
        inv.setItem(45, item(Material.BARRIER, "§cЗакрыть"));
        inv.setItem(49, item(Material.BELL, "§e§lУВЕДОМИТЬ ИГРОКОВ",
            "§7Разослать изменения котировок."));
        player.openInventory(inv);
    }

    public void edit(Player player, String resource) {
        Inventory inv = Bukkit.createInventory(null, 54, EDIT);
        frame(inv);
        Material material = Material.matchMaterial(resource);
        if (material == null) material = Material.PAPER;
        inv.setItem(4, item(material, "§b§l" + resource,
            "§7Текущая цена: §e" + plugin.getPrices().getPrice(resource),
            "§7Предыдущая цена: §f" + plugin.getPrices().getPrevious(resource)));
        inv.setItem(20, item(Material.LIME_DYE, "§a§l+10%",
            "§7Повысить текущую цену на 10%."));
        inv.setItem(22, item(Material.PAPER, "§e§lРУЧНАЯ ЦЕНА",
            "§7Введите новое значение в чат."));
        inv.setItem(24, item(Material.RED_DYE, "§c§l-10%",
            "§7Понизить текущую цену на 10%."));
        inv.setItem(40, item(Material.EMERALD, "§a§lСОХРАНИТЬ",
            "§7Записать изменения в data.yml."));
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7К списку ресурсов"));
        player.openInventory(inv);
    }
}
