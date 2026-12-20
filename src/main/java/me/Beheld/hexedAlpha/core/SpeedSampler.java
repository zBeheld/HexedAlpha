package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Measures how fast a player is actually moving, in blocks per second.
 *
 * <p>Built for Hasta, whose damage comes from real speed rather than from a flag saying "you are on a
 * horse". That makes one implementation work for horses, nautilus mounts, minecarts, boats, elytra
 * and a plain sprint, with no per-vehicle special cases.
 *
 * <p><b>It samples the root vehicle, not the player.</b> A player sitting in a minecart has almost no
 * velocity of their own: the cart is what is moving. {@link #rootVehicle} walks the vehicle chain to
 * the outermost one, so a player in a boat on a cart still measures correctly.
 *
 * <p><b>It measures position change, not {@code getVelocity()}.</b> Velocity for a passenger is
 * unreliable and for some vehicles is simply not updated server-side; the distance actually travelled
 * between two ticks is ground truth. The cost is that it needs a per-tick task, which is why only a
 * cached holder set is sampled rather than every online player.
 *
 * <p>A teleport would otherwise register as enormous speed, so {@link #forget} is called on quit,
 * world change and teleport and the window restarts.
 */
public final class SpeedSampler {

    /** Ticks in the moving average. Five is a quarter second: responsive without being jumpy. */
    private static final int WINDOW_TICKS = 5;
    /** A single-tick jump beyond this many blocks is treated as a teleport and discarded. */
    private static final double TELEPORT_BLOCKS = 8.0;

    /** Players being sampled. Owned by the hex that wants the data. */
    private static final Set<UUID> WATCHED = new HashSet<>();
    /** Recent per-tick distances, oldest first. */
    private static final Map<UUID, Deque<Double>> SAMPLES = new HashMap<>();
    /** Where each watched player's root vehicle was last tick. */
    private static final Map<UUID, Location> LAST = new HashMap<>();

    private static BukkitTask task;

    private SpeedSampler() {
    }

    // ==============================================================================================
    //  Lifecycle
    // ==============================================================================================

    /** Starts the sampling task. Idempotent, so a reload cannot end up with two. */
    public static void start(Plugin plugin) {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, SpeedSampler::tick, 1L, 1L);
    }

    public static void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        WATCHED.clear();
        SAMPLES.clear();
        LAST.clear();
    }

    /** Begins sampling a player. Safe to call every pass; a second call is a no-op. */
    public static void watch(UUID id) {
        if (id != null) WATCHED.add(id);
    }

    /** Stops sampling a player and drops their window. */
    public static void unwatch(UUID id) {
        if (id == null) return;
        WATCHED.remove(id);
        SAMPLES.remove(id);
        LAST.remove(id);
    }

    /**
     * Discards a player's window without stopping the sampling.
     *
     * <p>Called on teleport and world change. Without it the jump would be measured as one tick of
     * enormous travel, and anything paying out on measured speed would read a teleport as a
     * sprint. Hasta's Momentum and its Inertia curse both depend on this discard.
     */
    public static void forget(UUID id) {
        if (id == null) return;
        SAMPLES.remove(id);
        LAST.remove(id);
    }

    public static int watchedCount() {
        return WATCHED.size();
    }

    // ==============================================================================================
    //  Sampling
    // ==============================================================================================

    private static void tick() {
        if (WATCHED.isEmpty()) return;

        for (UUID id : WATCHED.toArray(new UUID[0])) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline()) {
                forget(id);
                continue;
            }

            Location now = rootVehicle(player).getLocation();
            Location before = LAST.put(id, now.clone());
            if (before == null) continue;                       // first sample, nothing to compare
            if (before.getWorld() == null || !before.getWorld().equals(now.getWorld())) {
                forget(id);
                LAST.put(id, now.clone());
                continue;
            }

            double moved = before.distance(now);
            if (moved > TELEPORT_BLOCKS) {
                // A teleport, not a sprint. Drop the window rather than record a false burst.
                SAMPLES.remove(id);
                continue;
            }

            Deque<Double> window = SAMPLES.computeIfAbsent(id, k -> new ArrayDeque<>());
            window.addLast(moved);
            while (window.size() > WINDOW_TICKS) window.pollFirst();
        }
    }

    /** @return the outermost vehicle the player is riding, or the player themselves. */
    public static Entity rootVehicle(Player player) {
        Entity current = player;
        // Bounded, so a cyclic vehicle chain cannot hang the tick.
        for (int depth = 0; depth < 8; depth++) {
            Entity vehicle = current.getVehicle();
            if (vehicle == null) return current;
            current = vehicle;
        }
        return current;
    }

    /**
     * @return the player's speed in blocks per second, averaged over the window, or 0
     *
     * <p>Three-dimensional, so a dive on an elytra counts as the fast movement it is.
     */
    public static double blocksPerSecond(Player player) {
        if (player == null) return 0.0;
        Deque<Double> window = SAMPLES.get(player.getUniqueId());
        if (window == null || window.isEmpty()) return 0.0;

        double total = 0.0;
        for (double d : window) total += d;
        // blocks per tick, averaged, times 20 ticks per second.
        return (total / window.size()) * 20.0;
    }

    /** @return whether the player is riding anything. */
    public static boolean isMounted(Player player) {
        return player != null && player.getVehicle() != null;
    }
}
