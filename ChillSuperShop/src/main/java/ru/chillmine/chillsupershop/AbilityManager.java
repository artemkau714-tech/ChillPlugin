package ru.chillmine.chillsupershop;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.*;

public class AbilityManager implements Listener {
    private final ChillSuperShop plugin;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Set<String> mining = new HashSet<>();

    public AbilityManager(ChillSuperShop plugin) { this.plugin = plugin; }

    @EventHandler
    public void mine3x3(BlockBreakEvent e) {
        Player player = e.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (!"crusher_pickaxe".equals(plugin.items().id(tool))) return;
        Block center = e.getBlock();
        if (!isPickaxeMineable(center.getType())) return;
        String key = player.getUniqueId() + ":" + center.getWorld().getUID() + ":" + center.getX() + ":" + center.getY() + ":" + center.getZ();
        if (!mining.add(key)) return;
        try {
            BlockFace face = player.getFacing().getOppositeFace();
            int[][] offsets = planeOffsets(face);
            for (int[] offset : offsets) {
                Block extra = center.getRelative(offset[0], offset[1], offset[2]);
                if (extra.equals(center) || !isPickaxeMineable(extra.getType())) continue;
                if (extra.getState() instanceof org.bukkit.inventory.InventoryHolder) continue;
                BlockBreakEvent extraEvent = new BlockBreakEvent(extra, player);
                Bukkit.getPluginManager().callEvent(extraEvent);
                if (extraEvent.isCancelled()) continue;
                extra.breakNaturally(tool);
                damageTool(player, tool);
                if (tool.getType() == Material.AIR) break;
            }
        } finally { mining.remove(key); }
    }

    private int[][] planeOffsets(BlockFace face) {
        List<int[]> result = new ArrayList<>();
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            if (a == 0 && b == 0) continue;
            if (face == BlockFace.UP || face == BlockFace.DOWN) result.add(new int[]{a, 0, b});
            else if (face == BlockFace.EAST || face == BlockFace.WEST) result.add(new int[]{0, a, b});
            else result.add(new int[]{a, b, 0});
        }

        private boolean isPickaxeMineable(Material material) {
            if (!material.isSolid()) return false;
            String name = material.name();
            return name.contains("STONE") || name.contains("ORE") || name.contains("BRICK")
                    || name.contains("QUARTZ") || name.contains("PRISMARINE")
                    || name.contains("TERRACOTTA") || name.contains("OBSIDIAN")
                    || name.contains("ANVIL") || name.contains("COAL_BLOCK")
                    || name.contains("IRON_BLOCK") || name.contains("GOLD_BLOCK")
                    || name.contains("DIAMOND_BLOCK") || name.contains("EMERALD_BLOCK")
                    || name.contains("LAPIS_BLOCK") || name.contains("REDSTONE_BLOCK")
                    || name.contains("COPPER_BLOCK");
        }
        return result.toArray(new int[0][]);
    }

    private void damageTool(Player player, ItemStack tool) {
        if (!(tool.getItemMeta() instanceof Damageable)) return;
        Damageable meta = (Damageable) tool.getItemMeta();
        int damage = meta.getDamage() + 1;
        if (damage >= tool.getType().getMaxDurability()) {
            player.getInventory().setItemInMainHand(null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
        } else { meta.setDamage(damage); tool.setItemMeta((org.bukkit.inventory.meta.ItemMeta) meta); }
    }

    @EventHandler
    public void use(PlayerInteractEvent e) {
        if (e.getHand() == null) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack used = e.getItem();
        String id = plugin.items().id(used);
        if (id == null) return;
        ConfigurationSection s = plugin.items().get(id);
        if (s == null) return;
        String ability = s.getString("ability", "");
        if (ability.isEmpty()) return;

        e.setCancelled(true);
        Player p = e.getPlayer();
        String key = p.getUniqueId() + ":" + id;
        long now = System.currentTimeMillis();
        long until = cooldowns.getOrDefault(key, 0L);
        if (until > now) {
            p.sendMessage(plugin.items().color(plugin.getConfig().getString("settings.cooldown-message", "&cПерезарядка: %seconds% сек.")).replace("%seconds%", String.valueOf((until - now + 999) / 1000)));
            return;
        }

        boolean activated = true;
        switch (ability.toLowerCase(Locale.ROOT)) {
            case "reveal":
                for (Entity ent : p.getNearbyEntities(10, 10, 10)) if (ent instanceof Player && ent != p)
                    ((Player) ent).addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 600, 0));
                p.sendMessage("§fПыль рассеялась вокруг!");
                break;
            case "disorientation":
                for (Entity ent : p.getNearbyEntities(10, 10, 10)) if (ent instanceof Player && ent != p) {
                    Player t = (Player) ent;
                    t.addPotionEffect(new PotionEffect(PotionEffectType.CONFUSION, 160, 1));
                    t.addPotionEffect(new PotionEffect(PotionEffectType.SLOW, 100, 1));
                }
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1, 0.7f);
                break;
            case "flame":
                for (Entity ent : p.getNearbyEntities(5, 3, 5)) if (ent instanceof Player && ent != p) ((Player) ent).setFireTicks(60);
                p.getWorld().spawnParticle(Particle.FLAME, p.getLocation().add(0, 1, 0), 45, 2, 1, 2, 0.03);
                break;
            case "trap": buildTrap(p); break;
            case "platform": buildPlatform(p); break;
            case "experience":
                p.giveExp(s.getInt("amount", 250));
                break;
            case "repair":
                ItemStack held = p.getInventory().getItemInMainHand();
                if (held.getType() == Material.AIR || !held.getType().isItem() || !held.getItemMeta().isUnbreakable() && held.getDurability() == 0) {
                    p.sendMessage("§cВозьми повреждённый предмет в основную руку.");
                    activated = false;
                } else {
                    held.setDurability((short) 0);
                    p.sendMessage("§aПредмет отремонтирован.");
                }
                break;
            default:
                p.sendMessage("§cДля этого предмета способность ещё не настроена.");
                activated = false;
        }
        if (!activated) return;
        cooldowns.put(key, now + s.getLong("cooldown", 30) * 1000L);
        if (used.getAmount() > 1) used.setAmount(used.getAmount() - 1);
        else if (e.getHand() == EquipmentSlot.OFF_HAND) p.getInventory().setItemInOffHand(null);
        else p.getInventory().setItemInMainHand(null);
    }

    private void buildTrap(Player p) {
        Location c = p.getLocation().getBlock().getLocation(); World w = p.getWorld(); List<Location> placed = new ArrayList<>();
        for (int y = 0; y < 3; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (Math.abs(x) == 1 || Math.abs(z) == 1) { Location l = c.clone().add(x, y, z); if (l.getBlock().getType() == Material.AIR) { l.getBlock().setType(Material.IRON_BARS); placed.add(l); } }
        }
        restore(placed, 15, Material.IRON_BARS); p.sendMessage("§cТрапка активирована!");
    }

    private void buildPlatform(Player p) {
        Location c = p.getLocation().getBlock().getLocation().add(0, -1, 0); List<Location> placed = new ArrayList<>();
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) { Location l = c.clone().add(x, 0, z); if (l.getBlock().getType() == Material.AIR) { l.getBlock().setType(Material.OBSIDIAN); placed.add(l); } }
        restore(placed, 90, Material.OBSIDIAN); p.sendMessage("§6Пласт активирован!");
    }

    private void restore(List<Location> blocks, int seconds, Material placedType) {
        new BukkitRunnable() { public void run() { for (Location l : blocks) if (l.getBlock().getType() == placedType) l.getBlock().setType(Material.AIR); } }.runTaskLater(plugin, seconds * 20L);
    }
}
