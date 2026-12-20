package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Gives tooltip frames to hex weapons that already existed before the frames did.
 *
 * <p>Every hex weapon forged before resource pack v1.8 has no {@code tooltip_style} and no
 * {@code tooltip_display}, and nothing in the normal course of play would ever add them: lore is
 * written once, at forge time. Those weapons are in chests, enderchests and inventories across the
 * whole server, so the only way to reach them is to stamp them when they turn up.
 *
 * <p><b>Three cheap hooks, no scanning task.</b> Joining, switching hotbar slot, and opening a
 * container cover every way a player meets one of their own items within a second of caring about
 * it. A repeating sweep over every online inventory would do the same job and cost something every
 * tick forever, to finish a migration that is over once each item has been seen once.
 *
 * <p><b>Identified by PDC only.</b> {@link TooltipStyle#refresh} asks
 * {@link me.Beheld.hexedAlpha.MythicAnvil.HexForge#hexIdOf}, so a player's renamed diamond sword is
 * never touched and a hex weapon always is, whatever it has been renamed to.
 *
 * <p>Nothing here changes gameplay. Writing a component to a stack a player is holding is the same
 * kind of edit the lore refreshers already make.
 */
public final class TooltipRefreshListener implements Listener {

    /** Hotbar plus armour and offhand, which is what a hotbar switch can plausibly reveal. */
    private static final int HOTBAR_SLOTS = 9;

    private final JavaPlugin plugin;

    public TooltipRefreshListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * A join is the one place worth walking the whole inventory.
     *
     * <p>Deferred a tick: on the join event itself the inventory contents are not reliably readable
     * yet on every implementation, and the player has not been sent their own items.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) refreshAll(player);
        });
    }

    /**
     * A hotbar switch: only the hotbar, not the whole inventory.
     *
     * <p>This fires on every scroll of the mouse wheel, so it reads nine slots rather than
     * thirty-six. The rest are covered by the join pass and by opening a container.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onItemHeld(PlayerItemHeldEvent event) {
        try {
            ItemStack[] contents = event.getPlayer().getInventory().getContents();
            for (int slot = 0; slot < Math.min(HOTBAR_SLOTS, contents.length); slot++) {
                TooltipStyle.refresh(contents[slot]);
            }
        } catch (Exception ignored) {
            // A tooltip frame is never worth interrupting a hotbar switch for.
        }
    }

    /**
     * Opening any container stamps both sides of it.
     *
     * <p>Which is how a weapon sitting in a chest since before the pack gets its frame without ever
     * being held: the player sees it in the chest with the frame already on.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        try {
            for (ItemStack stack : event.getInventory().getContents()) {
                TooltipStyle.refresh(stack);
            }
            if (event.getPlayer() instanceof Player player) {
                refreshAll(player);
            }
        } catch (Exception ignored) {
            // As above.
        }
    }

    private void refreshAll(Player player) {
        try {
            for (ItemStack stack : player.getInventory().getContents()) {
                TooltipStyle.refresh(stack);
            }
            for (ItemStack stack : player.getInventory().getArmorContents()) {
                TooltipStyle.refresh(stack);
            }
            TooltipStyle.refresh(player.getInventory().getItemInOffHand());
        } catch (Exception ignored) {
            // A failed pass is retried on the next hook.
        }
    }
}
