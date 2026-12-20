package me.Beheld.hexedAlpha.IceHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;

/**
 * One live Rimeguard: the frost aura around a caster, its remaining layers, and the task that ends
 * it. Created by {@link IceHexListener} on cast and removed from its map through the {@code onEnd}
 * callback, so the listener never has to poll.
 *
 * <p><b>The shield spawns no entities at all.</b> It is drawn entirely in particles, redrawn at the
 * caster's live position on every pass, which is what makes it track them for free — there is no
 * geometry to anchor, teleport or interpolate. It also means nothing can be orphaned by a crash or
 * a reload, so the session needs no {@code VfxSession} lifecycle of its own.
 *
 * <p>Because particles <i>are</i> the whole effect now, every one is accounted against the shared
 * {@link VfxBudget}: a starved budget should thin the aura, never leave a shield that is invisible
 * with no sign it is up.
 */
public final class RimeguardSession {

    // --- Aura ------------------------------------------------------------------------------------

    /** How often the aura is redrawn. */
    private static final int AURA_INTERVAL_TICKS = 10;
    /** Snowflakes at the caster's feet at full strength; halves as the layers fall. */
    private static final int AURA_FLAKES_FULL = 4;
    private static final int AURA_FLAKES_LOW = 2;
    /** Ring radius and point count at full strength. */
    private static final double RING_RADIUS_FULL = 1.2;
    private static final int RING_POINTS_FULL = 10;
    /** The ring never drops below this many points, however far the shield has failed. */
    private static final int RING_POINTS_MIN = 6;
    /** Height the ring sits above the caster's feet. */
    private static final double RING_Y = 0.15;

    // --- Formation / shatter ---------------------------------------------------------------------

    /** Rings snapping outward as the shield forms, one every other tick. */
    private static final int FORM_RING_STEPS = 3;
    private static final double FORM_RING_RADIUS = 1.4;
    /** Rings collapsing inward as it comes down — the whole shatter now. */
    private static final int SHATTER_RING_STEPS = 5;
    /** Ice debris left where the shell used to be. */
    private static final int SHATTER_DEBRIS = 20;

    // --- State -----------------------------------------------------------------------------------

    private final Plugin plugin;
    private final Player caster;
    private final UUID casterId;
    private final double radius;
    private final int expiryTick;
    private final int startingLayers;
    private final Runnable onEnd;

    private int layers;
    private BukkitTask task;
    private boolean shattered;

    /**
     * Raises the shield and starts its own expiry task. The caller has already checked the gates,
     * the cooldown and the region, and started the cooldown.
     *
     * @param durationTicks how long the shield lasts if its layers are never broken
     * @param onEnd         run exactly once when the shield finishes, so the listener can drop it
     */
    RimeguardSession(Plugin plugin, Player caster, double radius, int layers, int durationTicks,
                     Runnable onEnd) {
        this.plugin = plugin;
        this.caster = caster;
        this.casterId = caster.getUniqueId();
        this.radius = radius;
        this.startingLayers = Math.max(1, layers);
        this.layers = this.startingLayers;
        this.expiryTick = Bukkit.getCurrentTick() + Math.max(1, durationTicks);
        this.onEnd = onEnd;

        formVfx();

        // Stays at 1 tick even though the aura only draws every AURA_INTERVAL_TICKS: the listener's
        // freeze re-pin runs off this same clock and must fire every tick, or the victim's vignette
        // decays at 2 freeze-ticks per tick and fades inside a second.
        final int[] age = {0};
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (shattered) return;
            if (!caster.isOnline() || caster.isDead() || isExpired()) {
                shatter();
                return;
            }
            if (age[0]++ % AURA_INTERVAL_TICKS == 0) aura();
        }, 1L, 1L);
    }

    // --- Public surface --------------------------------------------------------------------------

    /** @return the layers still standing; 0 once the shield has broken. */
    public int layers() {
        return layers;
    }

    /** @return the layer count the ward opened with, for scaling impact feedback. */
    public int startingLayers() {
        return startingLayers;
    }

    /** @return whether the shield has already come down (by expiry, layer break, or teardown). */
    public boolean isShattered() {
        return shattered;
    }

    /** @return whether the shield's duration has run out. */
    public boolean isExpired() {
        return Bukkit.getCurrentTick() >= expiryTick;
    }

    /**
     * Consumes one layer for an incoming melee hit. The aura tightens and thins from the next pass,
     * so the caster can still see how close the shield is to failing.
     *
     * @return {@code true} if that was the last layer, i.e. the shield broke on this hit
     */
    public boolean damage() {
        if (shattered) return false;
        layers = Math.max(0, layers - 1);

        // Pitch climbs as the shield fails, so the player can hear how close it is to breaking.
        Location at = auraCentre();
        float pitch = 0.9f + 0.7f * (1.0f - (float) layers / startingLayers);
        AbilitySounds.note(at, Sound.BLOCK_GLASS_BREAK, 0.6f, pitch);

        if (layers <= 0) {
            shatter();
            return true;
        }
        // One tight ring at the shield's new strength. A sphere would read as unrelated now that
        // there is no shell behind it.
        HexShapes.ring(at.clone().add(0, RING_Y, 0), ringRadius(), ringPoints(), HexPalette.ICE, 1.0f);
        return false;
    }

    /**
     * Brings the shield down: the collapsing rings and a burst of ice debris. Idempotent — safe to
     * call from the expiry tick, a layer break, quit cleanup and {@code Hex.onDisable()}.
     */
    public void shatter() {
        if (shattered) return;
        shattered = true;

        if (task != null) {
            task.cancel();
            task = null;
        }

        shatterVfx();
        if (onEnd != null) onEnd.run();
    }

    /**
     * Ends the shield with none of the shatter presentation — the teardown path for a plugin disable
     * or a quit, where no task may outlive the plugin and no sound should play.
     */
    void removeSilently() {
        if (shattered) return;
        shattered = true;
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (onEnd != null) onEnd.run();
    }

    // --- Presentation ----------------------------------------------------------------------------

    /** Recomputed every pass, which is what makes the aura follow the caster with no anchoring. */
    private Location auraCentre() {
        return caster.getLocation();
    }

    /** Ring radius scales with the layers left: 1.2 at full, 0.72 on the last layer. */
    private double ringRadius() {
        return RING_RADIUS_FULL * (0.5 + 0.5 * layers / (double) startingLayers);
    }

    /** Ring density falls the same way, floored so the shape stays readable to the end. */
    private int ringPoints() {
        return Math.max(RING_POINTS_MIN,
                (int) Math.round(RING_POINTS_FULL * (0.5 + 0.5 * layers / (double) startingLayers)));
    }

    /**
     * One aura pass: a low bloom of snowflakes at the caster's feet plus a ring around them, both
     * scaled to the layers still standing.
     */
    private void aura() {
        Location centre = auraCentre();
        if (centre.getWorld() == null) return;

        // HexShapes budgets the ring for us, point by point.
        HexShapes.ring(centre.clone().add(0, RING_Y, 0), ringRadius(), ringPoints(), HexPalette.ICE, 1.0f);

        // The raw snowflake bloom is not a HexShapes shape, so it is hand-guarded.
        Particle snowflake = IceHexListener.snowflakeParticle();
        if (snowflake == null) return;
        int flakes = layers * 2 > startingLayers ? AURA_FLAKES_FULL : AURA_FLAKES_LOW;
        int allowed = 0;
        for (int i = 0; i < flakes; i++) {
            if (!VfxBudget.tryGlobal()) break;
            allowed++;
        }
        if (allowed > 0) {
            centre.getWorld().spawnParticle(snowflake, centre.clone().add(0, 0.1, 0),
                    allowed, 0.4, 0.05, 0.4, 0.002);
        }
    }

    /**
     * The formation cue, staggered across ticks rather than stacked on one: a low body layer, then
     * the snow placement, then the crystalline top end. Stacking them on tick 0 blurs into a single
     * blurt, and the old cue had nothing below ~800Hz at all.
     *
     * <p>The hex's themed family cue plays alongside, so Rimeguard belongs to the same sound world
     * as every other ability rather than sounding like a different plugin.
     */
    private void formVfx() {
        Location at = auraCentre();
        AbilitySounds.action(at, "ice", casterId.hashCode());
        AbilitySounds.note(at, Sound.BLOCK_CONDUIT_DEACTIVATE, 0.7f, 0.6f);   // tick 0: low body
        at(2, () -> AbilitySounds.note(auraCentre(), Sound.BLOCK_POWDER_SNOW_PLACE, 1.0f, 0.8f));
        at(4, () -> AbilitySounds.note(auraCentre(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, 1.4f));

        // Three rings snapping outward over 6 ticks stand in for the shell forming.
        for (int step = 0; step < FORM_RING_STEPS; step++) {
            final int s = step;
            at(s * 2, () -> HexShapes.expandingRings(
                    auraCentre().add(0, RING_Y, 0), FORM_RING_RADIUS, s, FORM_RING_STEPS, HexPalette.ICE));
        }
    }

    /** The break cue, staggered over three ticks so it reads as a collapse, not a single hit. */
    private void shatterVfx() {
        Location at = auraCentre();
        AbilitySounds.note(at, Sound.BLOCK_GLASS_BREAK, 1.2f, 0.7f);           // tick 0
        at(1, () -> AbilitySounds.note(at, Sound.BLOCK_POWDER_SNOW_BREAK, 1.0f, 0.9f));
        at(3, () -> AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.8f));

        // Visible ice debris where the shell used to be, budgeted by hand.
        if (at.getWorld() != null) {
            int allowed = 0;
            for (int i = 0; i < SHATTER_DEBRIS; i++) {
                if (!VfxBudget.tryGlobal()) break;
                allowed++;
            }
            if (allowed > 0) {
                at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 1, 0), allowed,
                        0.6, 0.8, 0.6, 0.0, Material.ICE.createBlockData());
            }
        }

        // Rings collapsing inward are the whole shatter now, so they run longer than before.
        for (int step = 0; step < SHATTER_RING_STEPS; step++) {
            final int s = step;
            at(s * 2, () -> HexShapes.collapsingRings(at, radius, s, SHATTER_RING_STEPS, HexPalette.ICE));
        }
    }

    /** Runs {@code body} {@code delay} ticks from now — the stagger used by the cues and rings. */
    private void at(int delay, Runnable body) {
        Bukkit.getScheduler().runTaskLater(plugin, body, Math.max(1L, delay));
    }
}
