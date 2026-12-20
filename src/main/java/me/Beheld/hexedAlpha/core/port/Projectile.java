package me.Beheld.hexedAlpha.core.port;

import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * An invisible projectile: a point that travels forward from an origin and runs an {@code onImpact}
 * callback when it hits a living entity, strikes a block, or reaches its max range. This is purely the
 * detector; the callback is where the ability does its AoE at the impact point and draws whatever
 * particles sell the hit.
 *
 * <p>The travel flags are {@code speedPerSec} (blocks/sec), {@code hitRadius}, {@code maxRange},
 * {@code stopOnEntity} and {@code stopOnBlock}. With {@code stopOnEntity=false} the projectile passes
 * through and fires the callback once per newly-touched entity (the callback's own hit-immunity
 * dedupes damage). {@code fireOnExpiry} fires the callback at the end point as well.
 */
public final class Projectile {

    private Projectile() {
    }

    /**
     * Launches a projectile. Runs on the Bukkit scheduler (main thread), so {@code onImpact} is safe to
     * damage/spawn from.
     *
     * @param origin        start location
     * @param direction     travel direction (need not be normalized)
     * @param speedPerSec   blocks per second
     * @param hitRadius     living entities within this of the projectile count as hits
     * @param maxRange      blocks travelled before expiry
     * @param stopOnEntity  terminate on the first entity hit
     * @param stopOnBlock   terminate when entering a solid block
     * @param fireOnExpiry  fire {@code onImpact} at the end point when max range/ block is reached
     * @param onImpact      called with (impactLocation, hitEntityOrNull) on each hit/expiry
     */
    public static void launch(Plugin plugin, Player caster, Location origin, Vector direction,
                              double speedPerSec, double hitRadius, double maxRange,
                              boolean stopOnEntity, boolean stopOnBlock, boolean fireOnExpiry,
                              BiConsumer<Location, LivingEntity> onImpact) {
        if (origin == null || origin.getWorld() == null) return;
        Vector step = direction.clone();
        if (step.lengthSquared() < 1.0E-6) return;
        final double perTick = speedPerSec / 20.0;
        step.normalize().multiply(perTick);

        new BukkitRunnable() {
            final Location loc = origin.clone();
            final Set<UUID> alreadyHit = new HashSet<>();
            double travelled = 0;

            @Override
            public void run() {
                if (travelled >= maxRange) {
                    if (fireOnExpiry) safeImpact(loc.clone(), null);
                    end();
                    return;
                }
                loc.add(step);
                travelled += perTick;

                // Block collision.
                if (stopOnBlock && loc.getBlock().getType().isSolid()) {
                    if (fireOnExpiry) safeImpact(loc.clone(), null);
                    end();
                    return;
                }

                // Entity hits (skip caster, armor stands, and our own VFX display entities).
                for (Entity e : loc.getWorld().getNearbyEntities(loc, hitRadius, hitRadius, hitRadius)) {
                    if (!(e instanceof LivingEntity le)) continue;
                    if (e instanceof ArmorStand) continue;
                    if (VfxSession.isTracked(e.getUniqueId())) continue;
                    if (caster != null && e.getUniqueId().equals(caster.getUniqueId())) continue;
                    if (le.isDead() || !le.isValid()) continue;
                    if (!alreadyHit.add(e.getUniqueId())) continue; // one impact per entity per projectile
                    safeImpact(le.getLocation().clone(), le);
                    if (stopOnEntity) {
                        end();
                        return;
                    }
                }
            }

            private void safeImpact(Location at, LivingEntity hit) {
                try {
                    onImpact.accept(at, hit);
                } catch (Throwable t) {
                    plugin.getLogger().warning("Projectile impact failed (ignored): " + t);
                }
            }

            private void end() {
                cancel();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
