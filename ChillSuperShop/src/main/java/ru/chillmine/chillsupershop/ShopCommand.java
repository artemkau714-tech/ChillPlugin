package ru.chillmine.chillsupershop;

import org.bukkit.command.*;
import org.bukkit.entity.Player;

public class ShopCommand implements CommandExecutor {
    private final ChillSuperShop plugin;
    public ShopCommand(ChillSuperShop plugin) { this.plugin = plugin; }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            if (!sender.hasPermission("chillsupershop.admin")) { sender.sendMessage("§cНет прав."); return true; }
            if (args.length == 2 && args[1].equalsIgnoreCase("reload")) {
                plugin.reloadConfig(); sender.sendMessage("§aКонфигурация ChillSuperShop перезагружена."); return true;
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("give")) {
                Player target = plugin.getServer().getPlayerExact(args[2]);
                if (target == null) { sender.sendMessage("§cИгрок не найден или не в сети."); return true; }
                if (plugin.items().get(args[3]) == null) { sender.sendMessage("§cНеизвестный ID предмета: " + args[3]); return true; }
                target.getInventory().addItem(plugin.items().create(args[3]));
                sender.sendMessage("§aВыдан предмет " + args[3] + " игроку " + target.getName()); return true;
            }
            sender.sendMessage("§e/shop_super admin reload §7— перезагрузить конфиг");
            sender.sendMessage("§e/shop_super admin give <игрок> <id> §7— выдать предмет");
            return true;
        }
        if (!(sender instanceof Player)) { sender.sendMessage("Команда доступна игроку."); return true; }
        plugin.shop().open((Player)sender, null);
        return true;
    }
}
