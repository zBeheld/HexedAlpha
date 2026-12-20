package me.Beheld.hexedAlpha.core;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A short rolling record of where a player was, and what state they were in, over the last few
 * seconds.
 *
 * <p>Built for Tempus's Rewind, which has to put a player back as they were rather than merely move
 * them: location, facing, health, burning and fall distance all have to come back together, or the
 * ability turns into a teleport that happens to heal.
 *
 * <p><b>Only players who are carrying a hex that needs it are sampled.</b> Buffering every online
 * player would mean a snapshot per player per sample for the entire server, almost all of it never
 * read. The owning listener decides who to {@link #sample} and this class simply stores what it is
 * given, which also means a second hex could share the buffer later without this class learning
 * anything about either of them.
 *
 * <p>The buffer is a true ring: once it holds {@code historySeconds} worth of samples, each new one
 * evicts the oldest. Nothing here persists, and everything for a player is dropped on world change,
 * death and quit, because a snapshot from another world or another life is not a place you can be
 * sent back to.
 */
public final class HexPositionHistory {

    /** One moment in a player's recent past. */
    public record Snapshot(Location location, double health, int fireTicks, float fallDistance,
                           long takenAtMillis) {
    }

    /** Sampling cadence, in ticks. Five is 4 samples a second: fine enough to rewind to. */
    public static final int DEFAULT_SAMPLE_INTERVAL_TICKS = 5;
    /** How much past to keep, in seconds. */
    public static final int DEFAULT_HISTORY_SECONDS = 6;

    private static final Map<UUID, Deque<Snapshot>> BUFFERS = new HashMap<>();

    private HexPositionHistory() {
    }

    /** @return how many samples make up {@code historySeconds} at the given cadence. */
    public static int capacityFor(int historySeconds, int sampleIntervalTicks) {
        int interval = Math.max(1, sampleIntervalTicks);
        return Math.max(1, (historySeconds * 20) / interval);
    }

    /**
     * Records the player's current state, evicting the oldest sample once the buffer is full.
     *
     * <p>The location is cloned. A {@link Location} handed out by Bukkit is a mutable object that the
     * caller may well go on to modify, and a buffer of aliased locations would quietly all become the
     * same place.
     */
    public static void sample(Player player, int capacity) {
        if (player == null || player.getWorld() == null) return;
        Deque<Snapshot> buffer = BUFFERS.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());

        buffer.addLast(new Snapshot(
                player.getLocation().clone(),
                player.getHealth(),
                player.getFireTicks(),
                player.getFallDistance(),
                System.currentTimeMillis()));

        int cap = Math.max(1, capacity);
        while (buffer.size() > cap) {
            buffer.pollFirst();
        }
    }

    /**
     * @return the oldest snapshot that is at least {@code secondsAgo} old, or {@code null} if the
     *         buffer does not reach back that far
     *
     * <p>Deliberately returns the <b>oldest</b> qualifying sample rather than the nearest one. The
     * player asked to go back five seconds; handing them a 5.2-second-old position is honest, whereas
     * silently giving them a 1-second-old one because that is all there is would make the ability
     * look broken in exactly the situation it matters, which is right after a fight started.
     */
    public static Snapshot at(UUID id, double secondsAgo) {
        Deque<Snapshot> buffer = BUFFERS.get(id);
        if (buffer == null || buffer.isEmpty()) return null;

        long cutoff = System.currentTimeMillis() - (long) (secondsAgo * 1000.0);
        Snapshot best = null;
        for (Snapshot s : buffer) {
            if (s.takenAtMillis() <= cutoff) {
                best = s;   // keep walking: later entries are newer, so this ends on the newest
            } else {        // sample that is still old enough
                break;
            }
        }
        return best;
    }

    /** @return the oldest sample held, or {@code null}. For reporting how far back a rewind can go. */
    public static Snapshot oldest(UUID id) {
        Deque<Snapshot> buffer = BUFFERS.get(id);
        return buffer == null ? null : buffer.peekFirst();
    }

    /** @return every held sample, oldest first. Used to draw the path a rewind travelled. */
    public static Iterable<Snapshot> all(UUID id) {
        Deque<Snapshot> buffer = BUFFERS.get(id);
        return buffer == null ? java.util.List.of() : new ArrayDeque<>(buffer);
    }

    public static int size(UUID id) {
        Deque<Snapshot> buffer = BUFFERS.get(id);
        return buffer == null ? 0 : buffer.size();
    }

    /** Drops one player's history. Quit, death and world change all route here. */
    public static void clear(UUID id) {
        if (id != null) BUFFERS.remove(id);
    }

    /** Drops every buffer. Called on disable and from {@code /hexreload}. */
    public static void clearAll() {
        BUFFERS.clear();
    }

    /** @return how many players are being buffered. For {@code /hexdebug}. */
    public static int trackedCount() {
        return BUFFERS.size();
    }
}
