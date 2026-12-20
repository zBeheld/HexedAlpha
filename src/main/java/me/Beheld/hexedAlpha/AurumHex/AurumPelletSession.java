package me.Beheld.hexedAlpha.AurumHex;

import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

/**
 * One volley of Fistful of Gold: every pellet in flight, and where the refund lands.
 *
 * <p><b>A session, not animator clips.</b> Pellet movement and hit detection are gameplay, and a
 * {@code VfxAnimator} clip is dropped without running once the clip budget is full. A volley that
 * silently failed to hit anything while still spending the coins would be the worst kind of bug,
 * since the player has no way to tell it happened.
 *
 * <p>Each pellet is a gold nugget {@link ItemDisplay} stepped forward once per tick, with a ray check
 * for terrain and a short sphere check for enemies. Per-target hit caps are enforced across the whole
 * volley rather than per pellet, which is what keeps a point-blank shot from deleting someone.
 */
public final class AurumPelletSession {

    /** How far a pellet travels per tick. */
    private static final double SPEED_SCALE = 1.0;
    /** Hit radius around a pellet's current point. */
    private static final double HIT_RADIUS = 0.8;

    private final Player shooter;
    private final double damage;
    private final double maxRange;
    private final int maxPerTarget;
    private final BiPredicate<Player, Entity> isEnemy;
    /** Called with the end point of each pellet and whether it hit, so refunds can be dropped. */
    private final BiConsumer<Location, Boolean> onPelletEnd;
    private final Runnable onEnd;

    private final List<Pellet> pellets = new ArrayList<>();
    /** Per-target hit counts for this volley, so the cap is per cast and not per pellet. */
    private final Map<UUID, Integer> hitsPerTarget = new HashMap<>();

    private BukkitTask task;
    private boolean finished;

    private static final class Pellet {
        final Location at;
        final Vector step;
        final ItemDisplay display;
        double travelled;
        boolean done;

        Pellet(Location at, Vector step, ItemDisplay display) {
            this.at = at;
            this.step = step;
            this.display = display;
        }
    }

    AurumPelletSession(Plugin plugin, Player shooter, List<Vector> directions, double speed,
                       double damage, double maxRange, int maxPerTarget,
                       BiPredicate<Player, Entity> isEnemy,
                       BiConsumer<Location, Boolean> onPelletEnd, Runnable onEnd) {
        this.shooter = shooter;
        this.damage = damage;
        this.maxRange = maxRange;
        this.maxPerTarget = maxPerTarget;
        this.isEnemy = isEnemy;
        this.onPelletEnd = onPelletEnd;
        this.onEnd = onEnd;

        Location eye = shooter.getEyeLocation();
        for (Vector dir : directions) {
            Vector step = dir.clone().normalize().multiply(speed * SPEED_SCALE);
            ItemDisplay display = VfxModels.spinningItem(eye, Material.GOLD_NUGGET, 0.35, 30,
                    90, "aurum", shooter.getUniqueId(), VfxLevel.CAST);
            pellets.add(new Pellet(eye.clone(), step, display));
        }

        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        if (finished) return;
        if (!shooter.isOnline()) {
            end();
            return;
        }

        boolean anyAlive = false;
        for (Pellet pellet : pellets) {
            if (pellet.done) continue;
            anyAlive = true;
            advance(pellet);
        }
        if (!anyAlive) end();
    }

    private void advance(Pellet pellet) {
        pellet.at.add(pellet.step);
        pellet.travelled += pellet.step.length();

        if (pellet.at.getWorld() == null || pellet.travelled >= maxRange) {
            retire(pellet, false);
            return;
        }
        if (pellet.display != null && pellet.display.isValid()) {
            pellet.display.teleport(pellet.at);
        }
        if (pellet.at.getBlock().getType().isSolid()) {
            retire(pellet, false);
            return;
        }

        for (Entity entity : pellet.at.getWorld()
                .getNearbyEntities(pellet.at, HIT_RADIUS, HIT_RADIUS, HIT_RADIUS)) {
            if (entity.equals(shooter)) continue;
            if (!(entity instanceof LivingEntity living)) continue;
            if (isEnemy != null && !isEnemy.test(shooter, entity)) continue;

            // The cap is counted across the volley, so a point-blank shot cannot land all of it.
            UUID id = living.getUniqueId();
            int already = hitsPerTarget.getOrDefault(id, 0);
            if (maxPerTarget > 0 && already >= maxPerTarget) {
                // Already saturated: the pellet is spent on them rather than passing through.
                retire(pellet, true);
                return;
            }
            hitsPerTarget.put(id, already + 1);

            living.setNoDamageTicks(0);   // many small hits, so i-frames would eat most of them
            living.damage(damage, shooter);
            retire(pellet, true);
            return;
        }

        safeVfx(() -> HexShapes.burst(pellet.at, HexPalette.AURUM, 1, 0.04, 0.0, VfxLevel.CAST));
    }

    /** Ends one pellet, removing its display and reporting where it stopped. */
    private void retire(Pellet pellet, boolean hit) {
        pellet.done = true;
        Location where = pellet.at.clone();
        VfxModels.remove(pellet.display);

        safeVfx(() -> HexShapes.burst(where, HexPalette.AURUM, 5, 0.12, 0.03, VfxLevel.CAST));
        if (onPelletEnd != null) {
            try {
                onPelletEnd.accept(where, hit);
            } catch (Exception ignored) {
                // A refund failure must not stop the rest of the volley.
            }
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception ignored) {
        }
    }

    /** Ends the volley and clears every remaining pellet. Idempotent. */
    public void end() {
        if (finished) return;
        finished = true;
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Pellet pellet : pellets) {
            if (!pellet.done) VfxModels.remove(pellet.display);
        }
        pellets.clear();
        if (onEnd != null) onEnd.run();
    }

    public boolean isFinished() {
        return finished;
    }
}
