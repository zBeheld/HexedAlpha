package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The single, plugin-wide cooldown store. Every hex ability records and queries
 * its cooldown here — there are no per-listener {@code Map<UUID, Long>} tables any
 * more. Cooldowns are keyed per-player, per-ability-key, and measured in
 * milliseconds against {@link System#currentTimeMillis()}.
 *
 * <p>This is purely the data store: it does not render anything. {@code HexCooldownDisplay}
 * reads from it to draw the action bar, and {@code /cd remove} clears through it.
 *
 * <p>Some entries are internal rate-limits that never appear on the action bar
 * (e.g. the Fulminare Thunder-Heal proc gate or the Sculk passive-blindness pulse);
 * they use the same store so the plugin keeps one consistent cooldown mechanism.
 */
public class CooldownManager {

    /** Player UUID -> (ability key -> epoch-millis at which the cooldown ends). */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    /**
     * Starts (or refreshes) a cooldown for a player's ability.
     *
     * @param player     the player
     * @param abilityKey the ability identifier (e.g. {@code "ice_hex"}, {@code "sonic_boom"})
     * @param durationMs the cooldown duration in milliseconds
     */
    public void start(Player player, String abilityKey, long durationMs) {
        // Starting a cooldown is what every ability does on success, and nothing else does it, so
        // this is the one place that can record "what did that player just cast" for Speculum's Mimic
        // without an edit at each of the ~30 cast sites across thirteen listeners. The tradeoff is
        // that a cooldown-free ability is never recorded; none of those are mimicable.
        AbilityCastLog.record(player, abilityKey);

        long duration = scale(player, abilityKey, durationMs);
        // A pending extension from Persona's Punchline is consumed by the NEXT cooldown of this key,
        // which is what "+5s on their next cast" has to mean when they are not on cooldown yet.
        duration += consumePending(player.getUniqueId(), abilityKey);

        start(player.getUniqueId(), abilityKey, duration);
        fireCastEvent(player, abilityKey);
    }

    /**
     * Announces a successful cast.
     *
     * <p>Here because starting a cooldown is what every ability does on success and nothing else
     * does it, so this is the one hook that covers all sixteen hexes and anything added later. The
     * same reasoning as {@link AbilityCastLog}.
     */
    private static void fireCastEvent(Player player, String abilityKey) {
        try {
            String hexId = null;
            me.Beheld.hexedAlpha.HexedAlpha plugin = me.Beheld.hexedAlpha.HexedAlpha.getInstance();
            if (plugin != null && plugin.getHexRegistry() != null) {
                me.Beheld.hexedAlpha.core.Hex hex = plugin.getHexRegistry().heldBy(player);
                if (hex != null) hexId = hex.id();
            }
            org.bukkit.Bukkit.getPluginManager().callEvent(
                    new me.Beheld.hexedAlpha.core.event.HexAbilityCastEvent(player, hexId, abilityKey));
        } catch (Exception ignored) {
            // A faulty listener must never cost the cooldown that was just started.
        }
    }

    // --- Pending extensions ----------------------------------------------------------------------

    /** Player -> (ability key -> extra milliseconds owed on the next cooldown of that key). */
    private static final Map<UUID, Map<String, Long>> PENDING = new HashMap<>();

    /**
     * Adds time to an ability's cooldown.
     *
     * <p>If the cooldown is <b>active</b>, the time is added now. If it is not, the extension is held
     * and applied to the next cooldown of that key. Persona's Punchline needs both: "their next cast
     * costs five seconds more" has to work whether or not they happen to be on cooldown already.
     */
    public void extend(Player player, String abilityKey, long extraMs) {
        if (player == null || abilityKey == null || extraMs <= 0) return;
        UUID id = player.getUniqueId();

        Map<String, Long> map = cooldowns.get(id);
        Long endTime = map == null ? null : map.get(abilityKey);
        if (endTime != null && System.currentTimeMillis() < endTime) {
            map.put(abilityKey, endTime + extraMs);
            return;
        }
        PENDING.computeIfAbsent(id, k -> new HashMap<>())
                .merge(abilityKey, extraMs, Long::sum);
    }

    /**
     * Shortens an ability's <b>active</b> cooldown by a fraction of the time still to run.
     *
     * <p>The counterpart to {@link #extend}, and deliberately not the same method with a negative
     * argument: extend holds an unpaid extension for the next cooldown, and "owing a negative
     * extension" is not a thing that makes sense. This only ever acts on a cooldown that is
     * already running.
     *
     * <p>Exists for Vinculum's borrowed Tempus passive. {@link #setScaler} is a single slot that
     * Tempus itself owns, and two multipliers in that slot would compound into nothing, which is
     * exactly what that slot's design forbids. Reducing the started cooldown instead keeps the two
     * reductions independent and bounded: at worst a borrowed five percent on top of Tempus's own.
     *
     * @param fraction how much of the remaining time to remove, clamped to {@code [0, 0.9]}
     */
    public void reduce(Player player, String abilityKey, double fraction) {
        if (player == null || abilityKey == null || fraction <= 0) return;
        double share = Math.min(0.9, fraction);

        Map<String, Long> map = cooldowns.get(player.getUniqueId());
        Long endTime = map == null ? null : map.get(abilityKey);
        if (endTime == null) return;

        long now = System.currentTimeMillis();
        long remaining = endTime - now;
        if (remaining <= 0) return;

        map.put(abilityKey, now + (long) (remaining * (1.0 - share)));
    }

    /** @return and clears any extension owed on this key, or 0. */
    private static long consumePending(UUID id, String abilityKey) {
        Map<String, Long> map = PENDING.get(id);
        if (map == null) return 0L;
        Long owed = map.remove(abilityKey);
        if (map.isEmpty()) PENDING.remove(id);
        return owed == null ? 0L : owed;
    }

    /** Drops any pending extensions for a player. Quit and death route here. */
    public static void clearPending(UUID id) {
        if (id != null) PENDING.remove(id);
    }

    /**
     * An optional multiplier applied to every cooldown started for a {@link Player}.
     *
     * <p>Exists for Tempus's Clockwise passive, which shortens the cooldowns of <i>other</i> hexes'
     * abilities. A hook here rather than an edit at each of the ~30 cast sites: those sites are spread
     * across ten listeners, and a passive that depends on having touched every one of them would
     * silently stop covering any ability added later.
     *
     * <p>Deliberately a single slot rather than a list. Two stacking reducers would compound into a
     * near-zero cooldown, and the whole point of the hook is that the reduction applies once.
     */
    private static java.util.function.ToDoubleBiFunction<Player, String> scaler;

    /** Installs the cooldown multiplier. Pass {@code null} to remove it. */
    public static void setScaler(java.util.function.ToDoubleBiFunction<Player, String> fn) {
        scaler = fn;
    }

    /**
     * @return {@code durationMs} after the installed scaler, clamped so a bad multiplier cannot
     *         produce a negative or an unchanged-but-enormous cooldown
     */
    private static long scale(Player player, String abilityKey, long durationMs) {
        java.util.function.ToDoubleBiFunction<Player, String> fn = scaler;
        if (fn == null || player == null || durationMs <= 0) return durationMs;
        try {
            double factor = fn.applyAsDouble(player, abilityKey);
            if (factor <= 0 || factor > 1.0) return durationMs;   // only ever shortens
            return Math.max(1L, (long) (durationMs * factor));
        } catch (Exception ignored) {
            return durationMs;   // a faulty scaler must never break a cooldown
        }
    }

    /**
     * Starts a cooldown by player UUID. Used for the rare case where the ability finishes for a
     * player who may already be offline (e.g. a Stalker tracking session ending as its owner quits),
     * so the cooldown is still in place when they return.
     */
    public void start(UUID playerId, String abilityKey, long durationMs) {
        cooldowns.computeIfAbsent(playerId, k -> new HashMap<>())
                .put(abilityKey, System.currentTimeMillis() + durationMs);
    }

    /**
     * @return {@code true} if the ability is still on cooldown. Expired entries are
     *         pruned as a side effect, mirroring the previous display behavior.
     */
    public boolean isActive(Player player, String abilityKey) {
        Map<String, Long> map = cooldowns.get(player.getUniqueId());
        if (map == null) return false;

        Long endTime = map.get(abilityKey);
        if (endTime == null) return false;

        if (System.currentTimeMillis() >= endTime) {
            clear(player, abilityKey);
            return false;
        }
        return true;
    }

    /**
     * @return the whole seconds remaining on the cooldown (rounded up, as the action
     *         bar has always shown), or {@code 0} if there is no active cooldown.
     */
    public int remainingSeconds(Player player, String abilityKey) {
        Map<String, Long> map = cooldowns.get(player.getUniqueId());
        if (map == null) return 0;

        Long endTime = map.get(abilityKey);
        if (endTime == null) return 0;

        long remaining = endTime - System.currentTimeMillis();
        if (remaining <= 0) {
            clear(player, abilityKey);
            return 0;
        }
        return (int) Math.ceil(remaining / 1000.0);
    }

    /** Removes a single ability's cooldown for a player. */
    public void clear(Player player, String abilityKey) {
        Map<String, Long> map = cooldowns.get(player.getUniqueId());
        if (map != null) {
            map.remove(abilityKey);
            if (map.isEmpty()) {
                cooldowns.remove(player.getUniqueId());
            }
        }
    }

    /** Removes every cooldown for a player (used by {@code /cd remove} and on quit). */
    public void clearAll(Player player) {
        cooldowns.remove(player.getUniqueId());
    }
}
