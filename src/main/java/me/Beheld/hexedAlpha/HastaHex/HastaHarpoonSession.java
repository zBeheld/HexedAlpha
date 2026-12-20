package me.Beheld.hexedAlpha.HastaHex;

import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Harpoon: throw the point, and whoever it finds comes to you.
 *
 * <p><b>One session, two phases.</b> The hook flies, then it reels. Both are gameplay and both run
 * on this object's own 1-tick task, never on an animator clip: a clip is dropped the instant the
 * VFX budget fills, and a hook that silently never arrived would have spent a 25 second cooldown
 * for nothing.
 *
 * <p><b>The reel has to outrun the throw.</b> A pull moves the target at most
 * {@code pull-speed} blocks a tick for at most {@code pull-ticks} ticks, so those two multiplied
 * are the furthest anyone can be dragged. Let that product fall under the throw's range and the
 * hook catches people it cannot bring in: the timeout expires in mid-air, the damage lands, and
 * they are left standing wherever the pull ran out. 8 ticks at 1.2 covered 9.6 blocks where a
 * 14 block throw needs 12.5, so the old hook already failed to close the last 2.9 blocks of its
 * own range. Lengthening the throw alone would have left 12.9 blocks uncovered.
 *
 * <p><b>It never drags anyone through a wall.</b> Each reel tick checks the ground the target is
 * about to cross; the moment that is blocked the reel stops there and the damage lands there. The
 * alternative, teleporting them to a point in front of the holder, would pull people through
 * terrain and into places they could not have walked to.
 */
final class HastaHarpoonSession {

    /** How close the flying hook has to pass to catch something. */
    private static final double CATCH_RADIUS = 1.0;

    private final Player holder;
    private final UUID holderId;
    private final Predicate<Entity> isTarget;

    private final double range;
    private final double stopDistance;
    private final int pullTicks;
    private final double pullSpeed;

    /** Fired on a catch, with the victim and how far away they were. The listener owns the pull. */
    private final BiConsumer<LivingEntity, Double> onHook;
    /** Fired when the reel ends, with the victim and the distance actually closed. */
    private final BiConsumer<LivingEntity, Double> onArrive;
    /** Fired when the hook hits terrain or runs out of range. The listener refunds the cooldown. */
    private final Consumer<Location> onMiss;

    private final Location cursor;
    private final Vector step;
    private final HastaSpearDisplay tip;

    private LivingEntity hooked;
    private double hookDistance;
    private Location reelStart;
    private int reeled;
    private double travelled;

    private BukkitRunnable task;
    private boolean finished;

    HastaHarpoonSession(JavaPlugin plugin, Player holder, double range, double hookSpeed,
                        double stopDistance, int pullTicks, double pullSpeed,
                        Predicate<Entity> isTarget,
                        BiConsumer<LivingEntity, Double> onHook,
                        BiConsumer<LivingEntity, Double> onArrive, Consumer<Location> onMiss) {
        this.holder = holder;
        this.holderId = holder.getUniqueId();
        this.range = range;
        this.stopDistance = stopDistance;
        this.pullTicks = pullTicks;
        this.pullSpeed = Math.max(0.2, pullSpeed);
        this.isTarget = isTarget;
        this.onHook = onHook;
        this.onArrive = onArrive;
        this.onMiss = onMiss;

        this.cursor = holder.getEyeLocation().clone();
        Vector direction = holder.getEyeLocation().getDirection();
        if (direction.lengthSquared() < 1.0E-6) direction = new Vector(0, 0, 1);
        this.step = direction.clone().normalize().multiply(Math.max(0.2, hookSpeed));
        this.tip = new HastaSpearDisplay(cursor, step, Material.IRON_SPEAR, 0.5, false, holderId);

        start(plugin);
    }

    UUID holderId() {
        return holderId;
    }

    boolean isActive() {
        return !finished;
    }

    private void start(JavaPlugin plugin) {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                if (finished) {
                    stop();
                    return;
                }
                if (!holder.isOnline() || holder.isDead()) {
                    stop();
                    return;
                }
                try {
                    if (hooked == null) {
                        fly();
                    } else {
                        reel();
                    }
                } catch (Exception ignored) {
                    // A failed tick must not leave the display in the world.
                    stop();
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    // ==============================================================================================
    //  Phase one: the throw
    // ==============================================================================================

    /**
     * Advances the hook by one tick of travel, in sub-steps.
     *
     * <p><b>Sub-stepped, because the hook travels further in a tick than it can reach.</b>
     * Sampling once a tick checks one block and one {@link #CATCH_RADIUS} cube per
     * {@code hook-speed} blocks of path, which leaves two different gaps:
     *
     * <ul>
     *   <li><b>Terrain, and this was already broken.</b> Only the block under the cursor is tested,
     *       so the unchecked span is {@code hook-speed - 1}: 1.2 blocks at the old 2.2. A one-block
     *       wall fits inside that, so the old hook could pass straight through a wall and catch
     *       someone behind it. A longer throw only gives it more walls to do it at.
     *   <li><b>Entities, which raising the speed would have broken.</b> The cube spans 2 blocks of
     *       path, so that gap is {@code hook-speed - 2}: 0.2 blocks at 2.2, too narrow for anything
     *       to fit into, which is why the throw itself felt reliable. At 2.6 it opens to 0.6,
     *       exactly a player's width and wider than a silverfish or a rabbit.
     * </ul>
     *
     * <p>Sampling every {@code CATCH_RADIUS} drives both gaps negative, so consecutive samples
     * overlap and nothing can sit between them. It costs 3 entity lookups a tick instead of 1,
     * about 30 over a full-range throw, and is what lets the range be long and the throw fast
     * without it becoming a coin flip.
     */
    private void fly() {
        int subSteps = Math.max(1, (int) Math.ceil(step.length() / CATCH_RADIUS));
        Vector increment = step.clone().multiply(1.0 / subSteps);
        double incrementLength = increment.length();

        for (int i = 0; i < subSteps; i++) {
            cursor.add(increment);
            travelled += incrementLength;

            if (cursor.getWorld() == null || travelled >= range) {
                miss();
                return;
            }
            // Terrain stops it. A hook that passed through a wall and caught someone behind it
            // would make cover meaningless.
            if (!cursor.getBlock().isPassable()) {
                miss();
                return;
            }
            for (Entity entity : cursor.getWorld()
                    .getNearbyEntities(cursor, CATCH_RADIUS, CATCH_RADIUS, CATCH_RADIUS)) {
                if (!(entity instanceof LivingEntity living)) continue;
                if (isTarget != null && !isTarget.test(entity)) continue;
                catchTarget(living);
                return;
            }
        }
        tip.move(cursor, step);

        safeVfx(() -> {
            HexShapes.burst(cursor, HexPalette.HASTA, 2, 0.06, 0.0, VfxLevel.CAST);
            // The chain back to the holder, so a bystander can read who is attached to what.
            HexShapes.line(holder.getEyeLocation(), cursor, 6, HexPalette.HASTA, 0.5f,
                    VfxLevel.CAST);
        });
    }

    private void catchTarget(LivingEntity living) {
        hooked = living;
        hookDistance = living.getLocation().distance(holder.getLocation());
        reelStart = living.getLocation().clone();
        reeled = 0;
        tip.remove();

        safeVfx(() -> HexShapes.burst(living.getEyeLocation(), HexPalette.HASTA, 12, 0.3, 0.04,
                VfxLevel.CAST));
        if (onHook != null) onHook.accept(living, hookDistance);
    }

    private void miss() {
        Location where = cursor.clone();
        safeVfx(() -> HexShapes.burst(where, HexPalette.HASTA, 6, 0.2, 0.02, VfxLevel.CAST));
        if (onMiss != null) onMiss.accept(where);
        stop();
    }

    // ==============================================================================================
    //  Phase two: the reel
    // ==============================================================================================

    private void reel() {
        if (!hooked.isValid() || hooked.isDead()) {
            // A target that died or despawned mid-reel ends the pull with no arrival payout: there
            // is nobody left to damage.
            stop();
            return;
        }
        if (reeled++ >= pullTicks) {
            arrive();
            return;
        }

        Location aim = aimPoint();
        Vector toward = aim.toVector().subtract(hooked.getLocation().toVector());
        double remaining = toward.length();
        if (remaining <= 0.35) {
            arrive();
            return;
        }

        // Where the next step would put them. If that is inside something solid, the reel is over
        // and the damage lands here rather than on the far side of the obstruction.
        Vector velocity = toward.clone().normalize().multiply(Math.min(remaining, pullSpeed));
        if (obstructed(velocity)) {
            arrive();
            return;
        }
        hooked.setVelocity(velocity);

        final Location trail = hooked.getLocation().clone();
        safeVfx(() -> {
            HexShapes.line(trail, holder.getEyeLocation(), 6, HexPalette.HASTA, 0.6f,
                    VfxLevel.CAST);
            HexShapes.burst(trail, HexPalette.HASTA, 2, 0.15, 0.0, VfxLevel.AMBIENT);
        });
    }

    /** @return the point {@code stopDistance} blocks in front of the holder, at the target's height. */
    private Location aimPoint() {
        Vector facing = holder.getEyeLocation().getDirection().setY(0);
        if (facing.lengthSquared() < 1.0E-6) facing = new Vector(0, 0, 1);
        Location aim = holder.getLocation().clone()
                .add(facing.normalize().multiply(stopDistance));
        aim.setY(hooked.getLocation().getY());
        return aim;
    }

    /**
     * @return whether moving the target by {@code velocity} would put them inside terrain.
     *
     * <p>Checks their feet and their head, because a target dragged under a low ceiling is
     * obstructed even though the block at their feet is clear.
     */
    private boolean obstructed(Vector velocity) {
        try {
            Location ahead = hooked.getLocation().clone().add(velocity);
            if (ahead.getWorld() == null) return true;
            if (!ahead.getBlock().isPassable()) return true;
            return !ahead.add(0, 1, 0).getBlock().isPassable();
        } catch (Exception ignored) {
            // Unloaded chunk ahead: treat as obstructed rather than dragging them into it.
            return true;
        }
    }

    private void arrive() {
        LivingEntity victim = hooked;
        double closed = reelStart == null ? 0.0
                : Math.max(0.0, reelStart.distance(victim.getLocation()));
        safeVfx(() -> HexShapes.burst(victim.getEyeLocation(), HexPalette.HASTA, 16, 0.35, 0.06,
                VfxLevel.MAJOR));
        if (onArrive != null) onArrive.accept(victim, closed);
        stop();
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception ignored) {
            // VFX never ends the hook.
        }
    }

    /** Ends the session and removes the display. Idempotent. */
    void stop() {
        if (finished) return;
        finished = true;
        tip.remove();
        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
                // Never scheduled, or already cancelled.
            }
            task = null;
        }
    }
}
