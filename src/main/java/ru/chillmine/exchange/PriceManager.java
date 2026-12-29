package ru.chillmine.exchange;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public class PriceManager {
    private final JavaPlugin plugin;
    private final DataManager data;
    public PriceManager(JavaPlugin plugin, DataManager data) { this.plugin = plugin; this.data = data; }

    public Map<String, Double> getPrices() {
        Map<String, Double> result = new TreeMap<>();
        if (data.data().getConfigurationSection("prices") != null)
            for (String key : data.data().getConfigurationSection("prices").getKeys(false))
                result.put(key, data.data().getDouble("prices." + key));
        return result;
    }

    public double getPrice(String key) { return data.data().getDouble("prices." + key, 0.0); }
    public double getPrevious(String key) { return data.data().getDouble("previousPrices." + key, getPrice(key)); }

    public String arrow(String key) {
        double current = getPrice(key), previous = getPrevious(key);
        return current > previous ? "§a↑" : current < previous ? "§c↓" : "§7→";
    }

    public boolean setPrice(String material, double value) {
        Material mat = Material.matchMaterial(material.toUpperCase(Locale.ROOT));
        if (mat == null || !mat.isItem() || !Double.isFinite(value) || value <= 0) return false;
        String key = mat.name();
        data.data().set("previousPrices." + key, getPrice(key));
        data.data().set("prices." + key, value);
        data.save();
        return true;
    }

    public void notifyChanges() {
        for (String key : getPrices().keySet()) {
            double current = getPrice(key), previous = getPrevious(key);
            if (current != previous) {
                double percent = previous == 0 ? 0 : (current - previous) / previous * 100.0;
                String sign = percent >= 0 ? "+" : "";
                Bukkit.broadcastMessage("§e[Биржа] Цена на " + key + " изменилась: " +
                    previous + " → " + current + " (" + sign + String.format(Locale.US, "%.1f", percent) + "%)");
                data.data().set("previousPrices." + key, current);
            }
        }
        data.save();
    }
}
