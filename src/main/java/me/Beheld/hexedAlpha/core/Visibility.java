package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

/**
 * The one authority on whether a player is allowed to be invisible.
 *
 * <p>Invisibility in this plugin comes from four unrelated places: Sculk's packet-level
 * {@code SculkInvisibilityManager}, Speed's timed Ghost Mode, the vanilla potion effect, and
 * Speculum's Doppelgänger. Lux needs to strip <b>all</b> of them at once — a reveal that only cancelled
 * the potion would do nothing to the hex it is meant to counter.
 *
 * <p>Rather than have Lux reach into each system, every source asks here first. Two states:
 *
 * <ul>
 *   <li>{@link #suspend} — a timed reveal. Sunlance uses this.</li>
 *   <li>{@link #forbid} — an open-ended ban, for Lux's Unveiled curse: while you carry Lux you cannot
 *       become invisible by any means.</li>
 * </ul>
 *
 * <p>Call sites stay to one guard line each. This class does not itself remove invisibility; it answers
 * "may this player be invisible right now", and the owning system does the rest. That keeps Sculk's
 * packet path — which is shared and fragile — structurally untouched.
 */
public final class Visibility {

    /** Player -> epoch-millis their forced reveal ends. */
    private static final Map<UUID, Long> suspendedUntil = new HashMap<>();
    /** Players who may never be invisible while this holds. */
    private static final Set<UUID> forbidden = new HashSet<>();

    private Visibility() {
    }

    // ==============================================================================================
    //  Timed reveal
    // ==============================================================================================

    /**
     * Forces a player visible for {@code ticks}, whatever made them invisible.
     *
     * <p>Strips the vanilla effect immediately; the packet-based sources stop re-applying on their next
     * pass because they consult {@link #isSuspended}. Extending an existing reveal never shortens it.
     */
    public static void suspend(Player target, int ticks) {
        if (target == null || ticks <= 0) return;
        UUID id = target.getUniqueId();
        long until = System.currentTimeMillis() + ticks * 50L;
        suspendedUntil.merge(id, until, Math::max);

        try {
            target.removePotionEffect(PotionEffectType.INVISIBILITY);
        } catch (Exception ignored) {
            // The packet sources are handled by their own guards; this is only the vanilla one.
        }
    }

    /** @return whether this player is inside a forced-reveal window, or banned from invisibility. */
    public static boolean isSuspended(UUID id) {
        if (id == null) return false;
        if (forbidden.contains(id)) return true;

        Long until = suspendedUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            suspendedUntil.remove(id);
            return false;
        }
        return true;
    }

    public static boolean isSuspended(Player player) {
        return player != null && isSuspended(player.getUniqueId());
    }

    /** @return milliseconds left on a timed reveal, or 0. Ignores {@link #forbid}, which has no end. */
    public static long remainingMs(UUID id) {
        Long until = suspendedUntil.get(id);
        if (until == null) return 0L;
        return Math.max(0L, until - System.currentTimeMillis());
    }

    // ==============================================================================================
    //  Standing ban (Lux's Unveiled curse)
    // ==============================================================================================

    /**
     * Bans a player from invisibility until {@link #allow}.
     *
     * <p>Driven by a passive task rather than an event, so it is self-correcting: a player who logs in
     * already carrying Lux is forbidden on the next pass without anything having to fire.
     */
    public static void forbid(UUID id) {
        if (id != null) forbidden.add(id);
    }

    public static void allow(UUID id) {
        if (id != null) forbidden.remove(id);
    }

    public static boolean isForbidden(UUID id) {
        return id != null && forbidden.contains(id);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    /** Drops every record for one player. Quit, death and world change all route here. */
    public static void clear(UUID id) {
        if (id == null) return;
        suspendedUntil.remove(id);
        forbidden.remove(id);
    }

    /**
     * Clears everything and un-bans every online player.
     *
     * <p>Called from {@code onDisable}. A ban that outlived the plugin would be invisible in every
     * sense: nothing left running would explain why a player could not turn invisible.
     */
    public static void clearAll() {
        suspendedUntil.clear();
        forbidden.clear();
    }

    /** @return how many players are currently revealed or banned. For {@code /hexdebug}. */
    public static int trackedCount() {
        return suspendedUntil.size() + forbidden.size();
    }

    /** Drops lapsed reveals so the map cannot grow across a long uptime. */
    public static void sweep() {
        long now = System.currentTimeMillis();
        suspendedUntil.values().removeIf(until -> now >= until);
        forbidden.removeIf(id -> Bukkit.getPlayer(id) == null);
    }
}
