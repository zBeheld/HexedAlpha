package me.Beheld.hexedAlpha.MythicAnvil;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;

/**
 * Bridges Bukkit block/interaction/world events to the {@link MythicAnvilManager}:
 *
 * <ul>
 *   <li>placing the Mythic Anvil item registers the resulting anvil block;</li>
 *   <li>right-clicking a Mythic Anvil drives the ritual loading flow (and suppresses the vanilla
 *       anvil GUI);</li>
 *   <li>breaking is delegated (denied during a ritual, else drops the Mythic Anvil item);</li>
 *   <li>registered anvils are protected from falling/degrading ({@link EntityChangeBlockEvent}) and
 *       from both explosion events;</li>
 *   <li>joins get shown active bossbars, and world load/unload suspend/resume rituals.</li>
 * </ul>
 */
public final class MythicAnvilListener implements Listener {

    private final MythicAnvilManager manager;

    public MythicAnvilListener(MythicAnvilManager manager) {
        this.manager = manager;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!MythicAnvilItem.isMythicAnvilItem(event.getItemInHand())) return;
        manager.registerAnvil(event.getBlockPlaced().getLocation());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Block block = event.getClickedBlock();
        if (block == null) return;
        if (!manager.isMythicAnvil(block.getLocation())) return;

        // Never open the vanilla anvil GUI on a Mythic Anvil.
        event.setCancelled(true);

        Player player = event.getPlayer();
        manager.handleRightClick(player, block.getLocation());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!manager.isMythicAnvil(block.getLocation())) return;
        manager.handleBreak(event.getPlayer(), block.getLocation(), event);
    }

    /** Stops a registered Mythic Anvil from turning into a falling block or degrading (chipped/damaged). */
    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent event) {
        if (manager.isMythicAnvil(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        manager.protectFromExplosion(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        manager.protectFromExplosion(event.blockList());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        manager.onPlayerJoin(event.getPlayer());
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        manager.onWorldLoad(event.getWorld());
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        manager.onWorldUnload(event.getWorld());
    }
}
