package me.Beheld.hexedAlpha.core;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Who is looking at whom, and what is under a player's crosshair.
 *
 * <p>Shared by the hexes whose rules turn on sight: Lux aims Judgement down the crosshair, and Pallor's
 * whole identity is whether anyone is watching.
 *
 * <p>Every method here needs <b>both</b> a cone test and a line-of-sight test. A dot product alone says
 * a target is in front of the viewer, not that they can see it, so without the second check a player is
 * "watched" through a mountain.
 */
public final class LookUtil {

    private LookUtil() {
    }

    /**
     * @param coneDegrees the <b>half</b>-angle of the viewing cone, in degrees: 35 means a 70-degree
     *                    spread centred on the crosshair
     * @return whether {@code viewer} can see {@code target} and has it inside that cone
     */
    public static boolean isLookingAt(Player viewer, Entity target, double maxRange, double coneDegrees) {
        if (viewer == null || target == null) return false;
        if (viewer.equals(target)) return false;
        if (target.getWorld() == null || !target.getWorld().equals(viewer.getWorld())) return false;

        Location eye = viewer.getEyeLocation();
        Vector toTarget = targetPoint(target).toVector().subtract(eye.toVector());
        double distance = toTarget.length();
        if (distance > maxRange || distance < 1.0E-4) return false;

        Vector facing = eye.getDirection();
        if (facing.lengthSquared() < 1.0E-6) return false;

        // cos of the angle between where they are looking and where the target is.
        double cos = facing.normalize().dot(toTarget.normalize());
        if (cos < Math.cos(Math.toRadians(coneDegrees))) return false;

        // The cone says "in front of". Only this says "can actually see".
        return viewer.hasLineOfSight(target);
    }

    /**
     * @return every player currently looking at {@code target}, after {@code filter}
     *
     * <p>Iterates the target's world rather than all players, and range-culls before the trigonometry,
     * so the cost scales with who is nearby rather than with the server population.
     */
    public static List<Player> lookedAtBy(Player target, double range, double coneDegrees,
                                          Predicate<Player> filter) {
        List<Player> watchers = new ArrayList<>();
        if (target == null || target.getWorld() == null) return watchers;

        double rangeSq = range * range;
        for (Player viewer : target.getWorld().getPlayers()) {
            if (viewer.equals(target)) continue;
            if (filter != null && !filter.test(viewer)) continue;
            if (viewer.getLocation().distanceSquared(target.getLocation()) > rangeSq) continue;
            if (isLookingAt(viewer, target, range, coneDegrees)) watchers.add(viewer);
        }
        return watchers;
    }

    /**
     * The first living entity under the crosshair.
     *
     * <p>Skips the caster and anything {@link me.Beheld.hexedAlpha.core.vfx.VfxSession} is tracking, so
     * an ability cannot target a display entity another hex spawned for decoration.
     *
     * @param raySize thickness of the ray; a little generosity here is the difference between an
     *                ability that feels responsive and one that feels broken
     * @return the entity hit, or {@code null}
     */
    public static LivingEntity rayEntity(Player caster, double range, double raySize,
                                         Predicate<Entity> extra) {
        if (caster == null || caster.getWorld() == null) return null;

        Location eye = caster.getEyeLocation();
        Vector direction = eye.getDirection();
        if (direction.lengthSquared() < 1.0E-6) return null;

        RayTraceResult hit = caster.getWorld().rayTraceEntities(eye, direction, range, raySize,
                entity -> {
                    if (entity.equals(caster)) return false;
                    if (!(entity instanceof LivingEntity living) || living.isDead() || !living.isValid()) {
                        return false;
                    }
                    if (me.Beheld.hexedAlpha.core.vfx.VfxSession.isTagged(entity)) return false;
                    return extra == null || extra.test(entity);
                });

        return hit != null && hit.getHitEntity() instanceof LivingEntity living ? living : null;
    }

    /** Aim at the middle of a target, not its feet: a foot-height ray misses a jumping player. */
    private static Location targetPoint(Entity target) {
        if (target instanceof LivingEntity living) return living.getEyeLocation();
        return target.getLocation().add(0, target.getHeight() / 2.0, 0);
    }
}
