package ru.sqwid.sakurabedwars;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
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
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class SakuraBedWars extends JavaPlugin implements Listener, CommandExecutor {
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private final Map<UUID, String> playerArena = new ConcurrentHashMap<>();
    private final Map<UUID, TeamColor> playerTeam = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> partyLeader = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> pendingInvites = new ConcurrentHashMap<>();
    private final Map<UUID, String> setupMode = new ConcurrentHashMap<>();
    private String setupArena = "main";

    private enum TeamColor {
        RED("Красная", Material.RED_WOOL, ChatColor.RED), BLUE("Синяя", Material.BLUE_WOOL, ChatColor.BLUE),
        GREEN("Зелёная", Material.GREEN_WOOL, ChatColor.GREEN), YELLOW("Жёлтая", Material.YELLOW_WOOL, ChatColor.YELLOW),
        AQUA("Голубая", Material.LIGHT_BLUE_WOOL, ChatColor.AQUA), PINK("Розовая", Material.PINK_WOOL, ChatColor.LIGHT_PURPLE),
        WHITE("Белая", Material.WHITE_WOOL, ChatColor.WHITE), GRAY("Серая", Material.GRAY_WOOL, ChatColor.GRAY);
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

    @Override public void onEnable() {
        saveDefaultConfig(); loadArenas();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("sbw")).setExecutor(this);
        getLogger().info("SakuraBedWars enabled. Arenas loaded: " + arenas.size());
    }

    @Override public void onDisable() { for (Arena a : arenas.values()) if (a.task != null) a.task.cancel(); saveArenas(); }

    private void loadArenas() {
        arenas.clear(); ConfigurationSection root = getConfig().getConfigurationSection("arenas");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(name); if (sec == null) continue;
            Arena a = new Arena(name); a.lobby = readLoc(sec.getConfigurationSection("lobby"));
            ConfigurationSection teams = sec.getConfigurationSection("teams");
            if (teams != null) for (String key : teams.getKeys(false)) try {
                TeamColor c = TeamColor.valueOf(key); ConfigurationSection ts = teams.getConfigurationSection(key);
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
    private void saveArenas() {
        getConfig().set("arenas", null);
        for (Arena a : arenas.values()) {
            String p="arenas."+a.name; if(a.lobby!=null) writeLoc(p+".lobby",a.lobby);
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

    private static final class Arena {
        final String name; State state=State.WAITING; Location lobby; final Map<TeamColor,TeamData> teams=new EnumMap<>(TeamColor.class);
        final List<Generator> generators=new ArrayList<>(); final List<Location> shops=new ArrayList<>(); final Set<UUID> players=new HashSet<>();
        int elapsed=0; BukkitTask task; Arena(String n){name=n;}
        int maxPlayers(){return 16;}
        boolean ready(){if(lobby==null)return false;for(TeamColor c:TeamColor.values()){TeamData t=teams.get(c);if(t==null||t.spawn==null||t.bed==null)return false;}return true;}
    }
    private static final class TeamData { final TeamColor color; Location bed,spawn; boolean bedAlive=true; final Set<UUID> members=new HashSet<>(); TeamData(TeamColor c){color=c;} }
    private static final class Generator { final Location location; final GenType type; Generator(Location l,GenType t){location=l;type=t;} }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if(args.length==0){sender.sendMessage(PREFIX+"Команды: /sbw menu, /sbw join, /sbw leave, /sbw invite <ник>, /sbw accept, /sbw admin");return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("admin")){if(!admin(sender))return true;if(!(sender instanceof Player))return true;giveAdmin((Player)sender);openAdmin((Player)sender);return true;}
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
        else if(args.length>=2&&args[1].equalsIgnoreCase("list")){s.sendMessage(PREFIX+"Арены: "+String.join(", ",arenas.keySet()));}
        else s.sendMessage(PREFIX+"/sbw arena create <имя> | select <имя> | list");}

    private ItemStack item(Material m,String name,String... lore){ItemStack it=new ItemStack(m);ItemMeta im=it.getItemMeta();im.setDisplayName(name);im.setLore(Arrays.asList(lore));it.setItemMeta(im);return it;}
    private void giveAdmin(Player p){p.getInventory().addItem(item(Material.STICK,ChatColor.LIGHT_PURPLE+"Палочка кроватей","ПКМ по кровати: назначить цвет команды"));p.getInventory().addItem(item(Material.BLAZE_ROD,ChatColor.AQUA+"Палочка спавна","ПКМ по блоку: точка появления команды"));p.getInventory().addItem(item(Material.EMERALD,ChatColor.GREEN+"Создать магазин","ПКМ по блоку: создать NPC-магазин"));p.getInventory().addItem(item(Material.DIAMOND,ChatColor.AQUA+"Генератор ресурсов","ПКМ по блоку: настроить генератор"));}
    private boolean named(ItemStack it,String s){return it!=null&&it.hasItemMeta()&&s.equals(it.getItemMeta().getDisplayName());}
    private void openAdmin(Player p){Inventory inv=Bukkit.createInventory(null,27,ADMIN_TITLE);inv.setItem(10,item(Material.RED_BED,ChatColor.RED+"Настроить кровати","Выдай палочку кроватей"));inv.setItem(12,item(Material.BLAZE_ROD,ChatColor.AQUA+"Точки появления","Выдай палочку спавна"));inv.setItem(14,item(Material.EMERALD,ChatColor.GREEN+"NPC-магазин","Изумруд в руке + ПКМ по блоку"));inv.setItem(16,item(Material.DIAMOND,ChatColor.AQUA+"Генераторы","Алмаз в руке + ПКМ по блоку"));inv.setItem(22,item(Material.PAPER,ChatColor.YELLOW+"Текущая арена: "+setupArena,"/sbw arena select <имя>"));p.openInventory(inv);}
    private void openColorMenu(Player p,String mode,Location clicked){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_PURPLE+"Выбери цвет команды");int[] slots={0,1,2,3,4,5,6,7};int i=0;for(TeamColor c:TeamColor.values()){ItemStack it=item(c.wool,c.chat+c.display,"Нажми, чтобы назначить цвет");ItemMeta im=it.getItemMeta();im.setLocalizedName(mode+":"+locString(clicked));it.setItemMeta(im);inv.setItem(slots[i++],it);}p.openInventory(inv);}

    @EventHandler public void onInteract(PlayerInteractEvent e){if(e.getAction()!=org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK||e.getClickedBlock()==null)return;Player p=e.getPlayer();ItemStack hand=e.getItem();if(hand==null)return;Block b=e.getClickedBlock();
        if(named(hand,ChatColor.LIGHT_PURPLE+"Палочка кроватей")){e.setCancelled(true);if(b.getType().name().endsWith("BED")){openColorMenu(p,"BED",b.getLocation());}else p.sendMessage(PREFIX+"Нужно нажать на кровать.");}
        else if(named(hand,ChatColor.AQUA+"Палочка спавна")){e.setCancelled(true);openColorMenu(p,"SPAWN",b.getLocation().add(.5,1,.5));}
        else if(named(hand,ChatColor.GREEN+"Создать магазин")){e.setCancelled(true);Location l=b.getLocation().add(.5,1,.5);Villager v=(Villager)b.getWorld().spawnEntity(l,EntityType.VILLAGER);v.setCustomName(ChatColor.GREEN+"Магазин Sakura");v.setCustomNameVisible(true);v.setAI(false);v.setInvulnerable(true);v.setSilent(true);v.setProfession(Villager.Profession.WEAPONSMITH);selectedArena().shops.add(l);saveArenas();p.sendMessage(PREFIX+"NPC-магазин создан.");}
        else if(named(hand,ChatColor.AQUA+"Генератор ресурсов")){e.setCancelled(true);openGeneratorMenu(p,b.getLocation().add(.5,1,.5));}
    }
    private void openGeneratorMenu(Player p,Location loc){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_AQUA+"Тип генератора");GenType[] types=GenType.values();Material[] mats={Material.IRON_INGOT,Material.GOLD_INGOT,Material.DIAMOND,Material.EMERALD};for(int i=0;i<types.length;i++){ItemStack it=item(mats[i],ChatColor.YELLOW+types[i].name(),"Создать генератор здесь");ItemMeta im=it.getItemMeta();im.setLocalizedName("GEN:"+types[i]+":"+locString(loc));it.setItemMeta(im);inv.setItem(10+i*2,it);}p.openInventory(inv);}

    @EventHandler public void onInventory(InventoryClickEvent e){if(!(e.getWhoClicked() instanceof Player))return;Player p=(Player)e.getWhoClicked();String title=e.getView().getTitle();if(title.equals(ADMIN_TITLE)){e.setCancelled(true);return;}
        if(title.equals(ChatColor.DARK_PURPLE+"Выбери цвет команды")){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":",2);Location l=parseLoc(d[1]);if(l==null)return;TeamColor c=TeamColor.valueOf(it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Красная")?"RED":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Синяя")?"BLUE":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Зелёная")?"GREEN":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Жёлтая")?"YELLOW":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Голубая")?"AQUA":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Розовая")?"PINK":it.getItemMeta().getDisplayName().replaceAll("§.","").equals("Белая")?"WHITE":"GRAY");Arena a=selectedArena();TeamData td=a.teams.computeIfAbsent(c,TeamData::new);if(d[0].equals("BED"))td.bed=l;else td.spawn=l;saveArenas();p.closeInventory();p.sendMessage(PREFIX+(d[0].equals("BED")?"Кровать":"Точка появления")+" команды "+c.display+" сохранена.");return;}
        if(title.equals(ChatColor.DARK_AQUA+"Тип генератора")){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":",2);String[] x=d[1].split(":",2);Location l=parseLoc(x[1]);if(l==null)return;selectedArena().generators.add(new Generator(l,GenType.valueOf(x[0])));saveArenas();p.closeInventory();p.sendMessage(PREFIX+"Генератор "+x[0]+" добавлен.");return;}
        if(title.equals(TEAM_TITLE)){e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":");joinArena(p,d[0],TeamColor.valueOf(d[1]));return;}
        if(title.equals(CATEGORY_TITLE)){e.setCancelled(true);String cat=e.getCurrentItem()==null?"":ChatColor.stripColor(e.getCurrentItem().getItemMeta().getDisplayName());if(cat.isEmpty())return;openShopItems(p,cat);return;}
        if(title.startsWith(SHOP_TITLE)){e.setCancelled(true);buy(p,e.getCurrentItem());}
    }

    private void openArenaMenu(Player p){Inventory inv=Bukkit.createInventory(null,27,TEAM_TITLE);int slot=0;for(Arena a:arenas.values()){if(a.state!=State.WAITING||!a.ready())continue;for(TeamColor c:TeamColor.values()){TeamData td=a.teams.get(c);if(td==null)continue;ItemStack it=item(c.wool,c.chat+a.name+" • "+c.display,"Игроков: "+td.members.size()+"/2","Нажми, чтобы присоединиться");ItemMeta im=it.getItemMeta();im.setLocalizedName(a.name+":"+c.name());it.setItemMeta(im);if(slot<27)inv.setItem(slot++,it);}}if(slot==0)inv.setItem(13,item(Material.BARRIER,ChatColor.RED+"Нет доступных арен","Администратор ещё не настроил арену"));p.openInventory(inv);}
    private void joinArena(Player p,String arenaName,TeamColor color){Arena a=arenas.get(arenaName);if(a==null||a.state!=State.WAITING){p.sendMessage(PREFIX+"Арена недоступна.");return;}if(playerArena.containsKey(p.getUniqueId()))leave(p);TeamData t=a.teams.get(color);if(t==null||t.members.size()>=2){p.sendMessage(PREFIX+"Команда заполнена.");return;}UUID leader=partyLeader.getOrDefault(p.getUniqueId(),p.getUniqueId());List<Player> party=new ArrayList<>();Player lead=Bukkit.getPlayer(leader);if(lead!=null)party.add(lead);for(Map.Entry<UUID,UUID> en:partyLeader.entrySet())if(en.getValue().equals(leader)){Player q=Bukkit.getPlayer(en.getKey());if(q!=null)party.add(q);}if(party.isEmpty())party.add(p);for(Player q:party){if(a.players.size()>=16||t.members.size()>=2)break;if(playerArena.containsKey(q.getUniqueId()))continue;t.members.add(q.getUniqueId());a.players.add(q.getUniqueId());playerArena.put(q.getUniqueId(),a.name);playerTeam.put(q.getUniqueId(),color);q.sendMessage(PREFIX+"Ты в команде "+color.chat+color.display+ChatColor.GRAY+" на арене "+a.name);}
        p.closeInventory();broadcast(a,"Игроков: "+a.players.size()+"/16. Подбор длится 60 секунд.");if(a.task==null)startLobbyTimer(a);
    }
    private void startLobbyTimer(Arena a){a.elapsed=0;a.task=new BukkitRunnable(){@Override public void run(){if(a.players.size()<getConfig().getInt("settings.min-players",2)){if(a.elapsed>0)broadcast(a,"Недостаточно игроков. Ожидание продолжается.");a.elapsed=0;return;}a.elapsed++;int left=getConfig().getInt("settings.lobby-seconds",60)-a.elapsed;if(left==15){a.state=State.PREPARING;for(UUID id:a.players){Player p=Bukkit.getPlayer(id);TeamColor c=playerTeam.get(id);if(p!=null&&c!=null){TeamData t=a.teams.get(c);if(t!=null&&t.spawn!=null)p.teleport(t.spawn);p.setWalkSpeed(0);p.setFlySpeed(0);p.setFoodLevel(20);}}broadcast(a,"До начала игры 15 секунд! Игроки перемещены на базы.");}
            if(left<=10&&left>0)broadcast(a,"Начало через "+left+"...");if(left<=0){a.state=State.RUNNING;for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null)p.setWalkSpeed(0.2f);}broadcast(a,"ИГРА НАЧАЛАСЬ! Защищайте кровати!");startGenerators(a);cancel();a.task=null;}}}.runTaskTimer(this,20L,20L);}
    private void leave(Player p){String n=playerArena.remove(p.getUniqueId());TeamColor c=playerTeam.remove(p.getUniqueId());if(n!=null){Arena a=arenas.get(n);if(a!=null){a.players.remove(p.getUniqueId());if(c!=null&&a.teams.containsKey(c))a.teams.get(c).members.remove(p.getUniqueId());broadcast(a,p.getName()+" покинул игру.");}}p.setWalkSpeed(0.2f);p.sendMessage(PREFIX+"Ты вышел из игры.");}
    private void broadcast(Arena a,String msg){for(UUID id:a.players){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendMessage(PREFIX+msg);}}

    private void startGenerators(Arena a){long interval=getConfig().getLong("settings.generator-interval-ticks",40);new BukkitRunnable(){@Override public void run(){if(a.state!=State.RUNNING){cancel();return;}for(Generator g:a.generators){if(g.location.getWorld()==null)continue;Material m=switch(g.type){case IRON->Material.IRON_INGOT;case GOLD->Material.GOLD_INGOT;case DIAMOND->Material.DIAMOND;case EMERALD->Material.EMERALD;};g.location.getWorld().dropItemNaturally(g.location,m==Material.IRON_INGOT||m==Material.GOLD_INGOT?new ItemStack(m,2):new ItemStack(m,1));}}}.runTaskTimer(this,interval,interval);}
    @EventHandler public void onShopClick(PlayerInteractEntityEvent e){if(!(e.getRightClicked() instanceof Villager))return;Villager v=(Villager)e.getRightClicked();if(v.getCustomName()==null||!ChatColor.stripColor(v.getCustomName()).equals("Магазин Sakura"))return;e.setCancelled(true);openShopCategories(e.getPlayer());}
    private void openShopCategories(Player p){Inventory inv=Bukkit.createInventory(null,27,CATEGORY_TITLE);inv.setItem(10,item(Material.IRON_SWORD,ChatColor.RED+"WEAPONS"));inv.setItem(12,item(Material.IRON_CHESTPLATE,ChatColor.BLUE+"ARMOR"));inv.setItem(14,item(Material.OAK_PLANKS,ChatColor.YELLOW+"BLOCKS"));inv.setItem(16,item(Material.GOLDEN_APPLE,ChatColor.GREEN+"FOOD"));p.openInventory(inv);}
    private void openShopItems(Player p,String cat){Inventory inv=Bukkit.createInventory(null,54,SHOP_TITLE+" • "+cat);for(Map<?,?> row:getConfig().getMapList("shop.items")){if(!String.valueOf(row.get("category")).equalsIgnoreCase(cat))continue;try{Material m=Material.valueOf(String.valueOf(row.get("material")));Material cost=Material.valueOf(String.valueOf(row.get("price-type")));int price=((Number)row.get("price")).intValue();int amount=((Number)row.get("amount")).intValue();ItemStack it=item(m,ChatColor.YELLOW+m.name(),"Цена: "+price+" "+cost.name());ItemMeta im=it.getItemMeta();im.setLocalizedName("BUY:"+m.name()+":"+cost.name()+":"+price+":"+amount);it.setItemMeta(im);inv.addItem(it);}catch(Exception ignored){}}if(cat.equalsIgnoreCase("BLOCKS")){TeamColor team=playerTeam.get(p.getUniqueId());if(team!=null){ItemStack wool=item(team.wool,team.chat+"Шерсть команды", "16 блоков", "Цена: 4 железа");ItemMeta meta=wool.getItemMeta();meta.setLocalizedName("BUY_TEAM_WOOL:IRON_INGOT:4:16");wool.setItemMeta(meta);inv.addItem(wool);}}p.openInventory(inv);}
    private void buy(Player p,ItemStack it){if(it==null||!it.hasItemMeta()||!it.getItemMeta().hasLocalizedName())return;String[] d=it.getItemMeta().getLocalizedName().split(":");try{if(d[0].equals("BUY_TEAM_WOOL")){TeamColor team=playerTeam.get(p.getUniqueId());if(team==null)return;Material cost=Material.valueOf(d[1]);int price=Integer.parseInt(d[2]),amount=Integer.parseInt(d[3]);if(count(p,cost)<price){p.sendMessage(PREFIX+"Недостаточно ресурсов.");return;}remove(p,cost,price);p.getInventory().addItem(new ItemStack(team.wool,amount));p.sendMessage(PREFIX+"Ты купил шерсть своей команды!");return;}if(d.length!=5||!d[0].equals("BUY"))return;Material product=Material.valueOf(d[1]),cost=Material.valueOf(d[2]);int price=Integer.parseInt(d[3]),amount=Integer.parseInt(d[4]);if(count(p,cost)<price){p.sendMessage(PREFIX+"Недостаточно ресурсов.");return;}remove(p,cost,price);p.getInventory().addItem(new ItemStack(product,amount));p.sendMessage(PREFIX+"Покупка совершена!");}catch(Exception ignored){}}
    private int count(Player p,Material m){int n=0;for(ItemStack it:p.getInventory().getContents())if(it!=null&&it.getType()==m)n+=it.getAmount();return n;}
    private void remove(Player p,Material m,int n){for(int i=0;i<p.getInventory().getSize()&&n>0;i++){ItemStack it=p.getInventory().getItem(i);if(it!=null&&it.getType()==m){int take=Math.min(n,it.getAmount());it.setAmount(it.getAmount()-take);n-=take;if(it.getAmount()==0)p.getInventory().setItem(i,null);}}}

    @EventHandler public void onMove(PlayerMoveEvent e){Location from=e.getFrom(),to=e.getTo();if(to==null||(from.getX()==to.getX()&&from.getY()==to.getY()&&from.getZ()==to.getZ()))return;String n=playerArena.get(e.getPlayer().getUniqueId());if(n==null)return;Arena a=arenas.get(n);if(a!=null&&a.state==State.PREPARING&&(from.getX()!=to.getX()||from.getZ()!=to.getZ()))e.setTo(new Location(from.getWorld(),from.getX(),to.getY(),from.getZ(),to.getYaw(),to.getPitch()));}
    @EventHandler public void onDamage(EntityDamageEvent e){if(e.getEntity() instanceof Player){Arena a=arenaOf((Player)e.getEntity());if(a!=null&&a.state!=State.RUNNING)e.setCancelled(true);}}
    @EventHandler public void onBlockBreak(BlockBreakEvent e){Player p=e.getPlayer();Arena a=arenaOf(p);if(a==null)return;if(a.state!=State.RUNNING){e.setCancelled(true);return;}for(TeamData t:a.teams.values())if(t.bed!=null&&sameBlock(t.bed,e.getBlock().getLocation())){TeamColor own=playerTeam.get(p.getUniqueId());if(own==t.color){e.setCancelled(true);p.sendMessage(PREFIX+"Нельзя ломать свою кровать.");return;}t.bedAlive=false;broadcast(a,p.getName()+" сломал кровать команды "+t.color.display+"!");return;}}
    @EventHandler public void onPlace(BlockPlaceEvent e){Arena a=arenaOf(e.getPlayer());if(a!=null&&a.state!=State.RUNNING)e.setCancelled(true);}
    @EventHandler public void onDeath(PlayerDeathEvent e){Player p=e.getEntity();Arena a=arenaOf(p);if(a==null)return;TeamColor c=playerTeam.get(p.getUniqueId());TeamData t=c==null?null:a.teams.get(c);if(t!=null&&t.bedAlive&&t.spawn!=null){Bukkit.getScheduler().runTaskLater(this,()->p.spigot().respawn(),2L);Bukkit.getScheduler().runTaskLater(this,()->p.teleport(t.spawn),4L);}else{broadcast(a,p.getName()+" выбыл из игры.");}}
    @EventHandler public void onQuit(PlayerQuitEvent e){if(playerArena.containsKey(e.getPlayer().getUniqueId()))leave(e.getPlayer());}
    private Arena arenaOf(Player p){String n=playerArena.get(p.getUniqueId());return n==null?null:arenas.get(n);}
    private boolean sameBlock(Location a,Location b){return a.getWorld().equals(b.getWorld())&&a.getBlockX()==b.getBlockX()&&a.getBlockY()==b.getBlockY()&&a.getBlockZ()==b.getBlockZ();}
}
