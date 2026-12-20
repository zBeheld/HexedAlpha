package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.core.Trust;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /hextrust <add|remove|list> [player]} — manages the caller's personal trust list. Trusting
 * someone spares them from <i>your</i> hex ability effects (AoE damage, freeze, trap, pull,
 * knockback); it does not protect you from theirs unless they also trust you (mutual trust).
 * Permission {@code HexedAlpha.Trust} (default true — everyone manages their own list).
 */
public final class HexTrustCommand implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Trust lists are per-player; run this in-game.", NamedTextColor.RED));
            return true;
        }
        Trust trust = Trust.get();
        if (trust == null) {
            player.sendMessage(Component.text("Trust system not initialised.", NamedTextColor.RED));
            return true;
        }

        String sub = args.length >= 1 ? args[0].toLowerCase() : "";
        switch (sub) {
            case "add" -> {
                Player target = requireTarget(player, args);
                if (target == null) return true;
                if (target.equals(player)) {
                    player.sendMessage(Component.text("You cannot trust yourself.", NamedTextColor.RED));
                    return true;
                }
                boolean added = trust.add(player.getUniqueId(), target.getUniqueId());
                player.sendMessage(added
                        ? Component.text("You now trust " + target.getName() + ". Your hex abilities will spare them.", NamedTextColor.GREEN)
                        : Component.text("You already trust " + target.getName() + ".", NamedTextColor.GRAY));
            }
            case "remove" -> {
                // Allow removing by name even if offline (resolve from online first, else cached).
                UUID targetId = resolveUuid(args);
                if (targetId == null) {
                    player.sendMessage(Component.text("Player not found: " + (args.length >= 2 ? args[1] : ""), NamedTextColor.RED));
                    return true;
                }
                boolean removed = trust.remove(player.getUniqueId(), targetId);
                player.sendMessage(removed
                        ? Component.text("You no longer trust " + nameOf(targetId) + ".", NamedTextColor.YELLOW)
                        : Component.text("You did not trust that player.", NamedTextColor.GRAY));
            }
            case "list" -> {
                Set<UUID> ids = trust.list(player.getUniqueId());
                if (ids.isEmpty()) {
                    player.sendMessage(Component.text("You trust no one.", NamedTextColor.GRAY));
                } else {
                    player.sendMessage(Component.text("You trust (they're safe from your hex abilities):", NamedTextColor.GRAY));
                    for (UUID id : ids) {
                        player.sendMessage(Component.text(" - " + nameOf(id), NamedTextColor.WHITE));
                    }
                    player.sendMessage(Component.text("Trust is one-way: this protects them from YOU, not you from them.", NamedTextColor.DARK_GRAY));
                }
            }
            default -> player.sendMessage(Component.text("Usage: /hextrust <add|remove|list> [player]", NamedTextColor.RED));
        }
        return true;
    }

    private Player requireTarget(Player sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /hextrust " + args[0].toLowerCase() + " <player>", NamedTextColor.RED));
            return null;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("Player must be online: " + args[1], NamedTextColor.RED));
        }
        return target;
    }

    private UUID resolveUuid(String[] args) {
        if (args.length < 2) return null;
        Player online = Bukkit.getPlayerExact(args[1]);
        if (online != null) return online.getUniqueId();
        OfflinePlayer off = Bukkit.getOfflinePlayerIfCached(args[1]);
        return off != null ? off.getUniqueId() : null;
    }

    private String nameOf(UUID id) {
        Player online = Bukkit.getPlayer(id);
        if (online != null) return online.getName();
        String cached = Bukkit.getOfflinePlayer(id).getName();
        return cached != null ? cached : id.toString();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return prefixed(List.of("add", "remove", "list"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove"))) {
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
