package ru.chillmine.chillsupershop;

import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.*;

public class ShopManager implements Listener {
    private final ChillSuperShop plugin; private final Map<UUID,String> views=new HashMap<>();
    public ShopManager(ChillSuperShop plugin){this.plugin=plugin;}
    public void open(Player p,String category){
        String title=plugin.items().color(plugin.getConfig().getString("settings.title","&8ChillSuperShop"));
        Inventory inv=Bukkit.createInventory(null,54,title);
        if(category==null){
            ConfigurationSection cats=plugin.getConfig().getConfigurationSection("categories");
            if(cats!=null) for(String key:cats.getKeys(false)){ConfigurationSection c=cats.getConfigurationSection(key); Material m=Material.matchMaterial(c.getString("material","CHEST")); if(m==null)m=Material.CHEST; ItemStack it=new ItemStack(m); ItemMeta meta=it.getItemMeta(); meta.setDisplayName(plugin.items().color(c.getString("name",key))); meta.setLore(Collections.singletonList("§7Нажмите, чтобы открыть")); it.setItemMeta(meta); inv.setItem(c.getInt("slot",20),it);}
            ItemStack close=new ItemStack(Material.BARRIER); ItemMeta cm=close.getItemMeta(); cm.setDisplayName("§cЗакрыть"); close.setItemMeta(cm); inv.setItem(49,close);
        } else {
            for(String id:plugin.items().getItemIds()){ConfigurationSection s=plugin.items().get(id); if(!category.equalsIgnoreCase(s.getString("category")))continue; ItemStack it=plugin.items().create(id); if(it==null)continue; ItemMeta meta=it.getItemMeta(); List<String> lore=meta.hasLore()?meta.getLore():new ArrayList<>(); lore.add(" "); lore.add("§7Цена: §e"+String.format(Locale.US,"%,.0f",s.getDouble("price"))+"$"); lore.add("§aНажмите, чтобы купить"); meta.setLore(lore); it.setItemMeta(meta); inv.addItem(it); }
            ItemStack back=new ItemStack(Material.ARROW); ItemMeta bm=back.getItemMeta(); bm.setDisplayName("§eНазад"); back.setItemMeta(bm); inv.setItem(49,back);
        }
        p.openInventory(inv); views.put(p.getUniqueId(),category==null?"":category);
    }
    @EventHandler public void click(InventoryClickEvent e){ if(!(e.getWhoClicked() instanceof Player))return; Player p=(Player)e.getWhoClicked(); if(!views.containsKey(p.getUniqueId()))return; e.setCancelled(true); if(e.getClickedInventory()==null || e.getClickedInventory()!=e.getView().getTopInventory())return; ItemStack clicked=e.getCurrentItem(); if(clicked==null||!clicked.hasItemMeta())return; String cat=views.get(p.getUniqueId());
        if(cat.isEmpty()){ if(clicked.getType()==Material.BARRIER){p.closeInventory();return;} ConfigurationSection cats=plugin.getConfig().getConfigurationSection("categories"); if(cats!=null)for(String key:cats.getKeys(false)){if(plugin.items().color(cats.getConfigurationSection(key).getString("name",key)).equals(clicked.getItemMeta().getDisplayName())){open(p,key);return;}} }
        else { if(clicked.getType()==Material.ARROW){open(p,null);return;} String id=plugin.items().id(clicked); if(id==null)return; ConfigurationSection s=plugin.items().get(id); double price=s.getDouble("price"); ItemStack product=plugin.items().create(id); if(product==null)return; Inventory preview=Bukkit.createInventory(null,36); preview.setContents(p.getInventory().getStorageContents()); if(!preview.addItem(product.clone()).isEmpty()){p.sendMessage("§cОсвободи место в инвентаре перед покупкой.");return;} if(plugin.economy().getBalance(p)<price){p.sendMessage(plugin.items().color(plugin.getConfig().getString("settings.prefix","&bShop &8» &7"))+"Недостаточно средств. Цена: "+price);return;} if(!plugin.economy().withdrawPlayer(p,price).transactionSuccess()){p.sendMessage("§cНе удалось списать деньги.");return;} p.getInventory().addItem(product); p.sendMessage("§aКуплено: "+plugin.items().color(s.getString("name",id))); p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,1f,1.2f); }
    }
    @EventHandler public void close(org.bukkit.event.inventory.InventoryCloseEvent e){views.remove(e.getPlayer().getUniqueId());}
}
