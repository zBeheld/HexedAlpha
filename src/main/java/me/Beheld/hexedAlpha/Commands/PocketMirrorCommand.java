package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.SpeculumHex.PocketMirror;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.logging.Level;

/**
 * {@code /pm} — step through the mirror to your home, and {@code /pmhome set|delete} to choose it.
 *
 * <p>Both commands are thin: everything they do lives in {@link PocketMirror}, which is where the
 * cast, the interrupts and the teleport belong because they are the hex's behaviour rather than the
 * command's. This class exists to parse one word and report one sentence.
 *
 * <p><b>{@code /home} is registered as an alias of {@code pmhome}, not as its own command.</b>
 * EssentialsX owns {@code /home} on a great many servers and wins the alias when it does; the
 * canonical name is therefore the one that cannot collide, and the startup warning says so.
 */
public final class PocketMirrorCommand implements CommandExecutor, org.bukkit.command.TabCompleter {

    private final JavaPlugin plugin;
    private final PocketMirror mirror;

    public PocketMirrorCommand(JavaPlugin plugin, PocketMirror mirror) {
        this.plugin = plugin;
        this.mirror = mirror;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players have a reflection to step into.",
                    NamedTextColor.RED));
            return true;
        }
        try {
            if (command.getName().equalsIgnoreCase("pmhome")) {
                return home(player, args);
            }
            mirror.begin(player);
        } catch (Exception e) {
            sender.sendMessage(Component.text("The mirror would not answer; see console.",
                    NamedTextColor.RED));
            plugin.getLogger().log(Level.WARNING, "/" + label + " failed for " + player.getName(), e);
        }
        return true;
    }

    private boolean home(Player player, String[] args) {
        if (args.length == 0) {
            mirror.whereIsHome(player);
            return true;
        }
        switch (args[0].toLowerCase(java.util.Locale.ROOT)) {
            case "set" -> mirror.setHome(player);
            case "delete", "remove", "clear" -> mirror.deleteHome(player);
            default -> player.sendMessage(Component.text("Use /pmhome set, /pmhome delete, "
                    + "or /pmhome on its own.", NamedTextColor.GRAY));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias,
                                      String[] args) {
        if (!command.getName().equalsIgnoreCase("pmhome") || args.length != 1) return List.of();
        return List.of("set", "delete");
    }
}
