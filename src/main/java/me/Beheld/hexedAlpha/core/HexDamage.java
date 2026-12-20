package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * A single place an ability's damage can be intercepted and sent back where it came from.
 *
 * <p>Exists for Speculum's Reflect, which has to catch damage dealt by <b>other hexes' abilities</b>.
 * Melee and projectiles both arrive as cancellable Bukkit events, so a listener handles those; but
 * ability damage in this plugin is often applied through {@link Combat#trueDamage}, which writes
 * health directly and fires no event anything can cancel. Without a hook there, Reflect would work on
 * a sword swing and silently fail on a fireball.
 *
 * <p>The reflector is set by whichever hex implements reflection, so this class knows nothing about
 * Speculum and {@link Combat} knows nothing about either.
 */
public final class HexDamage {

    /** What kind of damage is being offered for reflection, so a reflector can be selective. */
    public enum Kind {
        ABILITY,
        MELEE,
        PROJECTILE
    }

    /** Implemented by the reflecting hex. */
    public interface Reflector {
        /**
         * @return true if the damage was consumed and redirected, in which case the caller must
         *         <b>not</b> apply it to the victim
         */
        boolean tryReflect(LivingEntity victim, Player source, double amount, Kind kind);
    }

    private static Reflector reflector;

    private HexDamage() {
    }

    /** Installs the reflector. Pass {@code null} to remove it, as {@code onDisable} does. */
    public static void setReflector(Reflector impl) {
        reflector = impl;
    }

    /**
     * Offers damage for reflection.
     *
     * @return true if it was consumed; the caller then applies nothing
     */
    public static boolean tryReflect(LivingEntity victim, Player source, double amount, Kind kind) {
        Reflector impl = reflector;
        if (impl == null || victim == null || source == null || amount <= 0) return false;
        try {
            return impl.tryReflect(victim, source, amount, kind);
        } catch (Exception ignored) {
            // A faulty reflector must never swallow damage. Failing closed means the hit lands.
            return false;
        }
    }
}
