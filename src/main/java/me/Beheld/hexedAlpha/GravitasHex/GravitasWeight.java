package me.Beheld.hexedAlpha.GravitasHex;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Weight: the enemy-side resource that sets a target up for the mace.
 *
 * <p><b>Bookkeeping only.</b> This class knows how many stacks a target carries, when each one
 * expires, and whether the target is currently Grounded. It never touches an attribute, cancels an
 * event or sends a message: the listener owns all of that, because Grounded is enforced through five
 * different event handlers and an attribute modifier that has to be cleaned up on six exit paths.
 * Keeping the counting separate is what makes the counting testable.
 *
 * <p><b>Stacks decay individually, not as a group.</b> Each stack carries its own expiry, held in a
 * queue ordered oldest-first, so hitting someone four times and walking away loses those four stacks
 * one at a time rather than refreshing them all on the last hit. A single shared timer would make
 * Weight a brand: five hits spread over a minute would ground a target just as surely as five hits in
 * a second, and every enemy you had ever fought would sit permanently one hit from a lockdown.
 *
 * <p><b>In memory, never in PDC.</b> Weight lasts seconds, applies to mobs as well as players, and a
 * player's persistent data is read-only while they are offline. There is nothing here worth
 * surviving a restart.
 */
final class GravitasWeight {

    /** Target id to the expiry time of each live stack, oldest first. */
    private final Map<UUID, Deque<Long>> stacks = new HashMap<>();
    /** Target id to when Grounded lifts. */
    private final Map<UUID, Long> groundedUntil = new HashMap<>();
    /**
     * Targets whose next incoming mace smash is worth more.
     *
     * <p>Armed when Grounded lands and removed by the smash that uses it, because the design is
     * "your <i>next</i> smash against a Grounded target", not "every smash while it lasts". A set
     * rather than a timer: the arming already has Grounded's own duration behind it.
     */
    private final Set<UUID> smashBonus = new HashSet<>();

    // ==============================================================================================
    //  Stacks
    // ==============================================================================================

    /**
     * Adds stacks and reports the new total.
     *
     * @param decayMs how long each added stack lives
     * @param max     the ceiling; stacks beyond it are not added rather than replacing older ones
     * @return the stack count after the addition
     */
    int add(UUID target, int count, int max, long decayMs) {
        if (target == null || count <= 0) return 0;
        Deque<Long> live = stacks.computeIfAbsent(target, k -> new ArrayDeque<>());
        prune(live);
        long expiry = System.currentTimeMillis() + Math.max(1L, decayMs);
        for (int i = 0; i < count && live.size() < Math.max(1, max); i++) {
            live.addLast(expiry);
        }
        return live.size();
    }

    /** @return the live stack count, expired stacks having been dropped. */
    int count(UUID target) {
        if (target == null) return 0;
        Deque<Long> live = stacks.get(target);
        if (live == null) return 0;
        prune(live);
        if (live.isEmpty()) {
            stacks.remove(target);
            return 0;
        }
        return live.size();
    }

    /** Drops every stack on a target, which is what reaching Grounded does. */
    void clearStacks(UUID target) {
        if (target != null) stacks.remove(target);
    }

    /** Oldest first, so the head is always the next to go. */
    private void prune(Deque<Long> live) {
        long now = System.currentTimeMillis();
        while (!live.isEmpty() && live.peekFirst() <= now) {
            live.removeFirst();
        }
    }

    // ==============================================================================================
    //  Grounded
    // ==============================================================================================

    /** @return whether this target is Grounded right now. Expired entries are dropped. */
    boolean isGrounded(UUID target) {
        if (target == null) return false;
        Long until = groundedUntil.get(target);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            groundedUntil.remove(target);
            return false;
        }
        return true;
    }

    /** @return the whole seconds of Grounded left, or 0. */
    int groundedSecondsLeft(UUID target) {
        if (target == null) return 0;
        Long until = groundedUntil.get(target);
        if (until == null) return 0;
        long remaining = until - System.currentTimeMillis();
        return remaining <= 0 ? 0 : (int) Math.ceil(remaining / 1000.0);
    }

    /**
     * Grounds a target and arms the smash bonus against it.
     *
     * <p>Stacks are cleared here, so reaching the threshold is a spend rather than a state: a
     * Grounded target starts again from nothing and cannot be re-grounded by one more hit the moment
     * it wears off.
     */
    void ground(UUID target, long durationMs) {
        if (target == null) return;
        groundedUntil.put(target, System.currentTimeMillis() + Math.max(1L, durationMs));
        smashBonus.add(target);
        clearStacks(target);
    }

    /** @return whether a bonus was armed against this target, consuming it if so. */
    boolean consumeSmashBonus(UUID target) {
        return target != null && smashBonus.remove(target);
    }

    /** @return every target currently Grounded, for the listener's upkeep pass. */
    Set<UUID> grounded() {
        return new HashSet<>(groundedUntil.keySet());
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Forgets a single target entirely. */
    void forget(UUID target) {
        if (target == null) return;
        stacks.remove(target);
        groundedUntil.remove(target);
        smashBonus.remove(target);
    }

    void clearAll() {
        stacks.clear();
        groundedUntil.clear();
        smashBonus.clear();
    }
}
