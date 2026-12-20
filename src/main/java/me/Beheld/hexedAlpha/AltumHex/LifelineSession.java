package me.Beheld.hexedAlpha.AltumHex;

import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

/**
 * One live Lifeline tether: a caster, the ally they are shielding, and the task drawing it.
 *
 * <p>Deliberately a plain data holder. The tether's behaviour — redirecting damage, healing the
 * ally, deciding when it snaps — lives in {@link AltumHexListener}, because all of it is driven by
 * events the listener already receives. Splitting that logic across two classes would mean the
 * damage handler reaching into the session to mutate it anyway.
 */
public final class LifelineSession {

    final UUID casterId;
    final UUID allyId;
    private final int durationTicks;

    private BukkitTask task;
    private int elapsedTicks;
    private boolean ended;

    LifelineSession(UUID casterId, UUID allyId, int durationTicks) {
        this.casterId = casterId;
        this.allyId = allyId;
        this.durationTicks = durationTicks;
    }

    void setTask(BukkitTask task) {
        this.task = task;
    }

    /** Advances the clock by one task period. */
    void advance(int ticks) {
        elapsedTicks += ticks;
    }

    boolean isExpired() {
        return ended || elapsedTicks >= durationTicks;
    }

    boolean hasEnded() {
        return ended;
    }

    /** Cancels the task. Safe to call more than once; messaging is the listener's job. */
    void end() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
    }
}
