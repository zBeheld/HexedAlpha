package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.MythicAnvil.MythicAnvilManager;
import me.Beheld.hexedAlpha.MythicAnvil.MythicRitual;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * {@code /hexforge} — inspects and force-completes Mythic Anvil rituals.
 *
 * <p>This hands out hex weapons, so <b>every use is logged at INFO</b> with the operator and the anvil.
 *
 * <p>Completion goes through {@code MythicRitual.forceComplete}, which calls the same {@code complete()}
 * the timer reaches. There is deliberately no second reward path: a command that minted items its own
 * way would drift from a real forge and nobody would notice until the items differed.
 */
public final class HexForgeCommand implements CommandExecutor, TabCompleter {

    /** How far {@code /hexforge finish} will look for an anvil. */
    private static final double SEARCH_RADIUS = 16.0;

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Admin")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }

        MythicAnvilManager manager = HexedAlpha.getInstance().getMythicAnvilManager();
        if (manager == null) {
            sender.sendMessage(Component.text("The Mythic Anvil system is not running.",
                    NamedTextColor.RED));
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage(Component.text("Usage: /hexforge <finish [all]|list>", NamedTextColor.RED));
            return true;
        }

        try {
            String sub = args[0].toLowerCase(Locale.ROOT);
            switch (sub) {
                case "list" -> list(sender, manager);
                case "finish" -> finish(sender, manager, args.length >= 2
                        && args[1].equalsIgnoreCase("all"));
                default -> sender.sendMessage(Component.text(
                        "Usage: /hexforge <finish [all]|list>", NamedTextColor.RED));
            }
        } catch (Exception e) {
            sender.sendMessage(Component.text("That failed; see console.", NamedTextColor.RED));
            HexedAlpha.getInstance().getLogger().log(Level.WARNING, "/hexforge failed", e);
        }
        return true;
    }

    private void list(CommandSender sender, MythicAnvilManager manager) {
        Map<Location, MythicRitual> active = manager.activeRituals();
        if (active.isEmpty()) {
            sender.sendMessage(Component.text("No rituals are running.", NamedTextColor.GRAY));
            return;
        }

        sender.sendMessage(Component.text(active.size() + " ritual(s) running:",
                NamedTextColor.LIGHT_PURPLE));
        long now = System.currentTimeMillis();
        for (Map.Entry<Location, MythicRitual> entry : active.entrySet()) {
            Location at = entry.getKey();
            long remaining = Math.max(0L, entry.getValue().endTime() - now);
            sender.sendMessage(Component.text("  " + describe(at) + "  ", NamedTextColor.GRAY)
                    .append(Component.text(format(remaining) + " left", NamedTextColor.YELLOW)));
        }
    }

    private void finish(CommandSender sender, MythicAnvilManager manager, boolean all) {
        if (all) {
            int done = manager.finishAll();
            sender.sendMessage(Component.text("Completed " + done + " ritual(s).",
                    NamedTextColor.GREEN));
            HexedAlpha.getInstance().getLogger().info("[hexforge] " + sender.getName()
                    + " force-completed ALL rituals (" + done + ").");
            return;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Console must use /hexforge finish all.",
                    NamedTextColor.RED));
            return;
        }

        Location nearest = null;
        double best = SEARCH_RADIUS * SEARCH_RADIUS;
        for (Location anvil : manager.activeRituals().keySet()) {
            if (anvil.getWorld() == null || !anvil.getWorld().equals(player.getWorld())) continue;
            double d2 = anvil.distanceSquared(player.getLocation());
            if (d2 <= best) {
                best = d2;
                nearest = anvil;
            }
        }

        if (nearest == null) {
            sender.sendMessage(Component.text("No active ritual within "
                    + (int) SEARCH_RADIUS + " blocks.", NamedTextColor.RED));
            return;
        }

        if (manager.finishRitual(nearest)) {
            sender.sendMessage(Component.text("Completed the ritual at " + describe(nearest) + ".",
                    NamedTextColor.GREEN));
            HexedAlpha.getInstance().getLogger().info("[hexforge] " + sender.getName()
                    + " force-completed the ritual at " + describe(nearest) + ".");
        } else {
            sender.sendMessage(Component.text("That ritual had already finished.",
                    NamedTextColor.GRAY));
        }
    }

    private static String describe(Location loc) {
        String world = loc.getWorld() == null ? "?" : loc.getWorld().getName();
        return world + " " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    private static String format(long millis) {
        long seconds = millis / 1000L;
        return seconds >= 60 ? (seconds / 60) + "m " + (seconds % 60) + "s" : seconds + "s";
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Admin")) return List.of();
        if (args.length == 1) {
            List<String> out = new ArrayList<>();
            for (String option : List.of("finish", "list")) {
                if (option.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(option);
            }
            return out;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("finish")) {
            return "all".startsWith(args[1].toLowerCase(Locale.ROOT)) ? List.of("all") : List.of();
        }
        return List.of();
    }
}
