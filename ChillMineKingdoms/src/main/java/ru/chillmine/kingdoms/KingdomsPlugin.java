package ru.chillmine.kingdoms;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;

public final class KingdomsPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private final Map<String, Kingdom> kingdoms = new LinkedHashMap<>();
    private final Map<UUID, String> kingIndex = new HashMap<>();
    private final Map<UUID, Location> pendingFoundation = new HashMap<>();
    private NamespacedKey beaconKey;
    private final Random random = new Random();
    private final ChatColor[] colors = {ChatColor.AQUA, ChatColor.BLUE, ChatColor.GREEN,
            ChatColor.LIGHT_PURPLE, ChatColor.GOLD, ChatColor.RED, ChatColor.YELLOW};

    @Override public void onEnable() {
        saveDefaultConfig();
        beaconKey = new NamespacedKey(this, "life_beacon");
        loadKingdoms();
        String worldName = getConfig().getString("kingdom-world", "kingdoms");
        if (Bukkit.getWorld(worldName) == null) Bukkit.createWorld(new WorldCreator(worldName));
        Objects.requireNonNull(getCommand("kingdoms")).setExecutor(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        new BukkitRunnable() {
            @Override public void run() { showBorders(); }
        }.runTaskTimer(this, 40L, Math.max(20L, getConfig().getLong("border-update-ticks", 40L)));
        getLogger().info("ChillMineKingdoms 0.1.0 enabled; kingdoms loaded: " + kingdoms.size());
    }

    @Override public void onDisable() { saveKingdoms(); }

    private void loadKingdoms() {
        if (!getConfig().isConfigurationSection("kingdoms")) return;
        ConfigurationSection section = getConfig().getConfigurationSection("kingdoms");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            try {
                Kingdom kingdom = Kingdom.load(id, section.getConfigurationSection(id));
                kingdoms.put(id, kingdom);
                kingIndex.put(kingdom.getKing(), id);
            } catch (Exception ex) {
                getLogger().warning("Could not load kingdom " + id + ": " + ex.getMessage());
            }
        }
    }

    private void saveKingdoms() {
        getConfig().set("kingdoms", null);
        for (Kingdom kingdom : kingdoms.values())
            kingdom.save(getConfig().createSection("kingdoms." + kingdom.getId()));
        saveConfig();
    }

    private Kingdom byKing(UUID uuid) {
        String id = kingIndex.get(uuid);
        return id == null ? null : kingdoms.get(id);
    }

    private Kingdom at(Location location) {
        for (Kingdom kingdom : kingdoms.values())
            if (kingdom.contains(location)) return kingdom;
        return null;
    }

    private boolean allowed(Player player, Location location) {
        Kingdom kingdom = at(location);
        return kingdom == null || kingdom.getKing().equals(player.getUniqueId())
                || player.hasPermission("chillminekingdoms.admin");
    }

    private ItemStack createBeacon() {
        ItemStack item = new ItemStack(Material.BEACON);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.AQUA + "Маяк жизни");
        meta.setLore(Arrays.asList(ChatColor.GRAY + "Используй, чтобы основать королевство.",
                ChatColor.DARK_GRAY + "ChillMine Kingdoms"));
        meta.getPersistentDataContainer().set(beaconKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isBeacon(ItemStack item) {
        return item != null && item.getType() == Material.BEACON && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(beaconKey, PersistentDataType.BYTE);
    }

    private ItemStack named(Material material, String title, String lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(title);
        meta.setLore(Collections.singletonList(ChatColor.GRAY + lore));
        item.setItemMeta(meta);
        return item;
    }

    private void openMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, ChatColor.DARK_GRAY + "ChillMine Kingdoms");
        inv.setItem(11, named(Material.BEACON, ChatColor.AQUA + "Маяк жизни", "Получить предмет основания"));
        inv.setItem(13, named(Material.MAP, ChatColor.GOLD + "Моё королевство", "Информация о владении"));
        inv.setItem(15, named(Material.BOOK, ChatColor.GREEN + "Список королевств", "Всего: " + kingdoms.size()));
        player.openInventory(inv);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            sender.sendMessage(ChatColor.GOLD + "Королевства: " + kingdoms.size() + "/"
                    + getConfig().getInt("max-kingdoms", 20));
            for (Kingdom kingdom : kingdoms.values())
                sender.sendMessage(ChatColor.GRAY + "• " + kingdom.getName() + " — "
                        + Bukkit.getOfflinePlayer(kingdom.getKing()).getName());
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage("Use /kingdoms list or run the command in-game.");
            return true;
        }
        Player player = (Player) sender;
        if (args.length > 0 && args[0].equalsIgnoreCase("beacon")) {
            if (!player.hasPermission("chillminekingdoms.admin")) {
                player.sendMessage(ChatColor.RED + "Команда доступна администраторам.");
                return true;
            }
            player.getInventory().addItem(createBeacon());
            player.sendMessage(ChatColor.GREEN + "Маяк жизни выдан.");
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!player.hasPermission("chillminekingdoms.admin")) return true;
            reloadConfig();
            player.sendMessage(ChatColor.GREEN + "Конфигурация перезагружена.");
            return true;
        }
        openMenu(player);
        return true;
    }

    @EventHandler public void onBeaconUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || !isBeacon(event.getItem())) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (byKing(player.getUniqueId()) != null) {
            player.sendMessage(ChatColor.RED + "У тебя уже есть королевство."); return;
        }
        if (kingdoms.size() >= getConfig().getInt("max-kingdoms", 20)) {
            player.sendMessage(ChatColor.RED + "Достигнут лимит королевств."); return;
        }
        Location center = event.getClickedBlock().getLocation().add(0, 1, 0);
        if (!center.getWorld().getName().equals(getConfig().getString("kingdom-world", "kingdoms"))) {
            player.sendMessage(ChatColor.RED + "Основать королевство можно только в мире kingdoms."); return;
        }
        if (at(center) != null) {
            player.sendMessage(ChatColor.RED + "Эта территория уже занята."); return;
        }
        pendingFoundation.put(player.getUniqueId(), center);
        player.sendMessage(ChatColor.GOLD + "Напиши в чат название королевства. Для отмены напиши: отмена.");
    }

    @EventHandler public void onChat(AsyncPlayerChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (!pendingFoundation.containsKey(uuid)) return;
        event.setCancelled(true);
        String name = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> {
            Player player = Bukkit.getPlayer(uuid);
            Location center = pendingFoundation.remove(uuid);
            if (player == null || center == null) return;
            if (name.equalsIgnoreCase("отмена")) {
                player.sendMessage(ChatColor.YELLOW + "Основание отменено."); return;
            }
            if (name.length() < 3 || name.length() > 24 || name.contains("§")) {
                player.sendMessage(ChatColor.RED + "Название должно быть от 3 до 24 символов."); return;
            }
            if (byKing(uuid) != null || kingdoms.size() >= getConfig().getInt("max-kingdoms", 20)
                    || at(center) != null) {
                player.sendMessage(ChatColor.RED + "Не удалось основать королевство: условия изменились."); return;
            }
            String id = UUID.randomUUID().toString().substring(0, 8);
            ChatColor color = colors[random.nextInt(colors.length)];
            Kingdom kingdom = new Kingdom(id, name, uuid, center,
                    getConfig().getInt("initial-radius", 20), color.name());
            kingdoms.put(id, kingdom);
            kingIndex.put(uuid, id);
            saveKingdoms();
            player.sendMessage(color + "Королевство " + name + " основано!");
            player.sendMessage(ChatColor.GRAY + "Стартовый радиус: " + kingdom.getRadius()
                    + " блоков. Цвет границы: " + color + "■");
            center.getWorld().strikeLightningEffect(center);
        });
    }

    @EventHandler public void onPlace(BlockPlaceEvent event) {
        if (!allowed(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "Чужая территория защищена.");
        }
    }

    @EventHandler public void onBreak(BlockBreakEvent event) {
        if (!allowed(event.getPlayer(), event.getBlock().getLocation())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "Чужая территория защищена.");
        }
    }

    @EventHandler public void onBlockInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null || event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!allowed(event.getPlayer(), event.getClickedBlock().getLocation())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.RED + "Чужая территория защищена.");
        }
    }

    @EventHandler public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getDamager() instanceof Player)) return;
        Player victim = (Player) event.getEntity();
        Player attacker = (Player) event.getDamager();
        Kingdom kingdom = at(victim.getLocation());
        if (kingdom != null && !allowed(attacker, victim.getLocation())) {
            event.setCancelled(true);
            attacker.sendMessage(ChatColor.RED + "PvP на чужой территории запрещено.");
        }
    }

    @EventHandler public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)
                || !event.getView().getTitle().equals(ChatColor.DARK_GRAY + "ChillMine Kingdoms")) return;
        event.setCancelled(true);
        Player player = (Player) event.getWhoClicked();
        if (event.getRawSlot() == 11) {
            if (player.hasPermission("chillminekingdoms.admin")) {
                player.getInventory().addItem(createBeacon());
                player.sendMessage(ChatColor.GREEN + "Маяк жизни выдан.");
            } else player.sendMessage(ChatColor.RED + "Попроси администратора выдать маяк: /kingdoms beacon");
            player.closeInventory();
        } else if (event.getRawSlot() == 13) {
            Kingdom kingdom = byKing(player.getUniqueId());
            player.sendMessage(kingdom == null ? ChatColor.YELLOW + "У тебя пока нет королевства."
                    : ChatColor.GOLD + "Королевство: " + kingdom.getName()
                    + " | радиус: " + kingdom.getRadius());
            player.closeInventory();
        } else if (event.getRawSlot() == 15) {
            player.closeInventory();
            player.performCommand("kingdoms list");
        }
    }

    private void showBorders() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            for (Kingdom kingdom : kingdoms.values()) {
                if (!player.getWorld().getName().equals(kingdom.getWorld())) continue;
                Location center = new Location(player.getWorld(), kingdom.getX(),
                        player.getLocation().getY(), kingdom.getZ());
                if (player.getLocation().distanceSquared(center) > 90 * 90) continue;
                Particle.DustOptions dust = new Particle.DustOptions(toColor(kingdom.getColor()), 1.1F);
                int r = kingdom.getRadius();
                for (int i = -r; i <= r; i += 2) {
                    double y = player.getLocation().getY() + 0.15;
                    player.spawnParticle(Particle.REDSTONE, kingdom.getX()+i+0.5, y, kingdom.getZ()-r+0.5, 1, 0, 0, 0, 0, dust);
                    player.spawnParticle(Particle.REDSTONE, kingdom.getX()+i+0.5, y, kingdom.getZ()+r+0.5, 1, 0, 0, 0, 0, dust);
                    player.spawnParticle(Particle.REDSTONE, kingdom.getX()-r+0.5, y, kingdom.getZ()+i+0.5, 1, 0, 0, 0, 0, dust);
                    player.spawnParticle(Particle.REDSTONE, kingdom.getX()+r+0.5, y, kingdom.getZ()+i+0.5, 1, 0, 0, 0, 0, dust);
                }
            }
        }
    }

    private Color toColor(String name) {
        switch (name) {
            case "BLUE": return Color.BLUE;
            case "GREEN": return Color.LIME;
            case "LIGHT_PURPLE": return Color.FUCHSIA;
            case "GOLD": return Color.ORANGE;
            case "RED": return Color.RED;
            case "YELLOW": return Color.YELLOW;
            default: return Color.AQUA;
        }
    }
}
