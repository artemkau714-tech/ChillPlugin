package ru.chillmine.exchange;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.ItemStack;
import java.util.*;

public class ExchangeManager implements Listener {
    private final ChillMineExchange plugin;
    private final PriceManager prices;
    private final ShareManager shares;
    private final Economy economy;
    private final ExchangeGUI gui;
    private final AdminGUI admin;
    private final Map<UUID, String> selected = new HashMap<>();
    private final Set<UUID> awaitingPrice = new HashSet<>();

    public ExchangeManager(ChillMineExchange plugin, PriceManager prices, ShareManager shares, Economy economy) {
        this.plugin = plugin; this.prices = prices; this.shares = shares; this.economy = economy;
        gui = new ExchangeGUI(plugin); admin = new AdminGUI(plugin);
    }

    public void openMain(Player player) { gui.main(player); }
    public void openAdmin(Player player) { admin.open(player); }
    private String plain(String value) { return org.bukkit.ChatColor.stripColor(value); }

    @EventHandler public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = event.getView().getTitle();
        int slot = event.getRawSlot();

        if (title.equals(ExchangeGUI.MAIN)) {
            event.setCancelled(true);
            if (slot == 20) gui.resources(player);
            else if (slot == 22) gui.shares(player);
            else if (slot == 24) gui.history(player);
            return;
        }

        if (title.equals(ExchangeGUI.RESOURCES)) {
            event.setCancelled(true);
            if (slot == 49) { gui.main(player); return; }
            ItemStack item = event.getCurrentItem();
            if (slot < 45 && item != null && item.hasItemMeta()) {
                String resource = plain(item.getItemMeta().getDisplayName());
                selected.put(player.getUniqueId(), resource);
                gui.trade(player, resource);
            }
            return;
        }

        if (title.equals(ExchangeGUI.SHARES)) {
            event.setCancelled(true);
            if (slot == 49) { gui.main(player); return; }
            ItemStack item = event.getCurrentItem();
            if (slot < 45 && item != null && item.hasItemMeta()) {
                String resource = plain(item.getItemMeta().getDisplayName());
                int amount = shares.holdings(player.getUniqueId(), resource);
                if (amount <= 0) return;
                if (economy == null) { player.sendMessage("§cПродажа недоступна: Vault Economy не подключён."); return; }
                double payout = prices.getPrice(resource) * amount;
                if (!shares.remove(player.getUniqueId(), resource, amount)) return;
                economy.depositPlayer(player, payout);
                plugin.getData().addHistory(player.getUniqueId(), "§aПродажа: " + resource + " x" + amount + " за " + payout);
                player.sendMessage("§aПродано " + amount + " " + resource + " за " + payout + " монет.");
                gui.shares(player);
            }
            return;
        }

        if (title.equals(ExchangeGUI.HISTORY)) {
            event.setCancelled(true);
            if (slot == 49) gui.main(player);
            return;
        }

        if (title.equals(ExchangeGUI.TRADE)) {
            if (slot == 22 || slot >= 54) return;
            event.setCancelled(true);
            if (slot == 49) { gui.resources(player); return; }
            if (slot == 31) {
                ItemStack deposit = event.getInventory().getItem(22);
                String resource = selected.get(player.getUniqueId());
                if (deposit == null || deposit.getType() == Material.AIR) { player.sendMessage("§cПоложите ресурс в центральный слот."); return; }
                if (resource == null || !deposit.getType().name().equals(resource)) { player.sendMessage("§cВ слоте должен быть " + resource + "."); return; }
                int amount = deposit.getAmount();
                event.getInventory().setItem(22, null);
                shares.record(player.getUniqueId(), resource, amount);
                plugin.getData().addHistory(player.getUniqueId(), "§aВыпуск акций: " + resource + " x" + amount);
                player.sendMessage("§aВыпущены акции " + resource + " x" + amount + ".");
            }
            return;
        }

        if (title.equals(AdminGUI.TITLE)) {
            event.setCancelled(true);
            if (slot == 49) { prices.notifyChanges(); player.sendMessage("§aУведомления отправлены."); return; }
            ItemStack item = event.getCurrentItem();
            if (slot < 45 && item != null && item.hasItemMeta()) {
                String resource = plain(item.getItemMeta().getDisplayName());
                if (prices.getPrice(resource) > 0) { selected.put(player.getUniqueId(), resource); admin.edit(player, resource); }
            }
            return;
        }

        if (title.equals(AdminGUI.EDIT)) {
            event.setCancelled(true);
            String resource = selected.get(player.getUniqueId());
            if (resource == null) return;
            if (slot == 49) { admin.open(player); return; }
            if (slot == 20 || slot == 24) {
                double current = prices.getPrice(resource);
                prices.setPrice(resource, current * (slot == 20 ? 1.10 : 0.90));
                admin.edit(player, resource);
            } else if (slot == 22) {
                awaitingPrice.add(player.getUniqueId());
                player.closeInventory();
                player.sendMessage("§eВведите новую цену для " + resource + " в чат. Для отмены: cancel");
            } else if (slot == 40) {
                plugin.getData().save();
                player.sendMessage("§aЦена сохранена.");
                admin.open(player);
            }
        }
    }

    @EventHandler public void onDrag(InventoryDragEvent event) {
        String title = event.getView().getTitle();
        if (title.equals(ExchangeGUI.HISTORY)) {
            event.setCancelled(true);
            if (slot == 49) gui.main(player);
            return;
        }

        if (title.equals(ExchangeGUI.TRADE)) {
            for (int raw : event.getRawSlots()) if (raw != 22) { event.setCancelled(true); break; }
        } else if (title.equals(ExchangeGUI.MAIN) || title.equals(ExchangeGUI.RESOURCES) ||
                title.equals(ExchangeGUI.SHARES) || title.equals(AdminGUI.TITLE) || title.equals(AdminGUI.EDIT)) {
            event.setCancelled(true);
        }
    }

    @EventHandler public void onChat(AsyncPlayerChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!awaitingPrice.remove(id)) return;
        event.setCancelled(true);
        String input = event.getMessage();
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(id);
            if (player == null) return;
            if (input.equalsIgnoreCase("cancel")) { player.sendMessage("§cОтменено."); return; }
            String resource = selected.get(id);
            try {
                double value = Double.parseDouble(input);
                if (resource == null || !prices.setPrice(resource, value)) {
                    player.sendMessage("§cНекорректная цена."); return;
                }
                player.sendMessage("§aЦена установлена.");
                admin.edit(player, resource);
            } catch (NumberFormatException ex) {
                player.sendMessage("§cВведите корректное число.");
            }
        });
    }
}
