package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * The shared "hit felt good" polish applied at the moment a hex ability lands damage: a bright flash
 * frame, a directional hurt-shake on the victim (the client's hurt tilt, aimed from the attacker), and
 * an optional brief FOV "kick" on the caster. Sized {@link Size#SMALL}/{@link Size#MEDIUM}/{@link
 * Size#LARGE} so a light proc and a meteor slam read differently.
 *
 * <p>All of it degrades gracefully — no resource pack or attribute support required — and the whole
 * system is gated by {@code vfx.impact.enabled} (FOV punch separately by {@code vfx.impact.fov-punch}).
 */
public final class Impact {

    /** Escalating intensity: a freeze proc is SMALL, a heavy blow MEDIUM, a meteor slam LARGE. */
    public enum Size {
        SMALL(1, 10, 0.08, 0.6, VfxLevel.CAST),
        MEDIUM(1, 20, 0.15, 1.0, VfxLevel.CAST),
        LARGE(2, 34, 0.25, 1.6, VfxLevel.MAJOR);

        final int flashes;
        final int shards;
        final double fovAmount;
        /** Radius of the ground scuff, in blocks. */
        final double crackRadius;
        /** A meteor landing must never be dropped by the budget; a freeze proc may be. */
        final VfxLevel level;

        Size(int flashes, int shards, double fovAmount, double crackRadius, VfxLevel level) {
            this.flashes = flashes;
            this.shards = shards;
            this.fovAmount = fovAmount;
            this.crackRadius = crackRadius;
            this.level = level;
        }
    }

    /** Identifies our transient FOV-punch attribute modifier so casts never stack or leak it. */
    private static final NamespacedKey FOV_KEY = new NamespacedKey("hexedalpha", "fov_punch");
    private static final int FOV_PUNCH_TICKS = 5;

    private Impact() {
    }

    /** Full impact at {@code victim}, attributed to {@code source} (may be null for task-driven hits). */
    public static void at(LivingEntity victim, Player source, Size size) {
        at(victim, source, size, null);
    }

    /**
     * Full impact at {@code victim}, drawn in a hex's colours.
     *
     * <p>Prefer this overload: a hit that reads as the hex that landed it is worth far more than a
     * generic white flash, and it costs one extra argument.
     *
     * @param palette the hex's identity, or {@code null} to fall back to a neutral white impact
     */
    public static void at(LivingEntity victim, Player source, Size size, HexPalette palette) {
        if (victim == null || victim.getWorld() == null) return;
        HexConfig cfg = HexConfig.get();
        if (cfg != null && !cfg.impactEnabled()) return;

        // Directional hurt-shake: aim the client's hurt tilt from the attacker toward the victim.
        float yaw = source != null
                ? yawFromTo(victim.getLocation(), source.getLocation())
                : victim.getLocation().getYaw();
        try {
            victim.playHurtAnimation(yaw);
        } catch (Throwable ignored) {
            // playHurtAnimation is Paper-only + version-sensitive; the flash below still lands.
        }

        try {
            flash(victim.getLocation().add(0, victim.getHeight() * 0.5, 0), size, palette);
        } catch (Exception ignored) {
            // The polish layer is never allowed to break the hit that triggered it.
        }

        if (source != null && (cfg == null || cfg.impactFovPunch())) {
            fovPunch(source, size);
        }
    }

    /**
     * A bright flash plus a shard burst at {@code loc}, scaled by {@code size}. No pack required.
     *
     * <p><b>The flash used to be silently broken.</b> {@link Particle#FLASH} takes an {@link
     * org.bukkit.Color} on 1.21.11 and requires it; this method passed no data at all. Because the
     * call sat outside the enclosing try/catch, a rejection took the {@code END_ROD} and {@code CRIT}
     * bursts on the following lines down with it, so the whole impact produced nothing. It is now
     * tinted to the hex and routed through {@link HexShapes#flash}, which charges the budget and
     * swallows a data rejection rather than propagating it.
     */
    private static void flash(Location loc, Size size, HexPalette palette) {
        World w = loc.getWorld();
        if (w == null) return;

        HexPalette p = palette;
        if (p == null) {
            // No hex supplied: Lux reads closest to a neutral white-gold impact.
            p = HexPalette.LUX;
        }

        HexShapes.flash(loc, p, size.flashes, size.level);
        HexShapes.burst(loc, p, size.shards, 0.35, 0.15, size.level);

        // A scuff on the ground made of real terrain texture: cheap, and the thing that makes a hit
        // read as having touched the world rather than having been drawn over it.
        if (size != Size.SMALL) {
            HexShapes.groundCrack(loc.clone().subtract(0, 0.4, 0), size.crackRadius, p, size.level);
        }
    }

    /**
     * Brief FOV "kick": nudge the caster's movement speed up for {@value #FOV_PUNCH_TICKS} ticks, which
     * the client renders as a snappy FOV punch. Guarded — any existing punch is cleared first so it can
     * never stack or leak, and it's a no-op if the attribute is unavailable.
     */
    private static void fovPunch(Player caster, Size size) {
        try {
            AttributeInstance inst = caster.getAttribute(Attribute.MOVEMENT_SPEED);
            if (inst == null) return;
            clearFov(inst);
            AttributeModifier mod = new AttributeModifier(
                    FOV_KEY, size.fovAmount, AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            inst.addModifier(mod);
            HexedAlpha plugin = HexedAlpha.getInstance();
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                AttributeInstance now = caster.getAttribute(Attribute.MOVEMENT_SPEED);
                if (now != null) clearFov(now);
            }, FOV_PUNCH_TICKS);
        } catch (Throwable ignored) {
            // Attribute API differences must never break an ability.
        }
    }

    private static void clearFov(AttributeInstance inst) {
        for (AttributeModifier m : inst.getModifiers()) {
            if (FOV_KEY.equals(m.getKey())) {
                inst.removeModifier(m);
            }
        }
    }

    /** Yaw (degrees) pointing from {@code from} toward {@code to}, for a directional hurt tilt. */
    private static float yawFromTo(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }
}
