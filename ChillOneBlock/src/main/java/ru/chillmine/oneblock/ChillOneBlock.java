package ru.chillmine.oneblock;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class ChillOneBlock extends JavaPlugin implements Listener, CommandExecutor {
    private static final String WORLD_MARKER = ".chilloneblock-session";
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Session> byPlayer = new HashMap<>();
    private final Map<UUID, UUID> invitations = new HashMap<>();
    private final Map<UUID, Long> requests = new HashMap<>();
    private final Random random = new Random();
    private Location mainSpawn;

    @Override public void onEnable() {
        saveDefaultConfig();
        loadSpawn();
        if (getConfig().getBoolean("settings.cleanup-worlds-on-startup", true)) cleanupOrphanWorlds();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("ob")).setExecutor(this);
        getLogger().info("ChillOneBlock enabled.");
    }

    @Override public void onDisable() {
        for (Session s : new ArrayList<>(sessions.values())) finish(s, "Сервер выключается. Сессия сброшена.");
    }

    private void loadSpawn() {
        String wn = getConfig().getString("spawn.world", "world");
        World w = Bukkit.getWorld(wn);
        if (w == null) w = Bukkit.getWorlds().get(0);
        mainSpawn = new Location(w, getConfig().getDouble("spawn.x", .5),
                getConfig().getDouble("spawn.y", 80), getConfig().getDouble("spawn.z", .5));
    }

    private void cleanupOrphanWorlds() {
        String prefix = getConfig().getString("settings.world-prefix", "cob_");
        File root = Bukkit.getWorldContainer();
        File[] dirs = root.listFiles();
        if (dirs == null) return;
        for (File dir : dirs) {
            if (dir.isDirectory() && dir.getName().startsWith(prefix)
                    && new File(dir, WORLD_MARKER).isFile()) {
                World w = Bukkit.getWorld(dir.getName());
                if (w != null) Bukkit.unloadWorld(w, false);
                deleteTree(dir);
            }
        }
    }

    private void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        if (!f.delete()) getLogger().warning("Не удалось удалить: " + f.getPath());
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (args.length == 0) { openModeMenu(p); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "invite" -> {
                Session s = byPlayer.get(p.getUniqueId());
                if (s == null || !s.players.contains(p.getUniqueId())) { msg(p, "&cТы не находишься на острове."); return true; }
                if (args.length < 2) { msg(p, "&eИспользование: /ob invite <ник>"); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null || target.equals(p)) { msg(p, "&cИгрок не найден или это ты."); return true; }
                if (s.players.size() >= s.capacity) { msg(p, "&cКоманда уже заполнена."); return true; }
                if (byPlayer.containsKey(target.getUniqueId())) { msg(p, "&cЭтот игрок уже играет в OneBlock."); return true; }
                invitations.put(target.getUniqueId(), s.id);
                target.sendMessage(color("&d&lCHILL ONEBLOCK &7» &f" + p.getName() + " приглашает тебя на остров. "
                        + "Нажми &a/ob accept &fили &c/ob deny&f."));
                msg(p, "&aПриглашение отправлено игроку " + target.getName() + ".");
            }
            case "accept" -> acceptInvite(p);
            case "deny" -> { invitations.remove(p.getUniqueId()); msg(p, "&7Приглашение отклонено."); }
            case "leave" -> {
                Session s = byPlayer.get(p.getUniqueId());
                if (s == null) { msg(p, "&cТы не в OneBlock."); return true; }
                p.teleport(mainSpawn); removePlayer(s, p.getUniqueId(), true);
                msg(p, "&eТы покинул остров.");
            }
            case "home" -> {
                Session s = byPlayer.get(p.getUniqueId());
                if (s == null) msg(p, "&cУ тебя нет активного острова.");
                else p.teleport(s.center);
            }
            case "request" -> requestReturn(p);
            case "allow" -> {
                if (args.length < 2) { msg(p, "&eИспользование: /ob allow <ник>"); return true; }
                acceptReturn(p, args[1]);
            }
            case "denyreturn" -> {
                if (args.length < 2) { msg(p, "&eИспользование: /ob denyreturn <ник>"); return true; }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target != null) { requests.remove(target.getUniqueId()); msg(target, "&cЗапрос на возвращение отклонён."); }
            }
            case "setspawn" -> {
                if (!p.hasPermission("chilloneblock.admin")) { msg(p, "&cНет прав."); return true; }
                mainSpawn = p.getLocation();
                getConfig().set("spawn.world", mainSpawn.getWorld().getName());
                getConfig().set("spawn.x", mainSpawn.getX()); getConfig().set("spawn.y", mainSpawn.getY()); getConfig().set("spawn.z", mainSpawn.getZ());
                saveConfig(); msg(p, "&aГлавный спавн OneBlock установлен.");
            }
            case "admin" -> {
                if (!p.hasPermission("chilloneblock.admin")) { msg(p, "&cНет прав."); return true; }
                msg(p, "&eАктивных сессий: &f" + sessions.size() + " &7| /ob setspawn");
            }
            default -> msg(p, "&e/ob, /ob invite <ник>, /ob accept, /ob deny, /ob home, /ob leave, /ob request");
        }
        return true;
    }

    private void openModeMenu(Player p) {
        Inventory inv = Bukkit.createInventory(null, 9, color("&8Выбор режима OneBlock"));
        for (int n = 1; n <= 5; n++) {
            ItemStack item = new ItemStack(n == 1 ? Material.GRASS_BLOCK : Material.PLAYER_HEAD);
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(color("&d&l" + n + " " + (n == 1 ? "игрок" : n < 5 ? "игрока" : "игроков")));
            meta.setLore(Arrays.asList(color("&7Создать временный остров"), color("&eНажми, чтобы начать")));
            meta.getPersistentDataContainer().set(new NamespacedKey(this, "capacity"), org.bukkit.persistence.PersistentDataType.INTEGER, n);
            item.setItemMeta(meta); inv.setItem(n == 1 ? 2 : n + 3, item);
        }
        p.openInventory(inv);
    }

    @EventHandler public void onMenu(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!e.getView().getTitle().equals(color("&8Выбор режима OneBlock"))) return;
        e.setCancelled(true);
        ItemStack item = e.getCurrentItem();
        if (item == null || !item.hasItemMeta()) return;
        Integer capacity = item.getItemMeta().getPersistentDataContainer().get(new NamespacedKey(this, "capacity"), org.bukkit.persistence.PersistentDataType.INTEGER);
        if (capacity != null) { p.closeInventory(); createSession(p, capacity); }
    }

    private void createSession(Player owner, int capacity) {
        if (byPlayer.containsKey(owner.getUniqueId())) { msg(owner, "&cТы уже участвуешь в OneBlock."); return; }
        int max = getConfig().getInt("settings.max-active-worlds", 8);
        if (sessions.size() >= max) { msg(owner, "&cСейчас достигнут лимит активных островов."); return; }
        String name = getConfig().getString("settings.world-prefix", "cob_") + owner.getUniqueId().toString().substring(0, 8) + "_" + System.currentTimeMillis() % 100000;
        WorldCreator wc = new WorldCreator(name);
        wc.environment(World.Environment.NORMAL);
        wc.generator(new VoidGenerator());
        World world = wc.createWorld();
        if (world == null) { msg(owner, "&cНе удалось создать мир. Проверь консоль сервера."); return; }
        try {
            if (!new File(world.getWorldFolder(), WORLD_MARKER).createNewFile()) {
                throw new java.io.IOException("Marker file already exists");
            }
        } catch (java.io.IOException exception) {
            getLogger().severe("Не удалось пометить временный мир " + name + ": " + exception.getMessage());
            Bukkit.unloadWorld(world, false);
            deleteTree(world.getWorldFolder());
            msg(owner, "&cНе удалось подготовить временный мир. Проверь консоль сервера.");
            return;
        }
        world.setAutoSave(false);
        world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        world.setTime(6000); world.setStorm(false); world.setThundering(false);
        int y = getConfig().getInt("settings.island-y", 100);
        Location center = new Location(world, 0.5, y + 2, 0.5);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
            world.getBlockAt(x, y - 1, z).setType((x == 0 && z == 0) ? Material.GRASS_BLOCK : Material.DIRT);
        world.getBlockAt(0, y, 0).setType(Material.GRASS_BLOCK);
        Session s = new Session(owner.getUniqueId(), world, center, capacity);
        sessions.put(s.id, s); s.players.add(owner.getUniqueId()); s.alive.add(owner.getUniqueId()); byPlayer.put(owner.getUniqueId(), s);
        owner.teleport(center); owner.setGameMode(GameMode.SURVIVAL);
        owner.sendMessage(color("&d&lCHILL ONEBLOCK &7» &aТвой остров создан! Приглашай друзей: &f/ob invite <ник>"));
        updateBars(s);
    }

    private void acceptInvite(Player p) {
        UUID id = invitations.remove(p.getUniqueId());
        Session s = id == null ? null : sessions.get(id);
        if (s == null || s.players.size() >= s.capacity || byPlayer.containsKey(p.getUniqueId())) { msg(p, "&cПриглашение недействительно."); return; }
        s.players.add(p.getUniqueId()); s.alive.add(p.getUniqueId()); byPlayer.put(p.getUniqueId(), s);
        p.teleport(s.center); p.setGameMode(GameMode.SURVIVAL);
        broadcast(s, "&a" + p.getName() + " присоединился к острову!");
        updateBars(s);
    }

    @EventHandler public void onBlockBreak(BlockBreakEvent e) {
        Player p = e.getPlayer(); Session s = byPlayer.get(p.getUniqueId());
        if (s == null || !e.getBlock().getWorld().equals(s.world)) return;
        e.setCancelled(true);
        if (!s.alive.contains(p.getUniqueId())) return;
        if (e.getBlock().getX() != 0 || e.getBlock().getZ() != 0 || e.getBlock().getY() != s.center.getBlockY() - 2) {
            msg(p, "&cНа острове можно добывать только центральный блок."); return;
        }
        s.blocks++;
        int phase = Math.min(10, (s.blocks / getConfig().getInt("settings.blocks-per-phase", 100)) + 1);
        Material next = randomBlock(phase);
        e.getBlock().setType(next);
        s.phase = phase;
        if (random.nextInt(100) < getConfig().getInt("settings.event-chance-percent", 7)) triggerEvent(s);
        if (s.blocks % getConfig().getInt("settings.blocks-per-phase", 100) == 0 && phase < 10) {
            broadcast(s, "&d✦ &lНОВАЯ ФАЗА! &fОткрыта фаза " + (phase + 1) + " — " + phaseName(phase + 1));
            s.world.playSound(s.center, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            s.world.spawnParticle(Particle.FIREWORKS_SPARK, s.center, 80, 2, 1, 2, .08);
        }
        updateBars(s);
    }

    private Material randomBlock(int phase) {
        Material[][] pools = new Material[][]{
            {Material.GRASS_BLOCK,Material.DIRT,Material.STONE,Material.COBBLESTONE,Material.OAK_LOG,Material.OAK_LEAVES,Material.COAL_ORE,Material.SAND,Material.GRAVEL,Material.FLOWER_POT,Material.POPPY,Material.WHEAT_SEEDS},
            {Material.STONE,Material.ANDESITE,Material.DIORITE,Material.GRANITE,Material.COAL_ORE,Material.IRON_ORE,Material.GOLD_ORE,Material.REDSTONE_ORE,Material.LAPIS_ORE,Material.GRAVEL,Material.CLAY},
            {Material.OAK_LOG,Material.BIRCH_LOG,Material.SPRUCE_LOG,Material.JUNGLE_LOG,Material.OAK_LEAVES,Material.VINE,Material.MOSSY_COBBLESTONE,Material.BROWN_MUSHROOM,Material.RED_MUSHROOM},
            {Material.SNOW_BLOCK,Material.ICE,Material.PACKED_ICE,Material.BLUE_ICE,Material.SPRUCE_LOG,Material.SNOW},
            {Material.PRISMARINE,Material.PRISMARINE_BRICKS,Material.DARK_PRISMARINE,Material.TUBE_CORAL_BLOCK,Material.SEA_LANTERN,Material.SPONGE,Material.KELP,Material.TUBE_CORAL_BLOCK},
            {Material.SAND,Material.RED_SAND,Material.SANDSTONE,Material.RED_SANDSTONE,Material.CACTUS,Material.TERRACOTTA,Material.GOLD_ORE},
            {Material.JUNGLE_LOG,Material.BAMBOO,Material.MELON,Material.COCOA,Material.VINE,Material.JUNGLE_LEAVES,Material.PODZOL},
            {Material.NETHERRACK,Material.SOUL_SAND,Material.BASALT,Material.NETHER_QUARTZ_ORE,Material.GLOWSTONE,Material.MAGMA_BLOCK,Material.NETHER_BRICKS},
            {Material.END_STONE,Material.PURPUR_BLOCK,Material.OBSIDIAN,Material.CHORUS_PLANT,Material.END_STONE_BRICKS,Material.PURPUR_PILLAR},
            {Material.DIAMOND_ORE,Material.EMERALD_ORE,Material.ANCIENT_DEBRIS,Material.OBSIDIAN,Material.GOLD_BLOCK,Material.DIAMOND_BLOCK,Material.EMERALD_BLOCK,Material.NETHERITE_BLOCK}
        };
        Material[] pool = pools[Math.max(0, Math.min(9, phase - 1))];
        return pool[random.nextInt(pool.length)];
    }

    private void triggerEvent(Session s) {
        int roll = random.nextInt(100);
        if (roll < getConfig().getInt("settings.chest-event-chance-percent", 35)) {
            Location loc = s.center.clone().add(2, 0, 0);
            s.world.getBlockAt(loc).setType(Material.CHEST);
            broadcast(s, "&6✦ На острове появился сундук с припасами!");
        } else if (roll < 70) {
            EntityType[] mobs = {EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.COW, EntityType.SHEEP, EntityType.CHICKEN};
            EntityType type = mobs[random.nextInt(mobs.length)];
            s.world.spawnEntity(s.center.clone().add(2, 1, 2), type);
            broadcast(s, "&c✦ Случайное событие: появились существа!");
        } else {
            ItemStack reward = random.nextInt(100) < getConfig().getInt("settings.rare-reward-chance-percent", 4)
                    ? new ItemStack(Material.ENCHANTED_GOLDEN_APPLE) : new ItemStack(Material.IRON_INGOT, 3 + random.nextInt(5));
            s.world.dropItemNaturally(s.center.clone().add(0, 1, 0), reward);
            broadcast(s, "&d✦ Событие: награда появилась рядом с блоком!");
        }
    }

    private void updateBars(Session s) {
        int per = Math.max(1, getConfig().getInt("settings.blocks-per-phase", 100));
        int progress = s.blocks % per;
        s.bar.setTitle(color("&dCHILL ONEBLOCK &8• &fФаза " + s.phase + " — " + phaseName(s.phase) + " &8• &d" + progress + "/" + per));
        s.bar.setProgress(Math.min(1.0, (double) progress / per));
        for (UUID id : s.players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                s.bar.addPlayer(p);
                p.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                        new net.md_5.bungee.api.chat.TextComponent(color("&dФаза " + s.phase + " &8| &fДобыто: " + s.blocks + " &8| &fДо следующей: " + (per - progress))));
            }
        }
    }

    private String phaseName(int n) {
        return switch (n) {
            case 1 -> "Равнины"; case 2 -> "Подземелье"; case 3 -> "Лес"; case 4 -> "Зимняя сказка";
            case 5 -> "Океан"; case 6 -> "Пустыня"; case 7 -> "Джунгли"; case 8 -> "Незер";
            case 9 -> "Эндер"; default -> "Космос";
        };
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity(); Session s = byPlayer.get(p.getUniqueId());
        if (s == null) return;
        e.getDrops().clear(); e.setDroppedExp(0);
        if (s.capacity == 1) {
            Bukkit.getScheduler().runTask(this, () -> { p.spigot().respawn(); p.teleport(mainSpawn); finish(s, "Соло-сессия завершена после смерти."); });
            return;
        }
        s.alive.remove(p.getUniqueId());
        Bukkit.getScheduler().runTask(this, () -> { if (p.isOnline()) { p.spigot().respawn(); p.teleport(mainSpawn); msg(p, "&cТы погиб. Используй &f/ob request &c, чтобы попросить напарника вернуть тебя."); } });
        if (s.alive.isEmpty()) finish(s, "Все участники погибли. Остров удалён.");
    }

    private void requestReturn(Player p) {
        Session s = byPlayer.get(p.getUniqueId());
        if (s == null || s.capacity == 1 || s.alive.contains(p.getUniqueId())) { msg(p, "&cСейчас нельзя отправить запрос."); return; }
        Player living = s.alive.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).findFirst().orElse(null);
        if (living == null) { msg(p, "&cНет живых напарников."); return; }
        requests.put(p.getUniqueId(), System.currentTimeMillis() + getConfig().getInt("settings.request-timeout-seconds", 30) * 1000L);
        living.sendMessage(color("&d&lCHILL ONEBLOCK &7» &f" + p.getName() + " просит вернуть его на остров."));
        net.md_5.bungee.api.chat.TextComponent accept = new net.md_5.bungee.api.chat.TextComponent(color("&a[ПРИНЯТЬ]"));
        accept.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/ob allow " + p.getName()));
        net.md_5.bungee.api.chat.TextComponent deny = new net.md_5.bungee.api.chat.TextComponent(color(" &c[ОТКЛОНИТЬ]"));
        deny.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, "/ob denyreturn " + p.getName()));
        living.spigot().sendMessage(accept, deny);
        msg(p, "&aЗапрос отправлен " + living.getName() + ".");
    }

    private void acceptReturn(Player living, String deadName) {
        Session s = byPlayer.get(living.getUniqueId());
        Player dead = Bukkit.getPlayerExact(deadName);
        if (s == null || !s.alive.contains(living.getUniqueId()) || dead == null || byPlayer.get(dead.getUniqueId()) != s
                || s.alive.contains(dead.getUniqueId())) { msg(living, "&cЗапрос недействителен."); return; }
        Long expiry = requests.get(dead.getUniqueId());
        if (expiry == null || expiry < System.currentTimeMillis()) { requests.remove(dead.getUniqueId()); msg(living, "&cЗапрос истёк."); return; }
        requests.remove(dead.getUniqueId()); s.alive.add(dead.getUniqueId());
        dead.teleport(s.center); dead.setGameMode(GameMode.SURVIVAL);
        msg(dead, "&aНапарник вернул тебя на остров!"); msg(living, "&aИгрок возвращён.");
        updateBars(s);
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Session s = byPlayer.get(e.getPlayer().getUniqueId());
        if (s != null) e.setRespawnLocation(mainSpawn);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Session s = byPlayer.get(e.getPlayer().getUniqueId());
        if (s == null) return;
        s.players.remove(e.getPlayer().getUniqueId()); s.alive.remove(e.getPlayer().getUniqueId());
        byPlayer.remove(e.getPlayer().getUniqueId()); s.bar.removePlayer(e.getPlayer());
        if (s.players.isEmpty()) finish(s, "Последний участник вышел. Мир удалён.");
        else if (s.alive.isEmpty()) finish(s, "Все участники покинули остров или погибли.");
        else updateBars(s);
    }

    private void removePlayer(Session s, UUID id, boolean voluntary) {
        s.players.remove(id); s.alive.remove(id); byPlayer.remove(id);
        Player p = Bukkit.getPlayer(id); if (p != null) s.bar.removePlayer(p);
        if (s.players.isEmpty()) finish(s, "Остров завершён.");
        else if (s.alive.isEmpty()) finish(s, "Все участники погибли или вышли.");
        else updateBars(s);
    }

    private void finish(Session s, String reason) {
        if (!sessions.containsKey(s.id)) return;
        broadcast(s, "&c" + reason);
        for (UUID id : new HashSet<>(s.players)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) { s.bar.removePlayer(p); if (p.isOnline()) p.teleport(mainSpawn); }
            byPlayer.remove(id);
        }
        s.bar.removeAll(); sessions.remove(s.id);
        World w = s.world;
        Bukkit.getScheduler().runTask(this, () -> {
            if (Bukkit.getWorld(w.getName()) != null) Bukkit.unloadWorld(w, false);
            deleteTree(w.getWorldFolder());
        });
    }

    private void broadcast(Session s, String message) {
        for (UUID id : s.players) { Player p = Bukkit.getPlayer(id); if (p != null) msg(p, message); }
    }
    private void msg(Player p, String m) { p.sendMessage(color(getConfig().getString("messages.prefix", "") + m)); }
    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }

    private static class Session {
        final UUID id = UUID.randomUUID(); final World world; final Location center; final int capacity;
        final Set<UUID> players = new LinkedHashSet<>(), alive = new HashSet<>();
        final BossBar bar = Bukkit.createBossBar("ChillOneBlock", BarColor.PURPLE, BarStyle.SOLID);
        int blocks = 0, phase = 1;
        Session(UUID owner, World world, Location center, int capacity) { this.world = world; this.center = center; this.capacity = capacity; }
    }

    private static class VoidGenerator extends ChunkGenerator {
        @Override public ChunkData generateChunkData(World world, Random random, int x, int z, BiomeGrid biome) {
            return createChunkData(world);
        }
    }
}
