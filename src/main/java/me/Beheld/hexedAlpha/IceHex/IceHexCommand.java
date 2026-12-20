package me.Beheld.hexedAlpha.IceHex;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;

public class IceHexCommand implements CommandExecutor {

    public boolean onCommand(CommandSender sender, Command command,
        String label, String[] args) {

        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }

        player.getInventory().addItem(IceHexItem.createIceHex());
        player.sendMessage(Component.text("You received the Ice Hex"));

        return true;
    }
}
