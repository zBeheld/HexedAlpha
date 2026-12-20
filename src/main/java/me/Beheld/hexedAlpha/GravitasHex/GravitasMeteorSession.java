package me.Beheld.hexedAlpha.GravitasHex;

import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One live Meteor: up, a moment held, then down onto where the caster is looking.
 *
 * <p><b>It works from the ground, which is the whole point of the rework.</b> Anchor needed three
 * blocks of air underneath before it would fire, so the ability that was supposed to open a fight
 * could only be used after already winning the high ground. Meteor supplies its own height.
 *
 * <p>Three problems this class inherits solutions to from the Anchor it replaces, because they are
 * properties of Minecraft rather than of either ability:
 *
 * <ul>
 *   <li><b>One impulse is not enough.</b> A single {@code setVelocity} is eaten by drag within a few
 *       ticks. Every phase drives its velocity <i>every tick</i>.</li>
 *   <li><b>{@code isOnGround()} alone misses most landings.</b> Water, lava, cobweb, powder snow,
 *       scaffolding and ladders never set it, so a slam into any of them would hang until the
 *       timeout with the cooldown already spent. {@link #hasLanded} treats all of them as an impact
 *       and keeps a stalled-descent fallback for whatever is left.</li>
 *   <li><b>Blocks fallen must be measured from the highest point actually reached</b>, not from the
 *       cast, or a Meteor cast while already rising under-credits its own launch.</li>
 * </ul>
 *
 * <p><b>The hang is an attribute, not a velocity fight.</b> Holding a player still by writing zero
 * velocity every tick works against the client's own prediction and reads as a stutter. A namespaced
 * {@link Attribute#GRAVITY} modifier switches the fall off outright, and it is removed on every exit
 * path there is: impact, timeout, death, quit, world change, reload and disable. A modifier that
 * outlives its session is written into player data and survives a restart, which is why this class
 * has exactly one place that ends it.
 */
public final class GravitasMeteorSession {

    /** The three parts of a Meteor, in order. */
    private enum Phase { RISE, HANG, SLAM }

    /** Ticks of near-zero vertical speed that count as a stalled descent. */
    private static final int STALL_TICKS = 2;
    private static final double STALL_VELOCITY = -0.05;
    /** Grace before the stall test arms, so the opening ticks of acceleration do not trip it. */
    private static final int STALL_GRACE_TICKS = 3;
    /** How close to the target height counts as having arrived. */
    private static final double RISE_EPSILON = 0.4;

    private final Plugin plugin;
    private final Player caster;
    private final UUID casterId;
    private final NamespacedKey gravityKey;

    private final double launchHeight;
    private final int hangTicks;
    /** The impact radius, passed in only so the telegraph ring is drawn at the real size. */
    private final double telegraphRadius;
    private final double slamVelocity;
    private final int timeoutTicks;

    /** Asked for the aim point at the END of the hang, so the caster can pick a target while held. */
    private final Supplier<Location> aim;
    private final Consumer<Impact> onImpact;
    private final Runnable onTimeout;
    private final Runnable onEnd;

    private BukkitTask task;
    private Phase phase = Phase.RISE;
    private double startY;
    private double highestY;
    private Location slamTarget;
    private int ticks;
    private int phaseTicks;
    private int stalledFor;
    private boolean finished;
    private boolean gravityHeld;

    /** Where a Meteor came down, and how far it fell to get there. */
    public record Impact(Location at, double blocksFallen) {
    }

    GravitasMeteorSession(Plugin plugin, Player caster, NamespacedKey gravityKey,
                          double launchHeight, int hangTicks, double slamVelocity, int timeoutTicks,
                          double telegraphRadius, Supplier<Location> aim,
                          Consumer<Impact> onImpact, Runnable onTimeout, Runnable onEnd) {
        this.plugin = plugin;
        this.caster = caster;
        this.casterId = caster.getUniqueId();
        this.gravityKey = gravityKey;
        this.launchHeight = Math.max(1.0, launchHeight);
        this.hangTicks = Math.max(0, hangTicks);
        this.telegraphRadius = Math.max(1.0, telegraphRadius);
        this.slamVelocity = slamVelocity;
        this.timeoutTicks = Math.max(1, timeoutTicks);
        this.aim = aim;
        this.onImpact = onImpact;
        this.onTimeout = onTimeout;
        this.onEnd = onEnd;

        this.startY = caster.getLocation().getY();
        this.highestY = this.startY;
        GravitasVfx.meteorCast(caster);
        GravitasVfx.meteorRise(caster.getLocation(), casterId);
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public UUID casterId() {
        return casterId;
    }

    public boolean isFinished() {
        return finished;
    }

    // ==============================================================================================
    //  The three phases
    // ==============================================================================================

    private void tick() {
        if (finished) return;
        if (!caster.isOnline() || caster.isDead()) {
            end();
            return;
        }

        ticks++;
        phaseTicks++;
        Location at = caster.getLocation();
        if (at.getY() > highestY) highestY = at.getY();

        if (ticks >= timeoutTicks) {
            end();
            if (onTimeout != null) onTimeout.run();
            return;
        }

        switch (phase) {
            case RISE -> rise(at);
            case HANG -> hang();
            case SLAM -> slam(at);
        }
    }

    /** Driven upward every tick until the launch height is reached. */
    private void rise(Location at) {
        double climbed = at.getY() - startY;
        if (climbed >= launchHeight - RISE_EPSILON) {
            enterHang();
            return;
        }
        // Enough to keep climbing against gravity, eased off near the top so the apex is not a
        // hard stop. Horizontal motion is left alone: a running start should carry.
        double remaining = launchHeight - climbed;
        double speed = Math.min(0.9, 0.35 + remaining * 0.1);
        Vector v = caster.getVelocity();
        caster.setVelocity(new Vector(v.getX() * 0.6, speed, v.getZ() * 0.6));
        trail(at, 2);

        // A rise that is going nowhere (a low ceiling) should not burn the whole timeout.
        if (phaseTicks > 30) enterHang();
    }

    private void enterHang() {
        phase = Phase.HANG;
        phaseTicks = 0;
        holdGravity();
        try {
            caster.setVelocity(new Vector(0, 0, 0));
        } catch (Exception ignored) {
        }
    }

    /**
     * @return where the slam is currently headed, for the telegraph
     *
     * <p>Resolved every tick of the hang rather than once, because the caster is still aiming: a
     * ring drawn where they were looking when the hang began would be a lie, and a telegraph that
     * lies is worse than no telegraph.
     */
    private Location currentAim() {
        if (aim == null) return null;
        try {
            return aim.get();
        } catch (Exception e) {
            return null;
        }
    }

    /** Held still, gravity off, until the hang runs out. The aim is taken at the end. */
    private void hang() {
        if (phaseTicks >= hangTicks) {
            enterSlam();
            return;
        }
        try {
            // Gravity is off, so this is only to cancel whatever momentum carried in.
            caster.setVelocity(new Vector(0, 0, 0));
        } catch (Exception ignored) {
        }
        trail(caster.getLocation(), 4);

        // The warning. Everyone can see it, and it tightens as the hang runs out.
        Location aimed = currentAim();
        if (aimed != null) {
            double progress = hangTicks <= 0 ? 1.0 : phaseTicks / (double) hangTicks;
            GravitasVfx.meteorTelegraph(aimed, phaseTicks, progress, telegraphRadius);
        }
    }

    private void enterSlam() {
        phase = Phase.SLAM;
        phaseTicks = 0;
        releaseGravity();
        slamTarget = null;
        try {
            if (aim != null) slamTarget = aim.get();
        } catch (Exception e) {
            plugin.getLogger().warning("Gravitas meteor: could not resolve the aim point ("
                    + e.getMessage() + "); falling straight down instead.");
        }
    }

    /**
     * Driven down, and toward the aim point if there is one.
     *
     * <p>The vertical component takes the <b>minimum</b> of the current and the slam speed, so a
     * caster already falling faster is never slowed down by their own ability.
     */
    private void slam(Location at) {
        GravitasVfx.meteorFall(caster, casterId);
        Vector v = caster.getVelocity();
        double vx = 0;
        double vz = 0;
        if (slamTarget != null && slamTarget.getWorld() != null
                && slamTarget.getWorld().equals(at.getWorld())) {
            Vector toward = slamTarget.toVector().subtract(at.toVector());
            toward.setY(0);
            double distance = toward.length();
            if (distance > 0.6) {
                // Spread the remaining horizontal distance over the expected descent so it arrives
                // roughly above the target rather than overshooting it.
                Vector step = toward.normalize().multiply(Math.min(1.1, distance * 0.25));
                vx = step.getX();
                vz = step.getZ();
            }
        }
        caster.setVelocity(new Vector(vx, Math.min(v.getY(), slamVelocity), vz));
        trail(at, 3);

        if (hasLanded(at, v)) {
            double fallen = Math.max(0.0, highestY - at.getY());
            Impact impact = new Impact(at.clone(), fallen);
            end();
            if (onImpact != null) onImpact.accept(impact);
        }
    }

    /**
     * @return whether the slam has ended
     *
     * <p>Five tests, because {@code isOnGround()} covers only one of the ways a fall can stop. The
     * last is a catch-all: a descent that has stalled for a couple of ticks after the grace period
     * was stopped by something, even if none of the specific cases matched.
     */
    private boolean hasLanded(Location at, Vector velocity) {
        if (caster.isOnGround()) return true;
        if (caster.isInWater() || caster.isInLava()) return true;

        Block feet = at.getBlock();
        Material type = feet.getType();
        if (type == Material.COBWEB || type == Material.POWDER_SNOW
                || type == Material.SCAFFOLDING) {
            return true;
        }
        if (Tag.CLIMBABLE.isTagged(type)) return true;

        if (phaseTicks > STALL_GRACE_TICKS && velocity.getY() >= STALL_VELOCITY) {
            if (++stalledFor >= STALL_TICKS) return true;
        } else {
            stalledFor = 0;
        }
        return false;
    }

    private void trail(Location at, int count) {
        try {
            HexShapes.burst(at.clone().add(0, 0.8, 0), HexPalette.GRAVITAS, count, 0.25, 0.02,
                    VfxLevel.CAST);
        } catch (Exception ignored) {
            // A dropped visual must never affect the flight.
        }
    }

    // ==============================================================================================
    //  The gravity hold
    // ==============================================================================================

    private void holdGravity() {
        if (gravityHeld) return;
        gravityHeld = true;
        try {
            AttributeInstance gravity = caster.getAttribute(Attribute.GRAVITY);
            if (gravity != null) {
                releaseModifier(gravity);
                gravity.addModifier(new AttributeModifier(gravityKey, -1.0,
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1));
                return;
            }
        } catch (Throwable ignored) {
            // Fall through to the flag.
        }
        // No GRAVITY attribute on this server: the boolean is coarser, but it holds.
        try {
            caster.setGravity(false);
        } catch (Throwable ignored) {
        }
    }

    /** Idempotent, and called from {@link #end()} as well as on entering the slam. */
    private void releaseGravity() {
        if (!gravityHeld) return;
        gravityHeld = false;
        try {
            AttributeInstance gravity = caster.getAttribute(Attribute.GRAVITY);
            if (gravity != null) releaseModifier(gravity);
        } catch (Throwable ignored) {
        }
        try {
            caster.setGravity(true);
        } catch (Throwable ignored) {
        }
    }

    private void releaseModifier(AttributeInstance gravity) {
        for (AttributeModifier modifier : gravity.getModifiers()) {
            if (gravityKey.equals(modifier.getKey())) gravity.removeModifier(modifier);
        }
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Ends the session. Idempotent, and the only place the task is cancelled. */
    public void end() {
        if (finished) return;
        finished = true;
        // Before anything else: a held gravity modifier that escapes is written into player data and
        // survives a restart.
        releaseGravity();
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (onEnd != null) onEnd.run();
    }
}
