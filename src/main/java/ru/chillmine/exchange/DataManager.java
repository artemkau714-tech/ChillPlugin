package ru.chillmine.exchange;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import java.io.File;
import java.io.IOException;
import java.util.*;

public class DataManager {
    private final JavaPlugin plugin;
    private File dataFile, historyFile;
    private YamlConfiguration data, history;

    public DataManager(JavaPlugin plugin) { this.plugin = plugin; }

    public void load() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs())
            plugin.getLogger().severe("[ChillMineExchange] Не удалось создать папку плагина.");
        dataFile = new File(plugin.getDataFolder(), "data.yml");
        historyFile = new File(plugin.getDataFolder(), "history.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        history = YamlConfiguration.loadConfiguration(historyFile);
        Map<String, Double> defaults = new LinkedHashMap<>();
        defaults.put("DIAMOND", 100.0); defaults.put("GOLD_INGOT", 50.0);
        defaults.put("IRON_INGOT", 25.0); defaults.put("EMERALD", 150.0);
        defaults.put("NETHERITE_INGOT", 500.0); defaults.put("COAL", 10.0);
        defaults.put("OAK_LOG", 5.0); defaults.put("LAPIS_LAZULI", 15.0);
        defaults.put("REDSTONE", 8.0); defaults.put("COPPER_INGOT", 20.0);
        for (var entry : defaults.entrySet())
            if (!data.contains("prices." + entry.getKey())) data.set("prices." + entry.getKey(), entry.getValue());
        if (!data.contains("shares")) data.createSection("shares");
        save();
    }

    public void save() {
        try {
            if (data != null) data.save(dataFile);
            if (history != null) history.save(historyFile);
        } catch (IOException ex) {
            plugin.getLogger().severe("[ChillMineExchange] Ошибка сохранения YAML: " + ex.getMessage());
        }
    }

    public YamlConfiguration data() { return data; }
    public YamlConfiguration history() { return history; }

    public void addHistory(UUID id, String line) {
        List<String> all = new ArrayList<>(history.getStringList(id.toString()));
        all.add(0, line);
        if (all.size() > 100) all = new ArrayList<>(all.subList(0, 100));
        history.set(id.toString(), all);
        save();
    }

    public List<String> getHistory(UUID id, int limit) {
        List<String> all = history.getStringList(id.toString());
        return new ArrayList<>(all.subList(0, Math.min(limit, all.size())));
    }
}
