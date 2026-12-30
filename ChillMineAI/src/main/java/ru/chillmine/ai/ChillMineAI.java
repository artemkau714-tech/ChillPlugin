package ru.chillmine.ai;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** A real Bukkit cat companion. No Citizens or ZNPCs dependency is required. */
public final class ChillMineAI extends JavaPlugin implements Listener {
    private final Map<UUID, UUID> cats = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> following = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> mining = new ConcurrentHashMap<>();
    private final Map<UUID, Long> respawnAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAttackAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastVeinAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> nextSocialAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBanterAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastTalkAt = new ConcurrentHashMap<>();
    private final Set<UUID> miningAssistActive = ConcurrentHashMap.newKeySet();
    private final Random random = new Random();
    private File dataFile;
    private AiClient ai;
    private BukkitTask tickTask;

    @Override public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "companions.yml");
        loadData();
        ai = new AiClient(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        tickTask = Bukkit.getScheduler().runTaskTimer(this, this::tickCompanions, 20L, 10L);
        getLogger().info("ChillMineAI включён: Мурзик теперь настоящий котёнок.");
    }

    @Override public void onDisable() {
        if (tickTask != null) tickTask.cancel();
        saveData();
    }

    private void loadData() {
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : y.getKeys(false)) {
            try {
                UUID owner = UUID.fromString(key);
                String catId = y.getString(key + ".entity");
                if (catId != null) cats.put(owner, UUID.fromString(catId));
                following.put(owner, y.getBoolean(key + ".following", true));
                mining.put(owner, y.getBoolean(key + ".mining", getConfig().getBoolean("mining.enabled-by-default", true)));
                long remaining = y.getLong(key + ".respawn-remaining-ms", 0L);
                if (remaining > 0) respawnAt.put(owner, System.currentTimeMillis() + remaining);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private synchronized void saveData() {
        YamlConfiguration y = new YamlConfiguration();
        for (UUID owner : unionOwners()) {
            UUID catId = cats.get(owner);
            if (catId != null) y.set(owner + ".entity", catId.toString());
            y.set(owner + ".following", following.getOrDefault(owner, true));
            y.set(owner + ".mining", mining.getOrDefault(owner, getConfig().getBoolean("mining.enabled-by-default", true)));
            Long due = respawnAt.get(owner);
            if (due != null) y.set(owner + ".respawn-remaining-ms", Math.max(0L, due - System.currentTimeMillis()));
        }
        try { getDataFolder().mkdirs(); y.save(dataFile); }
        catch (IOException ex) { getLogger().severe("Не удалось сохранить компаньонов: " + ex.getMessage()); }
    }

    private Set<UUID> unionOwners() {
        Set<UUID> all = new HashSet<>(cats.keySet());
        all.addAll(following.keySet());
        all.addAll(mining.keySet());
        all.addAll(respawnAt.keySet());
        return all;
    }

    private Cat cat(UUID owner) {
        UUID id = cats.get(owner);
        if (id == null) return null;
        Entity entity = Bukkit.getEntity(id);
        return entity instanceof Cat ? (Cat) entity : null;
    }

    private void create(Player owner) {
        if (cats.containsKey(owner.getUniqueId()) && cat(owner.getUniqueId()) != null) {
            owner.sendMessage(c("&eУ тебя уже есть Мурзик.")); return;
        }
        spawnCat(owner, owner.getLocation().add(1, 0, 0));
        owner.sendMessage(c("&aМурзик появился! Это настоящий белый котёнок. Мяу!"));
    }

    private void spawnCat(Player owner, Location at) {
        World world = at.getWorld();
        if (world == null) return;
        Cat kitten = (Cat) world.spawnEntity(at, EntityType.CAT);
        kitten.setCatType(Cat.Type.WHITE);
        kitten.setBaby();
        kitten.setTamed(true);
        kitten.setOwner(owner);
        kitten.setSitting(false);
        kitten.setCustomName(c(getConfig().getString("cat.display-name", "&fМурзик &7❤")));
        kitten.setCustomNameVisible(true);
        kitten.setRemoveWhenFarAway(false);
        kitten.setPersistent(true);
        if (kitten.getAttribute(Attribute.GENERIC_MAX_HEALTH) != null) {
            kitten.getAttribute(Attribute.GENERIC_MAX_HEALTH).setBaseValue(getConfig().getDouble("cat.max-health", 20.0));
            kitten.setHealth(kitten.getMaxHealth());
        }
        cats.put(owner.getUniqueId(), kitten.getUniqueId());
        following.put(owner.getUniqueId(), true);
        mining.putIfAbsent(owner.getUniqueId(), getConfig().getBoolean("mining.enabled-by-default", true));
        respawnAt.remove(owner.getUniqueId());
        saveData();
        world.spawnParticle(Particle.VILLAGER_HAPPY, at.clone().add(0, .5, 0), 10, .35, .3, .35, .02);
    }

    private void tickCompanions() {
        long now = System.currentTimeMillis();
        for (UUID ownerId : new ArrayList<>(unionOwners())) {
            Player owner = Bukkit.getPlayer(ownerId);
            if (owner == null || !owner.isOnline()) continue;
            Long due = respawnAt.get(ownerId);
            if (due != null && now >= due) {
                spawnCat(owner, owner.getLocation().add(1, 0, 0));
                owner.sendMessage(c("&fМурзик: &eЯ вернулся, хозяин! Мяу!"));
                continue;
            }
            Cat kitten = cat(ownerId);
            if (kitten == null) continue;
            if (following.getOrDefault(ownerId, true)) follow(owner, kitten);
            defendOwner(owner, kitten, now);
            autonomousChat(owner, now);
        }
    }

    private void follow(Player owner, Cat kitten) {
        if (!Objects.equals(owner.getWorld(), kitten.getWorld())) {
            kitten.teleport(owner.getLocation().clone().add(1, 0, 0)); return;
        }
        double distance = kitten.getLocation().distance(owner.getLocation());
        if (distance > getConfig().getDouble("cat.teleport-distance", 20.0)) {
            kitten.teleport(owner.getLocation().clone().add(1, 0, 0)); return;
        }
        double stop = getConfig().getDouble("cat.follow-distance", 2.2);
        if (distance <= stop || distance < .01) return;
        Vector direction = owner.getLocation().toVector().subtract(kitten.getLocation().toVector());
        direction.setY(0);
        if (direction.lengthSquared() < .001) return;
        direction.normalize().multiply(getConfig().getDouble("cat.follow-speed", .22));
        Vector velocity = kitten.getVelocity();
        kitten.setVelocity(new Vector(direction.getX(), velocity.getY(), direction.getZ()));
        Location front = kitten.getLocation().add(direction.clone().normalize().multiply(.7));
        if (!front.getBlock().isPassable() && front.clone().add(0, 1, 0).getBlock().isPassable() && kitten.isOnGround()) {
            kitten.setVelocity(kitten.getVelocity().setY(.34));
        }
    }

    /** Defensive combat: only retaliates against monsters targeting the owner or the kitten. */
    private void defendOwner(Player owner, Cat kitten, long now) {
        if (!getConfig().getBoolean("combat.enabled", true)) return;
        long last = lastAttackAt.getOrDefault(owner.getUniqueId(), 0L);
        if (now - last < getConfig().getLong("combat.attack-cooldown-ms", 1300L)) return;
        double range = getConfig().getDouble("combat.range", 4.0);
        for (Entity nearby : kitten.getNearbyEntities(range, range, range)) {
            if (!(nearby instanceof Monster)) continue;
            Monster monster = (Monster) nearby;
            if (monster.isDead()) continue;
            LivingEntity target = monster.getTarget();
            if (target != owner && target != kitten) continue;
            kitten.swingMainHand();
            monster.damage(getConfig().getDouble("combat.damage", 2.0), kitten);
            Vector push = monster.getLocation().toVector().subtract(kitten.getLocation().toVector());
            if (push.lengthSquared() > .01) monster.setVelocity(push.normalize().multiply(.35).setY(.18));
            lastAttackAt.put(owner.getUniqueId(), now);
            if (random.nextInt(100) < 20) owner.sendMessage(c("&fМурзик: &eНе трогай моего хозяина! Мяу!"));
            break;
        }
    }

    private void autonomousChat(Player owner, long now) {
        if (!getConfig().getBoolean("ai.autonomous-chat", true)) return;
        UUID id = owner.getUniqueId();
        if (now < nextSocialAt.getOrDefault(id, 0L)) return;
        int min = Math.max(90, getConfig().getInt("ai.idle-min-seconds", 240));
        int max = Math.max(min, getConfig().getInt("ai.idle-max-seconds", 420));
        nextSocialAt.put(id, now + (min + random.nextInt(max - min + 1)) * 1000L);
        ai.ask(id, owner.getName(), "Ты белый котёнок Мурзик. Сам начни короткую, естественную реплику хозяину. Не утверждай, что сделал что-то вне поддерживаемых игровых действий.",
                answer -> { if (owner.isOnline() && cat(id) != null) owner.sendMessage(c("&fМурзик: &e" + answer)); });
    }

    @EventHandler public void onCatDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof Monster) {
            EntityDamageByEntityEvent damage = event.getEntity().getLastDamageCause() instanceof EntityDamageByEntityEvent
                    ? (EntityDamageByEntityEvent) event.getEntity().getLastDamageCause() : null;
            if (damage != null && damage.getDamager() instanceof Cat) {
                Cat attacker = (Cat) damage.getDamager();
                for (Map.Entry<UUID, UUID> entry : cats.entrySet()) {
                    if (entry.getValue().equals(attacker.getUniqueId())) {
                        speakToOwnerAboutMob(entry.getKey());
                        break;
                    }
                }
            }
        }
        if (!(event.getEntity() instanceof Cat)) return;
        UUID deadId = event.getEntity().getUniqueId();
        UUID owner = null;
        for (Map.Entry<UUID, UUID> entry : cats.entrySet()) if (entry.getValue().equals(deadId)) { owner = entry.getKey(); break; }
        if (owner == null) return;
        cats.remove(owner);
        long delay = Math.max(10L, getConfig().getLong("cat.respawn-seconds", 60L)) * 1000L;
        respawnAt.put(owner, System.currentTimeMillis() + delay);
        saveData();
        Player player = Bukkit.getPlayer(owner);
        if (player != null) player.sendMessage(c("&cМурзик пропал... Он вернётся через " + (delay / 1000L) + " сек."));
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        UUID owner = event.getPlayer().getUniqueId();
        if (cats.containsKey(owner) && cat(owner) == null && !respawnAt.containsKey(owner)) {
            respawnAt.put(owner, System.currentTimeMillis() + 5000L);
            saveData();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOwnerMine(BlockBreakEvent event) {
        Player owner = event.getPlayer();
        UUID ownerId = owner.getUniqueId();
        Cat kitten = cat(ownerId);
        Block block = event.getBlock();
        if (kitten == null || !mining.getOrDefault(ownerId,
                getConfig().getBoolean("mining.enabled-by-default", true))
                || !isOre(block.getType()) || !isPickaxe(owner.getInventory().getItemInMainHand().getType())
                || !Objects.equals(owner.getWorld(), kitten.getWorld())
                || kitten.getLocation().distanceSquared(block.getLocation())
                > Math.pow(getConfig().getDouble("mining.range", 8.0), 2)) return;

        long now = System.currentTimeMillis();
        long cooldown = Math.max(0L, getConfig().getLong("mining.vein-cooldown-ms", 1200L));
        if (now - lastVeinAt.getOrDefault(ownerId, 0L) < cooldown
                || !miningAssistActive.add(ownerId)) return;
        lastVeinAt.put(ownerId, now);
        Material ore = block.getType();
        Location origin = block.getLocation().clone();
        Bukkit.getScheduler().runTask(this, () -> {
            try {
                mineNearbyVein(owner, ownerId, origin, ore);
            } finally {
                miningAssistActive.remove(ownerId);
            }
        });
    }

    private void mineNearbyVein(Player owner, UUID ownerId, Location origin, Material ore) {
        if (!owner.isOnline() || cat(ownerId) == null || !mining.getOrDefault(ownerId, true)) return;
        World world = origin.getWorld();
        if (world == null) return;
        int limit = Math.max(0, Math.min(64, getConfig().getInt("mining.max-extra-blocks", 8)));
        if (limit == 0) return;

        Queue<Block> queue = new ArrayDeque<>();
        Set<Location> visited = new HashSet<>();
        Block start = world.getBlockAt(origin);
        visited.add(start.getLocation());
        addAdjacentOres(start, ore, queue, visited);
        int broken = 0;
        while (!queue.isEmpty() && broken < limit && owner.isOnline()) {
            Block candidate = queue.remove();
            if (candidate.getType() != ore) continue;
            Cat kitten = cat(ownerId);
            if (kitten == null || kitten.getLocation().distanceSquared(candidate.getLocation())
                    > Math.pow(getConfig().getDouble("mining.range", 8.0), 2)) continue;
            ItemStack tool = owner.getInventory().getItemInMainHand();
            if (!isPickaxe(tool.getType())) break;

            BlockBreakEvent assistEvent = new BlockBreakEvent(candidate, owner);
            Bukkit.getPluginManager().callEvent(assistEvent);
            if (assistEvent.isCancelled() || candidate.getType() != ore) continue;
            if (assistEvent.isDropItems()) {
                if (!candidate.breakNaturally(tool)) continue;
            } else {
                candidate.setType(Material.AIR);
            }
            broken++;
            damagePickaxe(owner, tool);
            int experience = assistEvent.getExpToDrop() > 0
                    ? assistEvent.getExpToDrop() : experienceForOre(ore, tool);
            if (experience > 0) {
                ExperienceOrb orb = world.spawn(candidate.getLocation().add(.5, .5, .5), ExperienceOrb.class);
                orb.setExperience(experience);
            }
            kitten.getWorld().spawnParticle(Particle.CRIT, candidate.getLocation().add(.5, .5, .5),
                    5, .2, .2, .2, .04);
            addAdjacentOres(candidate, ore, queue, visited);
        }
        if (broken > 0) owner.sendMessage(c("&fМурзик: &eЯ добыл ещё " + broken + " блоков руды!"));
    }

    private void addAdjacentOres(Block block, Material ore, Queue<Block> queue, Set<Location> visited) {
        BlockFace[] faces = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH,
                BlockFace.EAST, BlockFace.WEST};
        for (BlockFace face : faces) {
            Block adjacent = block.getRelative(face);
            if (adjacent.getType() == ore && visited.add(adjacent.getLocation())) queue.add(adjacent);
        }
    }

    private boolean isOre(Material material) {
        return material.name().endsWith("_ORE") || material == Material.ANCIENT_DEBRIS;
    }

    private boolean isPickaxe(Material material) {
        return material.name().endsWith("_PICKAXE");
    }

    private int experienceForOre(Material ore, ItemStack tool) {
        if (tool.containsEnchantment(Enchantment.SILK_TOUCH)) return 0;
        switch (ore) {
            case COAL_ORE: return random.nextInt(3);
            case DIAMOND_ORE:
            case EMERALD_ORE: return 3 + random.nextInt(5);
            case LAPIS_ORE:
            case NETHER_QUARTZ_ORE: return 2 + random.nextInt(4);
            case REDSTONE_ORE: return 1 + random.nextInt(5);
            case NETHER_GOLD_ORE: return random.nextInt(2);
            default: return 0;
        }
    }

    private void damagePickaxe(Player owner, ItemStack tool) {
        if (owner.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        short maxDurability = tool.getType().getMaxDurability();
        if (maxDurability <= 0) return;
        int unbreaking = tool.getEnchantmentLevel(Enchantment.DURABILITY);
        if (unbreaking > 0 && random.nextInt(unbreaking + 1) != 0) return;
        short nextDurability = (short) (tool.getDurability() + 1);
        if (nextDurability >= maxDurability) {
            owner.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            owner.playSound(owner.getLocation(), org.bukkit.Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
        } else {
            tool.setDurability(nextDurability);
            owner.getInventory().setItemInMainHand(tool);
        }
    }

    @EventHandler
    public void onMentionInChat(AsyncPlayerChatEvent event) {
        String message = event.getMessage().trim();
        String lower = message.toLowerCase(Locale.ROOT);
        String[] mentions = {"мурзик", "murzik"};
        for (String mention : mentions) {
            if (lower.equals(mention) || lower.startsWith(mention + ",") || lower.startsWith(mention + " ")
                    || lower.startsWith(mention + ":")) {
                String prompt = message.substring(mention.length()).replaceFirst("^[,:!?.\\s]+", "").trim();
                if (prompt.isEmpty()) return;
                event.setCancelled(true);
                UUID ownerId = event.getPlayer().getUniqueId();
                String playerName = event.getPlayer().getName();
                Bukkit.getScheduler().runTask(this, () -> {
                    Player owner = Bukkit.getPlayer(ownerId);
                    if (owner != null) respondTo(owner, playerName, prompt);
                });
                return;
            }
        }
    }

    private void speakToOwnerAboutMob(UUID ownerId) {
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null || !owner.isOnline() || !getConfig().getBoolean("mob-banter.enabled", true)) return;
        long now = System.currentTimeMillis();
        long cooldown = Math.max(30L, getConfig().getLong("mob-banter.cooldown-seconds", 120L)) * 1000L;
        long last = lastBanterAt.getOrDefault(ownerId, 0L);
        double chance = Math.max(0.0, Math.min(1.0, getConfig().getDouble("mob-banter.chance", 0.2)));
        if (now - last < cooldown || random.nextDouble() > chance) return;
        lastBanterAt.put(ownerId, now);
        String[] quips = {
                "Ха-ха! Кажется, у него был плохой день!",
                "Мяу! Вот так встречают незваных гостей!",
                "Хи-хи, этот моб явно не прочитал правила!",
                "Мур! И кто тут теперь страшный?",
                "Кажется, он хотел пошутить... но шутка вышла короткой!"
        };
        owner.sendMessage(c("&fМурзик: &e" + quips[random.nextInt(quips.length)]));
    }

    private void respondTo(Player owner, String playerName, String prompt) {
        UUID ownerId = owner.getUniqueId();
        if (cat(ownerId) == null) {
            owner.sendMessage(c("&cУ тебя пока нет доступного Мурзика."));
            return;
        }
        long cooldown = Math.max(1L, getConfig().getLong("ai.chat-cooldown-seconds", 3L)) * 1000L;
        long now = System.currentTimeMillis();
        long last = lastTalkAt.getOrDefault(ownerId, 0L);
        if (now - last < cooldown) {
            owner.sendMessage(c("&7Мурзик ещё думает. Подожди немного."));
            return;
        }
        lastTalkAt.put(ownerId, now);
        ai.ask(ownerId, playerName, prompt, answer -> {
            if (owner.isOnline() && cat(ownerId) != null) {
                owner.sendMessage(c("&fМурзик: &e" + answer));
            }
        });
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) { sender.sendMessage("Команда доступна игроку."); return true; }
        Player player = (Player) sender; UUID id = player.getUniqueId();
        if (args.length == 0) { help(player); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create": create(player); break;
            case "toggle":
                if (cat(id) == null) { player.sendMessage(c("&cСначала создай Мурзика: /chillai create")); break; }
                boolean enabled = !following.getOrDefault(id, true); following.put(id, enabled); saveData();
                player.sendMessage(c(enabled ? "&aМурзик следует за тобой." : "&eМурзик остался на месте.")); break;
            case "follow": following.put(id, true); saveData(); player.sendMessage(c("&aСледование включено.")); break;
            case "stay": following.put(id, false); saveData(); player.sendMessage(c("&eМурзик будет ждать здесь.")); break;
            case "come":
                Cat kitten = cat(id);
                if (kitten == null) player.sendMessage(c("&cМурзик сейчас недоступен."));
                else { kitten.teleport(player.getLocation().add(1, 0, 0)); player.sendMessage(c("&aМурзик прибежал!")); }
                break;
            case "mine":
                if (cat(id) == null) { player.sendMessage(c("&cСначала создай Мурзика: /chillai create")); break; }
                boolean mineEnabled = !mining.getOrDefault(id,
                        getConfig().getBoolean("mining.enabled-by-default", true));
                mining.put(id, mineEnabled);
                saveData();
                player.sendMessage(c(mineEnabled
                        ? "&aМурзик будет помогать добывать соседние блоки руды."
                        : "&eПомощь Мурзика с добычей выключена."));
                break;
            case "talk":
                if (cat(id) == null) { player.sendMessage(c("&cУ тебя пока нет доступного Мурзика.")); break; }
                if (args.length < 2) { player.sendMessage(c("&e/chillai talk <сообщение>")); break; }
                String prompt = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                respondTo(player, player.getName(), prompt);
                break;
            case "remove":
                Cat old = cat(id); if (old != null) old.remove();
                cats.remove(id); following.remove(id); mining.remove(id); respawnAt.remove(id);
                lastAttackAt.remove(id); lastVeinAt.remove(id); nextSocialAt.remove(id);
                lastBanterAt.remove(id); lastTalkAt.remove(id);
                ai.forget(id); saveData(); player.sendMessage(c("&eМурзик удалён вместе с его памятью.")); break;
            default: help(player);
        }
        return true;
    }

    private void help(Player p) {
        p.sendMessage(c("&6&lChillMineAI &7— Мурзик-котёнок"));
        p.sendMessage(c("&e/chillai create &7— создать Мурзика"));
        p.sendMessage(c("&e/chillai toggle &7— переключить следование"));
        p.sendMessage(c("&e/chillai follow &7— следовать за мной"));
        p.sendMessage(c("&e/chillai stay &7— остаться на месте"));
        p.sendMessage(c("&e/chillai come &7— позвать к себе"));
        p.sendMessage(c("&e/chillai mine &7— включить/выключить помощь с рудой"));
        p.sendMessage(c("&e/chillai talk <текст> &7— поговорить"));
        p.sendMessage(c("&7Напиши в чат «Мурзик, ...», чтобы поговорить без команды."));
        p.sendMessage(c("&e/chillai remove &7— удалить Мурзика"));
    }
    private String c(String s) { return ChatColor.translateAlternateColorCodes('&', s); }
}
