package com.chillmine.structures;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class StructureCommand implements CommandExecutor, TabCompleter {

    private final ChillMineStructures plugin;

    public StructureCommand(ChillMineStructures plugin) {
        this.plugin = plugin;
    }

    private boolean canAdmin(CommandSender sender) {
        return sender.hasPermission("chillmine.structures.admin");
    }

    private boolean canSpawn(CommandSender sender) {
        return canAdmin(sender) || sender.hasPermission("chillmine.structures.spawn");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(plugin.message("usage"));
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "spawn":
                return handleSpawn(sender, args);
            case "list":
                if (!canAdmin(sender)) {
                    sender.sendMessage(plugin.message("no-permission"));
                    return true;
                }
                List<String> names = plugin.getStructureManager().getStructures();
                if (names.isEmpty()) {
                    sender.sendMessage(plugin.message("list-empty"));
                    return true;
                }
                sender.sendMessage("§8§m-------- §bChillMineStructures §8§m--------");
                for (String name : names) {
                    sender.sendMessage("§8• §f" + name);
                }
                sender.sendMessage("§7Всего: §b" + names.size());
                return true;
            case "reload":
                if (!canAdmin(sender)) {
                    sender.sendMessage(plugin.message("no-permission"));
                    return true;
                }
                plugin.reloadPlugin();
                sender.sendMessage(plugin.message("reload-success"));
                return true;
            case "random":
                if (!canSpawn(sender)) {
                    sender.sendMessage(plugin.message("no-permission"));
                    return true;
                }
                if (!(sender instanceof Player)) {
                    sender.sendMessage(plugin.message("player-only"));
                    return true;
                }
                int radius = Math.max(1, plugin.getConfig().getInt("default_radius", 500));
                Player player = (Player) sender;
                Location center = player.getLocation();
                String selected = plugin.getStructureManager().spawnRandom(center, radius);
                if (selected == null) {
                    sender.sendMessage(plugin.message("random-failed"));
                } else {
                    // The chosen coordinates are reported by the spawn log; player gets the structure name.
                    sender.sendMessage(plugin.message("random-success")
                            .replace("%structure%", selected)
                            .replace("%x%", "random")
                            .replace("%y%", "random")
                            .replace("%z%", "random"));
                }
                return true;
            default:
                sender.sendMessage(plugin.message("usage"));
                return true;
        }
    }

    private boolean handleSpawn(CommandSender sender, String[] args) {
        if (!canSpawn(sender)) {
            sender.sendMessage(plugin.message("no-permission"));
            return true;
        }
        if (args.length != 2 && args.length != 5) {
            sender.sendMessage(plugin.message("usage-spawn"));
            return true;
        }

        String structure = args[1].toLowerCase(Locale.ROOT);
        if (!plugin.getStructureManager().exists(structure)) {
            sender.sendMessage(plugin.message("not-found"));
            return true;
        }

        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.message("player-only"));
            return true;
        }

        Player player = (Player) sender;
        Location target;

        if (args.length == 2) {
            target = player.getLocation();
        } else {
            try {
                double x = Double.parseDouble(args[2]);
                double y = Double.parseDouble(args[3]);
                double z = Double.parseDouble(args[4]);
                target = new Location(player.getWorld(), x, y, z);
            } catch (NumberFormatException exception) {
                sender.sendMessage(plugin.message("invalid-coordinates"));
                return true;
            }
        }

        if (plugin.getStructureManager().spawn(structure, target)) {
            sender.sendMessage(plugin.message("spawn-success")
                    .replace("%structure%", structure)
                    .replace("%x%", String.valueOf(target.getBlockX()))
                    .replace("%y%", String.valueOf(target.getBlockY()))
                    .replace("%z%", String.valueOf(target.getBlockZ())));
        } else {
            sender.sendMessage(plugin.message("spawn-failed"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("spawn", "list", "reload", "random").stream()
                    .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .collect(Collectors.toList());
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("spawn")) {
            return plugin.getStructureManager().getStructures().stream()
                    .filter(value -> value.startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .collect(Collectors.toList());
        }
        return new ArrayList<>();
    }
}
