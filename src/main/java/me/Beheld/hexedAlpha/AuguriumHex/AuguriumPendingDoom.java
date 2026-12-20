package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/**
 * A Doom owed by a player who logged out before it could collect.
 *
 * <p><b>The anti-dodge.</b> Doom kills the marked target when the caster dies, so without this the
 * counterplay to being marked is to quit: log out, wait for the caster to die, come back untouched.
 *
 * <p><b>Two records, not one, and the API forces it.</b> The obvious design is a single note on the
 * target saying "you owe a death", written when the caster dies. That cannot be done: the case
 * worth defending against is precisely the one where the target is <b>offline</b> at that moment,
 * and {@code OfflinePlayer#getPersistentDataContainer} returns a read-only
 * {@code PersistentDataContainerView}. There is no way to write to an absent player. An offline
 * container can be <i>read</i>, though, which is what makes the split work:
 *
 * <ul>
 *   <li><b>On the target, at their logout</b> while a Doom is on them: who marked them, and when
 *       that Doom runs out. Written while they are still online, so it is writable, and before it is
 *       owed, so it is only a claim ticket rather than a sentence.
 *   <li><b>On the caster, at their death</b> while a Doom of theirs is live on an absent target: the
 *       moment they died. The caster is by definition online when they die, so this is writable too.
 * </ul>
 *
 * <p>On the target's next join, their own ticket names the caster, the caster's record is read
 * whether or not they are online, and the doom collects only if that death falls inside the window
 * the ticket recorded. Neither half alone does anything, which is what stops a stale record from
 * killing someone who was never actually doomed.
 *
 * <p><b>It expires.</b> A doom waiting a day is no longer a fight anyone remembers, and an unbounded
 * one would mean a player who stopped playing for a month logging in to die. The window is
 * {@code pending-expiry-hours}, read at delivery rather than at write time, so an owner who shortens
 * it releases the tickets already stored.
 */
final class AuguriumPendingDoom {

    /** On the TARGET: the caster who marked them, as a UUID string. */
    private static final NamespacedKey TICKET_CASTER =
            new NamespacedKey("hexedalpha", "augurium_doom_ticket");
    /** On the TARGET: when the Doom that marked them would have run out. */
    private static final NamespacedKey TICKET_UNTIL =
            new NamespacedKey("hexedalpha", "augurium_doom_ticket_until");
    /** On the TARGET: when the ticket was written, for the expiry window. */
    private static final NamespacedKey TICKET_AT =
            new NamespacedKey("hexedalpha", "augurium_doom_ticket_at");

    /** On the CASTER: when they last died owing a doom to an absent target. */
    private static final NamespacedKey CASTER_DIED_AT =
            new NamespacedKey("hexedalpha", "augurium_doom_died_at");

    private static final int DEFAULT_EXPIRY_HOURS = 24;

    private AuguriumPendingDoom() {
    }

    private static long expiryMillis() {
        HexConfig cfg = HexConfig.get();
        int hours = cfg == null ? DEFAULT_EXPIRY_HOURS
                : cfg.integer("augurium", "doom", "pending-expiry-hours", DEFAULT_EXPIRY_HOURS);
        return Math.max(1L, hours) * 3_600_000L;
    }

    // ==============================================================================================
    //  Writing, both halves
    // ==============================================================================================

    /**
     * The target's half, written when a doomed player logs out.
     *
     * @param doomEndsAt when the Doom on them would lapse, in epoch millis
     */
    static void writeTicket(Player target, UUID casterId, long doomEndsAt) {
        if (target == null || casterId == null) return;
        try {
            PersistentDataContainer pdc = target.getPersistentDataContainer();
            pdc.set(TICKET_CASTER, PersistentDataType.STRING, casterId.toString());
            pdc.set(TICKET_UNTIL, PersistentDataType.LONG, doomEndsAt);
            pdc.set(TICKET_AT, PersistentDataType.LONG, System.currentTimeMillis());
        } catch (Exception ignored) {
            // A ticket that cannot be written is a doom that gets dodged. Nothing else breaks.
        }
    }

    /** The caster's half, written when they die owing a doom to a target who is not here. */
    static void writeCasterDeath(Player caster) {
        if (caster == null) return;
        try {
            caster.getPersistentDataContainer()
                    .set(CASTER_DIED_AT, PersistentDataType.LONG, System.currentTimeMillis());
        } catch (Exception ignored) {
            // As above.
        }
    }

    // ==============================================================================================
    //  Collecting
    // ==============================================================================================

    /**
     * @return the caster owed this player's death, or {@code null} if nothing is owed
     *
     * <p>Clears a ticket that has expired or that no matching death backs, so a join never has to
     * decide twice and a stale ticket cannot accumulate.
     */
    static UUID collect(Player target) {
        if (target == null) return null;
        try {
            PersistentDataContainer pdc = target.getPersistentDataContainer();
            String raw = pdc.get(TICKET_CASTER, PersistentDataType.STRING);
            if (raw == null || raw.isBlank()) return null;

            Long writtenAt = pdc.get(TICKET_AT, PersistentDataType.LONG);
            Long until = pdc.get(TICKET_UNTIL, PersistentDataType.LONG);
            if (writtenAt == null || until == null
                    || System.currentTimeMillis() - writtenAt > expiryMillis()) {
                clearTicket(target);
                return null;
            }

            UUID casterId = UUID.fromString(raw);
            Long diedAt = readCasterDeath(casterId);
            // The death has to fall inside the Doom's own window. A caster who died an hour after
            // it lapsed owes nothing, and neither does one who died before it was ever cast.
            if (diedAt == null || diedAt < writtenAt || diedAt > until) {
                clearTicket(target);
                return null;
            }
            clearTicket(target);
            clearCasterDeath(casterId);
            return casterId;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** @return whether a ticket is sitting on this player, regardless of whether it will collect. */
    static boolean hasTicket(Player target) {
        if (target == null) return false;
        try {
            String raw = target.getPersistentDataContainer()
                    .get(TICKET_CASTER, PersistentDataType.STRING);
            return raw != null && !raw.isBlank();
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Reads the caster's death stamp, online or not.
     *
     * <p>The read-only offline view is enough here, and is the reason the caster's half lives on the
     * caster: a doom owed by someone who has since stopped playing still collects.
     */
    private static Long readCasterDeath(UUID casterId) {
        try {
            Player online = Bukkit.getPlayer(casterId);
            if (online != null) {
                return online.getPersistentDataContainer()
                        .get(CASTER_DIED_AT, PersistentDataType.LONG);
            }
            OfflinePlayer offline = Bukkit.getOfflinePlayer(casterId);
            return offline.getPersistentDataContainer().get(CASTER_DIED_AT, PersistentDataType.LONG);
        } catch (Throwable ignored) {
            return null;   // unreadable or unavailable on this implementation
        }
    }

    static void clearTicket(Player target) {
        if (target == null) return;
        try {
            PersistentDataContainer pdc = target.getPersistentDataContainer();
            pdc.remove(TICKET_CASTER);
            pdc.remove(TICKET_UNTIL);
            pdc.remove(TICKET_AT);
        } catch (Exception ignored) {
            // Already gone.
        }
    }

    /** Only clears an ONLINE caster's stamp; an absent one lapses with its own tickets. */
    private static void clearCasterDeath(UUID casterId) {
        try {
            Player online = Bukkit.getPlayer(casterId);
            if (online != null) online.getPersistentDataContainer().remove(CASTER_DIED_AT);
        } catch (Exception ignored) {
            // Already gone.
        }
    }
}
