package ru.chillmine.exchange;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public class ShareManager {
    private final DataManager data;
    private final PriceManager prices;
    private final NamespacedKey resourceKey, amountKey, ownerKey;

    public ShareManager(JavaPlugin plugin, DataManager data, PriceManager prices) {
        this.data = data; this.prices = prices;
        resourceKey = new NamespacedKey(plugin, "share_resource");
        amountKey = new NamespacedKey(plugin, "share_amount");
        ownerKey = new NamespacedKey(plugin, "share_owner");
    }

    public ItemStack create(UUID owner, String resource, int amount, String displayName) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§b" + (displayName == null || displayName.isBlank() ? "Акции на " + resource : displayName));
        meta.setLore(Arrays.asList("§7Ресурс: §f" + resource, "§7Количество: §e" + amount, "§8ChillMineExchange"));
        meta.setCustomModelData(1);
        meta.getPersistentDataContainer().set(resourceKey, PersistentDataType.STRING, resource);
        meta.getPersistentDataContainer().set(amountKey, PersistentDataType.INTEGER, amount);
        meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
        item.setItemMeta(meta);
        return item;
    }

    public boolean isShare(ItemStack item) {
        return item != null && item.hasItemMeta() &&
            item.getItemMeta().getPersistentDataContainer().has(resourceKey, PersistentDataType.STRING);
    }
    public String resource(ItemStack item) { return item.getItemMeta().getPersistentDataContainer().get(resourceKey, PersistentDataType.STRING); }
    public int amount(ItemStack item) {
        Integer amount = item.getItemMeta().getPersistentDataContainer().get(amountKey, PersistentDataType.INTEGER);
        return amount == null ? 0 : amount;
    }
    public boolean ownedBy(ItemStack item, UUID owner) {
        return isShare(item) && owner.toString().equals(item.getItemMeta().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }
    public void record(UUID id, String resource, int amount) {
        String path = "shares." + id + "." + resource;
        data.data().set(path, data.data().getInt(path) + amount);
        data.save();
    }
    public int holdings(UUID id, String resource) { return data.data().getInt("shares." + id + "." + resource); }
    public boolean remove(UUID id, String resource, int amount) {
        int have = holdings(id, resource);
        if (amount <= 0 || have < amount) return false;
        data.data().set("shares." + id + "." + resource, have - amount);
        data.save(); return true;
    }
    public Map<String, Integer> all(UUID id) {
        Map<String, Integer> result = new TreeMap<>();
        String path = "shares." + id;
        if (data.data().getConfigurationSection(path) != null)
            for (String key : data.data().getConfigurationSection(path).getKeys(false)) {
                int amount = data.data().getInt(path + "." + key);
                if (amount > 0) result.put(key, amount);
            }
        return result;
    }
    public double value(String resource, int amount) { return prices.getPrice(resource) * amount; }
}
