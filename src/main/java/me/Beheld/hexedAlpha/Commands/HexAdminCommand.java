package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.MythicAnvil.HexForge;
import me.Beheld.hexedAlpha.core.UniqueHexRegistry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code /hexadmin release <hexid>|claims} — admin management of unique-hex claims (scarcity mode).
 * {@code release} frees a claim so the hex can be forged again (for lost items); {@code claims} lists
 * current holders. Permission {@code HexedAlpha.Admin}.
 */
public final class HexAdminCommand implements CommandExecutor, TabCompleter {

    private static final List<String> HEX_IDS = List.of(
            "strength", "ice", "sculk", "speed", "creeper", "fulminare", "altum", "incendium");

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Admin")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }
        UniqueHexRegistry unique = UniqueHexRegistry.get();
        if (unique == null) {
            sender.sendMessage(Component.text("Unique-hex registry not initialised.", NamedTextColor.RED));
            return true;
        }

        String sub = args.length >= 1 ? args[0].toLowerCase() : "";
        switch (sub) {
            case "release" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Usage: /hexadmin release <hexid>", NamedTextColor.RED));
                    return true;
                }
                String hexId = args[1].toLowerCase();
                boolean freed = unique.release(hexId);
                sender.sendMessage(freed
                        ? Component.text("Released the " + HexForge.displayName(hexId) + " Hex claim. It can be forged again.", NamedTextColor.GREEN)
                        : Component.text("The " + HexForge.displayName(hexId) + " Hex was not claimed.", NamedTextColor.GRAY));
            }
            case "claims" -> {
                Map<String, UniqueHexRegistry.Claim> all = unique.all();
                if (all.isEmpty()) {
                    sender.sendMessage(Component.text("No hexes are currently claimed.", NamedTextColor.GRAY));
                } else {
                    sender.sendMessage(Component.text("Claimed hexes:", NamedTextColor.GRAY));
                    for (Map.Entry<String, UniqueHexRegistry.Claim> e : all.entrySet()) {
                        sender.sendMessage(Component.text(
                                " - " + HexForge.displayName(e.getKey()) + " -> " + e.getValue().ownerName(),
                                NamedTextColor.WHITE));
                    }
                }
            }
            case "setcount" -> {
                if (args.length < 3) {
                    sender.sendMessage(Component.text("Usage: /hexadmin setcount <hexid> <count>", NamedTextColor.RED));
                    return true;
                }
                String hexId = args[1].toLowerCase();
                int count;
                try {
                    count = Integer.parseInt(args[2]);
                } catch (NumberFormatException ex) {
                    sender.sendMessage(Component.text("Count must be a number.", NamedTextColor.RED));
                    return true;
                }
                unique.setForgedCount(hexId, count);
                sender.sendMessage(Component.text(
                        "Set the " + HexForge.displayName(hexId) + " Hex forge count to " + Math.max(0, count) + ".",
                        NamedTextColor.GREEN));
            }
            case "resetcounts" -> {
                int freed = unique.releaseAllClaims();
                int cleared = unique.resetAllForgeCounts();
                if (freed == 0 && cleared == 0) {
                    sender.sendMessage(Component.text(
                            "Nothing to reset — no hex is claimed and all forge counters are zero.",
                            NamedTextColor.GRAY));
                } else {
                    sender.sendMessage(Component.text(
                            "Reset complete: freed " + freed + " claim" + (freed == 1 ? "" : "s")
                                    + " and cleared " + cleared + " forge counter" + (cleared == 1 ? "" : "s")
                                    + ". No current hexed blade counts toward the counter now.",
                            NamedTextColor.GREEN));
                }
            }
            default -> sender.sendMessage(Component.text("Usage: /hexadmin <release <hexid>|claims|setcount <hexid> <count>|resetcounts>", NamedTextColor.RED));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return prefixed(List.of("release", "claims", "setcount", "resetcounts"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("release")) {
            UniqueHexRegistry unique = UniqueHexRegistry.get();
            List<String> claimed = unique != null ? new ArrayList<>(unique.all().keySet()) : HEX_IDS;
            return prefixed(claimed, args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("setcount")) {
            return prefixed(HEX_IDS, args[1]);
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
