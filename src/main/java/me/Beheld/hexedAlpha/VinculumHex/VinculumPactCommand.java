package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /hexpact invite|accept|decline|break|status} - the player's side of a pact.
 *
 * <p>Default permission is true, because the partner in a pact is <b>not</b> required to own a
 * Vinculum sword or any hex at all. A command only the holder could run would make it impossible to
 * accept an offer, which is the one thing this command exists for.
 *
 * <p>The accept and decline buttons in chat run exactly these subcommands, so nothing is reachable
 * by clicking that is not also reachable by typing.
 */
public class VinculumPactCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS =
            List.of("invite", "accept", "decline", "break", "status");

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can enter a pact");
            return true;
        }

        VinculumHexListener listener = VinculumHexListener.getInstance();
        if (listener == null) {
            player.sendMessage(Glyphs.statusLine("The Pact", HexColors.VINCULUM,
                    Component.text("the pact system is not running", NamedTextColor.GRAY)));
            return true;
        }

        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "invite" -> {
                Component reply = listener.invitePact(player,
                        args.length > 1 ? args[1] : null);
                // invitePact sends its own confirmation through offerPact on success, so an empty
                // reply means it worked and a second line would repeat it.
                if (!reply.equals(Component.empty())) player.sendMessage(reply);
            }
            case "accept" -> player.sendMessage(listener.acceptPact(player));
            case "decline" -> player.sendMessage(listener.declinePact(player));
            case "break" -> player.sendMessage(listener.breakPact(player));
            case "status" -> player.sendMessage(listener.pactStatus(player));
            default -> player.sendMessage(Glyphs.statusLine("The Pact", HexColors.VINCULUM,
                    Component.text("invite, accept, decline, break or status",
                            NamedTextColor.GRAY)));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias,
                                      String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>();
            String typed = args[0].toLowerCase(Locale.ROOT);
            for (String sub : SUBS) {
                if (sub.startsWith(typed)) out.add(sub);
            }
            return out;
        }
        // Player names for invite, since the whole point of it is naming someone you cannot see.
        if (args.length == 2 && "invite".equalsIgnoreCase(args[0])) {
            List<String> out = new ArrayList<>();
            String typed = args[1].toLowerCase(Locale.ROOT);
            for (Player online : org.bukkit.Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player self && self.equals(online)) continue;
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                    out.add(online.getName());
                }
            }
            return out;
        }
        return List.of();
    }
}
