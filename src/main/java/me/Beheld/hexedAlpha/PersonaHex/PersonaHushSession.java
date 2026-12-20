package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import org.bukkit.Location;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.UUID;

/**
 * Hush: a sphere of quiet that stops hex abilities being cast inside it.
 *
 * <p><b>A session, not an animator clip.</b> The zone is gameplay, and a clip is dropped the moment
 * the VFX budget is full, which would mean Hush spent its sixty-second cooldown and silenced
 * nobody. The ring it draws each tick is cosmetic and is allowed to be dropped; the zone itself is
 * this object's own existence, which nothing can budget away.
 *
 * <p>Pinned to a fixed location rather than following the caster. It is an area denial, so the
 * caster has to choose where to put it and then hold that ground.
 */
final class PersonaHushSession {

    private final UUID owner;
    private final Location centre;
    private final double radius;
    private final double radiusSq;
    private final long expiresAt;

    private BukkitRunnable task;
    private boolean finished;

    PersonaHushSession(JavaPlugin plugin, UUID owner, Location centre, double radius,
                       int durationTicks) {
        this.owner = owner;
        this.centre = centre.clone();
        this.radius = radius;
        this.radiusSq = radius * radius;
        this.expiresAt = System.currentTimeMillis() + durationTicks * 50L;
        start(plugin, durationTicks);
    }

    private void start(JavaPlugin plugin, int durationTicks) {
        task = new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (finished || ticks++ >= durationTicks) {
                    stop();
                    return;
                }
                try {
                    // Cosmetic only. Readability matters here more than on most effects, because
                    // an invisible silence zone is indistinguishable from a bug to whoever walks in.
                    if (ticks % 4 == 0) {
                        HexShapes.ring(centre, radius, 18, HexPalette.PERSONA, 0.9f, VfxLevel.CAST);
                    }
                } catch (Exception ignored) {
                    // VFX never ends the zone.
                }
            }
        };
        task.runTaskTimer(plugin, 0L, 1L);
    }

    UUID owner() {
        return owner;
    }

    boolean isActive() {
        return !finished && System.currentTimeMillis() < expiresAt;
    }

    /** @return whether {@code where} is inside the zone right now. Different worlds are never in. */
    boolean contains(Location where) {
        if (!isActive() || where == null) return false;
        if (where.getWorld() == null || centre.getWorld() == null) return false;
        if (!where.getWorld().equals(centre.getWorld())) return false;
        return where.distanceSquared(centre) <= radiusSq;
    }

    void stop() {
        if (finished) return;
        finished = true;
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
