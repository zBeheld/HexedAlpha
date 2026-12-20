package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who counts as having a hex's <b>passives</b>, which is no longer the same as holding it.
 *
 * <p>Vinculum's Borrowed Passive gives its holder every passive of the hex their partner is
 * holding. Rather than every hex learning about Vinculum, each one asks this class whether a player
 * should be treated as having its passives, and Vinculum is the only thing that ever writes here.
 *
 * <p><b>The hex supplies its own answer and this adds to it.</b> {@link #or} takes the result of
 * whatever check the hex already used, which is the reason it is shaped that way: "holding" is not
 * one thing across the plugin. Most hexes mean the main hand, Aegis means either hand, and several
 * gate different passives on holding versus merely carrying. A single generic replacement would
 * have quietly changed the rules of about a dozen passives while claiming to leave them alone.
 *
 * <p><b>Passives only.</b> Nothing here is consulted for casting an ability, for a curse or for
 * gaining a resource. A borrower has their partner's passives, not their kit: they cannot cast, they
 * are not cursed by a hex they do not hold, and their own Heat, Blood, Mass and Coin stay at zero
 * because the hooks that feed those are not passives. {@code docs/VINCULUM_PASSIVE_TABLE.md} records
 * the decision for every passive in the plugin, including the ones that cannot transfer.
 *
 * <p><b>Removal comes for free wherever a hex reconciles both directions.</b> A passive task that
 * walks the online players and applies or strips according to its gate will, once the gate routes
 * through here, strip a borrower the moment the borrow ends. That is the difference between this
 * being a one-line change per hex and being a rewrite of every one of them, and it held for all 22:
 * the three hexes that keep cached holder sets (Gravitas, Lux, Pallor) all rebuild them from a full
 * scan, so there was no set this class needed to expose.
 */
public final class PassiveShare {

    /**
     * Borrower id to the hex id they are borrowing.
     *
     * <p>One map, not two. A reverse index of hex id to borrowers was written first, for passive
     * tasks that iterate a cached set of holders rather than every online player. No hex needed it:
     * Gravitas, Lux and Pallor all rebuild their caches from a full scan, so widening the gate
     * inside that scan reaches borrowers for free. It was removed rather than left waiting for a
     * caller.
     */
    private static final Map<UUID, String> BORROWING = new ConcurrentHashMap<>();

    private PassiveShare() {
    }

    // ==============================================================================================
    //  Asking
    // ==============================================================================================

    /**
     * @param ownCheck   what the hex's own holder check said
     * @param player     the player being judged
     * @param hexId      the hex whose passives are in question
     * @return whether this player should be treated as having that hex's passives
     */
    public static boolean or(boolean ownCheck, Player player, String hexId) {
        return ownCheck || isBorrowing(player, hexId);
    }

    /** @return whether this player is borrowing that hex's passives through a pact. */
    public static boolean isBorrowing(Player player, String hexId) {
        if (player == null || hexId == null) return false;
        return isBorrowing(player.getUniqueId(), hexId);
    }

    private static boolean isBorrowing(UUID id, String hexId) {
        if (id == null || hexId == null) return false;
        String borrowed = BORROWING.get(id);
        return borrowed != null && borrowed.equalsIgnoreCase(hexId);
    }

    // ==============================================================================================
    //  Writing. Vinculum only.
    // ==============================================================================================

    /**
     * Records that a player is borrowing a hex's passives, or stops recording it.
     *
     * <p>One entry per borrower, so switching hex replaces rather than adds: the partner can change
     * weapon at any moment, and a player recorded under two hexes at once would have both sets of
     * passives until something noticed.
     *
     * @param hexId the hex now being borrowed, or {@code null} to stop borrowing
     * @return whether anything changed, so a caller can skip re-applying on the steady state
     */
    public static boolean setBorrowed(UUID id, String hexId) {
        if (id == null) return false;
        String next = hexId == null || hexId.isBlank() ? null : hexId.toLowerCase(Locale.ROOT);

        String previous = BORROWING.get(id);
        if (previous == null ? next == null : previous.equals(next)) return false;

        if (next == null) {
            BORROWING.remove(id);
        } else {
            BORROWING.put(id, next);
        }
        return true;
    }

    /** @return whether anything changed. */
    public static boolean clearBorrowed(UUID id) {
        return setBorrowed(id, null);
    }

    /** Drops every record. Called on disable; each hex strips its own modifiers separately. */
    public static void clearAll() {
        BORROWING.clear();
    }

    // ==============================================================================================
    //  The blacklist
    // ==============================================================================================

    /**
     * @return whether the owner has excluded one specific passive from being shared
     *
     * <p>Entries are {@code hexId.passiveKey}, so a server can stop Sculk's invisibility travelling
     * without switching off the rest of Sculk's table or the whole feature. Only consulted on the
     * passives that are strong enough to be worth the config read.
     */
    private static boolean blacklisted(String hexId, String passiveKey) {
        if (hexId == null || passiveKey == null) return false;
        try {
            HexConfig cfg = HexConfig.get();
            if (cfg == null) return false;
            List<String> list = cfg.stringList("vinculum", "borrowed", "borrow-blacklist", List.of());
            if (list.isEmpty()) return false;
            String wanted = (hexId + "." + passiveKey).toLowerCase(Locale.ROOT);
            for (String entry : list) {
                if (entry != null && entry.trim().toLowerCase(Locale.ROOT).equals(wanted)) {
                    return true;
                }
            }
            return false;
        } catch (Exception ignored) {
            // An unreadable blacklist shares, rather than silently switching passives off.
            return false;
        }
    }

    /**
     * The gate a shareable passive should use when it is strong enough to be blacklistable.
     *
     * @return whether the player has this passive, honouring the blacklist for borrowers only
     */
    public static boolean orUnlessBlacklisted(boolean ownCheck, Player player, String hexId,
                                              String passiveKey) {
        if (ownCheck) return true;
        if (!isBorrowing(player, hexId)) return false;
        return !blacklisted(hexId, passiveKey);
    }
}
