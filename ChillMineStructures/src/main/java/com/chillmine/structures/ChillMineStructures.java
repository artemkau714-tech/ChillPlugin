package com.chillmine.structures;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class ChillMineStructures extends JavaPlugin {

    private StructureManager structureManager;

    @Override
    public void onEnable() {
        if (Bukkit.getPluginManager().getPlugin("WorldEdit") == null
                || !Bukkit.getPluginManager().isPluginEnabled("WorldEdit")) {
            getLogger().severe("[ChillMineStructures] WorldEdit 7.2.5 is required. Disabling plugin.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        saveDefaultConfig();

        File structuresFolder = new File(getDataFolder(), "structures");
        if (!structuresFolder.exists() && !structuresFolder.mkdirs()) {
            getLogger().severe("[ChillMineStructures] Could not create structures folder. Disabling plugin.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        structureManager = new StructureManager(this);

        StructureCommand executor = new StructureCommand(this);
        PluginCommand structureCommand = getCommand("structure");
        if (structureCommand == null) {
            getLogger().severe("[ChillMineStructures] Command 'structure' is missing from plugin.yml.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        structureCommand.setExecutor(executor);
        structureCommand.setTabCompleter(executor);

        getLogger().info("[ChillMineStructures] Enabled. Loaded "
                + structureManager.getStructures().size() + " schematic(s).");
    }

    public StructureManager getStructureManager() {
        return structureManager;
    }

    public void reloadPlugin() {
        reloadConfig();
        structureManager.reloadStructures();
    }

    public String message(String key) {
        String prefix = getConfig().getString("messages.prefix", "");
        String body = getConfig().getString("messages." + key, "&cMessage not configured: " + key);
        return color(prefix + body);
    }

    public static String color(String text) {
        return text == null ? "" : text.replace('&', '§');
    }
}
