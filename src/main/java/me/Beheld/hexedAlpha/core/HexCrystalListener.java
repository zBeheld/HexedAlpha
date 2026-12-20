package me.Beheld.hexedAlpha.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Keeps hex crystals out of the world.
 *
 * <p>A crystal is a candle, and a candle is a placeable block. Setting one down turns it into ordinary
 * scenery — the PDC survives on the block entity but not in any form the altar can consume, so the
 * player has simply destroyed it. Worse, a lit crystal looks like decoration, so it can sit on a wall
 * for weeks before anyone works out where it went.
 *
 * <p>Gated on {@link HexCrystalItem#readHexId}, never on the material: a plain candle must still place
 * normally.
 */
public final class HexCrystalListener implements Listener {

    /** Chat is throttled per player, or spam-clicking a wall floods it. */
    private static final long MESSAGE_COOLDOWN_MS = 2000L;

    private final JavaPlugin plugin;
    private final Map<UUID, Long> lastTold = new HashMap<>();

    public HexCrystalListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** The main path: placing the candle as a block. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        try {
            ItemStack used = event.getItemInHand();
            if (HexCrystalItem.readHexId(used) == null) return;

            event.setCancelled(true);
            refuse(event.getPlayer());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Hex crystal placement guard failed", e);
        }
    }

    /**
     * The second path: interactions that consume a candle without ever firing {@link BlockPlaceEvent}.
     *
     * <p>Putting a candle on a cake is the one that matters — vanilla treats it as an interaction with
     * the cake rather than as a block placement, so the handler above never sees it and the crystal is
     * eaten. Cancelling the main-hand right-click covers that and anything else shaped like it.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        try {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
            if (event.getHand() != EquipmentSlot.HAND) return;   // ignore the off-hand duplicate
            if (HexCrystalItem.readHexId(event.getItem()) == null) return;

            event.setCancelled(true);
            refuse(event.getPlayer());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Hex crystal interact guard failed", e);
        }
    }

    /** One short line and a puff, at most once every two seconds. */
    private void refuse(Player player) {
        long now = System.currentTimeMillis();
        Long previous = lastTold.get(player.getUniqueId());
        if (previous != null && now - previous < MESSAGE_COOLDOWN_MS) return;
        lastTold.put(player.getUniqueId(), now);

        player.sendMessage(Component.text("That crystal is for the altar, not the wall.",
                NamedTextColor.GRAY));
        try {
            player.playSound(player.getLocation(), Sound.BLOCK_CANDLE_EXTINGUISH, 0.6f, 1.4f);
        } catch (Exception ignored) {
            // A sound fault must never turn a cancelled placement into a console error.
        }
    }
}
