package ru.chillmine.wings;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import java.io.File;
import java.io.IOException;
import java.util.*;

public class ChillMineWings extends JavaPlugin implements Listener {
    private Economy economy;
    private File dataFile;
    private YamlConfiguration data;
    private final Map<UUID, ArmorStand> displays = new HashMap<>();
    private final Map<UUID, String> flightModes = new HashMap<>();
    private final NamespacedKey wingKey = new NamespacedKey(this, "wing_set");
    private static final String PREFIX = ChatColor.AQUA + "ChillMineWings " + ChatColor.DARK_GRAY + "» ";

    @Override public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) try { getDataFolder().mkdirs(); dataFile.createNewFile(); } catch (IOException e) { getLogger().severe("Не удалось создать data.yml"); }
        data = YamlConfiguration.loadConfiguration(dataFile);
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp != null) economy = rsp.getProvider();
        getServer().getPluginManager().registerEvents(this, this);
        new BukkitRunnable() { public void run() { tickWings(); } }.runTaskTimer(this, 1L, 2L);
        getLogger().info("ChillMineWings включён. Vault economy: " + (economy != null));
    }
    @Override public void onDisable() { for (ArmorStand a : displays.values()) if (a != null && a.isValid()) a.remove(); saveData(); }
    private void saveData() { try { data.save(dataFile); } catch (IOException e) { getLogger().severe("Не удалось сохранить data.yml: " + e.getMessage()); } }
    private String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }
    private String path(Player p, String key) { return "players." + p.getUniqueId() + "." + key; }
    private Set<String> owned(Player p) { return new HashSet<>(data.getStringList(path(p,"owned"))); }
    private String active(Player p) { return data.getString(path(p,"active"), ""); }
    private boolean admin(Player p) { return p.hasPermission("chillwings.admin"); }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!admin(p)) { p.sendMessage(PREFIX + ChatColor.RED + "Нет прав."); return true; }
            reloadConfig(); p.sendMessage(PREFIX + ChatColor.GREEN + "Конфигурация перезагружена."); return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("mode")) {
            String mode = flightModes.getOrDefault(p.getUniqueId(), getConfig().getString("settings.flight-mode-default", "GLIDE"));
            mode = mode.equalsIgnoreCase("GLIDE") ? "MAGIC" : "GLIDE";
            flightModes.put(p.getUniqueId(), mode);
            p.sendMessage(PREFIX + ChatColor.YELLOW + "Режим полёта: " + (mode.equals("GLIDE") ? "Элитры" : "Магический")); return true;
        }
        openMenu(p); return true;
    }
    private void openMenu(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, color(getConfig().getString("settings.title", "&8ChillMine Wings")));
        WingSet[] sets = WingSet.values(); int[] slots = {10,11,12,13,14,15,16,21,22};
        Set<String> owned = owned(p);
        for (int i=0;i<sets.length;i++) {
            WingSet w=sets[i]; ItemStack item=new ItemStack(w.icon); ItemMeta m=item.getItemMeta();
            m.setDisplayName(color((w.category.equals("Ангельские")?"&f✦ ":w.category.equals("Дьявольские")?"&c✦ ":"&d✿ ")+"&f"+w.name));
            List<String> lore=new ArrayList<>(); lore.add(" ");
            if (admin(p)) lore.add(color("&aНажмите, чтобы получить бесплатно"));
            else if (owned.contains(w.id)) lore.add(color("&aКуплено — нажмите для активации"));
            else lore.add(color("&eЦена: &6"+String.format(Locale.US,"%,.0f",w.price)+" $") );
            if (active(p).equals(w.id)) lore.add(color("&b✦ Сейчас надето"));
            lore.add(color("&7Категория: "+w.category)); m.setLore(lore); m.setCustomModelData(w.model); m.getPersistentDataContainer().set(wingKey, org.bukkit.persistence.PersistentDataType.STRING,w.id); item.setItemMeta(m); inv.setItem(slots[i],item);
        }
        ItemStack info=new ItemStack(Material.NETHER_STAR); ItemMeta im=info.getItemMeta(); im.setDisplayName(color("&bРежим полёта")); im.setLore(Arrays.asList(color("&7/wings mode — переключить режим"),color("&7Текущий: &f"+flightModes.getOrDefault(p.getUniqueId(),getConfig().getString("settings.flight-mode-default","GLIDE"))))); info.setItemMeta(im); inv.setItem(4,info);
        p.openInventory(inv);
    }
    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || e.getView().getTitle()==null || !ChatColor.stripColor(e.getView().getTitle()).contains("ChillMine")) return;
        e.setCancelled(true); ItemStack item=e.getCurrentItem(); if(item==null || !item.hasItemMeta()) return;
        String id=item.getItemMeta().getPersistentDataContainer().get(wingKey,org.bukkit.persistence.PersistentDataType.STRING); if(id==null)return;
        WingSet w=WingSet.byId(id); if(w==null)return;
        Set<String> owned=owned(p);
        if(!admin(p) && !owned.contains(id)) {
            if(economy==null) { p.sendMessage(PREFIX+ChatColor.RED+"Экономика Vault не найдена. Проверь Vault и EssentialsX."); return; }
            if(!economy.has(p,w.price)) { p.sendMessage(PREFIX+ChatColor.RED+"Недостаточно денег!"); p.playSound(p.getLocation(),Sound.ENTITY_VILLAGER_NO,1,1); return; }
            economy.withdrawPlayer(p,w.price); owned.add(id); data.set(path(p,"owned"),new ArrayList<>(owned)); saveData(); p.sendMessage(PREFIX+ChatColor.GREEN+"Покупка успешна!");
        } else if(admin(p) && !owned.contains(id)) { owned.add(id); data.set(path(p,"owned"),new ArrayList<>(owned)); saveData(); }
        if(active(p).equals(id)) { data.set(path(p,"active"),""); removeDisplay(p); p.sendMessage(PREFIX+ChatColor.YELLOW+"Крылья сняты."); }
        else { data.set(path(p,"active"),id); attachDisplay(p,w); p.sendMessage(PREFIX+ChatColor.GREEN+"Активирован комплект: "+w.name); }
        saveData(); p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,1,1); openMenu(p);
    }
    private void attachDisplay(Player p,WingSet w) {
        removeDisplay(p);
        ArmorStand stand=p.getWorld().spawn(p.getLocation(),ArmorStand.class,a->{a.setVisible(false);a.setGravity(false);a.setSmall(true);a.setMarker(true);a.setInvulnerable(true);a.setSilent(true);a.setCollidable(false);});
        ItemStack model=new ItemStack(Material.CARVED_PUMPKIN); ItemMeta meta=model.getItemMeta(); meta.setCustomModelData(w.model); model.setItemMeta(meta); stand.getEquipment().setHelmet(model);
        p.addPassenger(stand); displays.put(p.getUniqueId(),stand);
    }
    private void removeDisplay(Player p) { ArmorStand a=displays.remove(p.getUniqueId()); if(a!=null && a.isValid()) a.remove(); }
    @EventHandler public void onJoin(PlayerJoinEvent e) { Player p=e.getPlayer(); String id=active(p); WingSet w=WingSet.byId(id); if(w!=null) Bukkit.getScheduler().runTaskLater(this,()->attachDisplay(p,w),20L); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { removeDisplay(e.getPlayer()); }
    private void updatePoseModel(Player p, ArmorStand stand, WingSet w) {
        int model = w.model;
        if (p.isGliding()) model = 1300 + (w.model - 1000);
        else if (!p.isOnGround() && p.getVelocity().getY() > 0.12) model = 1200 + (w.model - 1000);
        else if (p.isOnGround() && p.getVelocity().clone().setY(0).lengthSquared() > 0.015) model = 1100 + (w.model - 1000);
        ItemStack current = stand.getEquipment().getHelmet();
        if (current != null && current.hasItemMeta() && current.getItemMeta().hasCustomModelData() && current.getItemMeta().getCustomModelData() == model) return;
        ItemStack item = new ItemStack(Material.CARVED_PUMPKIN);
        ItemMeta meta = item.getItemMeta(); meta.setCustomModelData(model); item.setItemMeta(meta);
        stand.getEquipment().setHelmet(item);
    }

    private void tickWings() {
        for(Player p:Bukkit.getOnlinePlayers()) {
            WingSet w=WingSet.byId(active(p)); if(w==null) continue;
            ArmorStand stand=displays.get(p.getUniqueId()); if(stand==null || !stand.isValid()) { attachDisplay(p,w); stand=displays.get(p.getUniqueId()); }
            if(stand!=null && stand.isValid()) updatePoseModel(p, stand, w);
            if(getConfig().getBoolean("settings.enable-particles",true) && p.getTicksLived()%8==0) {
                org.bukkit.Location l=p.getLocation().add(0,1.1,0); p.getWorld().spawnParticle(w.particle,l,2,0.35,0.35,0.35,0.01);
            }
            String mode=flightModes.getOrDefault(p.getUniqueId(),getConfig().getString("settings.flight-mode-default","GLIDE"));
            if(p.isOnGround()) { if(p.isGliding()) p.setGliding(false); if(mode.equals("MAGIC") && p.getAllowFlight()) { p.setFlying(false); p.setAllowFlight(false); } continue; }
            if(p.getFallDistance()>1.0f) {
                if(mode.equals("MAGIC")) {
                    p.setAllowFlight(true); p.setFlying(true); p.setFlySpeed((float)Math.min(1.0,Math.max(0.1,getConfig().getDouble("settings.flight-speed",0.65)/2.0)));
                } else if(!p.isGliding()) { try { p.setGliding(true); } catch(Exception ignored){} }
                if(p.getLocation().getBlockY()<=p.getWorld().getHighestBlockYAt(p.getLocation())+4 && p.getVelocity().getY()< -0.25) p.setVelocity(p.getVelocity().setY(-0.12));
            }
        }
    }
}
