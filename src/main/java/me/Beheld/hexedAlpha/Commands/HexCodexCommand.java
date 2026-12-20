package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.Codex.HexCodex;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * {@code /hexes} — opens the Hex Codex GUI. Permission {@code HexedAlpha.Codex} (default true).
 */
public final class HexCodexCommand implements CommandExecutor {

    private final HexCodex codex;

    public HexCodexCommand(HexCodex codex) {
        this.codex = codex;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can open the codex.", NamedTextColor.RED));
            return true;
        }
        if (!player.hasPermission("HexedAlpha.Codex")) {
            player.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }
        codex.openMain(player);
        return true;
    }
}
