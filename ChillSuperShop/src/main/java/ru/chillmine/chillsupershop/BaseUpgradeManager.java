package ru.chillmine.chillsupershop;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;

/** Persistent upgrades attached to furnaces placed from the shop. */
public final class BaseUpgradeManager implements Listener {
    private final ChillSuperShop plugin;
    private final NamespacedKey upgradeKey;

    public BaseUpgradeManager(ChillSuperShop plugin) {
        this.plugin = plugin;
        this.upgradeKey = new NamespacedKey(plugin, "furnace_upgrade");
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        String id = plugin.items().id(event.getItemInHand());
        if (id == null || (!id.equals("fast_furnace") && !id.equals("double_furnace"))) return;
        Block block = event.getBlockPlaced();
        if (block.getType() != Material.FURNACE || !(block.getState() instanceof TileState)) return;
        TileState state = (TileState) block.getState();
        state.getPersistentDataContainer().set(upgradeKey, PersistentDataType.STRING, id);
        state.update(true, false);
        event.getPlayer().sendMessage(id.equals("fast_furnace")
                ? "§aУстановлена скоростная печь: переплавка в 2 раза быстрее."
                : "§aУстановлена печь-удвоитель: результат переплавки ×2.");
    }

    @EventHandler
    public void onStartSmelt(FurnaceStartSmeltEvent event) {
        String upgrade = getUpgrade(event.getBlock());
        if ("fast_furnace".equals(upgrade)) {
            event.setTotalCookTime(Math.max(1, event.getTotalCookTime() / 2));
        }
    }

    @EventHandler
    public void onSmelt(FurnaceSmeltEvent event) {
        if (!"double_furnace".equals(getUpgrade(event.getBlock()))) return;
        ItemStack result = event.getResult().clone();
        int max = result.getMaxStackSize();
        result.setAmount(Math.min(max, result.getAmount() * 2));
        event.setResult(result);
    }

    private String getUpgrade(Block block) {
        if (!(block.getState() instanceof TileState)) return null;
        TileState state = (TileState) block.getState();
        return state.getPersistentDataContainer().get(upgradeKey, PersistentDataType.STRING);
    }
}
