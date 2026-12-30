package ru.chillmine.chillsupershop;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Furnace;
import org.bukkit.block.TileState;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.NamespacedKey;
import org.bukkit.Bukkit;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/** Persistent upgrades attached to furnaces placed from the shop. */
public final class BaseUpgradeManager implements Listener {
    private final ChillSuperShop plugin;
    private final NamespacedKey upgradeKey;
    private final Set<Block> fastFurnaces = new HashSet<>();

    public BaseUpgradeManager(ChillSuperShop plugin) {
        this.plugin = plugin;
        this.upgradeKey = new NamespacedKey(plugin, "furnace_upgrade");
        for (World world : Bukkit.getWorlds())
            for (Chunk chunk : world.getLoadedChunks()) trackChunk(chunk);
        Bukkit.getScheduler().runTaskTimer(plugin, this::speedFurnaces, 1L, 1L);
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
        if (id.equals("fast_furnace")) fastFurnaces.add(block);
        event.getPlayer().sendMessage(id.equals("fast_furnace")
                ? "§aУстановлена скоростная печь: переплавка в 2 раза быстрее."
                : "§aУстановлена печь-удвоитель: результат переплавки ×2.");
    }

    @EventHandler public void onChunkLoad(ChunkLoadEvent event) {
        trackChunk(event.getChunk());
    }

    @EventHandler public void onChunkUnload(ChunkUnloadEvent event) {
        fastFurnaces.removeIf(block -> block.getChunk().equals(event.getChunk()));
    }

    private void trackChunk(Chunk chunk) {
        for (BlockState state : chunk.getTileEntities()) {
            if (state instanceof Furnace && "fast_furnace".equals(getUpgrade(state.getBlock())))
                fastFurnaces.add(state.getBlock());
        }
    }

    private void speedFurnaces() {
        Iterator<Block> iterator = fastFurnaces.iterator();
        while (iterator.hasNext()) {
            Block block = iterator.next();
            if (!block.getChunk().isLoaded() || block.getType() != Material.FURNACE) {
                iterator.remove();
                continue;
            }
            BlockState state = block.getState();
            if (!(state instanceof Furnace) || !"fast_furnace".equals(getUpgrade(block))) {
                iterator.remove();
                continue;
            }
            Furnace furnace = (Furnace) state;
            if (furnace.getBurnTime() > 0 && furnace.getCookTime() > 0) {
                furnace.setCookTime((short) Math.min(199, furnace.getCookTime() + 1));
                furnace.update(true, false);
            }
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
