package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.HexConfig;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Display-entity effects built out of ordinary blocks and items, so they need <b>no resource pack</b>.
 *
 * <p>This is the layer that closes the gap with the plugin HexedAlpha was being compared against.
 * Particles are small, flat and lit by the world; a {@link BlockDisplay} is a solid, arbitrarily
 * scalable, arbitrarily rotatable chunk of real geometry that can be set to full brightness and so
 * looks the same at noon, at midnight and at light level zero. One spinning magma block riding a
 * projectile reads as more impressive than a hundred particles, and costs far less.
 *
 * <p><b>Three rules every helper here follows.</b>
 *
 * <ol>
 *   <li><b>Full brightness.</b> {@code Display.Brightness(15, 15)} opts the entity out of world
 *       lighting entirely. Without it these effects vanish in a cave exactly like dust does.</li>
 *   <li><b>Interpolate, never teleport per tick.</b> Setting a {@link Transformation} once with an
 *       interpolation duration makes the <i>client</i> animate the frames in between, so motion is
 *       smooth at any framerate and costs one packet instead of twenty. Per-tick teleporting is both
 *       more expensive and visibly steppy.</li>
 *   <li><b>Registered and non-persistent.</b> Everything goes through {@link VfxSession}, so it is
 *       cleaned up on owner quit, {@code /hexreload} and disable, and can never be saved to the
 *       world.</li>
 * </ol>
 *
 * <p>Every helper returns {@code null} rather than throwing when the display layer is disabled, a
 * cap is reached, or the spawn fails, so callers can treat the display layer as optional polish on
 * top of a particle effect that stands on its own.
 */
public final class VfxModels {

    private VfxModels() {
    }

    // ==============================================================================================
    //  Gates
    // ==============================================================================================

    /** @return whether vanilla display effects are allowed at all ({@code vfx.display-models}). */
    public static boolean enabled() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.vfxDisplayModels();
    }

    /**
     * @return whether one more display may be spawned for {@code owner}.
     *
     * <p>Two caps: a server-wide one so a busy fight cannot fill the world with geometry, and a
     * per-player one so a single player spamming abilities cannot consume the global allowance.
     */
    private static boolean maySpawn(UUID owner) {
        if (!enabled()) return false;
        HexConfig cfg = HexConfig.get();
        int maxTotal = cfg == null ? 400 : cfg.vfxMaxDisplaysTotal();
        int maxPer = cfg == null ? 40 : cfg.vfxMaxDisplaysPerPlayer();
        if (maxTotal > 0 && VfxSession.trackedCount() >= maxTotal) return false;
        if (maxPer > 0 && owner != null && VfxSession.ownedCount(owner) >= maxPer) return false;
        return true;
    }

    /** The shared setup every display gets: full-bright, no shadow, non-persistent, registered. */
    private static void prepare(Display d, String hexId, UUID owner, VfxLevel level) {
        d.setBrightness(new Display.Brightness(15, 15));
        d.setShadowRadius(0f);
        d.setShadowStrength(0f);
        // A display's own yaw/pitch rotates its rendering ON TOP of its Transformation, so any
        // rotation inherited from the spawn location is applied twice over. See flat().
        d.setRotation(0f, 0f);
        // setViewRange multiplies a 64-block base, so this converts a block distance into a factor.
        d.setViewRange((float) Math.max(0.25, level.viewDistance() / 64.0));
        VfxSession.register(d, hexId, owner);
    }

    /**
     * A copy of {@code loc} with its yaw and pitch zeroed, for spawning a display at.
     *
     * <p><b>This is load-bearing, not tidiness.</b> A display entity's own yaw/pitch rotates
     * everything it renders, and that rotation is applied <i>outside</i> its {@link Transformation}.
     * Spawning one at a player-derived location such as {@code getEyeLocation()} therefore bakes the
     * player's look direction in as a second rotation, on top of the one the transform already
     * applies.
     *
     * <p>For a symmetric cube that is invisible. For a beam it is catastrophic: measured against the
     * real transform, a 10-block beam fired due east while facing east landed 14.1 blocks away,
     * rotated 90 degrees. It only looked correct when the caster happened to face due south, which
     * is yaw 0.
     */
    private static Location flat(Location loc) {
        Location out = loc.clone();
        out.setYaw(0f);
        out.setPitch(0f);
        return out;
    }

    // ==============================================================================================
    //  Helpers
    // ==============================================================================================

    /**
     * A block that hangs in the air and spins, for {@code ticks}.
     *
     * <p>The single highest-impact effect in this class: a scaled, rotating block riding a projectile
     * is what makes a fireball or a meteor read as an object rather than a cloud.
     *
     * @param scale          edge length in blocks; the block is centred on {@code loc}
     * @param spinDegPerTick degrees of yaw per tick
     */
    public static BlockDisplay spinningBlock(Location loc, BlockData block, double scale,
                                             double spinDegPerTick, int ticks, String hexId,
                                             UUID owner, VfxLevel level) {
        if (block == null || !maySpawn(owner)) return null;
        World w = loc.getWorld();
        if (w == null) return null;

        try {
            BlockDisplay d = w.spawn(flat(loc), BlockDisplay.class);
            d.setBlock(block);
            prepare(d, hexId, owner, level);
            if (level == VfxLevel.MAJOR) {
                d.setGlowing(true);
                d.setGlowColorOverride(Color.WHITE);
            }

            float s = (float) scale;
            Vector3f offset = new Vector3f(-s / 2f, -s / 2f, -s / 2f); // centre the cube on loc
            Vector3f size = new Vector3f(s, s, s);
            apply(d, offset, size, new Quaternionf(), 0);

            // Re-aim once per tick with a one-tick interpolation: the client tweens between frames,
            // so the spin is smooth without sending twenty transforms.
            VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                if (!d.isValid()) return;
                float yaw = (float) Math.toRadians(spinDegPerTick * tick);
                apply(d, offset, size, new Quaternionf().rotateY(yaw), 2);
            }, () -> remove(d));
            return d;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * A block that hangs in the air and does nothing on its own.
     *
     * <p>For callers that own the display's motion and lifetime themselves, which is the right shape
     * whenever the thing being drawn is part of a <b>gameplay</b> mechanic. {@link #spinningBlock}
     * attaches an animator clip to drive its spin and to remove it at the end, and a clip may be
     * dropped under budget or cancelled on a world change: fine for decoration, wrong for a stone
     * that is supposed to block an arrow.
     *
     * <p>The caller must remove it, via {@link #remove}.
     */
    public static BlockDisplay staticBlock(Location loc, BlockData block, double scale,
                                           String hexId, UUID owner, VfxLevel level) {
        if (block == null || !maySpawn(owner)) return null;
        World w = loc.getWorld();
        if (w == null) return null;
        try {
            BlockDisplay d = w.spawn(flat(loc), BlockDisplay.class);
            d.setBlock(block);
            prepare(d, hexId, owner, level);

            float s = (float) scale;
            apply(d, new Vector3f(-s / 2f, -s / 2f, -s / 2f), new Vector3f(s, s, s),
                    new Quaternionf(), 0);
            // Short teleport interpolation so the caller's per-tick moves glide instead of stepping.
            d.setTeleportDuration(2);
            return d;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * A solid beam: one block stretched along the axis from {@code from} to {@code to}.
     *
     * <p>A single display, so it is far cheaper than a particle line and, being full-bright, is the
     * only beam that looks identical underground. The block's own geometry runs 0 to 1 on each axis,
     * so it is offset by half its thickness to sit centred on the line.
     */
    public static BlockDisplay stretchedBeam(Location from, Location to, BlockData block,
                                             double thickness, int ticks, String hexId,
                                             UUID owner, VfxLevel level) {
        if (block == null || !maySpawn(owner)) return null;
        World w = from.getWorld();
        if (w == null || to.getWorld() != w) return null;

        Vector dir = to.toVector().subtract(from.toVector());
        double length = dir.length();
        if (length < 0.1) return null;

        try {
            BlockDisplay d = w.spawn(flat(from), BlockDisplay.class);
            d.setBlock(block);
            prepare(d, hexId, owner, level);
            if (level == VfxLevel.MAJOR) d.setGlowing(true);

            float t = (float) thickness;
            Vector3f size = new Vector3f(t, t, (float) length);
            Vector n = dir.clone().normalize();
            // Rotate the block's +Z axis onto the beam direction.
            Quaternionf rot = new Quaternionf().rotateTo(
                    0f, 0f, 1f, (float) n.getX(), (float) n.getY(), (float) n.getZ());

            apply(d, centreOffset(t, rot), size, rot, 0);

            // Taper to nothing so it reads as a beam fading rather than a block disappearing.
            VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                if (!d.isValid()) return;
                float shrink = (float) Math.max(0.05, 1.0 - progress);
                apply(d, centreOffset(t * shrink, rot),
                        new Vector3f(t * shrink, t * shrink, (float) length), rot, 2);
            }, () -> remove(d));
            return d;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Small tumbling block shards thrown out of a point.
     *
     * <p>Gravity is faked: each shard is given one long interpolated move to a ballistic-looking
     * destination, rather than being stepped each tick. The client does the in-between frames.
     */
    public static List<BlockDisplay> shardBurst(Location loc, BlockData block, int count,
                                                double speed, int ticks, String hexId,
                                                UUID owner, VfxLevel level) {
        List<BlockDisplay> out = new ArrayList<>();
        if (block == null) return out;
        World w = loc.getWorld();
        if (w == null) return out;

        java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            if (!maySpawn(owner)) break;
            try {
                BlockDisplay d = w.spawn(flat(loc), BlockDisplay.class);
                d.setBlock(block);
                prepare(d, hexId, owner, level);

                float s = (float) (0.12 + r.nextDouble() * 0.14);
                Vector3f offset = new Vector3f(-s / 2f, -s / 2f, -s / 2f);
                Vector3f size = new Vector3f(s, s, s);
                apply(d, offset, size, new Quaternionf(), 0);

                // Outward and upward, landing short of where a straight line would put it.
                double angle = r.nextDouble() * Math.PI * 2;
                double out2 = speed * (0.5 + r.nextDouble());
                Location dest = loc.clone().add(
                        Math.cos(angle) * out2,
                        speed * (0.3 + r.nextDouble() * 0.5) - 0.4,
                        Math.sin(angle) * out2);

                d.setTeleportDuration(Math.max(1, Math.min(59, ticks)));
                d.teleport(dest);

                float spinX = (float) (r.nextDouble() * 8 - 4);
                float spinY = (float) (r.nextDouble() * 8 - 4);
                VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                    if (!d.isValid()) return;
                    Quaternionf q = new Quaternionf()
                            .rotateY((float) Math.toRadians(spinY * tick))
                            .rotateX((float) Math.toRadians(spinX * tick));
                    float shrink = (float) Math.max(0.05, 1.0 - progress * 0.8);
                    apply(d, new Vector3f(-s * shrink / 2f, -s * shrink / 2f, -s * shrink / 2f),
                            new Vector3f(s * shrink, s * shrink, s * shrink), q, 2);
                }, () -> remove(d));
                out.add(d);
            } catch (Exception ignored) {
                break;
            }
        }
        return out;
    }

    /** {@link #shardBurst} using the hex's identity block. */
    public static List<BlockDisplay> shardBurst(Location loc, HexPalette palette, int count,
                                                double speed, int ticks, UUID owner, VfxLevel level) {
        return shardBurst(loc, palette.edgeBlock(), count, speed, ticks, palette.id(), owner, level);
    }

    /**
     * Blocks arranged in a ring, optionally rotating.
     *
     * <p>The pack-free stand-in for a modelled ring: a Rimeguard dome panel set, a Typhoon funnel
     * layer, the cobweb cuffs pinned around a snared player's legs.
     */
    public static List<BlockDisplay> ringOfBlocks(Location center, double radius, BlockData block,
                                                  int count, double scale, double spinDegPerTick,
                                                  int ticks, String hexId, UUID owner, VfxLevel level) {
        List<BlockDisplay> out = new ArrayList<>();
        if (block == null) return out;
        World w = center.getWorld();
        if (w == null) return out;

        for (int i = 0; i < count; i++) {
            if (!maySpawn(owner)) break;
            double a0 = (2 * Math.PI * i) / count;
            try {
                BlockDisplay d = w.spawn(flat(center).add(
                        Math.cos(a0) * radius, 0, Math.sin(a0) * radius), BlockDisplay.class);
                d.setBlock(block);
                prepare(d, hexId, owner, level);

                float s = (float) scale;
                Vector3f offset = new Vector3f(-s / 2f, -s / 2f, -s / 2f);
                Vector3f size = new Vector3f(s, s, s);
                apply(d, offset, size, new Quaternionf(), 0);
                d.setTeleportDuration(3);

                VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                    if (!d.isValid()) return;
                    if (spinDegPerTick != 0 && tick % 3 == 0) {
                        double a = a0 + Math.toRadians(spinDegPerTick * tick);
                        d.teleport(center.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius));
                    }
                    // A few percent of scale shimmer: enough to look alive, not enough to distract.
                    float shimmer = (float) (1.0 + 0.03 * Math.sin(tick * 0.4 + a0));
                    apply(d, new Vector3f(-s * shimmer / 2f, -s * shimmer / 2f, -s * shimmer / 2f),
                            new Vector3f(s * shimmer, s * shimmer, s * shimmer), new Quaternionf(), 4);
                }, () -> remove(d));
                out.add(d);
            } catch (Exception ignored) {
                break;
            }
        }
        return out;
    }

    /** An item that hangs and spins, for effects an item reads better than a block. */
    public static ItemDisplay spinningItem(Location loc, Material material, double scale,
                                           double spinDegPerTick, int ticks, String hexId,
                                           UUID owner, VfxLevel level) {
        if (material == null || !maySpawn(owner)) return null;
        World w = loc.getWorld();
        if (w == null) return null;
        try {
            ItemDisplay d = w.spawn(flat(loc), ItemDisplay.class);
            d.setItemStack(new ItemStack(material));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
            prepare(d, hexId, owner, level);

            float s = (float) scale;
            Vector3f size = new Vector3f(s, s, s);
            apply(d, new Vector3f(0, 0, 0), size, new Quaternionf(), 0);

            VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                if (!d.isValid()) return;
                apply(d, new Vector3f(0, 0, 0), size,
                        new Quaternionf().rotateY((float) Math.toRadians(spinDegPerTick * tick)), 2);
            }, () -> remove(d));
            return d;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * A billboarded text mark floating at a point, for marks like Judgement or a Ransom tag.
     *
     * <p>{@code setSeeThrough(true)} so it renders through terrain: a mark that a wall can hide is
     * not a mark. Background is fully transparent, so it reads as a glyph rather than a label.
     */
    public static TextDisplay glyph(Location loc, Component text, int ticks, String hexId,
                                    UUID owner, VfxLevel level) {
        if (text == null || !maySpawn(owner)) return null;
        World w = loc.getWorld();
        if (w == null) return null;
        try {
            TextDisplay d = w.spawn(flat(loc), TextDisplay.class);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setSeeThrough(true);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            prepare(d, hexId, owner, level);

            VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
                if (!d.isValid()) return;
                // Breathe slightly so it reads as active rather than as scenery.
                float s = (float) (1.0 + 0.08 * Math.sin(tick * 0.25));
                apply(d, new Vector3f(0, 0, 0), new Vector3f(s, s, s), new Quaternionf(), 4);
            }, () -> remove(d));
            return d;
        } catch (Exception ignored) {
            return null;
        }
    }

    // ==============================================================================================
    //  Internals
    // ==============================================================================================

    /**
     * The translation that centres a beam of thickness {@code t} on its own axis.
     *
     * <p>Minecraft composes a display transform as {@code translation * leftRotation * scale *
     * rightRotation}, so the <b>translation is applied last and is not turned by the rotation</b>.
     * A raw {@code (-t/2, -t/2, 0)} therefore shifts the beam along the world axes rather than
     * perpendicular to itself, leaving it slightly off the line it is supposed to join. Rotating the
     * offset by the same quaternion puts the shift in the beam's own frame, which measured exactly
     * on the line for every direction tested, including steep ones.
     */
    private static Vector3f centreOffset(float t, Quaternionf rotation) {
        return new Vector3f(-t / 2f, -t / 2f, 0f).rotate(rotation);
    }

    /**
     * Sets a display's transform, letting the client tween to it over {@code interpolateTicks}.
     *
     * <p>{@code setInterpolationDelay(0)} is required for the tween to start immediately; without it
     * the change lands as a jump on a later tick.
     */
    private static void apply(Display d, Vector3f translation, Vector3f scale, Quaternionf rotation,
                              int interpolateTicks) {
        try {
            if (interpolateTicks > 0) {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(interpolateTicks);
            }
            d.setTransformation(new Transformation(translation, rotation, scale, new Quaternionf()));
        } catch (Exception ignored) {
            // Never let a transform failure escape into an ability.
        }
    }

    /** Removes a display and stops tracking it. Safe to call twice. */
    public static void remove(Display d) {
        if (d == null) return;
        try {
            UUID id = d.getUniqueId();
            if (d.isValid()) d.remove();
            VfxSession.untrack(id);
        } catch (Exception ignored) {
        }
    }

    /** Removes a batch of displays. */
    public static void removeAll(List<? extends Display> displays) {
        if (displays == null) return;
        for (Display d : displays) remove(d);
    }
}
