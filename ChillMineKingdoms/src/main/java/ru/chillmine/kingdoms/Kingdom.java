package ru.chillmine.kingdoms;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import java.util.UUID;

public final class Kingdom {
    private final String id;
    private final String name;
    private final UUID king;
    private final String world;
    private final int x, z, radius;
    private final String color;

    public Kingdom(String id, String name, UUID king, Location center, int radius, String color) {
        this.id = id; this.name = name; this.king = king;
        this.world = center.getWorld().getName();
        this.x = center.getBlockX(); this.z = center.getBlockZ();
        this.radius = radius; this.color = color;
    }
    public String getId(){ return id; }
    public String getName(){ return name; }
    public UUID getKing(){ return king; }
    public String getWorld(){ return world; }
    public int getX(){ return x; }
    public int getZ(){ return z; }
    public int getRadius(){ return radius; }
    public String getColor(){ return color; }

    public boolean contains(Location loc) {
        return loc.getWorld() != null && loc.getWorld().getName().equals(world)
            && Math.abs(loc.getBlockX() - x) <= radius
            && Math.abs(loc.getBlockZ() - z) <= radius;
    }
    public void save(ConfigurationSection s) {
        s.set("name", name); s.set("king", king.toString()); s.set("world", world);
        s.set("x", x); s.set("z", z); s.set("radius", radius); s.set("color", color);
    }
    public static Kingdom load(String id, ConfigurationSection s) {
        Location center = new Location(Bukkit.getWorld(s.getString("world")),
                s.getInt("x"), 0, s.getInt("z"));
        return new Kingdom(id, s.getString("name", "Kingdom"),
                UUID.fromString(s.getString("king")), center,
                s.getInt("radius", 20), s.getString("color", "AQUA"));
    }
}
