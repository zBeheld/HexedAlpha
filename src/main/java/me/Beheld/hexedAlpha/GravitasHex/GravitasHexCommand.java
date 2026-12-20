package me.Beheld.hexedAlpha.GravitasHex;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class GravitasHexCommand implements CommandExecutor {

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }
        player.getInventory().addItem(GravitasHexItem.createGravitasHex());
        player.sendMessage(Component.text("You received the Gravitas Hex"));
        return true;
    }
}
