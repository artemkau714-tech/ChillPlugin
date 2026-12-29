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
    @Override public void onDisable() { saveData(); }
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
            lore.add(color("&7Категория: "+w.category)); m.setLore(lore); m.getPersistentDataContainer().set(wingKey, org.bukkit.persistence.PersistentDataType.STRING,w.id); item.setItemMeta(m); inv.setItem(slots[i],item);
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
        if(active(p).equals(id)) { data.set(path(p,"active"),""); p.sendMessage(PREFIX+ChatColor.YELLOW+"Крылья сняты."); }
        else { data.set(path(p,"active"),id); p.sendMessage(PREFIX+ChatColor.GREEN+"Активирован комплект: "+w.name); }
        saveData(); p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,1,1); openMenu(p);
    }
    @EventHandler public void onJoin(PlayerJoinEvent e) { }
    @EventHandler public void onQuit(PlayerQuitEvent e) { }

    private void tickWings() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            WingSet w = WingSet.byId(active(p));
            if (w == null) continue;
            if (getConfig().getBoolean("settings.enable-particles", true)) renderCosmetics(p, w);
            String mode = flightModes.getOrDefault(p.getUniqueId(), getConfig().getString("settings.flight-mode-default", "GLIDE"));
            if (p.isOnGround()) {
                if (p.isGliding()) p.setGliding(false);
                if (mode.equals("MAGIC") && p.getAllowFlight()) { p.setFlying(false); p.setAllowFlight(false); }
                continue;
            }
            if (p.getFallDistance() > 1.0f) {
                if (mode.equals("MAGIC")) {
                    p.setAllowFlight(true); p.setFlying(true);
                    p.setFlySpeed((float)Math.min(1.0, Math.max(0.1, getConfig().getDouble("settings.flight-speed", 0.65) / 2.0)));
                } else if (!p.isGliding()) { try { p.setGliding(true); } catch (Exception ignored) { } }
                if (p.getFallDistance() > 8.0f && p.getVelocity().getY() < -0.25) p.setVelocity(p.getVelocity().setY(-0.12));
            }
        }
    }

    private void renderCosmetics(Player p, WingSet w) {
        org.bukkit.Location base = p.getLocation().add(0, 1.15, 0);
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector right = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
        Vector back = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        boolean moving = p.getVelocity().clone().setY(0).lengthSquared() > 0.012;
        double flap = moving ? Math.sin(System.currentTimeMillis() / 130.0) * 0.10 : 0;
        Particle particle = w.particle;
        // Two large, mirrored feather-like particle outlines.
        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i <= 16; i++) {
                double t = i / 16.0;
                double spread = 0.22 + t * 1.05;
                double height = 0.12 + Math.sin(t * Math.PI) * 0.92 + flap * t;
                Vector point = back.clone().multiply(0.30 + t * 0.10).add(right.clone().multiply(side * spread));
                org.bukkit.Location at = base.clone().add(point).add(0, height, 0);
                p.getWorld().spawnParticle(particle, at, 1, 0.015, 0.015, 0.015, 0);
                if (i % 3 == 0) p.getWorld().spawnParticle(particle, at.clone().add(0, -0.12, 0), 1, 0, 0, 0, 0);
            }
            for (int i = 0; i < 5; i++) {
                double t = i / 4.0;
                Vector point = back.clone().multiply(0.32).add(right.clone().multiply(side * (0.25 + t * 0.85)));
                p.getWorld().spawnParticle(particle, base.clone().add(point).add(0, 0.15 + t * 0.85 + flap, 0), 1, 0, 0, 0, 0);
            }
        }
        if (w.category.equals("Ангельские")) {
            for (int i = 0; i < 16; i++) {
                double a = Math.PI * 2 * i / 16.0;
                org.bukkit.Location halo = p.getLocation().add(Math.cos(a) * 0.27, 2.15, Math.sin(a) * 0.27);
                p.getWorld().spawnParticle(Particle.END_ROD, halo, 1, 0, 0, 0, 0);
            }
        } else if (w.category.equals("Дьявольские")) {
            for (int side : new int[]{-1, 1}) for (int i = 0; i < 4; i++) {
                org.bukkit.Location horn = p.getLocation().add(side * (0.20 + i * 0.025), 2.0 + i * 0.07, 0);
                p.getWorld().spawnParticle(Particle.FLAME, horn, 1, 0, 0, 0, 0);
            }
        } else {
            for (int side : new int[]{-1, 1}) for (int i = 0; i < 4; i++) {
                org.bukkit.Location antenna = p.getLocation().add(side * (0.08 + i * 0.025), 2.0 + i * 0.07, 0);
                p.getWorld().spawnParticle(Particle.VILLAGER_HAPPY, antenna, 1, 0, 0, 0, 0);
            }
        }
    }

}
