package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.UUID;

/**
 * A stare that holds two people still.
 *
 * <p><b>Both ends pay.</b> The old version pinned whatever the holder looked at and left the holder
 * free, which made it a pure lockdown on a 90 second cooldown. Freezing the holder too turns it into
 * a trade, and the <b>half damage on both of you</b> is what stops that trade being an execution for
 * whoever else is standing nearby.
 *
 * <p><b>The victim is told, three ways.</b> A title, an action-bar countdown (composed by the single
 * action-bar writer, never sent from here) and orange eyes over their head that everyone can see. A
 * silent "you cannot move" is indistinguishable from lag, and the counterplay belongs to the people
 * around them as much as to the victim.
 *
 * <p><b>Two cones, not one.</b> Starting needs the tight {@code cone-degrees}; keeping it allows the
 * wider {@code break-cone-degrees}. With a single cone the mouse jitter of standing still would
 * break the holder's own ability.
 */
final class PallorStareSession {

    private static final TextColor EYE_COLOR = TextColor.color(0xFF, 0xB1, 0x55);
    private static final Color EYE_PARTICLE = Color.fromRGB(255, 177, 85);

    private final JavaPlugin plugin;
    private final Player holder;
    private final UUID holderId;
    private final LivingEntity target;
    private final UUID targetId;
    private final Location holderAnchor;
    private final Location targetAnchor;
    private final double range;
    private final double breakCone;
    private final Runnable onEnd;

    private int ticksRemaining;
    private BukkitRunnable task;
    private boolean finished;

    PallorStareSession(JavaPlugin plugin, Player holder, LivingEntity target, int maxTicks,
                       double range, double breakCone, boolean alertTitle, Runnable onEnd) {
        this.plugin = plugin;
        this.holder = holder;
        this.holderId = holder.getUniqueId();
        this.target = target;
        this.targetId = target.getUniqueId();
        this.ticksRemaining = Math.max(1, maxTicks);
        this.range = range;
        this.breakCone = breakCone;
        this.onEnd = onEnd;
        this.holderAnchor = holder.getLocation().clone();
        this.targetAnchor = target.getLocation().clone();

        PallorRestraint.lockJump(holder);
        PallorRestraint.lockJump(target);
        if (alertTitle) announce();
        start();
    }

    boolean isActive() {
        return !finished;
    }

    UUID holderId() {
        return holderId;
    }

    UUID targetId() {
        return targetId;
    }

    int ticksRemaining() {
        return ticksRemaining;
    }

    /** @return whether this stare is what is holding {@code id} still, either end of it. */
    boolean holds(UUID id) {
        return !finished && (holderId.equals(id) || targetId.equals(id));
    }

    private void start() {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    tick();
                } catch (Exception e) {
                    stop();
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    private void tick() {
        if (finished || !holder.isOnline() || holder.isDead()
                || !target.isValid() || target.isDead()) {
            stop();
            return;
        }
        if (holder.getWorld() == null || target.getWorld() == null
                || !holder.getWorld().equals(target.getWorld())) {
            stop();
            return;
        }
        // Looking away frees them, which is the holder's only lever over their own half of the
        // freeze. Line of sight is part of the test, so stepping behind a wall works too.
        if (!LookUtil.isLookingAt(holder, target, range, breakCone) || ticksRemaining <= 0) {
            stop();
            return;
        }
        ticksRemaining--;

        PallorRestraint.pin(holder, holderAnchor);
        PallorRestraint.pin(target, targetAnchor);

        if (ticksRemaining % 2 == 0) eyes();
    }

    private void announce() {
        if (!(target instanceof Player victim)) return;
        try {
            victim.showTitle(Title.title(
                    Component.text("STARED DOWN", EYE_COLOR),
                    Component.text("You cannot move while it watches you", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2),
                            Duration.ofMillis(400))));
            AbilitySounds.note(victim, Sound.ENTITY_CREAKING_ACTIVATE, 1.0f, 0.5f);
        } catch (Exception ignored) {
            // Feedback only.
        }
    }

    /**
     * Two glowing eyes over the victim, and a thin line from the holder's own.
     *
     * <p>World particles rather than anything sent to one player, so a third party can see who is
     * doing this to whom and go and do something about it.
     */
    private void eyes() {
        try {
            Location head = target.getEyeLocation().add(0, 0.55, 0);
            if (head.getWorld() == null) return;

            Vector facing = target.getLocation().getDirection();
            Location front = head.clone().add(flat(facing).multiply(0.18));
            Particle.DustOptions dust = new Particle.DustOptions(EYE_PARTICLE, 0.55f);

            for (double side : new double[]{-0.13, 0.13}) {
                Location eye = front.clone().add(sideways(facing, side));
                head.getWorld().spawnParticle(Particle.DUST, eye, 1, 0.0, 0.0, 0.0, 0.0, dust);
            }
            HexShapes.line(holder.getEyeLocation(), target.getEyeLocation(), 6,
                    HexPalette.PALLOR, 0.5f);
        } catch (Exception ignored) {
            // Cosmetic only.
        }
    }

    /** @return {@code direction} flattened to the horizontal, never zero length. */
    private static Vector flat(Vector direction) {
        Vector out = direction.clone().setY(0);
        if (out.lengthSquared() < 1.0E-6) return new Vector(0, 0, 1);
        return out.normalize();
    }

    /** @return a small offset perpendicular to {@code direction}, for the two eyes. */
    private static Vector sideways(Vector direction, double amount) {
        Vector level = flat(direction);
        return new Vector(-level.getZ(), 0, level.getX()).multiply(amount);
    }

    /** Frees both ends. Idempotent, and the only exit. */
    void stop() {
        if (finished) return;
        finished = true;

        PallorRestraint.releaseJump(holder);
        PallorRestraint.releaseJump(target);

        try {
            HexShapes.burst(target.getEyeLocation(), HexPalette.PALLOR, 8, 0.3, 0.05,
                    VfxLevel.CAST);
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_CREAKING_DEACTIVATE, 0.7f, 1.2f);
        } catch (Exception ignored) {
            // Cosmetic only.
        }

        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
            }
            task = null;
        }
        if (onEnd != null) {
            try {
                onEnd.run();
            } catch (Exception ignored) {
            }
        }
    }
}
