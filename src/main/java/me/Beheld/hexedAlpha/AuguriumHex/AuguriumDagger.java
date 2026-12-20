package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * One shadow dagger in flight.
 *
 * <p><b>Session-driven, not an animator clip.</b> The dagger is the ability: it carries the hit, the
 * Slowness and the Blindness. A clip is dropped the instant the VFX budget fills, and a volley that
 * silently never hit would have spent a 30 second cooldown for nothing. The {@link ItemDisplay} is
 * the only cosmetic part, and every call that touches it swallows failure.
 *
 * <p><b>It homes, and the throw commits.</b> Each tick a dagger looks for a target around its own
 * position, inside a cone off its own heading, and turns toward it by at most {@code turn-degrees}.
 * The first blade to lock on sets the throw's focus and the others prefer it, which is there because
 * the alternative measured badly: blades chasing independently converged on the aimed foe anyway
 * when two stood 2 to 14 blocks apart, and lost the entire payoff when two stood about a block
 * apart, one blade taking the wrong body.
 *
 * <p>Convergence is the whole point, because the damage is conditional on <b>all</b> of a throw
 * landing on one target, and without homing that is unreachable: simulated on the shipped numbers, a
 * straight-flying fan lands one blade in three on a single foe at any range past two blocks.
 *
 * <p><b>Sub-stepped along its path.</b> At the shipped 1.8 blocks a tick with a 0.4 hitbox, a single
 * sample per tick would leave 1.0 blocks of unchecked path between samples: wide enough to pass
 * through a one-block wall and through a player standing between two samples. The same arithmetic
 * applies to any projectile that moves further in a tick than it can reach, and Hasta's Harpoon was
 * found doing exactly this. Each dagger walks its tick in steps of at most its own hitbox, and
 * steers once before walking, so its heading is a tick stale by design rather than by accident.
 *
 * <p><b>It cannot orbit.</b> A 25 degree turn each tick at 1.8 blocks a tick is a turn radius of 4.1
 * blocks, far wider than the 0.7 blocks at which it registers a hit, so in principle a dagger that
 * overshoots could circle a target for ever. In practice it cannot: 24 blocks of range at 1.8 a tick
 * is 13 ticks, and an orbit needs more than that. A rule releasing a target that went behind the
 * dagger was written for this and then removed, because a sweep of 765 flights across four range and
 * turn-rate settings never once fired it.
 */
final class AuguriumDagger {

    /** Marks a display this class owns, so a stray one left by a crash is recognisable. */
    private static final NamespacedKey OWNED_KEY =
            new NamespacedKey("hexedalpha", "augurium_dagger");

    /**
     * How hard a dagger is allowed to chase.
     *
     * @param enabled      false flies the old straight line, and the volley payoff with it
     * @param radius       how far around <b>the dagger</b> it looks, not around the caster
     * @param lockDegrees  a target further off the dagger's heading than this is never acquired, so
     *                     aiming badly still costs the volley rather than being corrected for free
     * @param turnDegrees  the most it can turn in one tick
     */
    record Homing(boolean enabled, double radius, double lockDegrees, double turnDegrees) {
    }

    private final Player caster;
    private final UUID casterId;
    private final double speed;
    private final double range;
    private final double hitbox;
    private final Predicate<Entity> isTarget;
    private final Homing homing;
    /** Shared with the rest of the throw, for the hit tally and the focus. */
    private final AuguriumVolley volley;
    private final BiConsumer<LivingEntity, Location> onHit;
    private final Runnable onEnd;

    private final Location cursor;
    private Vector step;
    private ItemDisplay display;

    /** The entity this dagger is currently chasing, re-checked every tick. */
    private UUID locked;

    private double travelled;
    private BukkitRunnable task;
    private boolean finished;

    AuguriumDagger(JavaPlugin plugin, Player caster, Vector direction, double speed, double range,
                   double hitbox, Material material, Predicate<Entity> isTarget, Homing homing,
                   AuguriumVolley volley, BiConsumer<LivingEntity, Location> onHit,
                   Runnable onEnd) {
        this.caster = caster;
        this.casterId = caster.getUniqueId();
        this.speed = Math.max(0.2, speed);
        this.range = Math.max(1.0, range);
        this.hitbox = Math.max(0.1, hitbox);
        this.isTarget = isTarget;
        this.homing = homing;
        this.volley = volley;
        this.onHit = onHit;
        this.onEnd = onEnd;

        this.cursor = caster.getEyeLocation().clone();
        Vector aim = direction == null || direction.lengthSquared() < 1.0E-6
                ? new Vector(0, 0, 1) : direction.clone();
        this.step = aim.normalize().multiply(this.speed);
        spawnDisplay(material);
        start(plugin);
    }

    boolean isActive() {
        return !finished;
    }

    // ==============================================================================================
    //  Flight
    // ==============================================================================================

    private void start(JavaPlugin plugin) {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                if (finished) {
                    stop();
                    return;
                }
                if (!caster.isOnline()) {
                    stop();
                    return;
                }
                try {
                    fly();
                } catch (Exception ignored) {
                    // A failed tick must never leave the display in the world.
                    stop();
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    private void fly() {
        steer();

        int subSteps = Math.max(1, (int) Math.ceil(step.length() / hitbox));
        Vector increment = step.clone().multiply(1.0 / subSteps);
        double incrementLength = increment.length();

        for (int i = 0; i < subSteps; i++) {
            cursor.add(increment);
            travelled += incrementLength;

            if (cursor.getWorld() == null || travelled >= range) {
                stop();
                return;
            }
            // Terrain stops it. A blade that passed through a wall to hit someone behind it would
            // make cover meaningless, which is the same rule every other projectile here follows,
            // and it is the one counterplay homing does not take away.
            if (!cursor.getBlock().isPassable()) {
                puff();
                stop();
                return;
            }
            LivingEntity struck = firstTarget();
            if (struck != null) {
                if (onHit != null) onHit.accept(struck, cursor.clone());
                stop();
                return;
            }
        }
        moveDisplay();
        trail();
    }

    /**
     * Turns the dagger toward whatever it is chasing.
     *
     * <p>Once per tick, before the sub-steps, so a dagger covers its whole tick on one heading. The
     * turn is a slerp-flavoured blend rather than a snap: a dagger that could point straight at its
     * target every tick would be unavoidable rather than merely hard to dodge, and would also look
     * nothing like a thrown blade.
     */
    private void steer() {
        if (homing == null || !homing.enabled()) return;
        try {
            LivingEntity target = lockedTarget();
            if (target == null) target = acquire();
            if (target == null) {
                locked = null;
                return;
            }
            locked = target.getUniqueId();
            if (volley != null) volley.focusOn(locked);

            Vector desired = aimPoint(target).subtract(cursor.toVector());
            if (desired.lengthSquared() < 1.0E-6) return;
            desired.normalize();

            Vector heading = step.clone().normalize();
            double dot = Math.max(-1.0, Math.min(1.0, heading.dot(desired)));
            double angle = Math.acos(dot);
            double turn = Math.toRadians(Math.max(0.0, homing.turnDegrees()));
            if (turn <= 0.0) return;

            if (angle <= turn) {
                step = desired.multiply(speed);
                return;
            }
            double share = turn / angle;
            Vector blended = heading.multiply(1.0 - share).add(desired.multiply(share));
            // Exactly antipodal: the blend cancels to nothing and there is no "toward" to pick.
            // Holding this tick's heading costs one tick and cannot divide by zero.
            if (blended.lengthSquared() < 1.0E-6) return;
            step = blended.normalize().multiply(speed);
        } catch (Exception ignored) {
            // A dagger that cannot steer still flies, which is strictly better than one that dies.
        }
    }

    /**
     * @return the entity this dagger locked onto, if it is still worth chasing
     *
     * <p>Released when it dies, changes world, stops being a valid target (trust, game mode) or
     * outruns the search radius by half again, which is the hysteresis that stops a lock flickering
     * on and off at the edge.
     */
    private LivingEntity lockedTarget() {
        if (locked == null) return null;
        Entity entity = Bukkit.getEntity(locked);
        if (!(entity instanceof LivingEntity living)) return null;
        if (!living.isValid() || living.isDead()) return null;
        if (!worthChasing(living)) return null;
        if (cursor.getWorld() == null || !living.getWorld().equals(cursor.getWorld())) return null;
        if (isTarget != null && !isTarget.test(living)) return null;
        // Same-world checked above: Location#distanceSquared throws across worlds.
        double keep = homing.radius() * 1.5;
        if (living.getLocation().distanceSquared(cursor) > keep * keep) return null;
        return living;
    }

    /**
     * @return the best target inside the search radius <b>and</b> the lock cone
     *
     * <p>The cone is measured off the dagger's own heading, which is what keeps aim meaningful: a
     * foe 30 degrees off your crosshair is chased, one standing beside you as you throw is not.
     *
     * <p><b>The throw's focus beats everything.</b> Once one blade has locked on, the others
     * prefer the same target while it is inside their own radius and cone, because the payoff needs
     * all three in one body and a bystander a block away would otherwise take one and void it.
     *
     * <p><b>Failing that, a player beats anything else, however far behind it stands.</b> Otherwise
     * a cow, a villager or a bat between two fighters would collect the volley, and the ability
     * would work on an arena floor and not in a field. Within the same kind, nearest wins.
     */
    private LivingEntity acquire() {
        if (cursor.getWorld() == null) return null;
        double radius = homing.radius();
        if (radius <= 0) return null;

        Vector heading = step.clone().normalize();
        double cosLock = Math.cos(Math.toRadians(
                Math.max(0.0, Math.min(180.0, homing.lockDegrees()))));

        UUID focus = volley == null ? null : volley.focus();
        LivingEntity focused = null;
        LivingEntity bestPlayer = null;
        double bestPlayerSq = Double.MAX_VALUE;
        LivingEntity bestOther = null;
        double bestOtherSq = Double.MAX_VALUE;

        for (Entity entity : cursor.getWorld().getNearbyEntities(cursor, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (entity.getUniqueId().equals(casterId)) continue;
            if (!worthChasing(living)) continue;
            if (isTarget != null && !isTarget.test(entity)) continue;

            Vector toward = aimPoint(living).subtract(cursor.toVector());
            double distanceSq = toward.lengthSquared();
            if (distanceSq > 1.0E-6
                    && toward.clone().normalize().dot(heading) < cosLock) {
                continue;
            }
            if (focus != null && focus.equals(entity.getUniqueId())) {
                focused = living;
                continue;
            }
            boolean player = living instanceof Player;
            if (distanceSq >= (player ? bestPlayerSq : bestOtherSq)) continue;
            if (player) {
                bestPlayerSq = distanceSq;
                bestPlayer = living;
            } else {
                bestOtherSq = distanceSq;
                bestOther = living;
            }
        }
        if (focused != null) return focused;
        return bestPlayer != null ? bestPlayer : bestOther;
    }

    /**
     * @return whether this is a thing a blade should turn for
     *
     * <p>Players and mobs, and nothing else. {@link org.bukkit.entity.ArmorStand} implements
     * {@link LivingEntity} but not {@link Mob}, and {@code isEnemy} only asks whether the caster may
     * harm a living entity, so a decorative stand is a perfectly valid target. A straight blade only
     * ever hit one it was thrown through. A homing blade would turn and chase it, and a base with
     * stands anywhere near the fighting would drink whole volleys.
     *
     * <p>Only the chase is filtered. A blade that flies into a stand still buries itself in it,
     * because burying itself in whatever it meets is what the ability always did.
     */
    private static boolean worthChasing(LivingEntity living) {
        return living instanceof Player || living instanceof Mob;
    }

    /** @return the middle of the target's body, rather than its feet or its eyes. */
    private static Vector aimPoint(LivingEntity target) {
        return target.getLocation().toVector().add(new Vector(0.0, target.getHeight() * 0.5, 0.0));
    }

    /**
     * @return the first living enemy at the cursor
     *
     * <p>No per-volley exclusion here. Capping one dagger per target was the old balance lever, and
     * it is gone on purpose: the volley's damage is now a single conditional payoff that lands once
     * however many blades arrive, so three hits on one person is the intended outcome rather than
     * three times the damage.
     */
    private LivingEntity firstTarget() {
        if (cursor.getWorld() == null) return null;
        for (Entity entity : cursor.getWorld().getNearbyEntities(cursor, hitbox, hitbox, hitbox)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (entity.getUniqueId().equals(casterId)) continue;
            if (isTarget != null && !isTarget.test(entity)) continue;
            return living;
        }
        return null;
    }

    // ==============================================================================================
    //  Cosmetics
    // ==============================================================================================

    private void spawnDisplay(Material material) {
        try {
            if (cursor.getWorld() == null) return;
            Location spawn = oriented(cursor);
            display = cursor.getWorld().spawn(spawn, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setBillboard(Display.Billboard.FIXED);
                d.setTeleportDuration(1);
                d.setViewRange(1.2f);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.THIRDPERSON_RIGHTHAND);
                d.setTransformation(new Transformation(
                        new Vector3f(), new Quaternionf(), new Vector3f(0.6f, 0.6f, 0.6f),
                        new Quaternionf()));
            });
            display.setItemStack(blade(material));
            display.getPersistentDataContainer().set(OWNED_KEY,
                    org.bukkit.persistence.PersistentDataType.BOOLEAN, true);
            VfxSession.register(display, "augurium", casterId);
        } catch (Exception ignored) {
            display = null;
        }
    }

    /**
     * Points the display along its travel.
     *
     * <p>Through the location's own yaw and pitch, not the {@link Transformation}: a display's
     * location rotation turns its whole rendering, which is what a thrown blade wants. Getting
     * these two the wrong way round is what once made Dawnbreaker's beam point sideways. Because it
     * reads {@code step} each time, a homing dagger visibly banks into its turn for free.
     */
    private Location oriented(Location at) {
        Location out = at.clone();
        if (step.lengthSquared() > 1.0E-6) out.setDirection(step);
        return out;
    }

    private void moveDisplay() {
        if (display == null || !display.isValid()) return;
        try {
            display.teleport(oriented(cursor));
        } catch (Exception ignored) {
            // A failed move costs one frame.
        }
    }

    private void trail() {
        try {
            org.bukkit.World world = cursor.getWorld();
            if (world == null) return;
            world.spawnParticle(org.bukkit.Particle.SMOKE, cursor, 1, 0.02, 0.02, 0.02, 0.0);
            world.spawnParticle(org.bukkit.Particle.DUST, cursor, 1, 0.04, 0.04, 0.04, 0.0,
                    new org.bukkit.Particle.DustOptions(org.bukkit.Color.fromRGB(90, 40, 140),
                            0.7f));
        } catch (Exception ignored) {
            // Never worth a frame of the ability.
        }
    }

    /** The small dark burst where a dagger buries itself in terrain. */
    private void puff() {
        try {
            org.bukkit.World world = cursor.getWorld();
            if (world != null) {
                world.spawnParticle(org.bukkit.Particle.SQUID_INK, cursor, 4, 0.1, 0.1, 0.1, 0.01);
            }
        } catch (Exception ignored) {
            // Cosmetic only.
        }
    }

    /**
     * The item the dagger is drawn as.
     *
     * <p>Takes the configured model when one is set, so a pack that ships a shadow dagger shows it
     * in flight. Blank keeps the vanilla item, which is already a dark blade.
     */
    private static ItemStack blade(Material material) {
        ItemStack stack = new ItemStack(material);
        try {
            HexConfig cfg = HexConfig.get();
            String raw = cfg == null ? null
                    : cfg.string("augurium", "shadow_daggers", "dagger-model", null);
            if (raw == null || raw.isBlank()) return stack;
            NamespacedKey key = NamespacedKey.fromString(raw.trim());
            if (key == null) return stack;
            ItemMeta meta = stack.getItemMeta();
            meta.setItemModel(key);
            stack.setItemMeta(meta);
        } catch (Exception ignored) {
            // An unparseable model leaves the vanilla item showing, which is still a blade.
        }
        return stack;
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Ends this dagger and removes its display. Idempotent. */
    void stop() {
        if (finished) return;
        finished = true;
        if (display != null) {
            try {
                VfxSession.unregister(display);
                display.remove();
            } catch (Exception ignored) {
                // Already gone, or its world unloaded.
            }
            display = null;
        }
        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
                // Never scheduled, or already cancelled.
            }
            task = null;
        }
        if (onEnd != null) {
            try {
                onEnd.run();
            } catch (Exception ignored) {
                // The volley's bookkeeping must not resurrect the dagger.
            }
        }
    }
}
