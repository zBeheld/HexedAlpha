package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.core.HexCrystalItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /hexcrystal <hexId> [amount]} — gives hex crystals, for testing altar matching.
 *
 * <p>Exists because the alternative is grinding netherite scrap and nautilus shells every time the
 * altar's PDC matching needs a check.
 */
public final class HexCrystalCommand implements CommandExecutor, TabCompleter {

    private static final int MAX_AMOUNT = 64 * 9;

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Admin")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can receive a crystal.", NamedTextColor.RED));
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage(Component.text(
                    "Usage: /hexcrystal <" + String.join("|", HexCrystalItem.hexIds()) + "> [amount]",
                    NamedTextColor.RED));
            return true;
        }

        String hexId = args[0].toLowerCase(Locale.ROOT);
        if (HexCrystalItem.definition(hexId) == null) {
            sender.sendMessage(Component.text("No crystal for '" + args[0] + "'. Valid: "
                    + String.join(", ", HexCrystalItem.hexIds()), NamedTextColor.RED));
            return true;
        }

        int amount = 1;
        if (args.length >= 2) {
            try {
                amount = Integer.parseInt(args[1]);
            } catch (NumberFormatException notANumber) {
                sender.sendMessage(Component.text("'" + args[1] + "' is not a number.", NamedTextColor.RED));
                return true;
            }
            if (amount < 1 || amount > MAX_AMOUNT) {
                sender.sendMessage(Component.text("Amount must be between 1 and " + MAX_AMOUNT + ".",
                        NamedTextColor.RED));
                return true;
            }
        }

        try {
            ItemStack crystal = HexCrystalItem.create(hexId);
            if (crystal == null) {
                sender.sendMessage(Component.text("Could not build that crystal.", NamedTextColor.RED));
                return true;
            }
            crystal.setAmount(amount);

            Map<Integer, ItemStack> leftover = player.getInventory().addItem(crystal);
            int dropped = 0;
            for (ItemStack extra : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), extra);
                dropped += extra.getAmount();
            }

            Component message = Component.text("Gave " + amount + " ", NamedTextColor.GRAY)
                    .append(Component.text(HexCrystalItem.definition(hexId).displayName(),
                            HexCrystalItem.definition(hexId).colour()));
            if (dropped > 0) {
                message = message.append(Component.text(" (" + dropped + " dropped at your feet)",
                        NamedTextColor.YELLOW));
            }
            sender.sendMessage(message);
        } catch (Exception e) {
            sender.sendMessage(Component.text("Failed to give the crystal; see console.",
                    NamedTextColor.RED));
            Bukkit.getLogger().warning("[HexedAlpha] /hexcrystal failed: " + e);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Admin")) return List.of();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String id : HexCrystalItem.hexIds()) {
                if (id.startsWith(prefix)) out.add(id);
            }
            return out;
        }
        if (args.length == 2) return List.of("1", "8", "16", "64");
        return List.of();
    }
}
