package ru.chillmine.bank;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Arrays;

final class BankAtmManager implements Listener {
    private final ChillMineBank plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey blockKey;

    BankAtmManager(ChillMineBank plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "atm_item");
        this.blockKey = new NamespacedKey(plugin, "atm_block");
    }

    ItemStack createAtmItem(int amount) {
        Material material = Material.matchMaterial(plugin.getConfig().getString("atm.material", "ENDER_CHEST"));
        if (material == null || !material.isBlock() || material == Material.AIR) {
            throw new IllegalStateException("atm.material must be a placeable block material");
        }
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.GOLD + "Банкомат ChillMine");
        meta.setLore(Arrays.asList(ChatColor.GRAY + "Поставь блок для доступа к банку.",
                ChatColor.DARK_GRAY + "ChillMineBank"));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    boolean isAtm(Block block) {
        BlockState state = block.getState();
        if (!(state instanceof TileState)) return false;
        return ((TileState) state).getPersistentDataContainer().has(blockKey, PersistentDataType.BYTE);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (item == null || !item.hasItemMeta()
                || !item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE)) return;
        BlockState state = event.getBlockPlaced().getState();
        if (!(state instanceof TileState)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(plugin.prefix() + ChatColor.RED
                    + "Выбранный материал ATM не поддерживает хранение метки. Проверь atm.material.");
            return;
        }
        TileState tile = (TileState) state;
        tile.getPersistentDataContainer().set(blockKey, PersistentDataType.BYTE, (byte) 1);
        tile.update(true, false);
        event.getPlayer().sendMessage(plugin.prefix() + ChatColor.GREEN + "Банкомат установлен.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!isAtm(event.getBlock())) return;
        if (event.getPlayer().hasPermission("chillminebank.admin")) {
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(),
                    createAtmItem(1));
            event.setDropItems(false);
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(plugin.prefix() + ChatColor.RED
                + "Банкомат может сломать только администратор.");
    }
}
