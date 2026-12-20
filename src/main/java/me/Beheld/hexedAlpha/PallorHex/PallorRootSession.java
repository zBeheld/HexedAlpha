package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One rooted target, counting down.
 *
 * <p><b>Why this replaced the old implementation.</b> The root used to live in four parallel maps on
 * the listener, and the extension that is meant to be the whole point of the ability was unreachable:
 * {@code extendRoot} was only ever called from the melee handler, <i>after</i> that handler had
 * already returned early for any holder who was not Unwatched. Landing hits on someone you have
 * rooted is exactly the situation in which they are looking at you, so in practice the roots never
 * grew. The old root also never touched jump strength, so a 2-tick position snap let the target hop
 * out of it.
 *
 * <p><b>A tick counter, not a deadline.</b> The remaining time is decremented every tick and hits add
 * to it, which is what lets the ceiling be expressed the way the brief does: <i>five hits</i>, not
 * "eight seconds measured from the start". A deadline plus a clamp cannot tell a sixth hit from a
 * late first one.
 *
 * <p>Gameplay lives here and in its own {@link BukkitRunnable}, never in a VFX clip: a clip is
 * dropped the moment the budget fills, and a root that silently never held anyone would have spent a
 * 45 second cooldown for nothing.
 */
final class PallorRootSession {

    private final JavaPlugin plugin;
    private final UUID holderId;
    private final String holderName;
    private final LivingEntity target;
    private final Location anchor;
    private final int ticksPerHit;
    private final int maxExtensions;
    private final boolean blockActions;
    private final Runnable onEnd;

    private final List<BlockDisplay> roots = new ArrayList<>();

    private int ticksRemaining;
    private int extensionsUsed;
    private BukkitRunnable task;
    private boolean finished;

    PallorRootSession(JavaPlugin plugin, Player holder, LivingEntity target, int baseTicks,
                      int ticksPerHit, int maxExtensions, boolean blockActions, Runnable onEnd) {
        this.plugin = plugin;
        this.holderId = holder.getUniqueId();
        this.holderName = holder.getName();
        this.target = target;
        this.ticksRemaining = Math.max(1, baseTicks);
        this.ticksPerHit = Math.max(0, ticksPerHit);
        this.maxExtensions = Math.max(0, maxExtensions);
        this.blockActions = blockActions;
        this.onEnd = onEnd;
        this.anchor = target.getLocation().clone();

        PallorRestraint.lockJump(target);
        growRoots();
        start();
    }

    // ==============================================================================================
    //  State other classes ask about
    // ==============================================================================================

    boolean isActive() {
        return !finished;
    }

    UUID targetId() {
        return target.getUniqueId();
    }

    UUID holderId() {
        return holderId;
    }

    /** @return whether the rooted target is also forbidden from swinging and using items. */
    boolean blocksActions() {
        return blockActions;
    }

    int ticksRemaining() {
        return ticksRemaining;
    }

    int extensionsUsed() {
        return extensionsUsed;
    }

    int maxExtensions() {
        return maxExtensions;
    }

    // ==============================================================================================
    //  Feeding the roots
    // ==============================================================================================

    /**
     * One melee hit from the holder.
     *
     * @return whether the hit actually bought time, so the caller only plays the cue when it did
     *
     * <p><b>Only the holder's own hits count.</b> Anyone else beating on a rooted player is helping
     * themselves, not feeding the roots, and a shared extension would make a root in a team fight
     * effectively permanent.
     */
    boolean feed(Player striker) {
        if (finished || striker == null) return false;
        if (!holderId.equals(striker.getUniqueId())) return false;
        if (extensionsUsed >= maxExtensions || ticksPerHit <= 0) return false;

        extensionsUsed++;
        ticksRemaining += ticksPerHit;
        tighten();
        return true;
    }

    // ==============================================================================================
    //  The clock
    // ==============================================================================================

    private void start() {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    tick();
                } catch (Exception e) {
                    // A failed tick must not leave a frozen player frozen.
                    stop();
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    private void tick() {
        if (finished) {
            stop();
            return;
        }
        if (!target.isValid() || target.isDead()) {
            stop();
            return;
        }
        if (ticksRemaining <= 0) {
            stop();
            return;
        }
        ticksRemaining--;
        PallorRestraint.pin(target, anchor);
        if (ticksRemaining % 10 == 0) {
            safe(() -> HexShapes.burst(anchor.clone().add(0, 0.2, 0), HexPalette.PALLOR, 2,
                    0.3, 0.02, VfxLevel.AMBIENT));
        }
    }

    // ==============================================================================================
    //  Cosmetics
    // ==============================================================================================

    /** Pale roots gripping the legs: hanging moss around the feet under one length of log. */
    private void growRoots() {
        safe(() -> {
            BlockDisplay log = VfxModels.staticBlock(anchor.clone().add(0, 0.05, 0),
                    Material.PALE_OAK_LOG.createBlockData(), 0.7, "pallor", holderId,
                    VfxLevel.CAST);
            if (log != null) roots.add(log);
            for (int i = 0; i < 4; i++) {
                double angle = Math.PI / 2 * i;
                Location at = anchor.clone().add(Math.cos(angle) * 0.35, 0.25, Math.sin(angle) * 0.35);
                BlockDisplay moss = VfxModels.staticBlock(at,
                        Material.PALE_HANGING_MOSS.createBlockData(), 0.5, "pallor", holderId,
                        VfxLevel.CAST);
                if (moss != null) roots.add(moss);
            }
            HexShapes.shockwave(anchor, 1.8, 10, HexPalette.PALLOR, VfxLevel.MAJOR, holderId);
            AbilitySounds.note(anchor, Sound.BLOCK_RESIN_BREAK, 0.9f, 0.6f);
        });
    }

    /** The creak and tighten on each hit that buys time. */
    private void tighten() {
        safe(() -> {
            HexShapes.ring(anchor.clone().add(0, 0.3, 0), 0.9, 12, HexPalette.PALLOR, 0.8f);
            AbilitySounds.note(anchor, Sound.ENTITY_CREAKING_ACTIVATE, 0.7f, 0.6f);
            AbilitySounds.note(anchor, Sound.BLOCK_RESIN_PLACE, 0.8f, 0.5f);
        });
    }

    private void safe(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor root VFX error for " + holderName
                    + " (ignored): " + e.getMessage());
        }
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Releases the target and removes the roots. Idempotent, and the only exit. */
    void stop() {
        if (finished) return;
        finished = true;

        PallorRestraint.releaseJump(target);
        VfxModels.removeAll(roots);
        roots.clear();

        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
                // Never scheduled, or already cancelled.
            }
            task = null;
        }
        if (onEnd != null) {
            try {
                onEnd.run();
            } catch (Exception ignored) {
                // The listener's bookkeeping must not resurrect the root.
            }
        }
    }
}
