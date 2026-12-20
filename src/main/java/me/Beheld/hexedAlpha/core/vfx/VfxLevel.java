package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.HexConfig;

/**
 * How important an effect is, which decides three things at once: how far it is sent, whether it
 * overrides the client's particle setting, and what gets dropped first when the server is busy.
 *
 * <p>This exists because a single global particle cap cannot tell the difference between a passive
 * identity aura and a meteor landing. Under load the old cap dropped whichever happened to draw
 * last, so a busy tick could silently delete the one effect a player needed to see. Levels make the
 * priority explicit: ambient decoration yields, casts yield only after that, and a major impact is
 * never dropped.
 *
 * <ul>
 *   <li>{@link #AMBIENT} — idle decoration: identity auras, resource tells, curse hints. Never
 *       forced, shortest range, and capped to a fraction of the per-tick budget.</li>
 *   <li>{@link #CAST} — someone did something. Forced, so it survives a client set to "decreased".</li>
 *   <li>{@link #MAJOR} — the moment an ability resolves. Forced, longest range, never dropped.</li>
 * </ul>
 *
 * <p>Both accessors read {@link HexConfig} on every call rather than caching, so {@code /hexreload}
 * applies mid-session like every other tunable in this plugin.
 */
public enum VfxLevel {

    AMBIENT,
    CAST,
    MAJOR;

    /**
     * Whether to set the {@code force} flag on the spawn.
     *
     * <p>Paper documents the flag as showing the particle "further away from the player and to
     * players using any vanilla client particle settings". That second half is the important one: a
     * player on "decreased" particles otherwise sees a fraction of what was sent, which is a large
     * part of why abilities read as invisible to some players and not others.
     *
     * <p>{@link #AMBIENT} never forces, so idle decoration still respects a player's choice to turn
     * particles down.
     */
    public boolean force() {
        if (this == AMBIENT) return false;
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.vfxForceVisibleCasts();
    }

    /** How far away this level is sent, in blocks. Beyond this, receivers are not included. */
    public double viewDistance() {
        double def = switch (this) {
            case AMBIENT -> 24.0;
            case CAST -> 48.0;
            case MAJOR -> 96.0;
        };
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        return cfg.vfxViewDistance(name().toLowerCase(java.util.Locale.ROOT), def);
    }
}
