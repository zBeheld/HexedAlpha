package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The two-player bond behind Vinculum, and the only state in the plugin shared between two players.
 *
 * <p><b>Stored on both players, not in one map.</b> A bond has to survive a restart even when one
 * partner is offline, and it has to survive the holder leaving while the partner stays. Writing it to
 * both players' PDC means either side can be loaded independently and still know who they are bonded
 * to; an in-memory map alone would lose the bond on every restart, and a single-sided write would
 * leave the other player bonded to nobody.
 *
 * <p>The cost of storing it twice is that the two copies can disagree, which is what {@link
 * #partnerOf} guards against: a bond is only honoured when the partner's own record points back.
 * A one-sided record is treated as broken and cleaned up on sight.
 */
public final class PactStore {

    /** The bonded partner's UUID, as a string. */
    private static final NamespacedKey PARTNER = new NamespacedKey("hexedalpha", "pact_partner");

    /** In-memory mirror, so the hot paths never read persistent data. */
    private static final Map<UUID, UUID> BONDS = new HashMap<>();
    /** Players barred from bonding, and when the bar lifts. */
    private static final Map<UUID, Long> LOCKOUT = new HashMap<>();

    private PactStore() {
    }

    // ==============================================================================================
    //  Reading
    // ==============================================================================================

    /**
     * @return the player's bonded partner, or {@code null}
     *
     * <p>Only returns a partner whose own record points back. A half-written bond, from a crash
     * between the two writes, is silently dropped rather than honoured on one side.
     */
    public static UUID partnerOf(UUID id) {
        if (id == null) return null;
        UUID partner = BONDS.get(id);
        if (partner == null) return null;

        UUID back = BONDS.get(partner);
        if (back == null || !back.equals(id)) {
            // Dangling: the other side no longer agrees. Drop ours.
            BONDS.remove(id);
            writePartner(id, null);
            return null;
        }
        return partner;
    }

    public static boolean isBonded(UUID id) {
        return partnerOf(id) != null;
    }

    /** @return whether this player may enter a pact right now. */
    public static boolean canBond(UUID id) {
        if (id == null) return false;
        if (isBonded(id)) return false;
        Long until = LOCKOUT.get(id);
        if (until == null) return true;
        if (System.currentTimeMillis() >= until) {
            LOCKOUT.remove(id);
            return true;
        }
        return false;
    }

    /** @return milliseconds left on a lockout, or 0. */
    public static long lockoutRemaining(UUID id) {
        Long until = LOCKOUT.get(id);
        if (until == null) return 0L;
        return Math.max(0L, until - System.currentTimeMillis());
    }

    // ==============================================================================================
    //  Writing
    // ==============================================================================================

    /** Bonds two players, writing the record on both sides. */
    public static void bond(UUID a, UUID b) {
        if (a == null || b == null || a.equals(b)) return;
        BONDS.put(a, b);
        BONDS.put(b, a);
        writePartner(a, b);
        writePartner(b, a);
    }

    /**
     * Ends a bond from either side, clearing both records.
     *
     * <p>Takes the side that is breaking it and resolves the partner itself, so a caller never has
     * to know both ids to end a pact cleanly.
     */
    public static UUID breakBond(UUID id) {
        if (id == null) return null;
        UUID partner = BONDS.remove(id);
        writePartner(id, null);
        if (partner != null) {
            BONDS.remove(partner);
            writePartner(partner, null);
        }
        return partner;
    }

    /** Bars a player from bonding for a while. */
    public static void lockout(UUID id, long millis) {
        if (id == null || millis <= 0) return;
        LOCKOUT.put(id, System.currentTimeMillis() + millis);
    }

    // ==============================================================================================
    //  Persistence
    // ==============================================================================================

    /**
     * Loads a joining player's bond into the mirror.
     *
     * <p>Called on join. The partner may be offline, which is why the record is read from PDC rather
     * than looked up on a live player.
     */
    public static void load(Player player) {
        if (player == null) return;
        try {
            String raw = player.getPersistentDataContainer().get(PARTNER, PersistentDataType.STRING);
            if (raw == null || raw.isBlank()) {
                BONDS.remove(player.getUniqueId());
                return;
            }
            UUID partner = UUID.fromString(raw);
            BONDS.put(player.getUniqueId(), partner);

            // Pull the partner's side in too, so partnerOf can verify agreement even while they are
            // offline. An OfflinePlayer's PDC is readable in Paper.
            if (!BONDS.containsKey(partner)) {
                UUID back = readPartner(partner);
                if (back != null) BONDS.put(partner, back);
            }
        } catch (Exception ignored) {
            // A corrupt record is dropped rather than failing the join.
            BONDS.remove(player.getUniqueId());
        }
    }

    /**
     * Writes a player's side of the bond.
     *
     * <p><b>Only an online player can be written.</b> {@code OfflinePlayer#getPersistentDataContainer}
     * returns a read-only {@code PersistentDataContainerView}, so there is no way to edit an offline
     * player's data through the API.
     *
     * <p>That is survivable because of the agreement rule. If A breaks the bond while B is offline,
     * A's record is cleared and B's is left stale; when B next joins, {@link #load} reads B's stale
     * record, {@link #partnerOf} sees that A no longer points back, and B's record is cleared then,
     * while B is online and writable. The bond is never honoured in the meantime.
     */
    private static void writePartner(UUID id, UUID partner) {
        try {
            Player online = Bukkit.getPlayer(id);
            if (online == null) return;   // offline: cleaned up on their next join, see above
            PersistentDataContainer pdc = online.getPersistentDataContainer();
            if (partner == null) {
                pdc.remove(PARTNER);
            } else {
                pdc.set(PARTNER, PersistentDataType.STRING, partner.toString());
            }
        } catch (Exception ignored) {
            // The mirror still holds the bond this session; only persistence is lost.
        }
    }

    /**
     * Reads a player's side of the bond, online or not.
     *
     * <p>Reading an offline player works through the read-only view, which is what lets {@link
     * #partnerOf} verify agreement while the partner is away.
     */
    private static UUID readPartner(UUID id) {
        try {
            String raw;
            Player online = Bukkit.getPlayer(id);
            if (online != null) {
                raw = online.getPersistentDataContainer().get(PARTNER, PersistentDataType.STRING);
            } else {
                OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
                raw = offline.getPersistentDataContainer().get(PARTNER, PersistentDataType.STRING);
            }
            return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
        } catch (Throwable ignored) {
            return null;   // unreadable or unavailable on this implementation
        }
    }

    /** Clears the in-memory mirror. Called on disable; the PDC records stay. */
    public static void clearAll() {
        BONDS.clear();
        LOCKOUT.clear();
    }

    public static int bondedCount() {
        return BONDS.size();
    }
}
