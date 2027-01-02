package ru.sqwid.sakurabedwars;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.configuration.file.YamlConfiguration;

public final class SakuraBedWars extends JavaPlugin implements Listener, CommandExecutor {
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private final Map<UUID, String> playerArena = new ConcurrentHashMap<>();
    private final Map<UUID, TeamColor> playerTeam = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> partyLeader = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> pendingInvites = new ConcurrentHashMap<>();
    private final Map<UUID, String> setupMode = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerStats> stats = new ConcurrentHashMap<>();
    private String setupArena = "main";
    private File statsFile;

    private enum TeamColor {
        GREEN("Зелёная", Material.LIME_WOOL, ChatColor.GREEN),
        DARK_GREEN("Тёмно-зелёная", Material.GREEN_WOOL, ChatColor.DARK_GREEN),
        RED("Красная", Material.RED_WOOL, ChatColor.RED),
        BLUE("Синяя", Material.BLUE_WOOL, ChatColor.BLUE),
        CYAN("Бирюзовая", Material.CYAN_WOOL, ChatColor.AQUA),
        YELLOW("Жёлтая", Material.YELLOW_WOOL, ChatColor.YELLOW),
        ORANGE("Оранжевая", Material.ORANGE_WOOL, ChatColor.GOLD),
        PURPLE("Фиолетовая", Material.PURPLE_WOOL, ChatColor.DARK_PURPLE);
        final String display; final Material wool; final ChatColor chat;
        TeamColor(String display, Material wool, ChatColor chat) { this.display=display; this.wool=wool; this.chat=chat; }
    }
    private enum State { WAITING, PREPARING, RUNNING, ENDING }
    private enum GenType { IRON, GOLD, DIAMOND, EMERALD }

    private static final String PREFIX = ChatColor.LIGHT_PURPLE + "[SakuraBW] " + ChatColor.GRAY;
    private static final String ADMIN_TITLE = ChatColor.DARK_PURPLE + "SakuraBedWars • Админ";
    private static final String TEAM_TITLE = ChatColor.DARK_PURPLE + "Выбор команды";
    private static final String SHOP_TITLE = ChatColor.DARK_GREEN + "Магазин Sakura";
    private static final String CATEGORY_TITLE = ChatColor.DARK_GREEN + "Категории магазина";
    private static final String UPGRADE_TITLE = ChatColor.DARK_PURPLE + "Улучшения команды";

    @Override public void onEnable() {
        saveDefaultConfig(); migrateShopDefaults(); loadArenas();
        statsFile = new File(getDataFolder(), "stats.yml");
        loadStats();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("sbw")).setExecutor(this);
        getLogger().info("SakuraBedWars enabled. Arenas loaded: " + arenas.size());
    }

    private void migrateShopDefaults() {
        try (InputStream defaultsStream = getResource("config.yml")) {
            if (defaultsStream == null) throw new IllegalStateException("Bundled config.yml is missing");
            org.bukkit.configuration.file.YamlConfiguration defaults =
                    org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                            new InputStreamReader(defaultsStream, StandardCharsets.UTF_8));
            List<Map<?, ?>> configuredItems = getConfig().getMapList("shop.items");
            List<Map<?, ?>> defaultItems = defaults.getMapList("shop.items");
            Set<String> knownItems = new HashSet<>();
            for (Map<?, ?> item : configuredItems) knownItems.add(shopItemKey(item));
            boolean changed = false;
            for (Map<?, ?> item : defaultItems) {
                if (knownItems.add(shopItemKey(item))) {
                    configuredItems.add(new LinkedHashMap<>(item));
                    changed = true;
                }
            }
            if (changed) {
                getConfig().set("shop.items", configuredItems);
                saveConfig();
            }
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Could not load bundled shop defaults", ex);
        }
    }

    private String shopItemKey(Map<?, ?> item) {
        return String.valueOf(item.get("category")) + ":" + String.valueOf(item.get("material"))
                + ":" + String.valueOf(item.containsKey("potion-type") ? item.get("potion-type") : "");
    }

    @Override public void onDisable() { for (Arena a : arenas.values()) { if (a.task != null) a.task.cancel(); restoreArena(a); } saveArenas(); saveStats(); }

    private void loadArenas() {
        arenas.clear(); ConfigurationSection root = getConfig().getConfigurationSection("arenas");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(name); if (sec == null) continue;
            Arena a = new Arena(name); a.lobby = readLoc(sec.getConfigurationSection("lobby"));
            a.pos1 = readLoc(sec.getConfigurationSection("pos1"));
            a.pos2 = readLoc(sec.getConfigurationSection("pos2"));
            ConfigurationSection teams = sec.getConfigurationSection("teams");
            if (teams != null) for (String key : teams.getKeys(false)) try {
                TeamColor c = parseTeamColor(key); ConfigurationSection ts = teams.getConfigurationSection(key);
                if (ts == null) continue;
                TeamData td = new TeamData(c); td.bed = readLoc(ts.getConfigurationSection("bed")); td.spawn = readLoc(ts.getConfigurationSection("spawn"));
                a.teams.put(c, td);
            } catch (Exception ignored) {}
            List<?> gens = sec.getList("generators", Collections.emptyList());
            for (Object o : gens) if (o instanceof Map) {
                Map<?,?> m=(Map<?,?>)o; try { a.generators.add(new Generator(readLocMap(m), GenType.valueOf(String.valueOf(m.get("type"))))); } catch (Exception ignored) {}
            }
            for (String raw : sec.getStringList("shops")) { Location l=parseLoc(raw); if(l!=null) a.shops.add(l); }
            arenas.put(name,a);
        }
    }
    private TeamColor parseTeamColor(String key) {
        switch (key) {
            case "AQUA": return TeamColor.CYAN;
            case "PINK": return TeamColor.PURPLE;
            case "WHITE": return TeamColor.ORANGE;
            case "GRAY": return TeamColor.GREEN;
            case "GREEN": return TeamColor.DARK_GREEN;
            default: return TeamColor.valueOf(key);
        }
    }
    private void saveArenas() {
        getConfig().set("arenas", null);
        for (Arena a : arenas.values()) {
            String p="arenas."+a.name; if(a.lobby!=null) writeLoc(p+".lobby",a.lobby);
            if(a.pos1!=null) writeLoc(p+".pos1",a.pos1);
            if(a.pos2!=null) writeLoc(p+".pos2",a.pos2);
            for (TeamData t:a.teams.values()) { if(t.bed!=null) writeLoc(p+".teams."+t.color.name()+".bed",t.bed); if(t.spawn!=null) writeLoc(p+".teams."+t.color.name()+".spawn",t.spawn); }
            List<Map<String,Object>> gs=new ArrayList<>(); for(Generator g:a.generators) { Map<String,Object> m=locMap(g.location); m.put("type",g.type.name()); gs.add(m); }
            getConfig().set(p+".generators",gs); List<String> ss=new ArrayList<>(); for(Location l:a.shops) ss.add(locString(l)); getConfig().set(p+".shops",ss);
        }
        saveConfig();
    }
    private Location readLoc(ConfigurationSection s) { if(s==null)return null; World w=Bukkit.getWorld(s.getString("world","")); if(w==null)return null; return new Location(w,s.getDouble("x"),s.getDouble("y"),s.getDouble("z"), (float)s.getDouble("yaw"), (float)s.getDouble("pitch")); }
    private void writeLoc(String p,Location l){getConfig().set(p+".world",l.getWorld().getName());getConfig().set(p+".x",l.getX());getConfig().set(p+".y",l.getY());getConfig().set(p+".z",l.getZ());getConfig().set(p+".yaw",l.getYaw());getConfig().set(p+".pitch",l.getPitch());}
    private Map<String,Object> locMap(Location l){Map<String,Object> m=new HashMap<>();m.put("world",l.getWorld().getName());m.put("x",l.getX());m.put("y",l.getY());m.put("z",l.getZ());return m;}
    private Location readLocMap(Map<?,?> m){World w=Bukkit.getWorld(String.valueOf(m.get("world")));return w==null?null:new Location(w,((Number)m.get("x")).doubleValue(),((Number)m.get("y")).doubleValue(),((Number)m.get("z")).doubleValue());}
    private String locString(Location l){return l.getWorld().getName()+","+l.getX()+","+l.getY()+","+l.getZ();}
    private Location parseLoc(String s){try{String[] a=s.split(",");World w=Bukkit.getWorld(a[0]);return w==null?null:new Location(w,Double.parseDouble(a[1]),Double.parseDouble(a[2]),Double.parseDouble(a[3]));}catch(Exception e){return null;}}

    private void loadStats() {
        if (!statsFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(statsFile);
        for (String key : yaml.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                stats.put(id, new PlayerStats(yaml.getInt(key + ".kills"),
                        yaml.getInt(key + ".deaths"), yaml.getInt(key + ".wins"),
                        yaml.getString(key + ".name", "")));
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Skipping invalid player statistics key: " + key);
            }
        }
    }

    private synchronized void saveStats() {
        YamlConfiguration yaml = new YamlConfiguration();
        stats.forEach((id, value) -> {
            yaml.set(id + ".kills", value.kills);
            yaml.set(id + ".deaths", value.deaths);
            yaml.set(id + ".wins", value.wins);
            yaml.set(id + ".name", value.name);
        });
        try {
            if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
                throw new IOException("Could not create plugin data directory");
            }
            yaml.save(statsFile);
        } catch (IOException exception) {
            getLogger().severe("Could not save player statistics: " + exception.getMessage());
        }
    }

    private PlayerStats playerStats(UUID id) {
        return stats.computeIfAbsent(id, ignored -> new PlayerStats(0, 0, 0));
    }

    private void showStats(CommandSender sender, String[] args) {
        PlayerStats value;
        String name;
        if (args.length > 1) {
            Player online = Bukkit.getPlayerExact(args[1]);
            Map.Entry<UUID, PlayerStats> found = online == null ? stats.entrySet().stream()
                    .filter(entry -> args[1].equalsIgnoreCase(entry.getValue().name))
                    .findFirst().orElse(null) : new AbstractMap.SimpleImmutableEntry<>(
                    online.getUniqueId(), stats.getOrDefault(online.getUniqueId(),
                    new PlayerStats(0, 0, 0, online.getName())));
            if (found == null) {
                sender.sendMessage(PREFIX + "Статистика игрока не найдена.");
                return;
            }
            value = found.getValue();
            name = value.name;
        } else if (sender instanceof Player) {
            Player player = (Player) sender;
            value = stats.getOrDefault(player.getUniqueId(), new PlayerStats(0, 0, 0, player.getName()));
            name = player.getName();
        } else {
            sender.sendMessage(PREFIX + "Использование: /sbw stats <игрок>");
            return;
        }
        double kd = value.deaths == 0 ? value.kills : (double) value.kills / value.deaths;
        sender.sendMessage(PREFIX + "Статистика " + name + ":");
        sender.sendMessage(ChatColor.GRAY + "Победы: " + ChatColor.GREEN + value.wins
                + ChatColor.GRAY + " | Убийства: " + ChatColor.YELLOW + value.kills
                + ChatColor.GRAY + " | Смерти: " + ChatColor.RED + value.deaths
                + ChatColor.GRAY + " | K/D: " + ChatColor.AQUA + String.format(Locale.ROOT, "%.2f", kd));
    }

    private static final class Arena {
        final String name; State state=State.WAITING; Location lobby, pos1, pos2; final Map<TeamColor,TeamData> teams=new EnumMap<>(TeamColor.class);
        final List<Generator> generators=new ArrayList<>(); final List<Location> shops=new ArrayList<>(); final Set<UUID> players=new HashSet<>();
        final List<BlockState> snapshot=new ArrayList<>();
        int elapsed=0; BukkitTask task; final Set<UUID> eliminated=new HashSet<>(); Arena(String n){name=n;}
        int maxPlayers(){return 16;}
        boolean ready(){if(lobby==null||pos1==null||pos2==null||pos1.getWorld()==null||!pos1.getWorld().equals(pos2.getWorld()))return false;for(TeamColor c:TeamColor.values()){TeamData t=teams.get(c);if(t==null||t.spawn==null||t.bed==null)return false;}return true;}
    }
    private static final class TeamData { final TeamColor color; Location bed,spawn; boolean bedAlive=true, sharpness; int protection, haste; final Set<UUID> members=new HashSet<>(); TeamData(TeamColor c){color=c;} }
    private static final class Generator { final Location location; final GenType type; Generator(Location l,GenType t){location=l;type=t;} }
    private static final class PlayerStats { int kills, deaths, wins; String name; PlayerStats(int kills,int deaths,int wins){this(kills,deaths,wins,"");} PlayerStats(int kills,int deaths,int wins,String name){this.kills=kills;this.deaths=deaths;this.wins=wins;this.name=name;} }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if(args.length==0){sender.sendMessage(PREFIX+"Команды: /sbw menu, /sbw join, /sbw leave, /sbw invite <ник>, /sbw accept, /sbw admin");return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("admin")){if(!admin(sender))return true;if(!(sender instanceof Player))return true;giveAdmin((Player)sender);openAdmin((Player)sender);return true;}
        if(sub.equals("stats")){showStats(sender,args);return true;}
        if(sub.equals("menu")||sub.equals("join")){if(!(sender instanceof Player))return true;openArenaMenu((Player)sender);return true;}
        if(sub.equals("leave")){if(sender instanceof Player)leave((Player)sender);return true;}
        if(sub.equals("invite")&&sender instanceof Player&&args.length>=2){Player p=(Player)sender;Player target=Bukkit.getPlayerExact(args[1]);if(target==null){p.sendMessage(PREFIX+"Игрок не найден или не в сети.");return true;} pendingInvites.put(target.getUniqueId(),p.getUniqueId());target.sendMessage(PREFIX+ChatColor.YELLOW+p.getName()+" приглашает тебя в свою группу. Напиши /sbw accept");p.sendMessage(PREFIX+"Приглашение отправлено.");return true;}
        if(sub.equals("accept")&&sender instanceof Player){Player p=(Player)sender;UUID leader=pendingInvites.remove(p.getUniqueId());if(leader==null){p.sendMessage(PREFIX+"У тебя нет приглашений.");return true;}partyLeader.put(p.getUniqueId(),leader);p.sendMessage(PREFIX+"Ты присоединился к группе. Лидер: "+Bukkit.getOfflinePlayer(leader).getName());return true;}
        if(sub.equals("arena")&&admin(sender)){arenaCommand(sender,args);return true;}
        if(sub.equals("setlobby")&&sender instanceof Player&&admin(sender)){Arena a=selectedArena();a.lobby=((Player)sender).getLocation();saveArenas();sender.sendMessage(PREFIX+"Лобби арены "+a.name+" сохранено.");return true;}
        return true;
    }
    private boolean admin(CommandSender s){if(s.hasPermission("sakurabedwars.admin"))return true;s.sendMessage(PREFIX+"Недостаточно прав.");return false;}
    private Arena selectedArena(){return arenas.computeIfAbsent(setupArena,Arena::new);}
    private void arenaCommand(CommandSender s,String[] args){if(args.length>=3&&args[1].equalsIgnoreCase("create")){String n=args[2];if(arenas.containsKey(n)){s.sendMessage(PREFIX+"Такая арена уже существует.");return;}arenas.put(n,new Arena(n));setupArena=n;saveArenas();s.sendMessage(PREFIX+"Создана арена "+n+". Выбрана для настройки.");}
        else if(args.length>=3&&args[1].equalsIgnoreCase("select")){if(!arenas.containsKey(args[2])){s.sendMessage(PREFIX+"Арена не найдена.");return;}setupArena=args[2];s.sendMessage(PREFIX+"Выбрана арена "+setupArena);}
        else if(args.length>=2&&(args[1].equalsIgnoreCase("pos1")||args[1].equalsIgnoreCase("pos2"))&&s instanceof Player){Player p=(Player)s;Arena a=selectedArena();Location corner=p.getLocation().getBlock().getLocation();if(args[1].equalsIgnoreCase("pos1"))a.pos1=corner;else a.pos2=corner;saveArenas();s.sendMessage(PREFIX+"Угол "+args[1]+" арены "+a.name+" установлен: "+corner.getBlockX()+" "+corner.getBlockY()+" "+corner.getBlockZ());}
        else if(args.length>=2&&args[1].equalsIgnoreCase("list")){s.sendMessage(PREFIX+"Арены: "+String.join(", ",arenas.keySet()));}
        else s.sendMessage(PREFIX+"/sbw arena create <имя> | select <имя> | pos1 | pos2 | list");}

    private ItemStack item(Material m,String name,String... lore){ItemStack it=new ItemStack(m);ItemMeta im=it.getItemMeta();im.setDisplayName(name);im.setLore(Arrays.asList(lore));it.setItemMeta(im);return it;}
    private void giveAdmin(Player p){p.getInventory().addItem(item(Material.STICK,ChatColor.LIGHT_PURPLE+"Палочка кроватей","ПКМ по кровати: назначить цвет команды"));p.getInventory().addItem(item(Material.BLAZE_ROD,ChatColor.AQUA+"Палочка спавна","ПКМ по блоку: точка появления команды"));p.getInventory().addItem(item(Material.EMERALD,ChatColor.GREEN+"Создать магазин","ПКМ по блоку: создать NPC-магазин"));p.getInventory().addItem(item(Material.DIAMOND,ChatColor.AQUA+"Генератор ресурсов","ПКМ по блоку: настроить генератор"));}
    private boolean named(ItemStack it,String s){return it!=null&&it.hasItemMeta()&&s.equals(it.getItemMeta().getDisplayName());}
    private void openAdmin(Player p){Inventory inv=Bukkit.createInventory(null,27,ADMIN_TITLE);inv.setItem(10,item(Material.RED_BED,ChatColor.RED+"Настроить кровати","Выдай палочку кроватей"));inv.setItem(12,item(Material.BLAZE_ROD,ChatColor.AQUA+"Точки появления","Выдай палочку спавна"));inv.setItem(14,item(Material.EMERALD,ChatColor.GREEN+"NPC-магазин","Изумруд в руке + ПКМ по блоку"));inv.setItem(16,item(Material.DIAMOND,ChatColor.AQUA+"Генераторы","Алмаз в руке + ПКМ по блоку"));inv.setItem(22,item(Material.PAPER,ChatColor.YELLOW+"Текущая арена: "+setupArena,"/sbw arena select <имя>"));p.openInventory(inv);}
    private void openColorMenu(Player p,String mode,Location clicked){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_PURPLE+"Выбери цвет команды");int[] slots={0,1,2,3,4,5,6,7};int i=0;for(TeamColor c:TeamColor.values()){ItemStack it=item(c.wool,c.chat+c.display,"Нажми, чтобы назначить цвет");ItemMeta im=it.getItemMeta();im.setLocalizedName(mode+":"+c.name()+":"+locString(clicked));it.setItemMeta(im);inv.setItem(slots[i++],it);}p.openInventory(inv);}

    @EventHandler public void onInteract(PlayerInteractEvent e){if(e.getAction()!=org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK||e.getClickedBlock()==null)return;Player p=e.getPlayer();ItemStack hand=e.getItem();if(hand==null)return;Block b=e.getClickedBlock();
        if(named(hand,ChatColor.LIGHT_PURPLE+"Палочка кроватей")){e.setCancelled(true);if(b.getType().name().endsWith("BED")){openColorMenu(p,"BED",b.getLocation());}else p.sendMessage(PREFIX+"Нужно нажать на кровать.");}
        else if(named(hand,ChatColor.AQUA+"Палочка спавна")){e.setCancelled(true);openColorMenu(p,"SPAWN",b.getLocation().add(.5,1,.5));}
        else if(named(hand,ChatColor.GREEN+"Создать магазин")){e.setCancelled(true);Location l=b.getLocation().add(.5,1,.5);Villager v=(Villager)b.getWorld().spawnEntity(l,EntityType.VILLAGER);v.setCustomName(ChatColor.GREEN+"Магазин Sakura");v.setCustomNameVisible(true);v.setAI(false);v.setInvulnerable(true);v.setSilent(true);v.setProfession(Villager.Profession.WEAPONSMITH);selectedArena().shops.add(l);saveArenas();p.sendMessage(PREFIX+"NPC-магазин создан.");}
        else if(named(hand,ChatColor.AQUA+"Генератор ресурсов")){e.setCancelled(true);openGeneratorMenu(p,b.getLocation().add(.5,1,.5));}
    }
    private void openGeneratorMenu(Player p,Location loc){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_AQUA+"Тип генератора");GenType[] types=GenType.values();Material[] mats={Material.IRON_INGOT,Material.GOLD_INGOT,Material.DIAMOND,Material.EMERALD};for(int i=0;i<types.length;i++){ItemStack it=item(mats[i],ChatColor.YELLOW+types[i].name(),"Создать генератор здесь");ItemMeta im=it.getItemMeta();im.setLocalizedName("GEN:"+types[i]+":"+locString(loc));it.setItemMeta(im);inv.setItem(10+i*2,it);}p.openInventory(inv);}

    @EventHandler public void onInventory(InventoryClickEvent e){if(!(e.getWhoClicked() instanceof Player))return;Player p=(Player)e.getWhoClicked();String title=e.getView().getTitle();if(title.equals(ADMIN_TITLE)){e.setCancelled(true);return;}
        if(title.equals(ChatColor.DARK_PURPLE+"Выбери цвет команды")){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":",3);if(d.length!=3)return;Location l=parseLoc(d[2]);if(l==null)return;TeamColor c=TeamColor.valueOf(d[1]);Arena a=selectedArena();TeamData td=a.teams.computeIfAbsent(c,TeamData::new);if(d[0].equals("BED"))td.bed=l;else td.spawn=l;saveArenas();p.closeInventory();p.sendMessage(PREFIX+(d[0].equals("BED")?"Кровать":"Точка появления")+" команды "+c.display+" сохранена.");return;}
        if(title.equals(ChatColor.DARK_AQUA+"Тип генератора")){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":",2);String[] x=d[1].split(":",2);Location l=parseLoc(x[1]);if(l==null)return;selectedArena().generators.add(new Generator(l,GenType.valueOf(x[0])));saveArenas();p.closeInventory();p.sendMessage(PREFIX+"Генератор "+x[0]+" добавлен.");return;}
        if(title.equals(TEAM_TITLE)){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":");joinArena(p,d[0],TeamColor.valueOf(d[1]));return;}
        if(title.equals(CATEGORY_TITLE)){e.setCancelled(true);ItemStack selected=e.getCurrentItem();if(selected==null||!selected.hasItemMeta()||!selected.getItemMeta().hasLocalizedName())return;String cat=selected.getItemMeta().getLocalizedName().replace("CATEGORY:","");if(cat.equals("UPGRADES"))openTeamUpgrades(p);else openShopItems(p,cat);return;}
        if(title.equals(UPGRADE_TITLE)){e.setCancelled(true);buyTeamUpgrade(p,e.getCurrentItem());return;}
        if(title.startsWith(SHOP_TITLE)){e.setCancelled(true);buy(p,e.getCurrentItem());}
    }

    private void openArenaMenu(Player p){Inventory inv=Bukkit.createInventory(null,27,TEAM_TITLE);int slot=0;int teamLimit=getConfig().getInt("settings.max-players-per-team",2);for(Arena a:arenas.values()){if(a.state!=State.WAITING||!a.ready())continue;for(TeamColor c:TeamColor.values()){TeamData td=a.teams.get(c);if(td==null)continue;ItemStack it=item(c.wool,c.chat+a.name+" • "+c.display,"Игроков: "+td.members.size()+"/"+teamLimit,"Нажми, чтобы присоединиться");ItemMeta im=it.getItemMeta();im.setLocalizedName(a.name+":"+c.name());it.setItemMeta(im);if(slot<27)inv.setItem(slot++,it);}}if(slot==0)inv.setItem(13,item(Material.BARRIER,ChatColor.RED+"Нет доступных арен","Администратор ещё не настроил арену"));p.openInventory(inv);}
    private void joinArena(Player p,String arenaName,TeamColor color){Arena a=arenas.get(arenaName);if(a==null||a.state!=State.WAITING){p.sendMessage(PREFIX+"Арена недоступна.");return;}if(playerArena.containsKey(p.getUniqueId()))leave(p);int teamLimit=getConfig().getInt("settings.max-players-per-team",2);TeamData t=a.teams.get(color);if(t==null||t.members.size()>=teamLimit){p.sendMessage(PREFIX+"Команда заполнена.");return;}UUID leader=partyLeader.getOrDefault(p.getUniqueId(),p.getUniqueId());List<Player> party=new ArrayList<>();Player lead=Bukkit.getPlayer(leader);if(lead!=null)party.add(lead);for(Map.Entry<UUID,UUID> en:partyLeader.entrySet())if(en.getValue().equals(leader)){Player q=Bukkit.getPlayer(en.getKey());if(q!=null)party.add(q);}if(party.isEmpty())party.add(p);for(Player q:party){if(a.players.size()>=8*teamLimit||t.members.size()>=teamLimit)break;if(playerArena.containsKey(q.getUniqueId()))continue;t.members.add(q.getUniqueId());a.players.add(q.getUniqueId());playerArena.put(q.getUniqueId(),a.name);playerTeam.put(q.getUniqueId(),color);q.sendMessage(PREFIX+"Ты в команде "+color.chat+color.display+ChatColor.GRAY+" на арене "+a.name);}
        p.closeInventory();broadcast(a,"Игроков: "+a.players.size()+"/16. Подбор длится 60 секунд.");if(a.task==null)startLobbyTimer(a);
    }
    private void startLobbyTimer(Arena a){a.elapsed=0;a.task=new BukkitRunnable(){@Override public void run(){if(a.players.size()<getConfig().getInt("settings.min-players",2)){if(a.elapsed>0)broadcast(a,"Недостаточно игроков. Ожидание продолжается.");a.elapsed=0;a.state=State.WAITING;for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null){p.setWalkSpeed(0.2f);p.setFlySpeed(0.1f);if(a.lobby!=null)p.teleport(a.lobby);}}return;}a.elapsed++;int left=getConfig().getInt("settings.lobby-seconds",60)-a.elapsed;if(left==15){a.state=State.PREPARING;for(UUID id:a.players){Player p=Bukkit.getPlayer(id);TeamColor c=playerTeam.get(id);if(p!=null&&c!=null){TeamData t=a.teams.get(c);if(t!=null&&t.spawn!=null)p.teleport(t.spawn);p.setWalkSpeed(0);p.setFlySpeed(0);p.setFoodLevel(20);}}broadcast(a,"До начала игры 15 секунд! Игроки перемещены на базы.");}
            if(left<=10&&left>0)broadcast(a,"Начало через "+left+"...");if(left<=0){if(!captureArena(a)){broadcast(a,"Не удалось сохранить карту для сброса. Проверьте границы арены.");for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null){p.setWalkSpeed(0.2f);p.setFlySpeed(0.1f);if(a.lobby!=null)p.teleport(a.lobby);}}a.state=State.WAITING;cancel();a.task=null;return;}resetTeamUpgrades(a);a.eliminated.clear();for(TeamData team:a.teams.values())team.bedAlive=true;a.state=State.RUNNING;for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null){p.setWalkSpeed(0.2f);p.setFlySpeed(0.1f);}}broadcast(a,"ИГРА НАЧАЛАСЬ! Защищайте кровати!");startGenerators(a);cancel();a.task=null;}}}.runTaskTimer(this,20L,20L);}
    private void leave(Player p){String n=playerArena.remove(p.getUniqueId());TeamColor c=playerTeam.remove(p.getUniqueId());if(n!=null){Arena a=arenas.get(n);if(a!=null){boolean wasRunning=a.state==State.RUNNING;a.players.remove(p.getUniqueId());a.eliminated.remove(p.getUniqueId());if(c!=null&&a.teams.containsKey(c))a.teams.get(c).members.remove(p.getUniqueId());broadcast(a,p.getName()+" покинул игру.");if(wasRunning)checkWinner(a);}}p.setGameMode(GameMode.SURVIVAL);p.setWalkSpeed(0.2f);p.setFlySpeed(0.1f);p.sendMessage(PREFIX+"Ты вышел из игры.");}
    private void broadcast(Arena a,String msg){for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendMessage(PREFIX+msg);}}
    private boolean captureArena(Arena arena) {
        if (arena.pos1 == null || arena.pos2 == null || arena.pos1.getWorld() == null
                || !arena.pos1.getWorld().equals(arena.pos2.getWorld())) return false;
        int minX = Math.min(arena.pos1.getBlockX(), arena.pos2.getBlockX());
        int maxX = Math.max(arena.pos1.getBlockX(), arena.pos2.getBlockX());
        int minY = Math.min(arena.pos1.getBlockY(), arena.pos2.getBlockY());
        int maxY = Math.max(arena.pos1.getBlockY(), arena.pos2.getBlockY());
        int minZ = Math.min(arena.pos1.getBlockZ(), arena.pos2.getBlockZ());
        int maxZ = Math.max(arena.pos1.getBlockZ(), arena.pos2.getBlockZ());
        long volume = (long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        long limit = Math.max(1L, getConfig().getLong("settings.max-reset-blocks", 100000L));
        if (volume > limit) {
            getLogger().warning("Arena " + arena.name + " bounds contain " + volume
                    + " blocks; configured limit is " + limit);
            return false;
        }
        arena.snapshot.clear();
        World world = arena.pos1.getWorld();
        for (int x=minX;x<=maxX;x++) for (int y=minY;y<=maxY;y++) for (int z=minZ;z<=maxZ;z++) {
            arena.snapshot.add(world.getBlockAt(x,y,z).getState());
        }
        getLogger().info("Saved " + arena.snapshot.size() + " blocks for arena reset: " + arena.name);
        return true;
    }

    private void restoreArena(Arena arena) {
        if (arena.snapshot.isEmpty()) return;
        int restored = 0;
        for (BlockState state : arena.snapshot) {
            if (state.update(true, false)) restored++;
        }
        getLogger().info("Restored " + restored + "/" + arena.snapshot.size()
                + " blocks for arena " + arena.name);
        arena.snapshot.clear();
    }

    private void resetTeamUpgrades(Arena arena) {
        for (TeamData team : arena.teams.values()) {
            team.sharpness = false;
            team.protection = 0;
            team.haste = 0;
        }
        for (UUID id : arena.players) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) player.removePotionEffect(PotionEffectType.FAST_DIGGING);
        }
    }

    private void checkWinner(Arena a){if(a.state!=State.RUNNING)return;List<TeamColor> alive=new ArrayList<>();for(TeamColor color:TeamColor.values()){TeamData team=a.teams.get(color);if(team!=null&&team.members.stream().anyMatch(id->a.players.contains(id)&&!a.eliminated.contains(id)))alive.add(color);}if(alive.size()==1){a.state=State.ENDING;TeamColor winner=alive.get(0);for(UUID id:a.teams.get(winner).members){if(!a.players.contains(id)||a.eliminated.contains(id))continue;PlayerStats value=playerStats(id);Player online=Bukkit.getPlayer(id);if(online!=null)value.name=online.getName();value.wins++;}saveStats();broadcast(a,"Команда "+winner.chat+winner.display+ChatColor.GRAY+" победила!");for(UUID id:a.players){Player player=Bukkit.getPlayer(id);if(player!=null)player.sendTitle(winner.chat+"Победа!",ChatColor.GRAY+"Арена: "+a.name,10,80,20);}scheduleArenaReset(a);}else if(alive.isEmpty()){a.state=State.ENDING;broadcast(a,"Матч завершён без победителя.");scheduleArenaReset(a);}}
    private void scheduleArenaReset(Arena arena){long delay=Math.max(1,getConfig().getLong("settings.endgame-seconds",10))*20L;Bukkit.getScheduler().runTaskLater(this,()->{for(UUID id:new HashSet<>(arena.players)){Player player=Bukkit.getPlayer(id);if(player!=null&&arena.lobby!=null)player.teleport(arena.lobby);}restoreArena(arena);for(UUID id:new HashSet<>(arena.players)){playerArena.remove(id);playerTeam.remove(id);Player player=Bukkit.getPlayer(id);if(player!=null){player.setGameMode(GameMode.SURVIVAL);player.setWalkSpeed(0.2f);player.setFlySpeed(0.1f);player.getInventory().clear();player.getInventory().setArmorContents(null);player.removePotionEffect(PotionEffectType.FAST_DIGGING);player.setFireTicks(0);player.setHealth(player.getMaxHealth());player.setFoodLevel(20);player.sendMessage(PREFIX+"Карта восстановлена. Можно начать новый матч.");}}arena.players.clear();arena.eliminated.clear();for(TeamData team:arena.teams.values()){team.members.clear();team.bedAlive=true;}resetTeamUpgrades(arena);arena.state=State.WAITING;},delay);}

    private void startGenerators(Arena a){long interval=getConfig().getLong("settings.generator-interval-ticks",40);new BukkitRunnable(){@Override public void run(){if(a.state!=State.RUNNING){cancel();return;}for(Generator g:a.generators){if(g.location.getWorld()==null)continue;Material m=switch(g.type){case IRON->Material.IRON_INGOT;case GOLD->Material.GOLD_INGOT;case DIAMOND->Material.DIAMOND;case EMERALD->Material.EMERALD;};g.location.getWorld().dropItemNaturally(g.location,m==Material.IRON_INGOT||m==Material.GOLD_INGOT?new ItemStack(m,2):new ItemStack(m,1));}}}.runTaskTimer(this,interval,interval);}
    @EventHandler public void onShopClick(PlayerInteractEntityEvent e){if(!(e.getRightClicked() instanceof Villager))return;Villager v=(Villager)e.getRightClicked();if(v.getCustomName()==null||!ChatColor.stripColor(v.getCustomName()).equals("Магазин Sakura"))return;e.setCancelled(true);if(arenaOf(e.getPlayer())==null){e.getPlayer().sendMessage(PREFIX+"Магазин доступен только во время матча.");return;}openShopCategories(e.getPlayer());}
    private void openShopCategories(Player p){Inventory inv=Bukkit.createInventory(null,27,CATEGORY_TITLE);addCategory(inv,10,Material.IRON_SWORD,ChatColor.RED+"Оружие","WEAPONS");addCategory(inv,11,Material.IRON_CHESTPLATE,ChatColor.BLUE+"Броня","ARMOR");addCategory(inv,12,Material.OAK_PLANKS,ChatColor.YELLOW+"Блоки","BLOCKS");addCategory(inv,13,Material.IRON_PICKAXE,ChatColor.GRAY+"Инструменты","TOOLS");addCategory(inv,14,Material.BOW,ChatColor.AQUA+"Дальний бой","RANGED");addCategory(inv,15,Material.POTION,ChatColor.LIGHT_PURPLE+"Зелья","POTIONS");addCategory(inv,16,Material.TNT,ChatColor.GOLD+"Полезное","UTILITY");addCategory(inv,22,Material.GOLDEN_APPLE,ChatColor.GREEN+"Еда","FOOD");addCategory(inv,26,Material.DIAMOND_CHESTPLATE,ChatColor.LIGHT_PURPLE+"Улучшения команды","UPGRADES");p.openInventory(inv);}
    private void addCategory(Inventory inv,int slot,Material icon,String title,String key){ItemStack it=item(icon,title,"Нажми, чтобы открыть");ItemMeta meta=it.getItemMeta();meta.setLocalizedName("CATEGORY:"+key);it.setItemMeta(meta);inv.setItem(slot,it);}
    private void openTeamUpgrades(Player player) {
        TeamData team = teamOf(player);
        if (team == null) {
            player.sendMessage(PREFIX + "Ты не состоишь в команде.");
            return;
        }
        Inventory inventory = Bukkit.createInventory(null, 27, UPGRADE_TITLE);
        int sharpCost = Math.max(1, getConfig().getInt("team-upgrades.sharpness-cost", 4));
        ItemStack sharpness = item(Material.DIAMOND_SWORD, ChatColor.YELLOW + "Острота I",
                "Улучшает мечи всей команды.",
                team.sharpness ? ChatColor.GREEN + "Уже куплено" : "Цена: " + sharpCost + " алмазов");
        setAction(sharpness, "UPGRADE:sharpness");
        inventory.setItem(11, sharpness);

        List<Integer> protectionCosts = getConfig().getIntegerList("team-upgrades.protection-costs");
        int protectionNextCost = nextUpgradeCost(protectionCosts, team.protection);
        ItemStack protection = item(Material.IRON_CHESTPLATE, ChatColor.AQUA + "Защита "
                        + roman(team.protection + 1),
                "Защищает броню всех игроков команды.",
                protectionNextCost < 0 ? ChatColor.GREEN + "Максимальный уровень"
                        : "Уровень команды: " + team.protection + " | Цена: " + protectionNextCost + " алмазов");
        setAction(protection, "UPGRADE:protection");
        inventory.setItem(13, protection);

        List<Integer> hasteCosts = getConfig().getIntegerList("team-upgrades.haste-costs");
        int hasteNextCost = nextUpgradeCost(hasteCosts, team.haste);
        ItemStack haste = item(Material.IRON_PICKAXE, ChatColor.GREEN + "Спешка "
                        + roman(team.haste + 1),
                "Ускоряет добычу всей команды.",
                hasteNextCost < 0 ? ChatColor.GREEN + "Максимальный уровень"
                        : "Уровень команды: " + team.haste + " | Цена: " + hasteNextCost + " алмазов");
        setAction(haste, "UPGRADE:haste");
        inventory.setItem(15, haste);
        player.openInventory(inventory);
    }

    private void setAction(ItemStack item, String action) {
        ItemMeta meta = item.getItemMeta();
        meta.setLocalizedName(action);
        item.setItemMeta(meta);
    }

    private int nextUpgradeCost(List<Integer> costs, int currentLevel) {
        return currentLevel < 0 || currentLevel >= costs.size() ? -1 : costs.get(currentLevel);
    }

    private String roman(int number) {
        switch (number) {
            case 1: return "I";
            case 2: return "II";
            case 3: return "III";
            default: return String.valueOf(number);
        }
    }

    private TeamData teamOf(Player player) {
        Arena arena = arenaOf(player);
        TeamColor color = playerTeam.get(player.getUniqueId());
        return arena == null || color == null ? null : arena.teams.get(color);
    }

    private void buyTeamUpgrade(Player player, ItemStack clicked) {
        if (clicked == null || !clicked.hasItemMeta() || !clicked.getItemMeta().hasLocalizedName()) return;
        Arena arena = arenaOf(player);
        TeamData team = teamOf(player);
        if (arena == null || arena.state != State.RUNNING || team == null) {
            player.sendMessage(PREFIX + "Улучшения доступны только во время матча.");
            return;
        }
        String action = clicked.getItemMeta().getLocalizedName();
        int cost;
        switch (action) {
            case "UPGRADE:sharpness":
                if (team.sharpness) { player.sendMessage(PREFIX + "Острота уже куплена."); return; }
                cost = Math.max(1, getConfig().getInt("team-upgrades.sharpness-cost", 4));
                break;
            case "UPGRADE:protection":
                cost = nextUpgradeCost(getConfig().getIntegerList("team-upgrades.protection-costs"), team.protection);
                if (cost < 0) { player.sendMessage(PREFIX + "Защита уже максимального уровня."); return; }
                break;
            case "UPGRADE:haste":
                cost = nextUpgradeCost(getConfig().getIntegerList("team-upgrades.haste-costs"), team.haste);
                if (cost < 0) { player.sendMessage(PREFIX + "Спешка уже максимального уровня."); return; }
                break;
            default: return;
        }
        if (count(player, Material.DIAMOND) < cost) {
            player.sendMessage(PREFIX + "Для улучшения нужно " + cost + " алмазов.");
            return;
        }
        remove(player, Material.DIAMOND, cost);
        switch (action) {
            case "UPGRADE:sharpness": team.sharpness = true; break;
            case "UPGRADE:protection": team.protection++; break;
            case "UPGRADE:haste": team.haste++; break;
        }
        for (UUID member : team.members) {
            Player teammate = Bukkit.getPlayer(member);
            if (teammate != null && arena.players.contains(member) && !arena.eliminated.contains(member)) {
                applyTeamUpgrades(teammate, team);
            }
        }
        broadcast(arena, team.color.chat + team.color.display + ChatColor.GRAY
                + " купила улучшение: " + ChatColor.YELLOW + action.substring("UPGRADE:".length()) + ".");
        openTeamUpgrades(player);
    }

    private void applyTeamUpgrades(Player player, TeamData team) {
        if (team.sharpness) {
            for (ItemStack stack : player.getInventory().getContents()) {
                if (stack != null && stack.getType().name().endsWith("_SWORD")) {
                    stack.addUnsafeEnchantment(Enchantment.DAMAGE_ALL, 1);
                }
            }
        }
        if (team.protection > 0) {
            EntityEquipment equipment = player.getEquipment();
            for (ItemStack armor : Arrays.asList(equipment.getHelmet(), equipment.getChestplate(),
                    equipment.getLeggings(), equipment.getBoots())) {
                if (armor != null && isArmor(armor.getType())) {
                    armor.addUnsafeEnchantment(Enchantment.PROTECTION_ENVIRONMENTAL, team.protection);
                }
            }
        }
        if (team.haste > 0) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.FAST_DIGGING,
                    20 * 60 * 60, team.haste - 1, true, false), true);
        }
    }

    private boolean isArmor(Material material) {
        String name = material.name();
        return name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS");
    }
    private void openShopItems(Player p,String cat){Inventory inv=Bukkit.createInventory(null,54,SHOP_TITLE+" • "+cat);for(Map<?,?> row:getConfig().getMapList("shop.items")){if(!String.valueOf(row.get("category")).equalsIgnoreCase(cat))continue;try{Material m=Material.valueOf(String.valueOf(row.get("material")));Material cost=Material.valueOf(String.valueOf(row.get("price-type")));int price=((Number)row.get("price")).intValue();int amount=((Number)row.get("amount")).intValue();String name=String.valueOf(row.containsKey("name")?row.get("name"):m.name());ItemStack it=item(m,ChatColor.YELLOW+name,"Цена: "+price+" "+resourceName(cost));ItemMeta im=it.getItemMeta();String potion=String.valueOf(row.containsKey("potion-type")?row.get("potion-type"):"");String slot=String.valueOf(row.containsKey("slot")?row.get("slot"):"");im.setLocalizedName("BUY:"+m.name()+":"+cost.name()+":"+price+":"+amount+":"+potion+":"+slot);it.setItemMeta(im);inv.addItem(it);}catch(Exception ex){getLogger().warning("Некорректная запись магазина: "+row);}}if(cat.equalsIgnoreCase("BLOCKS")){TeamColor team=playerTeam.get(p.getUniqueId());if(team!=null){ItemStack wool=item(team.wool,team.chat+"Шерсть команды","16 блоков","Цена: 4 железа");ItemMeta meta=wool.getItemMeta();meta.setLocalizedName("BUY_TEAM_WOOL:IRON_INGOT:4:16");wool.setItemMeta(meta);inv.addItem(wool);}}p.openInventory(inv);}
    private String resourceName(Material material){switch(material){case IRON_INGOT:return "железа";case GOLD_INGOT:return "золота";case DIAMOND:return "алмазов";case EMERALD:return "изумрудов";default:return material.name();}}
    private void buy(Player p,ItemStack it){if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":",-1);try{if(d[0].equals("BUY_TEAM_WOOL")){TeamColor team=playerTeam.get(p.getUniqueId());if(team==null)return;Material cost=Material.valueOf(d[1]);int price=Integer.parseInt(d[2]),amount=Integer.parseInt(d[3]);if(count(p,cost)<price){p.sendMessage(PREFIX+"Недостаточно ресурсов.");return;}remove(p,cost,price);giveItem(p,new ItemStack(team.wool,amount));p.sendMessage(PREFIX+"Ты купил шерсть своей команды!");return;}if(d.length!=7||!d[0].equals("BUY"))return;Material product=Material.valueOf(d[1]),cost=Material.valueOf(d[2]);int price=Integer.parseInt(d[3]),amount=Integer.parseInt(d[4]);if(price<=0||amount<=0||count(p,cost)<price){p.sendMessage(PREFIX+"Недостаточно ресурсов.");return;}ItemStack purchased=new ItemStack(product,amount);if(product==Material.POTION&&!d[5].isEmpty()){PotionMeta meta=(PotionMeta)purchased.getItemMeta();meta.setBasePotionData(new PotionData(PotionType.valueOf(d[5])));purchased.setItemMeta(meta);}TeamData team=teamOf(p);if(team!=null&&team.sharpness&&product.name().endsWith("_SWORD"))purchased.addUnsafeEnchantment(Enchantment.DAMAGE_ALL,1);if(team!=null&&team.protection>0&&d[6].length()>0)purchased.addUnsafeEnchantment(Enchantment.PROTECTION_ENVIRONMENTAL,team.protection);remove(p,cost,price);if(d[6].isEmpty())giveItem(p,purchased);else equip(p,d[6],purchased);if(team!=null)applyTeamUpgrades(p,team);p.sendMessage(PREFIX+"Покупка совершена!");}catch(IllegalArgumentException ex){getLogger().warning("Не удалось обработать покупку SakuraBedWars: "+String.join(":",d));p.sendMessage(PREFIX+"Этот предмет сейчас недоступен.");}}
    private void equip(Player p,String slot,ItemStack item){EntityEquipment equipment=p.getEquipment();ItemStack previous;switch(slot){case "HELMET":previous=equipment.getHelmet();equipment.setHelmet(item);break;case "CHESTPLATE":previous=equipment.getChestplate();equipment.setChestplate(item);break;case "LEGGINGS":previous=equipment.getLeggings();equipment.setLeggings(item);break;case "BOOTS":previous=equipment.getBoots();equipment.setBoots(item);break;default:throw new IllegalArgumentException("Unknown armor slot: "+slot);}if(previous!=null&&previous.getType()!=Material.AIR)giveItem(p,previous);}
    private void giveItem(Player p,ItemStack item){Map<Integer,ItemStack> leftovers=p.getInventory().addItem(item);for(ItemStack leftover:leftovers.values())p.getWorld().dropItemNaturally(p.getLocation(),leftover);}
    private int count(Player p,Material m){int n=0;for(ItemStack it:p.getInventory().getContents())if(it!=null&&it.getType()==m)n+=it.getAmount();return n;}
    private void remove(Player p,Material m,int n){for(int i=0;i<p.getInventory().getSize()&&n>0;i++){ItemStack it=p.getInventory().getItem(i);if(it!=null&&it.getType()==m){int take=Math.min(n,it.getAmount());it.setAmount(it.getAmount()-take);n-=take;if(it.getAmount()==0)p.getInventory().setItem(i,null);}}}

    @EventHandler public void onMove(PlayerMoveEvent e){Location from=e.getFrom(),to=e.getTo();if(to==null||(from.getX()==to.getX()&&from.getY()==to.getY()&&from.getZ()==to.getZ()))return;String n=playerArena.get(e.getPlayer().getUniqueId());if(n==null)return;Arena a=arenas.get(n);if(a!=null&&a.state==State.PREPARING&&(from.getX()!=to.getX()||from.getZ()!=to.getZ()))e.setTo(new Location(from.getWorld(),from.getX(),to.getY(),from.getZ(),to.getYaw(),to.getPitch()));}
    @EventHandler public void onDamage(EntityDamageEvent e){if(e.getEntity() instanceof Player){Arena a=arenaOf((Player)e.getEntity());if(a!=null&&a.state!=State.RUNNING)e.setCancelled(true);}}
    @EventHandler public void onBlockBreak(BlockBreakEvent e){Player p=e.getPlayer();Arena a=arenaOf(p);if(a==null)return;if(a.state!=State.RUNNING){e.setCancelled(true);return;}for(TeamData t:a.teams.values())if(t.bed!=null&&sameBlock(t.bed,e.getBlock().getLocation())){TeamColor own=playerTeam.get(p.getUniqueId());if(own==t.color){e.setCancelled(true);p.sendMessage(PREFIX+"Нельзя ломать свою кровать.");return;}t.bedAlive=false;broadcast(a,p.getName()+" сломал кровать команды "+t.color.display+"!");return;}}
    @EventHandler public void onPlace(BlockPlaceEvent e){Arena a=arenaOf(e.getPlayer());if(a!=null&&a.state!=State.RUNNING)e.setCancelled(true);}
    @EventHandler public void onDeath(PlayerDeathEvent e){Player p=e.getEntity();Arena a=arenaOf(p);if(a==null||a.state!=State.RUNNING)return;PlayerStats deadStats=playerStats(p.getUniqueId());deadStats.name=p.getName();deadStats.deaths++;Player killer=p.getKiller();if(killer!=null&&arenaOf(killer)==a&&!Objects.equals(playerTeam.get(killer.getUniqueId()),playerTeam.get(p.getUniqueId()))){PlayerStats killerStats=playerStats(killer.getUniqueId());killerStats.name=killer.getName();killerStats.kills++;broadcast(a,killer.getName()+" убил "+p.getName()+".");}saveStats();TeamColor c=playerTeam.get(p.getUniqueId());TeamData t=c==null?null:a.teams.get(c);if(t!=null&&t.bedAlive){broadcast(a,p.getName()+" погибнет и возродится у своей кровати.");}else{a.eliminated.add(p.getUniqueId());broadcast(a,p.getName()+" окончательно выбыл из игры!");checkWinner(a);Bukkit.getScheduler().runTaskLater(this,()->{if(p.isOnline()&&a.eliminated.contains(p.getUniqueId()))p.setGameMode(GameMode.SPECTATOR);},2L);}}
    @EventHandler public void onRespawn(PlayerRespawnEvent e){Player p=e.getPlayer();Arena a=arenaOf(p);if(a==null||a.state!=State.RUNNING)return;if(a.eliminated.contains(p.getUniqueId())){if(a.lobby!=null)e.setRespawnLocation(a.lobby);Bukkit.getScheduler().runTaskLater(this,()->p.setGameMode(GameMode.SPECTATOR),1L);return;}TeamColor c=playerTeam.get(p.getUniqueId());TeamData team=c==null?null:a.teams.get(c);if(team!=null&&team.bedAlive&&team.spawn!=null){e.setRespawnLocation(team.spawn);Bukkit.getScheduler().runTaskLater(this,()->{if(p.isOnline()&&arenaOf(p)==a&&a.state==State.RUNNING)applyTeamUpgrades(p,team);},1L);}}
    @EventHandler public void onQuit(PlayerQuitEvent e){if(playerArena.containsKey(e.getPlayer().getUniqueId()))leave(e.getPlayer());}
    private Arena arenaOf(Player p){String n=playerArena.get(p.getUniqueId());return n==null?null:arenas.get(n);}
    private boolean sameBlock(Location a,Location b){return a.getWorld().equals(b.getWorld())&&a.getBlockX()==b.getBlockX()&&a.getBlockY()==b.getBlockY()&&a.getBlockZ()==b.getBlockZ();}
}
