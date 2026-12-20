package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.HexedAlpha;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Handles /cd remove — clears all current ability cooldowns for a player.
 *
 * Every hex ability tracks its cooldown in the single {@link me.Beheld.hexedAlpha.core.CooldownManager},
 * so clearing that store removes all of them in one call — there are no per-listener cooldown maps left.
 */
public class CooldownCommand implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("remove")) {
            sender.sendMessage(Component.text("Usage: /cd remove [player]", NamedTextColor.RED));
            return true;
        }

        // Resolve the target: an explicit player argument, otherwise the sender.
        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + args[1], NamedTextColor.RED));
                return true;
            }
        } else if (sender instanceof Player) {
            target = (Player) sender;
        } else {
            sender.sendMessage(Component.text("Console must specify a player: /cd remove <player>", NamedTextColor.RED));
            return true;
        }

        // Clear the single cooldown store — this covers every ability, including the ones that
        // used to keep their own local maps (Stalker tracking, Thunder Heal, Sculk blindness).
        HexedAlpha.getInstance().getCooldownManager().clearAll(target);

        target.sendMessage(Component.text("All ability cooldowns cleared!", NamedTextColor.GREEN));
        if (!target.equals(sender)) {
            sender.sendMessage(Component.text(
                    "Cleared all ability cooldowns for " + target.getName() + ".", NamedTextColor.GREEN));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return prefixed(List.of("remove"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
            return prefixed(names, args[1]);
        }
        return List.of();
    }

    private static List<String> prefixed(List<String> options, String arg) {
        String p = arg.toLowerCase();
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase().startsWith(p)) out.add(o);
        }
        return out;
    }
}
