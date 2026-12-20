package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.Concealment;
import me.Beheld.hexedAlpha.core.Hex;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.HexRegistry;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/**
 * The always-on identity tell: while a player holds a hex weapon, a few of that hex's self-lit
 * accent motes orbit slowly at waist height.
 *
 * <p><b>What changed.</b> This used to draw two dust points on opposite sides of a ring at the
 * player's feet, size 0.7. At that size, in world lighting, at ankle height, it was invisible in
 * practice. It is now the palette's accent particle (self-lit, so it survives caves and night),
 * three motes rather than two, at waist height rather than at the feet, and it orbits slowly enough
 * to read as deliberate.
 *
 * <p>Still cheap: three particles per holder every ten ticks, at {@link VfxLevel#AMBIENT}, which
 * means it is confined to a slice of the particle budget and is the first thing dropped when the
 * server is busy. It should never be the reason a cast goes undrawn.
 *
 * <p><b>The config toggle now works.</b> {@code general.passive-auras} was documented in
 * {@code config.yml} but read by nothing: this class had a hardcoded {@code ENABLED} constant and
 * the plugin started the task unconditionally, so turning the key off did nothing. It is now checked
 * per pass, which also means {@code /hexreload} toggles it live.
 */
public final class PassiveAuraTask {

    /**
     * Hard off switch, kept for source compatibility.
     *
     * @deprecated the real control is {@code general.passive-auras} in {@code config.yml}, which is
     *             read live. This constant only exists so older references still compile.
     */
    @Deprecated
    public static final boolean ENABLED = true;

    private static final double RADIUS = 0.75;
    private static final int EMIT_INTERVAL_TICKS = 10;
    private static final int MOTES = 3;

    private final JavaPlugin plugin;
    private final HexRegistry registry;
    private BukkitTask task;
    private int tick;

    public PassiveAuraTask(JavaPlugin plugin, HexRegistry registry) {
        this.plugin = plugin;
        this.registry = registry;
    }

    public void start() {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(
                plugin, this::run, EMIT_INTERVAL_TICKS, EMIT_INTERVAL_TICKS);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /** @return whether the aura is switched on right now. Read per pass, so /hexreload applies. */
    private boolean auraEnabled() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.general("passive-auras", true);
    }

    private void run() {
        if (!auraEnabled()) return;
        tick++;

        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                HexPalette palette = paletteForHeld(player);
                if (palette == null) continue;
                // Never ring a hidden player: the aura would track them through the stealth.
                if (Concealment.isConcealed(player)) continue;
                drawMotes(player, palette);
            } catch (Exception ignored) {
                // VFX must never break anything, and a per-player failure must not stop the sweep.
            }
        }
    }

    /**
     * @return the palette of the hex the player is wielding, or null if none.
     *
     * <p>Since Aegis a player can hold two hexes at once. {@code heldBy} answers with the
     * <b>main-hand</b> one, which is the right choice here: the aura is an identity tell, and a
     * player's identity is the weapon they are swinging rather than the shield in the other hand.
     * One ring, not two, so the cost per holder is unchanged.
     */
    private HexPalette paletteForHeld(Player player) {
        Hex hex = registry.heldBy(player);
        return hex == null ? null : HexPalette.fromId(hex.id());
    }

    private void drawMotes(Player player, HexPalette palette) {
        Location base = player.getLocation().add(0, 1.0, 0); // waist, not ankles
        if (base.getWorld() == null) return;

        double range = VfxLevel.AMBIENT.viewDistance();
        double rangeSq = range * range;
        List<Player> rec = new ArrayList<>();
        for (Player viewer : base.getWorld().getPlayers()) {
            if (viewer.getLocation().distanceSquared(base) <= rangeSq) rec.add(viewer);
        }
        if (rec.isEmpty()) return;
        if (!VfxBudget.tryEmit(MOTES, VfxLevel.AMBIENT)) return;

        double spin = tick * 0.5;
        for (int i = 0; i < MOTES; i++) {
            double a = spin + i * (2 * Math.PI / MOTES);
            Location p = base.clone().add(Math.cos(a) * RADIUS, 0, Math.sin(a) * RADIUS);
            base.getWorld().spawnParticle(palette.accent(), rec, null,
                    p.getX(), p.getY(), p.getZ(), 1, 0.02, 0.02, 0.02, 0.0, null, false);
        }
    }
}
