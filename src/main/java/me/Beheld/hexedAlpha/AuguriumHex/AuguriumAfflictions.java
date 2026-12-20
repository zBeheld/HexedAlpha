package me.Beheld.hexedAlpha.AuguriumHex;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Who has been afflicted by whom, for the Ill Omen passive.
 *
 * <p><b>Tracked explicitly rather than read off potion effects, and that is the whole point of this
 * class.</b> Ill Omen says "foes <i>you</i> have slowed or blinded". Slowness and Blindness come
 * from a dozen other places: a witch, a cave spider, an ally's splash potion, another hex. Asking
 * {@code hasPotionEffect(SLOWNESS)} would hand the Omen holder a free 10% on anyone a mob happened
 * to slow, and would also lose the attribution the passive is defined in terms of.
 *
 * <p>So each entry is a target, the caster who afflicted them, and when it lapses. One entry per
 * caster per target, refreshed by a later affliction from the same caster.
 *
 * <p>In memory only, by design: an affliction lasts three seconds at the shipped numbers, and a
 * restart that forgot one costs nothing. Nothing here grants or removes an effect; it only records
 * who is responsible for one.
 */
final class AuguriumAfflictions {

    /** target id to (caster id to expiry in millis). */
    private final Map<UUID, Map<UUID, Long>> byTarget = new HashMap<>();

    /**
     * Records that {@code caster} afflicted {@code target} for {@code durationMillis}.
     *
     * <p>Takes the longer of the existing and the new expiry rather than overwriting, so a second
     * dagger landing with a shorter effect cannot cut the first one short.
     */
    void mark(UUID target, UUID caster, long durationMillis) {
        if (target == null || caster == null || durationMillis <= 0) return;
        long until = System.currentTimeMillis() + durationMillis;
        Map<UUID, Long> casters = byTarget.computeIfAbsent(target, key -> new HashMap<>());
        Long existing = casters.get(caster);
        if (existing == null || existing < until) casters.put(caster, until);
    }

    /** @return whether this caster currently has an affliction on this target. */
    boolean afflictedBy(UUID target, UUID caster) {
        if (target == null || caster == null) return false;
        Map<UUID, Long> casters = byTarget.get(target);
        if (casters == null) return false;
        Long until = casters.get(caster);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            casters.remove(caster);
            if (casters.isEmpty()) byTarget.remove(target);
            return false;
        }
        return true;
    }

    /** @return whether anyone at all currently has an affliction on this target. */
    boolean afflicted(UUID target) {
        if (target == null) return false;
        Map<UUID, Long> casters = byTarget.get(target);
        if (casters == null || casters.isEmpty()) return false;
        long now = System.currentTimeMillis();
        casters.entrySet().removeIf(e -> e.getValue() <= now);
        if (casters.isEmpty()) {
            byTarget.remove(target);
            return false;
        }
        return true;
    }

    /** Forgets everything about one target. Called when they die or leave. */
    void forget(UUID target) {
        if (target != null) byTarget.remove(target);
    }

    /** Forgets every affliction applied BY one caster, wherever it landed. */
    void forgetCaster(UUID caster) {
        if (caster == null) return;
        byTarget.values().forEach(casters -> casters.remove(caster));
        byTarget.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    /** Drops expired entries. Called from the hex's sweep so the map cannot grow unbounded. */
    void prune() {
        long now = System.currentTimeMillis();
        byTarget.values().forEach(casters -> casters.entrySet().removeIf(e -> e.getValue() <= now));
        byTarget.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    void clear() {
        byTarget.clear();
    }

    /** @return the live target ids, for the drip VFX. A copy, since the caller may afflict more. */
    java.util.Set<UUID> targets() {
        prune();
        return java.util.Set.copyOf(byTarget.keySet());
    }
}
