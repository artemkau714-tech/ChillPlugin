package ru.chillmine.exchange;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class ExchangeGUI {
    public static final String MAIN = "§0ChillMine §8» §bБиржа";
    public static final String RESOURCES = "§0Биржа §8» §bРынок ресурсов";
    public static final String SHARES = "§0Биржа §8» §bМой портфель";
    public static final String HISTORY = "§0Биржа §8» §bИстория сделок";
    public static final String TRADE = "§0Биржа §8» §bВыпуск акций";

    private final ChillMineExchange plugin;
    private static final int[] MARKET_SLOTS = {
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34,
        37, 38, 39, 40, 41, 42, 43
    };

    public ExchangeGUI(ChillMineExchange plugin) { this.plugin = plugin; }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack pane(String name) {
        return item(Material.GRAY_STAINED_GLASS_PANE, name);
    }

    private void frame(Inventory inv) {
        for (int slot = 0; slot < 9; slot++) {
            inv.setItem(slot, pane("§8 "));
            inv.setItem(45 + slot, pane("§8 "));
        }
        for (int row = 1; row < 5; row++) {
            inv.setItem(row * 9, pane("§8 "));
            inv.setItem(row * 9 + 8, pane("§8 "));
        }
    }

    private void footer(Inventory inv) {
        inv.setItem(45, item(Material.BARRIER, "§cЗакрыть", "§7Закрыть меню биржи"));
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7Вернуться в главное меню"));
        inv.setItem(53, item(Material.BOOK, "§bChillMine Exchange", "§7Рынок ресурсов сервера"));
    }

    public void main(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, MAIN);
        frame(inv);
        inv.setItem(20, item(Material.DIAMOND, "§bРЫНОК РЕСУРСОВ",
            "§8━━━━━━━━━━━━━━━━",
            "§7Следите за котировками",
            "§7и выпускайте акции ресурсов.",
            "",
            "§a➜ Нажмите, чтобы открыть"));
        inv.setItem(22, item(Material.FILLED_MAP, "§eМОЙ ПОРТФЕЛЬ",
            "§8━━━━━━━━━━━━━━━━",
            "§7Ваши купленные акции",
            "§7и их текущая стоимость.",
            "",
            "§a➜ Нажмите, чтобы открыть"));
        inv.setItem(24, item(Material.WRITABLE_BOOK, "§dИСТОРИЯ СДЕЛОК",
            "§8━━━━━━━━━━━━━━━━",
            "§7Последние операции",
            "§7на вашей бирже.",
            "",
            "§a➜ Нажмите, чтобы открыть"));
        inv.setItem(4, item(Material.NETHER_STAR, "§b§lCHILLMINE EXCHANGE",
            "§7Добро пожаловать на биржу!",
            "§8Покупайте. Храните. Продавайте."));
        inv.setItem(49, item(Material.BARRIER, "§cЗакрыть меню"));
        player.openInventory(inv);
    }

    public void resources(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, RESOURCES);
        frame(inv);
        inv.setItem(4, item(Material.COMPASS, "§b§lКОТИРОВКИ РЫНКА",
            "§7Нажмите на ресурс, чтобы",
            "§7перейти к выпуску акций."));
        int index = 0;
        for (Map.Entry<String, Double> entry : plugin.getPrices().getPrices().entrySet()) {
            if (index >= MARKET_SLOTS.length) break;
            Material material = Material.matchMaterial(entry.getKey());
            if (material == null) continue;
            String arrow = plugin.getPrices().arrow(entry.getKey());
            double previous = plugin.getPrices().getPrevious(entry.getKey());
            double current = entry.getValue();
            String trend = current > previous ? "§aРост" : current < previous ? "§cПадение" : "§7Без изменений";
            inv.setItem(MARKET_SLOTS[index++], item(material, "§f§l" + entry.getKey(),
                "§8━━━━━━━━━━━━━━━━",
                "§7Цена за 1 шт.: §e" + String.format(java.util.Locale.US, "%.2f", current),
                "§7Динамика: " + arrow + " " + trend,
                "§7Прошлая цена: §f" + String.format(java.util.Locale.US, "%.2f", previous),
                "",
                "§a➜ Нажмите для выпуска акций"));
        }
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7В главное меню"));
        player.openInventory(inv);
    }

    public void shares(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, SHARES);
        frame(inv);
        inv.setItem(4, item(Material.FILLED_MAP, "§e§lМОЙ ИНВЕСТИЦИОННЫЙ ПОРТФЕЛЬ",
            "§7Ваши активы и их текущая оценка."));
        int index = 0;
        double total = 0;
        for (Map.Entry<String, Integer> entry : plugin.getShares().all(player.getUniqueId()).entrySet()) {
            if (index >= MARKET_SLOTS.length) break;
            double value = plugin.getPrices().getPrice(entry.getKey()) * entry.getValue();
            total += value;
            Material material = Material.matchMaterial(entry.getKey());
            if (material == null) material = Material.PAPER;
            inv.setItem(MARKET_SLOTS[index++], item(material, "§b§l" + entry.getKey(),
                "§8━━━━━━━━━━━━━━━━",
                "§7Количество акций: §e" + entry.getValue(),
                "§7Текущая цена: §e" + plugin.getPrices().getPrice(entry.getKey()),
                "§7Стоимость пакета: §a" + String.format(java.util.Locale.US, "%.2f", value),
                "",
                "§c➜ Нажмите, чтобы продать всё"));
        }
        inv.setItem(4, item(Material.GOLD_INGOT, "§e§lМОЙ ПОРТФЕЛЬ",
            "§7Суммарная стоимость: §a" + String.format(java.util.Locale.US, "%.2f", total),
            "§7Выберите ресурс ниже, чтобы продать."));
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7В главное меню"));
        player.openInventory(inv);
    }

    public void history(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, HISTORY);
        frame(inv);
        inv.setItem(4, item(Material.WRITABLE_BOOK, "§d§lИСТОРИЯ ОПЕРАЦИЙ",
            "§7Последние 20 сделок вашего аккаунта."));
        List<String> lines = plugin.getData().getHistory(player.getUniqueId(), 20);
        int[] slots = {10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40};
        for (int i = 0; i < lines.size() && i < slots.length; i++) {
            inv.setItem(slots[i], item(Material.PAPER, "§fСделка #" + (i + 1),
                "§7" + lines.get(i), "", "§8ChillMine Exchange"));
        }
        if (lines.isEmpty()) {
            inv.setItem(22, item(Material.BARRIER, "§cПока нет сделок",
                "§7Ваши операции появятся здесь."));
        }
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7В главное меню"));
        player.openInventory(inv);
    }

    public void trade(Player player, String resource) {
        Inventory inv = Bukkit.createInventory(null, 54, TRADE);
        frame(inv);
        Material material = Material.matchMaterial(resource);
        if (material == null) material = Material.PAPER;
        inv.setItem(4, item(material, "§b§lВЫПУСК АКЦИЙ: " + resource,
            "§7Цена за 1 единицу: §e" + plugin.getPrices().getPrice(resource),
            "§7Положите ресурс в центральный слот."));
        inv.setItem(20, item(Material.CHEST, "§eВаши ресурсы",
            "§7Перетащите предметы",
            "§7в пустой центральный слот."));
        // Slot 22 intentionally stays empty: players can place their resource there.
        inv.setItem(24, item(Material.PAPER, "§bБудущие акции",
            "§7Количество акций будет",
            "§7равно числу внесённых предметов."));
        inv.setItem(31, item(Material.EMERALD, "§a§lВЫПУСТИТЬ АКЦИИ",
            "§7Подтвердить внесение ресурсов."));
        inv.setItem(49, item(Material.ARROW, "§fНазад", "§7К списку ресурсов"));
        player.openInventory(inv);
    }
}
