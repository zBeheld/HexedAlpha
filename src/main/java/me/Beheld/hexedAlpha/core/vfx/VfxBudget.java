package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;

/**
 * A per-server-tick particle budget, so many casters at once cannot flood clients and tank
 * frame-rate.
 *
 * <p>Two things changed from the original design, both of which were making effects worse rather
 * than cheaper:
 *
 * <p><b>It now counts particles, not calls.</b> The old cap charged one unit per
 * {@code spawnParticle} call regardless of that call's {@code count} field, so a call asking for 40
 * particles cost the same as one asking for 1. That made the cap both wrong and perverse: the cheap
 * dotted outlines the overhaul is replacing were charged at the same rate as a genuine burst, so the
 * budget actively discouraged the dense effects that read well.
 *
 * <p><b>It now knows what matters.</b> A single flat cap cannot distinguish an idle identity aura
 * from a meteor landing, so a busy tick could silently drop the one effect a player needed to react
 * to. {@link VfxLevel#AMBIENT} is dropped first and is additionally confined to a fraction of the
 * budget; {@link VfxLevel#CAST} yields next; {@link VfxLevel#MAJOR} is <b>never</b> dropped, because
 * an impact a player cannot see is a gameplay problem, not a performance one.
 *
 * <p>The counter resets whenever the server tick advances (via {@link
 * org.bukkit.Server#getCurrentTick()}), so callers never reset it. A cap of {@code 0} is unlimited.
 */
public final class VfxBudget {

    // --- Shared global cap --------------------------------------------------------------------

    private static int globalMax = 1200;
    private static int globalTick = -1;
    private static int globalSpent = 0;

    /** Per-level drop counters, for {@code /hexvfx budget}. Reset only by {@link #resetStats()}. */
    private static long droppedAmbient = 0;
    private static long droppedCast = 0;
    /** Kept for diagnostics: MAJOR is never refused, so a non-zero value here is a bug. */
    private static long droppedMajor = 0;
    private static long emitted = 0;
    /** Rolling high-water mark of particles emitted in a single tick. */
    private static int peakPerTick = 0;

    /** Sets the global per-tick particle cap ({@code <=0} = unlimited). Called on enable + reload. */
    public static void configureGlobal(int maxPerTick) {
        globalMax = Math.max(0, maxPerTick);
    }

    /** @return the configured global cap (0 = unlimited). */
    public static int globalCap() {
        return globalMax;
    }

    /** @return how many particles have been charged against the cap in the current tick. */
    public static int globalSpentThisTick() {
        rollGlobal();
        return globalSpent;
    }

    public static long droppedAmbient() {
        return droppedAmbient;
    }

    public static long droppedCast() {
        return droppedCast;
    }

    public static long droppedMajor() {
        return droppedMajor;
    }

    public static long emittedTotal() {
        return emitted;
    }

    public static int peakPerTick() {
        return peakPerTick;
    }

    /** Zeroes the drop/emit counters so a stress test can be measured from a clean slate. */
    public static void resetStats() {
        droppedAmbient = 0;
        droppedCast = 0;
        droppedMajor = 0;
        emitted = 0;
        peakPerTick = 0;
    }

    private static void rollGlobal() {
        int tick = Bukkit.getServer().getCurrentTick();
        if (tick != globalTick) {
            if (globalSpent > peakPerTick) peakPerTick = globalSpent;
            globalTick = tick;
            globalSpent = 0;
        }
    }

    /**
     * Asks permission to emit {@code count} particles at {@code level}, and charges them if granted.
     *
     * <p>A refusal is all-or-nothing rather than partial: emitting 3 of a requested 20 looks like a
     * glitch, whereas skipping the emit entirely just reads as a slightly thinner effect.
     *
     * @return whether the caller may spawn them this tick
     */
    public static boolean tryEmit(int count, VfxLevel level) {
        if (count <= 0) return false;
        rollGlobal();

        // A major impact is never refused. It is still charged, so the stats stay honest and
        // everything else on the tick yields around it.
        if (level == VfxLevel.MAJOR) {
            globalSpent += count;
            emitted += count;
            return true;
        }

        if (globalMax <= 0) { // unlimited
            globalSpent += count;
            emitted += count;
            return true;
        }

        int ceiling = globalMax;
        if (level == VfxLevel.AMBIENT) {
            // Ambient gets a slice of the budget, not the whole thing, so idle decoration can never
            // be the reason a cast goes undrawn.
            ceiling = (int) Math.max(1, globalMax * ambientShare());
        }

        if (globalSpent + count > ceiling) {
            if (level == VfxLevel.AMBIENT) droppedAmbient += count;
            else droppedCast += count;
            return false;
        }

        globalSpent += count;
        emitted += count;
        return true;
    }

    /** @return {@code vfx.budget.ambient-share}, clamped to a sane range. Read live for /hexreload. */
    private static double ambientShare() {
        HexConfig cfg = HexConfig.get();
        double share = cfg == null ? 0.25 : cfg.vfxAmbientShare();
        return Math.max(0.05, Math.min(1.0, share));
    }

    /**
     * Legacy single-particle check, kept so pre-overhaul call sites compile and behave unchanged.
     *
     * @deprecated prefer {@link #tryEmit(int, VfxLevel)}, which can charge a whole burst at once and
     *             states how important it is.
     */
    @Deprecated
    public static boolean tryGlobal() {
        return tryEmit(1, VfxLevel.CAST);
    }

    // --- Optional per-instance cap (one ability cast) -----------------------------------------

    private final int cap;
    private int tick = -1;
    private int spent = 0;

    /** @param cap max particles this instance may account per tick ({@code <=0} = unlimited). */
    public VfxBudget(int cap) {
        this.cap = cap;
    }

    /**
     * Accounts one particle against BOTH this instance's cap and the global cap.
     * @return true only if both caps permit it this tick.
     */
    public boolean tryConsume() {
        return tryConsume(1, VfxLevel.CAST);
    }

    /** Accounts {@code count} particles against both this instance's cap and the global cap. */
    public boolean tryConsume(int count, VfxLevel level) {
        int now = Bukkit.getServer().getCurrentTick();
        if (now != tick) {
            tick = now;
            spent = 0;
        }
        if (cap > 0) {
            if (spent + count > cap) return false;
            spent += count;
        }
        return tryEmit(count, level);
    }

    /** @return particles this instance has spent in the current tick. */
    public int spentThisTick() {
        int now = Bukkit.getServer().getCurrentTick();
        if (now != tick) return 0;
        return spent;
    }
}
