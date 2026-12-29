package ru.chillmine.wings;

import org.bukkit.Material;
import org.bukkit.Particle;

public enum WingSet {
    ANGEL_1("angel_1", "Небесные", "Ангельские", Material.FEATHER, 1001, 25000, Particle.CLOUD),
    ANGEL_2("angel_2", "Золотые", "Ангельские", Material.GOLD_INGOT, 1002, 50000, Particle.END_ROD),
    ANGEL_3("angel_3", "Сияние небес", "Ангельские", Material.NETHER_STAR, 1003, 85000, Particle.TOTEM),
    DEVIL_1("devil_1", "Алые", "Дьявольские", Material.REDSTONE, 1004, 30000, Particle.FLAME),
    DEVIL_2("devil_2", "Пепельные", "Дьявольские", Material.COAL, 1005, 60000, Particle.SMOKE_NORMAL),
    DEVIL_3("devil_3", "Адские", "Дьявольские", Material.BLAZE_POWDER, 1006, 100000, Particle.SOUL_FIRE_FLAME),
    BUTTERFLY_1("butterfly_1", "Лазурные", "Бабочки", Material.PRISMARINE_CRYSTALS, 1007, 25000, Particle.WATER_SPLASH),
    BUTTERFLY_2("butterfly_2", "Розовые", "Бабочки", Material.PINK_DYE, 1008, 50000, Particle.HEART),
    BUTTERFLY_3("butterfly_3", "Радужные", "Бабочки", Material.AMETHYST_SHARD, 1009, 90000, Particle.SPELL_WITCH);

    public final String id, name, category;
    public final Material icon;
    public final int model;
    public final double price;
    public final Particle particle;
    WingSet(String id, String name, String category, Material icon, int model, double price, Particle particle) {
        this.id=id; this.name=name; this.category=category; this.icon=icon; this.model=model; this.price=price; this.particle=particle;
    }
    public static WingSet byId(String id) { for (WingSet w: values()) if (w.id.equalsIgnoreCase(id)) return w; return null; }
}
