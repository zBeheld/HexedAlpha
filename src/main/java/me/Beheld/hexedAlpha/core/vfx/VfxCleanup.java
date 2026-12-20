package me.Beheld.hexedAlpha.core.vfx;

import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;

/**
 * Reaps orphaned VFX display entities. On enable the plugin calls {@link #sweepAllWorlds} to clear
 * anything left tagged {@code hexedalpha:vfx} by a previous unclean shutdown; thereafter this
 * listener sweeps freshly loaded chunks and clears a player's live displays when they quit.
 *
 * <p>An entity is only reaped if it is PDC-tagged as VFX <b>and</b> not currently tracked by
 * {@link VfxSession} — so live displays from the running session are never touched.
 */
public final class VfxCleanup implements Listener {

    /** Removes every reapable orphan across all loaded worlds (call on enable). */
    public static int sweepAllWorlds(Server server) {
        int removed = 0;
        for (World world : server.getWorlds()) {
            for (Entity e : world.getEntities()) {
                if (shouldReap(e)) {
                    e.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Entity e : event.getChunk().getEntities()) {
            if (shouldReap(e)) {
                e.remove();
            }
        }
    }

    /**
     * @return whether an entity is an orphaned plugin display that should be reaped: not currently
     *         tracked, and either carrying the VFX tag or — as a legacy fallback — a {@link Display}
     *         entity carrying any {@code hexedalpha}-namespaced PDC key (leftovers from before tagging).
     */
    private static boolean shouldReap(Entity e) {
        if (VfxSession.isTracked(e.getUniqueId())) return false;
        if (VfxSession.isTagged(e)) return true;
        if (e instanceof Display) {
            for (NamespacedKey key : e.getPersistentDataContainer().getKeys()) {
                if (key.getNamespace().equalsIgnoreCase("hexedalpha")) return true;
            }
        }
        return false;
    }

    /**
     * Quit: drop the player's displays and cancel their timed effects.
     *
     * <p>Order matters. Clips are cancelled first so that a clip's {@code onEnd} gets to remove its
     * own displays while they are still tracked; sweeping first would leave the clip ticking against
     * entities that no longer exist.
     */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        VfxAnimator.cancelOwned(event.getPlayer().getUniqueId());
        VfxSession.removeOwned(event.getPlayer().getServer(), event.getPlayer().getUniqueId());

        // Shared per-player state that no single hex owns.
        me.Beheld.hexedAlpha.core.SpeedSampler.unwatch(event.getPlayer().getUniqueId());
        me.Beheld.hexedAlpha.core.CooldownManager.clearPending(event.getPlayer().getUniqueId());
    }

    /**
     * Loads a joining player's pact, and resets anything shared that a session should not inherit.
     *
     * <p>Here rather than in a hex listener because the bond is core state that outlives the hex: a
     * partner may join with no Vinculum weapon anywhere near them.
     */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        me.Beheld.hexedAlpha.core.PactStore.load(event.getPlayer());
    }

    /** A teleport would read as one tick of enormous travel, so the speed window is discarded. */
    @EventHandler
    public void onTeleport(org.bukkit.event.player.PlayerTeleportEvent event) {
        me.Beheld.hexedAlpha.core.SpeedSampler.forget(event.getPlayer().getUniqueId());
    }

    /**
     * Death: cancel the player's timed effects.
     *
     * <p>A beam or aura that keeps playing on a corpse reads as a bug, and a clip whose owner is
     * dead can no longer be meaningfully positioned. Displays are left to their own clip cleanup
     * here rather than swept, because a death does not end the player's session.
     */
    @EventHandler
    public void onDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        VfxAnimator.cancelOwned(event.getEntity().getUniqueId());
    }

    /** World change: cancel timed effects, which are anchored to the world they started in. */
    @EventHandler
    public void onWorldChange(org.bukkit.event.player.PlayerChangedWorldEvent event) {
        VfxAnimator.cancelOwned(event.getPlayer().getUniqueId());
        me.Beheld.hexedAlpha.core.SpeedSampler.forget(event.getPlayer().getUniqueId());
    }
}
