package ru.chillmine.chillsupershop;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class ItemManager {
    private final ChillSuperShop plugin;
    private final NamespacedKey idKey;

    public ItemManager(ChillSuperShop plugin) {
        this.plugin = plugin;
        this.idKey = new NamespacedKey(plugin, "item_id");
    }

    public Set<String> getItemIds() {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("items");
        return s == null ? Collections.emptySet() : s.getKeys(false);
    }

    public ConfigurationSection get(String id) {
        return plugin.getConfig().getConfigurationSection("items." + id);
    }

    public ItemStack create(String id) {
        ConfigurationSection s = get(id);
        if (s == null) return null;
        Material mat = Material.matchMaterial(s.getString("material", "PAPER"));
        if (mat == null) mat = Material.PAPER;
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        meta.setDisplayName(color(s.getString("name", id)));
        List<String> lore = new ArrayList<>();
        for (String line : s.getStringList("lore")) lore.add(color(line));
        lore.add("§8ID: " + id);
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);

        // Custom talisman modifiers are attached to the item itself and work in OFF_HAND.
        for (String raw : s.getStringList("modifiers")) addModifier(meta, id, raw);
        ConfigurationSection enchants = s.getConfigurationSection("enchants");
        if (enchants != null) {
            for (String enchantName : enchants.getKeys(false)) {
                org.bukkit.enchantments.Enchantment enchant = org.bukkit.enchantments.Enchantment.getByName(enchantName);
                if (enchant != null) meta.addEnchant(enchant, enchants.getInt(enchantName), true);
            }
        }
        if (s.getBoolean("glow", false) && meta.getEnchants().isEmpty()) {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.DURABILITY, 1, true);
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
        }
        item.setItemMeta(meta);
        return item;
    }

    private void addModifier(ItemMeta meta, String itemId, String raw) {
        try {
            String[] parts = raw.split("\\|");
            if (parts.length < 2) return;
            Attribute attribute = attribute(parts[0].trim().toUpperCase(Locale.ROOT));
            if (attribute == null) return;
            double amount = Double.parseDouble(parts[1].trim());
            EquipmentSlot slot = EquipmentSlot.OFF_HAND;
            if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
                String slots = parts[2].toUpperCase(Locale.ROOT);
                if (!slots.contains("OFF_HAND")) return;
            }
            UUID uuid = UUID.nameUUIDFromBytes((plugin.getName() + ":" + itemId + ":" + raw).getBytes(StandardCharsets.UTF_8));
            AttributeModifier modifier = new AttributeModifier(uuid, "chillsupershop_" + itemId, amount,
                    AttributeModifier.Operation.ADD_NUMBER, slot);
            meta.addAttributeModifier(attribute, modifier);
        } catch (IllegalArgumentException ignored) {
            plugin.getLogger().warning("Некорректный модификатор у предмета " + itemId + ": " + raw);
        }
    }

    private Attribute attribute(String key) {
        switch (key) {
            case "HEALTH_BOOST": return Attribute.GENERIC_MAX_HEALTH;
            case "MOVEMENT_SPEED": return Attribute.GENERIC_MOVEMENT_SPEED;
            case "ATTACK_DAMAGE": return Attribute.GENERIC_ATTACK_DAMAGE;
            case "KNOCKBACK_RESISTANCE": return Attribute.GENERIC_KNOCKBACK_RESISTANCE;
            case "ARMOR": return Attribute.GENERIC_ARMOR;
            case "ARMOR_TOUGHNESS": return Attribute.GENERIC_ARMOR_TOUGHNESS;
            case "ATTACK_SPEED": return Attribute.GENERIC_ATTACK_SPEED;
            case "LUCK": return Attribute.GENERIC_LUCK;
            default: return null;
        }
    }

    public String id(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    public String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s);
    }
}
