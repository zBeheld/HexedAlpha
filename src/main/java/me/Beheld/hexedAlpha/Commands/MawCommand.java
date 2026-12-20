package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * {@code /maw} — everything the Maw will eat, and {@code /maw stomach} — what is in it now.
 *
 * <p><b>A GUI rather than a chat list, to match {@code /hexrecipes}.</b> Nineteen entries with an
 * on-hit effect each, six of them with a cost and a second effect as well, is four or five screens of
 * chat; as items it is one screen you can read by hovering. The item is also the answer to the
 * question being asked, since the whole interface of this hex is "which item does what".
 *
 * <p><b>Null {@link org.bukkit.inventory.InventoryHolder}</b>, deliberately, exactly as
 * {@code /hexrecipes} does: SmpUtils' {@code ItemLimitListener.isPluginMenu} treats a null holder as
 * "not a real container", which is what keeps its per-item limits off the display items in here.
 *
 * <p>Because the holder is null there is nothing on the inventory to recognise it by, so open screens
 * are tracked per viewer in {@link #viewing}, written <b>after</b> the open completes. Writing it
 * before would have it deleted by the {@link InventoryCloseEvent} that {@code openInventory} fires
 * for the previous screen, which is the trap {@code /hexrecipes} documents at length.
 *
 * <p>Every number shown is read from config at the moment the screen is built, so {@code /hexreload}
 * is enough to change what this says.
 */
public final class MawCommand implements CommandExecutor, Listener {

    private static final int SIZE = 27;
    private static final Component DIET_TITLE =
            Component.text("The Maw's Diet", HexColors.VORAX, TextDecoration.BOLD);
    private static final Component STOMACH_TITLE =
            Component.text("The Maw's Stomach", HexColors.VORAX, TextDecoration.BOLD);

    /** Viewers with one of these screens open, so clicks in them can be cancelled. */
    private final Set<UUID> viewing = new HashSet<>();

    private final JavaPlugin plugin;

    public MawCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can look into the Maw.",
                    NamedTextColor.RED));
            return true;
        }
        try {
            if (args.length > 0 && args[0].equalsIgnoreCase("stomach")) {
                openStomach(player);
            } else {
                openDiet(player);
            }
        } catch (Exception e) {
            sender.sendMessage(Component.text("Could not open the Maw; see console.",
                    NamedTextColor.RED));
            plugin.getLogger().log(Level.WARNING, "/maw failed for " + player.getName(), e);
        }
        return true;
    }

    // ==============================================================================================
    //  Screens
    // ==============================================================================================

    /** Every feedable item, with what it does on hit and what it does coming back up. */
    private void openDiet(Player player) {
        Inventory screen = Bukkit.createInventory(null, SIZE, DIET_TITLE);

        int slot = 0;
        for (Material type : me.Beheld.hexedAlpha.VoraxHex.VoraxFeedTable.accepted()) {
            if (slot >= SIZE) break;
            screen.setItem(slot++, dietEntry(type));
        }

        player.openInventory(screen);
        viewing.add(player.getUniqueId());
    }

    private ItemStack dietEntry(Material type) {
        ItemStack stack = new ItemStack(type);
        try {
            ItemMeta meta = stack.getItemMeta();
            // The item's own translated name is the display name already; naming it again would
            // only risk disagreeing with the client.
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("On hit: ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(
                            me.Beheld.hexedAlpha.VoraxHex.VoraxFeedTable.describeOnHit(type),
                            NamedTextColor.GRAY))
                    .decoration(TextDecoration.ITALIC, false));

            List<String> brought = me.Beheld.hexedAlpha.VoraxHex.VoraxRegurgitate.describeFor(type);
            if (!brought.isEmpty()) {
                lore.add(Component.empty());
                lore.add(Component.text("Regurgitate ", HexColors.VORAX)
                        .append(Component.text("("
                                + me.Beheld.hexedAlpha.VoraxHex.VoraxRegurgitate.costFor(type)
                                + " charges)", NamedTextColor.DARK_GRAY))
                        .decoration(TextDecoration.ITALIC, false));
                for (String line : brought) {
                    lore.add(Component.text(line, NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false));
                }
            } else {
                lore.add(Component.text("Cannot be brought back up.", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
        } catch (Exception ignored) {
            // A bare item still answers the question of whether the Maw eats it.
        }
        return stack;
    }

    /** What the held Maw has swallowed, newest first. */
    private void openStomach(Player player) {
        Inventory screen = Bukkit.createInventory(null, SIZE, STOMACH_TITLE);

        ItemStack weapon = heldMaw(player);
        if (weapon == null) {
            screen.setItem(13, note("Hold the Maw to look inside it."));
            player.openInventory(screen);
            viewing.add(player.getUniqueId());
            return;
        }

        Map<Material, Integer> stomach =
                me.Beheld.hexedAlpha.VoraxHex.VoraxStomach.read(weapon);
        if (stomach.isEmpty()) {
            screen.setItem(13, note("Empty. Feed it with an item in your off hand."));
            player.openInventory(screen);
            viewing.add(player.getUniqueId());
            return;
        }

        int max = me.Beheld.hexedAlpha.VoraxHex.VoraxStomach.maxCharges();
        // Newest first, which is the order Regurgitate reads them in, so the screen matches the
        // ability rather than the storage.
        List<Material> newestFirst =
                new ArrayList<>(me.Beheld.hexedAlpha.VoraxHex.VoraxStomach.types(weapon));
        java.util.Collections.reverse(newestFirst);

        int[] slots = {11, 13, 15};
        int index = 0;
        for (Material type : newestFirst) {
            if (index >= slots.length) break;
            screen.setItem(slots[index], stomachEntry(type, stomach.getOrDefault(type, 0), max,
                    index == 0));
            index++;
        }

        player.openInventory(screen);
        viewing.add(player.getUniqueId());
    }

    private ItemStack stomachEntry(Material type, int charges, int max, boolean newest) {
        ItemStack stack = new ItemStack(type, Math.max(1, Math.min(64, charges)));
        try {
            ItemMeta meta = stack.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text(charges + " / " + max, HexColors.VORAX)
                    .decoration(TextDecoration.ITALIC, false));
            if (newest) {
                lore.add(Component.text("The most recent meal.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            }
            int cost = me.Beheld.hexedAlpha.VoraxHex.VoraxRegurgitate.costFor(type);
            if (cost > 0) {
                lore.add(Component.text(charges >= cost
                                ? "Ready to bring up (" + cost + ")"
                                : "Needs " + cost + " to bring up",
                        charges >= cost ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            } else {
                lore.add(Component.text("On hit only.", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
        } catch (Exception ignored) {
        }
        return stack;
    }

    private static ItemStack note(String text) {
        ItemStack paper = new ItemStack(Material.PAPER);
        try {
            ItemMeta meta = paper.getItemMeta();
            meta.displayName(Component.text(text, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            paper.setItemMeta(meta);
        } catch (Exception ignored) {
        }
        return paper;
    }

    private static ItemStack heldMaw(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (VoraxHexListener.isVoraxHexed(main)) return main;
        ItemStack off = player.getInventory().getItemInOffHand();
        return VoraxHexListener.isVoraxHexed(off) ? off : null;
    }

    // ==============================================================================================
    //  Nothing in here is takeable
    // ==============================================================================================

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (viewing.contains(event.getWhoClicked().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (viewing.contains(event.getWhoClicked().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        viewing.remove(event.getPlayer().getUniqueId());
    }
}
