package me.Beheld.hexedAlpha.VinculumHex;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class VinculumHexCommand implements CommandExecutor {

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }
        player.getInventory().addItem(VinculumHexItem.createVinculumHex());
        player.sendMessage(Component.text("You received the Vinculum Hex"));
        return true;
    }
}
