package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Plays VFX that happen <i>over time</i>, from one shared repeating task.
 *
 * <p>Before this existed, nearly every hex ability drew its effect in a single frame on the tick it
 * was cast. A ring appeared and vanished; it never expanded. That is the largest reason abilities
 * read as weaker here than in much simpler plugins: those plugins animate, and motion is most of
 * what the eye registers.
 *
 * <p><b>Why one task and not one per effect.</b> Scheduling a {@code runTaskTimer} per effect is the
 * obvious approach and the one the hexes currently use ad hoc. It costs a scheduler entry per live
 * effect, and every one of those is a separate place cleanup can be forgotten — which is exactly how
 * display entities leak. Here there is a single tick loop, one list, and one cancellation path, so
 * "clean up everything owned by this player" is a single call that cannot miss a case.
 *
 * <p><b>Clips cancel themselves.</b> A clip tied to an owner stops when that player quits, dies, or
 * changes world, and its {@code onEnd} still runs, so a clip that spawned display entities always
 * gets the chance to remove them. {@code /hexreload} and {@code onDisable} cancel everything the
 * same way.
 */
public final class VfxAnimator {

    /**
     * Thrown from a {@link Frame} to end its clip cleanly, right now.
     *
     * <p>Exists because the alternative is worse. An effect that finishes on a condition rather than
     * on a timer (a slam that ends when the caster lands, a thrown stone that ends when it hits)
     * needs a way out from inside the frame, and without a recognised signal the only options are an
     * ordinary exception, which the loop below correctly logs as a fault and would therefore spam the
     * console on every single landing, or a captured self-reference, which can run the cleanup twice
     * on the tick the timer also expires.
     *
     * <p>Carries no stack trace: it is control flow, not an error, and filling in a trace on every
     * projectile impact would be pure waste.
     */
    public static final class Stop extends RuntimeException {
        public Stop() {
            super(null, null, false, false);
        }
    }

    /** One frame of a clip. */
    public interface Frame {
        /**
         * @param tick     ticks elapsed, starting at 0
         * @param progress {@code tick / duration}, in {@code [0, 1)}
         */
        void onTick(int tick, double progress);
    }

    /** A running timed effect. Callers normally only keep this to {@link #cancel()} it early. */
    public static final class Clip {
        private final int duration;
        private final Frame frame;
        private final Runnable onEnd;
        private final UUID owner;
        private final VfxLevel level;
        private final UUID ownerWorld;

        private int tick;
        private boolean finished;
        /** Guards {@code onEnd} so it runs exactly once however the clip ends. */
        private boolean ended;

        private Clip(int duration, Frame frame, Runnable onEnd, UUID owner, VfxLevel level, UUID ownerWorld) {
            this.duration = duration;
            this.frame = frame;
            this.onEnd = onEnd;
            this.owner = owner;
            this.level = level;
            this.ownerWorld = ownerWorld;
        }

        public boolean isFinished() {
            return finished;
        }

        public VfxLevel level() {
            return level;
        }

        /** Ends the clip early. {@code onEnd} still runs, so cleanup is never skipped. */
        public void cancel() {
            if (finished) return;
            finished = true;
            runEnd();
        }

        private void runEnd() {
            if (ended) return;
            ended = true;
            if (onEnd == null) return;
            try {
                onEnd.run();
            } catch (Exception e) {
                warn("clip onEnd", e);
            }
        }
    }

    private static final List<Clip> clips = new ArrayList<>();
    private static Plugin plugin;
    private static BukkitTask task;

    private VfxAnimator() {
    }

    // ==============================================================================================
    //  Lifecycle
    // ==============================================================================================

    /** Starts the shared tick loop. Idempotent, so a reload cannot end up with two loops. */
    public static void start(Plugin owner) {
        plugin = owner;
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(owner, VfxAnimator::tickAll, 1L, 1L);
    }

    /** Cancels every live clip (running their {@code onEnd}) and stops the loop. */
    public static void stop() {
        cancelAll();
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /** Cancels every live clip but leaves the loop running. Used by {@code /hexreload}. */
    public static void cancelAll() {
        List<Clip> snapshot = new ArrayList<>(clips);
        clips.clear();
        for (Clip c : snapshot) {
            c.cancel();
        }
    }

    /** Cancels every clip owned by one player. Quit, death and world change all route here. */
    public static void cancelOwned(UUID owner) {
        if (owner == null) return;
        Iterator<Clip> it = clips.iterator();
        while (it.hasNext()) {
            Clip c = it.next();
            if (owner.equals(c.owner)) {
                it.remove();
                c.cancel();
            }
        }
    }

    /** @return live clip count, for {@code /hexvfx budget}. */
    public static int clipCount() {
        return clips.size();
    }

    // ==============================================================================================
    //  Playing clips
    // ==============================================================================================

    /**
     * Schedules a timed effect.
     *
     * <p><b>Cosmetic only. Clips may be dropped under budget, so never put gameplay in a clip.</b>
     * A non-{@link VfxLevel#MAJOR} clip is refused outright once the cap is reached, and an owned
     * clip is cancelled when its owner changes world. Gravitas learned this the hard way: Anchor's
     * landing detection, Orbit's projectile interception and the thrown stone's hit detection were
     * all written as clips, so in a busy fight the abilities silently did nothing while still
     * spending their cooldowns. Gameplay belongs in a session with its own task, as in
     * {@code GravitasOrbitSession} or {@code RimeguardSession}; those call into this layer for the
     * visuals, never the other way round.
     *
     * <p>Refused, returning {@code null}, if the clip cap is already reached — except for {@link
     * VfxLevel#MAJOR}, which is always admitted on the same reasoning as the particle budget: an
     * impact nobody can see is a gameplay bug.
     *
     * @param durationTicks how long to run; {@code <= 0} runs a single frame
     * @param owner         the player the effect belongs to, or {@code null} for an unowned effect
     * @param onEnd         cleanup, run exactly once however the clip ends. May be {@code null}.
     */
    public static Clip play(int durationTicks, UUID owner, VfxLevel level, Frame frame, Runnable onEnd) {
        if (frame == null) return null;
        int duration = Math.max(1, durationTicks);
        VfxLevel lvl = level == null ? VfxLevel.CAST : level;

        if (lvl != VfxLevel.MAJOR && clips.size() >= maxClips()) {
            return null;
        }

        UUID world = null;
        if (owner != null) {
            Player p = Bukkit.getPlayer(owner);
            if (p != null && p.getWorld() != null) world = p.getWorld().getUID();
        }

        Clip clip = new Clip(duration, frame, onEnd, owner, lvl, world);
        clips.add(clip);
        return clip;
    }

    /** Convenience overload for a clip with no cleanup step. */
    public static Clip play(int durationTicks, UUID owner, VfxLevel level, Frame frame) {
        return play(durationTicks, owner, level, frame, null);
    }

    private static int maxClips() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 256 : Math.max(8, cfg.vfxMaxClips());
    }

    // ==============================================================================================
    //  The loop
    // ==============================================================================================

    private static void tickAll() {
        if (clips.isEmpty()) return;

        Iterator<Clip> it = clips.iterator();
        while (it.hasNext()) {
            Clip c = it.next();

            if (c.finished) {
                it.remove();
                continue;
            }

            if (!ownerStillValid(c)) {
                it.remove();
                c.finished = true;
                c.runEnd();
                continue;
            }

            try {
                c.frame.onTick(c.tick, c.tick / (double) c.duration);
            } catch (Stop stop) {
                // The frame asked to finish. Not a fault, so no warning.
                it.remove();
                c.finished = true;
                c.runEnd();
                continue;
            } catch (Exception e) {
                // One bad frame must not take down the loop and every other hex's effects with it.
                warn("clip frame", e);
                it.remove();
                c.finished = true;
                c.runEnd();
                continue;
            }

            c.tick++;
            if (c.tick >= c.duration) {
                it.remove();
                c.finished = true;
                c.runEnd();
            }
        }
    }

    /**
     * @return whether an owned clip should keep running: the owner must still be online, alive, and
     *         in the world they started in. An unowned clip is always valid.
     */
    private static boolean ownerStillValid(Clip c) {
        if (c.owner == null) return true;
        Player p = Bukkit.getPlayer(c.owner);
        if (p == null || !p.isOnline() || p.isDead()) return false;
        if (c.ownerWorld != null && p.getWorld() != null
                && !c.ownerWorld.equals(p.getWorld().getUID())) {
            return false;
        }
        return true;
    }

    private static void warn(String what, Exception e) {
        if (plugin != null) {
            plugin.getLogger().log(Level.WARNING, "[vfx] " + what + " failed: " + e.getMessage(), e);
        }
    }

    // ==============================================================================================
    //  Easing
    // ==============================================================================================

    /** Fast out, slow in. The shape an expanding shockwave wants. */
    public static double easeOutCubic(double t) {
        double u = 1.0 - clamp01(t);
        return 1.0 - u * u * u;
    }

    /** Slow out, fast in. The shape a collapsing or charging effect wants. */
    public static double easeInQuad(double t) {
        double u = clamp01(t);
        return u * u;
    }

    /** A 0 to 1 to 0 ramp, for something that swells and settles. */
    public static double pulse(double t) {
        return Math.sin(Math.PI * clamp01(t));
    }

    private static double clamp01(double t) {
        return t < 0 ? 0 : Math.min(t, 1.0);
    }
}
