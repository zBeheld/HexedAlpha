package me.Beheld.hexedAlpha.VoraxHex;

import me.Beheld.hexedAlpha.core.Combat;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The dripstone bleed: stone growing inside someone, a heart at a time.
 *
 * <p><b>A session, not vanilla Poison.</b> Poison cannot kill, is cured by milk in one gulp, is
 * reduced by nothing and shows a familiar icon; this has to be able to finish someone, has to be
 * armour-ignoring, and has to be its own thing. It is also <b>not</b> a VFX clip, for the usual
 * reason: a clip is dropped the instant the budget fills, and a ten-heart bleed that silently
 * stopped would be the ability's whole payload gone with no error.
 *
 * <p><b>It refreshes rather than stacks.</b> Two casters, or one caster twice, would otherwise stack
 * to two or three hearts a tick on a 48 charge cost, which at the shipped numbers is a full health
 * bar in under ten seconds. The timer is reset and the newer caster takes credit.
 *
 * <p><b>At the shipped numbers this is ten hearts over 25 seconds</b>, which is a whole health bar,
 * so the interval and the per-tick amount are both config and the comment there says so.
 */
final class VoraxDripstoneSession {

    /** Victim -> their live bleed, so a second application refreshes instead of stacking. */
    private static final Map<UUID, VoraxDripstoneSession> LIVE = new HashMap<>();

    private final JavaPlugin plugin;
    private final LivingEntity victim;
    private final UUID victimId;
    private Player caster;
    private final double tickDamage;
    private final int interval;

    private int ticksLeft;
    private BukkitRunnable task;
    private boolean finished;

    private VoraxDripstoneSession(JavaPlugin plugin, Player caster, LivingEntity victim,
                                  int totalTicks, double tickDamage, int interval) {
        this.plugin = plugin;
        this.caster = caster;
        this.victim = victim;
        this.victimId = victim.getUniqueId();
        this.ticksLeft = Math.max(1, totalTicks);
        this.tickDamage = tickDamage;
        this.interval = Math.max(1, interval);
        start();
    }

    /**
     * Applies or refreshes the bleed on one victim.
     *
     * <p>Static rather than a constructor call, because "does this victim already have one" is the
     * first question and the answer changes which object the caller gets.
     */
    static void apply(JavaPlugin plugin, Player caster, LivingEntity victim, int totalTicks,
                      double tickDamage, int interval) {
        if (victim == null || caster == null) return;
        VoraxDripstoneSession existing = LIVE.get(victim.getUniqueId());
        if (existing != null && !existing.finished) {
            existing.refresh(caster, totalTicks);
            return;
        }
        LIVE.put(victim.getUniqueId(),
                new VoraxDripstoneSession(plugin, caster, victim, totalTicks, tickDamage, interval));
    }

    /** @return whether this entity is currently bleeding stone. */
    static boolean isBleeding(UUID id) {
        VoraxDripstoneSession session = LIVE.get(id);
        return session != null && !session.finished;
    }

    /** Milk, or anything else that should end it. */
    static void cure(UUID id) {
        VoraxDripstoneSession session = LIVE.get(id);
        if (session != null) session.stop();
    }

    /** Ends every bleed on the server, for disable and reload. */
    static void cureAll() {
        for (VoraxDripstoneSession session : new java.util.ArrayList<>(LIVE.values())) {
            session.stop();
        }
        LIVE.clear();
    }

    private void refresh(Player newCaster, int totalTicks) {
        this.caster = newCaster;
        this.ticksLeft = Math.max(this.ticksLeft, Math.max(1, totalTicks));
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
        task.runTaskTimer(plugin, interval, interval);
    }

    private void tick() {
        if (finished) {
            stop();
            return;
        }
        if (!victim.isValid() || victim.isDead() || caster == null || !caster.isOnline()) {
            stop();
            return;
        }
        ticksLeft -= interval;

        // Armour-ignoring, through the plugin's single such path, so the kill credits the caster.
        Combat.trueDamage(victim, tickDamage, caster);

        try {
            Location at = victim.getLocation().add(0, victim.getHeight() * 0.5, 0);
            if (at.getWorld() != null) {
                at.getWorld().spawnParticle(Particle.BLOCK, at, 8, 0.25, 0.35, 0.25, 0.0,
                        org.bukkit.Material.DRIPSTONE_BLOCK.createBlockData());
                at.getWorld().playSound(at, Sound.BLOCK_POINTED_DRIPSTONE_LAND, 0.6f, 0.7f);
            }
        } catch (Exception ignored) {
            // Cosmetic only.
        }

        if (ticksLeft <= 0) stop();
    }

    /** Ends this bleed. Idempotent, and the only exit. */
    void stop() {
        if (finished) {
            LIVE.remove(victimId, this);
            return;
        }
        finished = true;
        LIVE.remove(victimId, this);
        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
            }
            task = null;
        }
    }
}
