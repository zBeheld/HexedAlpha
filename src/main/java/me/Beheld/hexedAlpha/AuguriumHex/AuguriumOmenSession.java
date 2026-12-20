package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * One live prophecy: its mark and its clock.
 *
 * <p><b>A session with its own task, not an animator clip.</b> The mark is the counterplay. A clip
 * is dropped when the VFX budget is full, which would mean the marked player had no way to know
 * they were marked while the omen still resolved on them. The expiry is gameplay for the same
 * reason: an omen that quietly stopped ticking would never resolve.
 *
 * <p>The mark is a {@link TextDisplay} rather than a particle, because it has to be legible at a
 * glance from across a fight, be readable through terrain, and say <i>which</i> omen it is.
 *
 * <p><b>Targets any living entity, not only players.</b> Doom can be hung on a mob, so the session
 * tracks a {@link LivingEntity}; only the action-bar countdown and the title care whether it happens
 * to be a player.
 */
final class AuguriumOmenSession {

    private final JavaPlugin plugin;
    private final AuguriumOmen omen;
    private final UUID casterId;
    private final UUID targetId;
    private final long expiresAt;

    private TextDisplay display;
    private BukkitRunnable task;
    private boolean finished;
    /** True once the omen actually fired, which is what tells expiry whether to announce a lapse. */
    private boolean triggered;

    AuguriumOmenSession(JavaPlugin plugin, AuguriumOmen omen, Player caster, LivingEntity target,
                        int durationTicks) {
        this.plugin = plugin;
        this.omen = omen;
        this.casterId = caster.getUniqueId();
        this.targetId = target.getUniqueId();
        this.expiresAt = System.currentTimeMillis() + durationTicks * 50L;
        spawnMark(target);
        start();
    }

    AuguriumOmen omen() {
        return omen;
    }

    UUID casterId() {
        return casterId;
    }

    UUID targetId() {
        return targetId;
    }

    boolean isActive() {
        return !finished && System.currentTimeMillis() < expiresAt;
    }

    boolean hasTriggered() {
        return triggered;
    }

    long expiresAt() {
        return expiresAt;
    }

    long remainingMillis() {
        long left = expiresAt - System.currentTimeMillis();
        return left < 0 ? 0 : left;
    }

    /** @return whole seconds left, for the countdown both parties read. */
    int remainingSeconds() {
        return (int) ((remainingMillis() + 999) / 1000);
    }

    /** Marks the omen as consumed and tears it down. */
    void consume() {
        triggered = true;
        stop();
    }

    // ==============================================================================================
    //  The mark
    // ==============================================================================================

    private void spawnMark(LivingEntity target) {
        try {
            Location at = headOf(target);
            if (at.getWorld() == null) return;
            display = at.getWorld().spawn(at, TextDisplay.class, d -> {
                d.setPersistent(false);
                d.setBillboard(Display.Billboard.CENTER);
                // Through walls on purpose: a mark a wall can hide is not a mark.
                d.setSeeThrough(true);
                d.setDefaultBackground(false);
                d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(2);
                // A multiplier on the 64 block base, so the mark is readable from across a fight.
                d.setViewRange(1.5f);
                d.setTransformation(new Transformation(
                        new Vector3f(), new Quaternionf(), new Vector3f(1.4f, 1.4f, 1.4f),
                        new Quaternionf()));
            });
            display.text(Component.text(omen.glyph(), omen.colour())
                    .decoration(TextDecoration.BOLD, true));
            VfxSession.register(display, "augurium", casterId);
        } catch (Exception ignored) {
            // No mark is a worse omen, not a broken one. The prophecy still resolves.
            display = null;
        }
    }

    private static Location headOf(LivingEntity target) {
        return target.getEyeLocation().add(0, 0.7, 0);
    }

    private void start() {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                if (finished) {
                    stop();
                    return;
                }
                if (!isActive()) {
                    // Expiry is handled by the listener, which owns the announcements. This task
                    // only stops tracking.
                    stop();
                    return;
                }
                org.bukkit.entity.Entity entity = Bukkit.getEntity(targetId);
                if (!(entity instanceof LivingEntity target) || target.isDead()) {
                    return;   // gone for now: keep the omen, leave the mark where it was
                }
                if (display == null || !display.isValid()) return;
                try {
                    if (display.getWorld() != target.getWorld()) {
                        // Displays cannot cross worlds. Respawn rather than drag.
                        clearDisplay();
                        spawnMark(target);
                        return;
                    }
                    display.teleport(headOf(target));
                } catch (Exception ignored) {
                    // A failed move costs one frame of the mark.
                }
            }
        };
        task.runTaskTimer(plugin, 0L, 1L);
    }

    void stop() {
        if (finished) return;
        finished = true;
        clearDisplay();
        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
                // Never scheduled, or already cancelled.
            }
            task = null;
        }
    }

    private void clearDisplay() {
        if (display == null) return;
        try {
            VfxSession.unregister(display);
            display.remove();
        } catch (Exception ignored) {
            // Already gone.
        }
        display = null;
    }
}
