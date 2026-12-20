package me.Beheld.hexedAlpha.core.vfx;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Per-player particle/sound sender, so a windup telegraph or a private cue is shown only to the
 * caster (or a single victim) rather than the whole area.
 *
 * <p>Bukkit's {@link Player#spawnParticle} / {@link Player#playSound} are already client-local — they
 * transmit to that one player only — so per-player VFX needs no packet library. ProtocolLib is only
 * consulted (guarded like {@code SculkInvisibilityManager}) for the advanced case of hiding a shared
 * effect from other players; when absent, this class simply falls back to the client-local API, so it
 * is always safe to call.
 */
public final class PrivateVfx {

    private static final boolean PROTOCOL_LIB =
            Bukkit.getPluginManager().getPlugin("ProtocolLib") != null;

    private PrivateVfx() {
    }

    /** @return whether ProtocolLib is present (advanced per-player suppression available). */
    public static boolean hasProtocolLib() {
        return PROTOCOL_LIB;
    }

    /** Shows a palette-dust particle burst to a single player only. */
    public static void dust(Player player, Location loc, HexPalette palette, int count, double spread, float size) {
        player.spawnParticle(Particle.DUST_COLOR_TRANSITION, loc, count, spread, spread, spread, 0, palette.transition(size));
    }

    /** Shows a generic particle to a single player only. */
    public static void particle(Player player, Particle particle, Location loc, int count, double spread, double extra) {
        player.spawnParticle(particle, loc, count, spread, spread, spread, extra);
    }

    /**
     * Draws a line of palette dust <b>visible only to {@code viewer}</b>, running {@code length}
     * blocks from {@code from} along {@code direction}.
     *
     * <p>This is the private twin of {@link HexShapes#line}, which cannot be used for anything
     * secret: that one calls {@code world.spawnParticle} and so broadcasts to everyone in render
     * distance. Here every point goes through {@link Player#spawnParticle}, which transmits to that
     * one client only.
     *
     * <p>Takes a direction and a length rather than a destination, so a caller can point <i>toward</i>
     * something without drawing all the way to it.
     *
     * @param direction need not be normalized; a zero-length vector draws nothing
     */
    public static void line(Player viewer, Location from, Vector direction,
                            double length, int points, HexPalette palette, float size) {
        if (viewer == null || from == null || from.getWorld() == null || points <= 0) return;
        if (direction == null || direction.lengthSquared() < 1.0E-6) return;

        Particle.DustTransition dust = palette.transition(size);
        Vector step = direction.clone().normalize().multiply(length / points);
        Location point = from.clone();
        for (int i = 0; i < points; i++) {
            if (!VfxBudget.tryGlobal()) return; // per-tick particle cap hit — stop drawing this tick
            viewer.spawnParticle(Particle.DUST_COLOR_TRANSITION, point, 1, 0, 0, 0, 0, dust);
            point.add(step);
        }
    }

    /** Plays a sound to a single player only. */
    public static void sound(Player player, Sound sound, float volume, float pitch) {
        player.playSound(player.getLocation(), sound, volume, pitch);
    }
}
