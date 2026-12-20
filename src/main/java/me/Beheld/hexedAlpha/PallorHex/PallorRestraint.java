package me.Beheld.hexedAlpha.PallorHex;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

/**
 * The one way this hex holds something still.
 *
 * <p>Rootbound and Stare-down both freeze a body, and they did it two different ways before: one
 * snapped the position back on a 2-tick timer, the other on its own pass, and neither stopped a jump.
 * A player who jumps between two snaps keeps the whole arc of it, so "cannot move" meant "cannot
 * walk, but may still hop out of the roots". Both now go through here.
 *
 * <p><b>Three parts, and all three are needed.</b> The position snap beats walking and knockback,
 * which is the approach Aranea's Snare and Ice's Freeze already use because zeroing velocity alone is
 * simply overwritten by the next knockback. Zeroing velocity on top stops the visible rubber-banding
 * between snaps. The jump attribute is what the other two cannot do: velocity applied by a jump is
 * resolved client-side before any server tick sees it.
 *
 * <p>Yaw and pitch are always preserved. Everything this hex freezes can still look around, and in
 * Stare-down looking away is the counterplay.
 */
final class PallorRestraint {

    /** Namespaced so a crash leaves a modifier that is recognisable and removable. */
    private static final NamespacedKey JUMP_KEY =
            new NamespacedKey("hexedalpha", "pallor_restraint_jump");

    private PallorRestraint() {
    }

    /** Takes away the ability to jump. Idempotent: the old modifier is removed first. */
    static void lockJump(LivingEntity target) {
        try {
            AttributeInstance jump = target.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump == null) return;
            releaseJump(target);
            // MULTIPLY_SCALAR_1 at -1.0 zeroes the height whatever the base is, which survives a mob
            // with a different base value and a player under a jump-boost effect alike.
            jump.addModifier(new AttributeModifier(JUMP_KEY, -1.0,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } catch (Throwable ignored) {
            // An attribute that does not exist on this entity must never break the ability.
        }
    }

    /** Gives it back. Safe to call on an entity that never had it. */
    static void releaseJump(LivingEntity target) {
        try {
            AttributeInstance jump = target.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump == null) return;
            for (AttributeModifier modifier : jump.getModifiers()) {
                if (JUMP_KEY.equals(modifier.getKey())) jump.removeModifier(modifier);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Pins {@code target} back to {@code anchor} for this tick, keeping its facing.
     *
     * <p>Called every tick by a session rather than every other tick: at 2-tick intervals a sprinting
     * player covers most of a block between snaps, which reads as being dragged rather than held.
     */
    static void pin(LivingEntity target, Location anchor) {
        try {
            Location current = target.getLocation();
            if (current.getWorld() == null || anchor.getWorld() == null) return;
            if (!current.getWorld().equals(anchor.getWorld())) return;

            current.setX(anchor.getX());
            current.setY(anchor.getY());
            current.setZ(anchor.getZ());
            target.teleport(current);
            target.setVelocity(new Vector(0, 0, 0));
            target.setFallDistance(0f);
        } catch (Exception ignored) {
            // One missed tick of pinning is a flicker, not a failure.
        }
    }
}
