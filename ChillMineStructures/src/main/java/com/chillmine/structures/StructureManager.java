package com.chillmine.structures;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.session.ClipboardHolder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public final class StructureManager {

    private final ChillMineStructures plugin;
    private final File structuresFolder;
    private final Random random = new Random();
    private final List<String> structures = new ArrayList<>();

    public StructureManager(ChillMineStructures plugin) {
        this.plugin = plugin;
        this.structuresFolder = new File(plugin.getDataFolder(), "structures");
        reloadStructures();
    }

    public void reloadStructures() {
        structures.clear();
        File[] files = structuresFolder.listFiles((dir, name) ->
                name.toLowerCase(Locale.ROOT).endsWith(".schem"));

        if (files == null) {
            plugin.getLogger().warning("[ChillMineStructures] Could not read structures directory.");
            return;
        }

        for (File file : files) {
            String filename = file.getName();
            String name = filename.substring(0, filename.length() - ".schem".length());
            structures.add(name.toLowerCase(Locale.ROOT));
        }

        Collections.sort(structures);
        plugin.getLogger().info("[ChillMineStructures] Loaded " + structures.size() + " structure(s).");
    }

    public List<String> getStructures() {
        return new ArrayList<>(structures);
    }

    public boolean exists(String name) {
        return name != null && structures.contains(name.toLowerCase(Locale.ROOT));
    }

    public boolean spawn(String name, Location location) {
        if (name == null || location == null || location.getWorld() == null) {
            return false;
        }

        String safeName = name.toLowerCase(Locale.ROOT);
        // Prevent path traversal; structure names are simple file basenames.
        if (!safeName.matches("[a-z0-9_-]+")) {
            return false;
        }

        File file = new File(structuresFolder, safeName + ".schem");
        if (!file.isFile()) {
            return false;
        }

        try {
            ClipboardFormat format = ClipboardFormats.findByFile(file);
            if (format == null) {
                plugin.getLogger().severe("[ChillMineStructures] Unknown schematic format: " + file.getName());
                return false;
            }

            Clipboard clipboard;
            try (FileInputStream input = new FileInputStream(file);
                 ClipboardReader reader = format.getReader(input)) {
                clipboard = reader.read();
            }

            // Copy the loaded clipboard using WorldEdit's extent-copy API.
            BlockArrayClipboard copied = new BlockArrayClipboard(clipboard.getRegion());
            ForwardExtentCopy copy = new ForwardExtentCopy(
                    clipboard,
                    clipboard.getRegion(),
                    copied,
                    clipboard.getRegion().getMinimumPoint()
            );
            copy.setCopyingEntities(true);
            Operations.complete(copy);
            copied.setOrigin(clipboard.getOrigin());

            World world = location.getWorld();
            BlockVector3 target = BlockVector3.at(
                    location.getBlockX(), location.getBlockY(), location.getBlockZ());

            BlockVector3 min = copied.getRegion().getMinimumPoint();
            BlockVector3 max = copied.getRegion().getMaximumPoint();
            BlockVector3 origin = copied.getOrigin();

            int minY = target.getBlockY() + min.getBlockY() - origin.getBlockY();
            int maxY = target.getBlockY() + max.getBlockY() - origin.getBlockY();

            if (minY < 0 || maxY >= world.getMaxHeight()) {
                plugin.getLogger().warning("[ChillMineStructures] Structure would exceed world height.");
                return false;
            }

            try (EditSession editSession = WorldEdit.getInstance().newEditSession(BukkitAdapter.adapt(world))) {
                Operation operation = new ClipboardHolder(copied)
                        .createPaste(editSession)
                        .to(target)
                        .ignoreAirBlocks(false)
                        .build();
                Operations.complete(operation);
            }

            int minX = target.getBlockX() + min.getBlockX() - origin.getBlockX();
            int minZ = target.getBlockZ() + min.getBlockZ() - origin.getBlockZ();
            int maxX = target.getBlockX() + max.getBlockX() - origin.getBlockX();
            int maxZ = target.getBlockZ() + max.getBlockZ() - origin.getBlockZ();

            fillChests(world, minX, minY, minZ, maxX, maxY, maxZ);

            plugin.getLogger().info("[ChillMineStructures] Spawned '" + safeName
                    + "' in world '" + world.getName() + "'.");
            return true;
        } catch (Exception exception) {
            plugin.getLogger().severe("[ChillMineStructures] Failed to spawn '" + safeName + "': "
                    + exception.getMessage());
            exception.printStackTrace();
            return false;
        }
    }

    private void fillChests(World world, int minX, int minY, int minZ,
                            int maxX, int maxY, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (!(block.getState() instanceof Chest)) {
                        continue;
                    }
                    Chest chest = (Chest) block.getState();
                    // A double chest has one shared inventory; only fill its left half.
                    if (chest.getInventory().getHolder() instanceof org.bukkit.block.DoubleChest) {
                        org.bukkit.block.DoubleChest doubleChest =
                                (org.bukkit.block.DoubleChest) chest.getInventory().getHolder();
                        if (doubleChest.getLeftSide() != chest) {
                            continue;
                        }
                    }
                    fillInventory(chest.getBlockInventory());
                }
            }
        }
    }

    private void fillInventory(Inventory inventory) {
        inventory.clear();

        List<?> entries = plugin.getConfig().getList("loot_tables");
        if (entries == null) {
            return;
        }

        for (Object entry : entries) {
            if (!(entry instanceof Map)) {
                continue;
            }

            Map<?, ?> data = (Map<?, ?>) entry;
            try {
                String materialName = String.valueOf(data.get("material"));
                Material material = Material.matchMaterial(materialName);
                int min = Integer.parseInt(String.valueOf(data.get("min")));
                int max = Integer.parseInt(String.valueOf(data.get("max")));
                double chance = Double.parseDouble(String.valueOf(data.get("chance")));

                if (material == null || !material.isItem() || min < 1 || max < min
                        || chance < 0.0 || chance > 100.0) {
                    plugin.getLogger().warning("[ChillMineStructures] Skipping invalid loot entry: " + data);
                    continue;
                }

                if (random.nextDouble() * 100.0 >= chance) {
                    continue;
                }

                int amount = min + random.nextInt(max - min + 1);
                ItemStack stack = new ItemStack(material, amount);
                inventory.addItem(stack);
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("[ChillMineStructures] Invalid loot entry " + data
                        + ": " + exception.getMessage());
            }
        }
    }

    public String spawnRandom(Location center, int radius) {
        if (structures.isEmpty() || center == null || center.getWorld() == null || radius < 1) {
            return null;
        }

        String selected = structures.get(random.nextInt(structures.size()));
        World world = center.getWorld();

        int x = center.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
        int z = center.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
        int y = world.getHighestBlockYAt(x, z) + 1;

        Location target = new Location(world, x, y, z);
        return spawn(selected, target) ? selected : null;
    }
}
