package me.Beheld.hexedAlpha.AegisHex;

import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Plant: a wall of real blocks, for ten seconds or forty damage, whichever runs out first.
 *
 * <p><b>Placed blocks, tracked and always reverted.</b> There is no safe way to half-do this. The
 * session holds every block it placed along with what was there before, and puts it all back on
 * expiry, on depletion, on the owner dying or quitting, on {@code /hexreload} and on disable. A
 * barrier left behind is permanent terrain damage in a world nobody can mine it out of.
 *
 * <p>Only air is ever replaced. The wall is three wide by two tall, and any of the six positions
 * that is not air is simply skipped rather than overwritten, so Plant can never be used to carve a
 * hole in someone's build.
 *
 * <p><b>Damage is counted through the Interaction entity, polled rather than evented.</b> An
 * {@link Interaction} is not {@code Damageable}, so there is no reliable damage event to hook. It
 * does record its last attack, with a timestamp, and this session reads that each tick. Projectile
 * hits are counted separately by the listener, which sees them land on the blocks themselves.
 */
final class AegisBarrierSession {

    /** One replaced block: where it was, and what to put back. */
    private record Placed(Block block, Material was) {
    }

    private final JavaPlugin plugin;
    private final UUID ownerId;
    private final List<Placed> placed = new ArrayList<>();
    private final List<BlockDisplay> plates = new ArrayList<>();
    private Interaction hitbox;

    private final double maxHealth;
    private double health;
    private final double meleeCost;

    private BukkitRunnable task;
    private boolean finished;
    /** The last attack timestamp already charged, so one punch is never counted twice. */
    private long lastChargedAttack;

    AegisBarrierSession(JavaPlugin plugin, Player owner, double maxHealth, double meleeCost,
                        int durationTicks, double distance, Material plateMaterial) {
        this.plugin = plugin;
        this.ownerId = owner.getUniqueId();
        this.maxHealth = maxHealth;
        this.health = maxHealth;
        this.meleeCost = meleeCost;
        build(owner, distance, plateMaterial);
        start(durationTicks);
    }

    UUID ownerId() {
        return ownerId;
    }

    boolean isActive() {
        return !finished;
    }

    /**
     * @return whether any block was actually replaced.
     *
     * <p>Separate from {@link #isActive()} on purpose. A wall built where there was no air, or
     * where the region refused every position, is a live session holding nothing, and Plant must
     * refund that rather than charge a sixty second cooldown for a wall that is not there.
     */
    boolean placedAny() {
        return !placed.isEmpty();
    }

    /** @return whether this block is part of the wall. Used to catch projectiles landing on it. */
    boolean owns(Block block) {
        if (block == null) return false;
        for (Placed p : placed) {
            if (p.block().equals(block)) return true;
        }
        return false;
    }

    /** @return true when the wall has just been used up. */
    boolean absorb(double amount) {
        if (finished || amount <= 0) return false;
        health -= amount;
        if (health <= 0) {
            stop();
            return true;
        }
        return false;
    }

    double healthFraction() {
        return maxHealth <= 0 ? 0 : Math.max(0, health) / maxHealth;
    }

    // ==============================================================================================
    //  Building
    // ==============================================================================================

    private void build(Player owner, double distance, Material plateMaterial) {
        Location eye = owner.getLocation();
        Vector facing = eye.getDirection().setY(0);
        if (facing.lengthSquared() < 1.0E-6) facing = new Vector(0, 0, 1);
        facing = facing.normalize();
        // The across vector is the facing turned a quarter turn, which gives the wall its width.
        Vector across = new Vector(-facing.getZ(), 0, facing.getX());

        Location centre = eye.clone().add(facing.clone().multiply(distance));
        RegionGuard guard = RegionGuard.get();

        for (int side = -1; side <= 1; side++) {
            for (int up = 0; up <= 1; up++) {
                Location at = centre.clone().add(across.clone().multiply(side)).add(0, up, 0);
                Block block = at.getBlock();

                // Air only, and only where the region allows terrain changes. Both checks, every
                // block: a wall that overwrites one block of someone's house is a grief tool.
                if (block.getType() != Material.AIR) continue;
                if (guard != null && !guard.canModifyTerrain(owner, block.getLocation())) continue;

                placed.add(new Placed(block, block.getType()));
                block.setType(Material.BARRIER, false);
                spawnPlate(block, plateMaterial);
            }
        }

        spawnHitbox(centre);
    }

    /**
     * The visible face of the wall.
     *
     * <p>A barrier is invisible by design, so without this the ability would be a wall nobody can
     * see, which reads as a bug to both players. Brightness 15 so it is legible at night.
     */
    private void spawnPlate(Block block, Material plateMaterial) {
        try {
            Location at = block.getLocation();
            if (at.getWorld() == null) return;
            BlockDisplay plate = at.getWorld().spawn(at, BlockDisplay.class, d -> {
                d.setPersistent(false);
                d.setBlock(plateMaterial.createBlockData());
                d.setBrightness(new Display.Brightness(15, 15));
                d.setViewRange(1.0f);
                d.setTransformation(new Transformation(
                        new Vector3f(), new Quaternionf(), new Vector3f(1f, 1f, 1f),
                        new Quaternionf()));
            });
            VfxSession.register(plate, "aegis", ownerId);
            plates.add(plate);
        } catch (Exception ignored) {
            // No plate means an invisible barrier, which is worse but not broken. The blocks are
            // still tracked and still reverted.
        }
    }

    private void spawnHitbox(Location centre) {
        try {
            Location at = centre.clone().add(0, 0, 0);
            if (at.getWorld() == null) return;
            hitbox = at.getWorld().spawn(at, Interaction.class, i -> {
                i.setPersistent(false);
                i.setInteractionWidth(3.0f);
                i.setInteractionHeight(2.0f);
                // Responsive so a player swinging at the wall gets the hit sound and the arm swing.
                i.setResponsive(true);
            });
            VfxSession.register(hitbox, "aegis", ownerId);
        } catch (Exception ignored) {
            hitbox = null;
        }
    }

    // ==============================================================================================
    //  Ticking
    // ==============================================================================================

    private void start(int durationTicks) {
        task = new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (finished || ticks++ >= durationTicks) {
                    stop();
                    return;
                }
                if (placed.isEmpty()) {
                    // Nothing was placeable, so there is no wall to keep. Ended rather than left
                    // running for ten seconds doing nothing.
                    stop();
                    return;
                }

                try {
                    chargeMelee();
                } catch (Exception ignored) {
                    // A missing hitbox only costs melee counting, not the wall.
                }

                try {
                    if (ticks % 6 == 0) {
                        // Cosmetic, and allowed to drop. The plates are the real tell.
                        Location first = placed.get(0).block().getLocation().add(0.5, 0.5, 0.5);
                        HexShapes.burst(first, HexPalette.AEGIS, 3, 0.5, 0.01, VfxLevel.AMBIENT);
                    }
                } catch (Exception ignored) {
                    // VFX never ends the wall.
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    /**
     * Charges the wall for any melee attack the hitbox has recorded since the last check.
     *
     * <p>Only the timestamp is compared, not the attacker: who swung does not change what it costs,
     * and an Interaction records one attack at a time regardless.
     */
    private void chargeMelee() {
        if (hitbox == null || !hitbox.isValid()) return;
        Interaction.PreviousInteraction attack = hitbox.getLastAttack();
        if (attack == null) return;
        long stamp = attack.getTimestamp();
        if (stamp == lastChargedAttack) return;
        lastChargedAttack = stamp;
        absorb(meleeCost);
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /**
     * Reverts everything, unconditionally and exactly once.
     *
     * <p>Each block is only put back if it is still a barrier. If something else has changed it in
     * the meantime, that change is left alone rather than stamped over.
     */
    void stop() {
        if (finished) return;
        finished = true;

        for (Placed p : placed) {
            try {
                if (p.block().getType() == Material.BARRIER) {
                    p.block().setType(p.was(), false);
                }
            } catch (Exception ignored) {
                // Unloaded chunk. Barriers are not persistent terrain features, and the next
                // attempt at the same spot will see a non-air block and skip it.
            }
        }
        placed.clear();

        for (BlockDisplay plate : plates) {
            try {
                VfxSession.unregister(plate);
                plate.remove();
            } catch (Exception ignored) {
                // Already gone.
            }
        }
        plates.clear();

        if (hitbox != null) {
            try {
                VfxSession.unregister(hitbox);
                hitbox.remove();
            } catch (Exception ignored) {
                // Already gone.
            }
            hitbox = null;
        }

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
