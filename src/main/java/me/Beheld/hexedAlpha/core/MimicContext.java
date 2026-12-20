package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Scales down the damage a player deals while they are using a <b>borrowed</b> ability.
 *
 * <p>Speculum's Mimic lets a holder cast someone else's ability at a fraction of its power. The
 * difficulty is that an ability's damage is not dealt at the moment it is cast: a fireball travels,
 * a meteor falls, an aura ticks. By the time the damage lands, the call stack that started it is long
 * gone, so a multiplier passed into the cast cannot reach it.
 *
 * <p>So the scope is held on the <b>caster</b> for a window rather than on the call. While a player
 * has an open mimic scope, {@link Combat#trueDamage} and the ability-damage path scale what they
 * deal. The window is why the scope has a timeout: without one, a mimicked ability whose tasks never
 * fire would leave the borrower permanently weakened.
 *
 * <p>Deliberately not reentrant. Mimicking inside a mimic would compound the reduction, and there is
 * no sensible meaning for that, so opening a scope replaces any open one.
 */
public final class MimicContext {

    /** Default window, in ticks, that a borrowed cast's damage stays scaled. */
    public static final int DEFAULT_SCOPE_TICKS = 200;

    private record Scope(double scale, int expiresAtTick) {
    }

    private static final Map<UUID, Scope> SCOPES = new HashMap<>();

    private MimicContext() {
    }

    /**
     * Opens a scaling window for {@code caster} and runs {@code cast} inside it.
     *
     * <p>The window outlives the runnable on purpose, for the travel-time reason above.
     */
    public static void run(Player caster, double scale, int scopeTicks, Runnable cast) {
        if (caster == null || cast == null) return;
        if (scale <= 0 || scale >= 1.0) {
            // Nothing to scale: run it plainly rather than opening a pointless scope.
            cast.run();
            return;
        }

        UUID id = caster.getUniqueId();
        SCOPES.put(id, new Scope(scale, Bukkit.getCurrentTick() + Math.max(1, scopeTicks)));
        try {
            cast.run();
        } finally {
            // The scope is NOT closed here. It has to survive until the ability's own tasks have
            // dealt their damage, and it expires by tick instead.
        }
    }

    /** @return the multiplier to apply to damage this player deals right now, or 1.0. */
    public static double scaleFor(Player caster) {
        if (caster == null) return 1.0;
        Scope scope = SCOPES.get(caster.getUniqueId());
        if (scope == null) return 1.0;
        if (Bukkit.getCurrentTick() >= scope.expiresAtTick()) {
            SCOPES.remove(caster.getUniqueId());
            return 1.0;
        }
        return scope.scale();
    }

    /** @return whether this player currently has damage scaled by a borrowed cast. */
    public static boolean isActive(Player caster) {
        return scaleFor(caster) < 1.0;
    }

    public static void clear(UUID id) {
        if (id != null) SCOPES.remove(id);
    }

    public static void clearAll() {
        SCOPES.clear();
    }

    public static int trackedCount() {
        return SCOPES.size();
    }
}
