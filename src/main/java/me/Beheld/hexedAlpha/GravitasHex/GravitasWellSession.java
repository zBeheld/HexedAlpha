package me.Beheld.hexedAlpha.GravitasHex;

import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import org.bukkit.Location;
import org.bukkit.Bukkit;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * One Gravity Well: a thrown lodestone, then the field it becomes.
 *
 * <p><b>Two phases in one session</b>, because the field's position is decided by the throw and
 * nothing outside needs to know which phase it is in. The throw is a cursor stepped along a
 * direction, exactly as the Orbit stone it replaces was: terrain stops it, and where it stops is
 * where the field opens.
 *
 * <p><b>The session owns position and time; the listener owns what happens to a player.</b> Slowness,
 * the jump lock and Weight are all applied through {@link #onEnemyInField}, so the attribute
 * modifier that stops a jump still has exactly one owner and one cleanup path. A field that wrote
 * that modifier itself would be a second writer, and the one thing worse than an attribute modifier
 * that is never removed is two of them racing to remove each other.
 *
 * <p><b>Projectiles are dropped, not deleted.</b> An arrow that enters the field has its velocity
 * turned downward, so it falls out of the air and can still be picked up. Deleting it would be
 * stronger and would also silently eat a player's ammunition.
 */
public final class GravitasWellSession {

    /** Blocks the thrown stone travels per tick. */
    private static final double THROW_SPEED = 1.1;
    /** Ticks between the field's upkeep passes: slowness, the jump lock and a Weight stack. */
    private static final int UPKEEP_INTERVAL = 20;

    private final Plugin plugin;
    private final Player caster;
    private final Location cursor;
    private final Vector direction;
    private final double radius;
    private final int fieldTicks;
    private final int throwTicks;
    private final BlockData look;
    private final BiPredicate<Player, Entity> isEnemy;
    private final Consumer<LivingEntity> onEnemyInField;
    private final Runnable onEnd;

    private BlockDisplay display;
    private BukkitTask task;
    private Location centre;
    private boolean landed;
    private int ticks;
    private int fieldAge;
    private boolean finished;

    GravitasWellSession(Plugin plugin, Player caster, Location from, Vector direction, double radius,
                        int fieldTicks, int throwTicks, BlockData look,
                        BiPredicate<Player, Entity> isEnemy, Consumer<LivingEntity> onEnemyInField,
                        Runnable onEnd) {
        this.plugin = plugin;
        this.caster = caster;
        this.cursor = from.clone();
        this.direction = direction.clone().normalize();
        this.radius = Math.max(1.0, radius);
        this.fieldTicks = Math.max(1, fieldTicks);
        this.throwTicks = Math.max(1, throwTicks);
        this.look = look;
        this.isEnemy = isEnemy;
        this.onEnemyInField = onEnemyInField;
        this.onEnd = onEnd;

        this.display = VfxModels.spinningBlock(from, look, 0.5, 18, throwTicks + fieldTicks,
                "gravitas", caster.getUniqueId(), VfxLevel.CAST);
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public boolean isFinished() {
        return finished;
    }

    /** @return the field's centre, or {@code null} while the stone is still in the air. */
    public Location centre() {
        return centre == null ? null : centre.clone();
    }

    private void tick() {
        if (finished) return;
        try {
            if (!landed) {
                flight();
            } else {
                field();
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Gravitas gravity_well tick failed (" + e.getMessage() + ")");
            end();
        }
    }

    // ==============================================================================================
    //  Phase one: the throw
    // ==============================================================================================

    private void flight() {
        if (++ticks > throwTicks) {
            open(cursor.clone());
            return;
        }
        cursor.add(direction.clone().multiply(THROW_SPEED));
        if (cursor.getWorld() == null) {
            end();
            return;
        }
        if (display != null && display.isValid()) display.teleport(cursor);
        GravitasVfx.wellFlight(cursor);

        // Terrain stops it, and where it stops is where the field opens.
        if (cursor.getBlock().getType().isSolid()) {
            open(cursor.clone());
        }
    }

    private void open(Location at) {
        landed = true;
        centre = at;
        fieldAge = 0;
        if (display != null && display.isValid()) display.teleport(centre);
        GravitasVfx.wellOpen(centre, radius, look, caster.getUniqueId());
    }

    // ==============================================================================================
    //  Phase two: the field
    // ==============================================================================================

    private void field() {
        if (++fieldAge > fieldTicks) {
            end();
            return;
        }
        if (centre == null || centre.getWorld() == null) {
            end();
            return;
        }

        // Every tick, because a projectile crosses the field in two or three of them.
        dropProjectiles();

        if (fieldAge % UPKEEP_INTERVAL == 1) {
            upkeep();
        }
        GravitasVfx.wellField(centre, radius, fieldAge, caster.getUniqueId());
    }

    /** Enemy projectiles entering the field fall out of the air. */
    private void dropProjectiles() {
        for (Entity entity : centre.getWorld().getNearbyEntities(centre, radius, radius, radius)) {
            if (!(entity instanceof Projectile projectile)) continue;
            if (!projectile.isValid()) continue;
            // The caster's own shots pass through: the field is cover, not a cage.
            if (projectile.getShooter() instanceof Entity shooter) {
                if (shooter.equals(caster)) continue;
                if (isEnemy != null && !isEnemy.test(caster, shooter)) continue;
            }
            Vector v = projectile.getVelocity();
            if (v.getY() < -0.55 && Math.abs(v.getX()) < 0.05 && Math.abs(v.getZ()) < 0.05) {
                continue;   // already dropping; leave it alone
            }
            projectile.setVelocity(new Vector(v.getX() * 0.1, Math.min(v.getY(), -0.6),
                    v.getZ() * 0.1));
            GravitasVfx.wellProjectileDrop(projectile.getLocation());
        }
    }

    /** Once a second: hand every enemy inside to the listener. */
    private void upkeep() {
        for (Entity entity : centre.getWorld().getNearbyEntities(centre, radius, radius, radius)) {
            if (entity.equals(caster)) continue;
            if (!(entity instanceof LivingEntity living)) continue;
            if (isEnemy != null && !isEnemy.test(caster, entity)) continue;
            if (onEnemyInField != null) onEnemyInField.accept(living);
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception ignored) {
            // A dropped visual must never affect the field.
        }
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Ends the well and removes the stone. Idempotent. */
    public void end() {
        if (finished) return;
        finished = true;
        if (task != null) {
            task.cancel();
            task = null;
        }
        GravitasVfx.wellEnd(centre, radius);
        VfxModels.remove(display);
        display = null;
        if (onEnd != null) onEnd.run();
    }
}
