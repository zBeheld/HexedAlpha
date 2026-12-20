package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Plays {@link AbilitySounds} cues with per-play pitch variation and range scaled by {@link VfxLevel}.
 *
 * <p>{@link AbilitySounds} already does the hard part well: a {@link AbilitySounds.Cue} is a stack of
 * layers (a thematic body from the hex's family, a physical transient, a universal whoosh accent),
 * delayed layers are scheduled, and an unknown sound id plays nothing rather than throwing. This
 * class deliberately adds only the two things that layer was missing, and routes everything else
 * straight through it.
 *
 * <p><b>Pitch jitter.</b> Identical samples played at an identical pitch fuse into one sound the ear
 * stops hearing as an event. A few percent of random detune per play is the standard trick for
 * making a repeated cue keep landing, and it costs nothing.
 *
 * <p><b>Range by level.</b> Minecraft derives a sound's audible radius from its volume (roughly 16
 * blocks per unit), so volume is the only range control available. An ambient tell should not carry
 * across a field, and a meteor should carry further than a footstep, so each level scales volume
 * accordingly. A major cue is deliberately allowed above 1.0 for exactly that reason.
 */
public final class SoundStack {

    /** Fraction of random detune applied per play, each way. */
    private static final float PITCH_JITTER = 0.05f;

    private SoundStack() {
    }

    /** Volume multiplier for a level. Doubles as the audible-range control. */
    private static float gain(VfxLevel level) {
        return switch (level) {
            case AMBIENT -> 0.45f;
            case CAST -> 1.0f;
            case MAJOR -> 1.4f;
        };
    }

    private static float jitter(float pitch) {
        float f = 1.0f + (ThreadLocalRandom.current().nextFloat() * 2f - 1f) * PITCH_JITTER;
        // Minecraft clamps pitch to [0.5, 2.0]; clamping here keeps the intended sound.
        return Math.max(0.5f, Math.min(2.0f, pitch * f));
    }

    // ==============================================================================================
    //  Playing
    // ==============================================================================================

    /** Plays a cue at a location, attenuated for the level and detuned per layer. */
    public static void play(Location loc, VfxLevel level, AbilitySounds.Cue cue) {
        if (loc == null || cue == null) return;
        play(loc, level, cue.layers());
    }

    /** Plays loose layers at a location, attenuated for the level and detuned per layer. */
    public static void play(Location loc, VfxLevel level, AbilitySounds.Layer... layers) {
        if (loc == null || layers == null) return;
        play(loc, level, java.util.Arrays.asList(layers));
    }

    private static void play(Location loc, VfxLevel level, java.util.List<AbilitySounds.Layer> layers) {
        if (loc.getWorld() == null) return;
        float g = gain(level);
        for (AbilitySounds.Layer l : layers) {
            if (l == null) continue;
            AbilitySounds.Layer tuned = new AbilitySounds.Layer(
                    l.sound(), l.volume() * g, jitter(l.pitch()), l.delayTicks());
            new AbilitySounds.Cue(tuned).playAt(loc);
        }
    }

    /** Plays a cue to one player only (client-local), attenuated and detuned the same way. */
    public static void playTo(Player player, VfxLevel level, AbilitySounds.Cue cue) {
        if (player == null || cue == null) return;
        float g = gain(level);
        for (AbilitySounds.Layer l : cue.layers()) {
            if (l == null) continue;
            new AbilitySounds.Cue(new AbilitySounds.Layer(
                    l.sound(), l.volume() * g, jitter(l.pitch()), l.delayTicks())).playTo(player);
        }
    }

    /**
     * A three-part stack for a cast: body, transient, tail.
     *
     * <p>The shape the overhaul asks every ability to use. The body carries the hex's identity, the
     * transient is the moment of contact, and the tail is what stops the cue ending abruptly. Any
     * part may be {@code null}.
     *
     * @param tailDelay ticks to hold the tail back by, so it reads as a decay rather than a chord
     */
    public static void stack(Location loc, VfxLevel level, AbilitySounds.Layer body,
                             AbilitySounds.Layer transient_, AbilitySounds.Layer tail, int tailDelay) {
        if (loc == null) return;
        if (body != null) play(loc, level, body);
        if (transient_ != null) play(loc, level, transient_);
        if (tail != null) {
            play(loc, level, new AbilitySounds.Layer(
                    tail.sound(), tail.volume(), tail.pitch(), Math.max(0, tailDelay)));
        }
    }
}
