package me.Beheld.hexedAlpha.AltumHex;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;

public class AltumHexCommand implements CommandExecutor {

    public boolean onCommand(CommandSender sender, Command command,
        String label, String[] args) {

        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }

        player.getInventory().addItem(AltumHexItem.createAltumHex());
        player.sendMessage(Component.text("You received the Altum Hex"));

        return true;
    }
}
