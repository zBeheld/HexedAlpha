package me.Beheld.hexedAlpha.CreeperHex;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;

public class CreeperHexCommand implements CommandExecutor {

    public boolean onCommand(CommandSender sender, Command command,
        String label, String[] args) {

        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }

        player.getInventory().addItem(CreeperHexItem.createCreeperHex());
        player.sendMessage(Component.text("You received the Creeper Hex"));

        return true;
    }
}
