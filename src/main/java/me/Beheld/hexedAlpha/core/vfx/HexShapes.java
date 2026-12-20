package me.Beheld.hexedAlpha.core.vfx;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Particle shape helpers shared by every hex, so ability VFX are drawn the same way and always in the
 * hex's {@link HexPalette} identity.
 *
 * <p>Every public signature from before the VFX overhaul still exists and still compiles, but what
 * they draw changed substantially. The old versions emitted one {@code DUST_COLOR_TRANSITION}
 * particle per point, count 1, no offset, no speed, size around 1.0, at a fixed 12 to 16 points
 * regardless of radius. For a two-block ring that is dots nearly a block apart, each about an eighth
 * of a block wide, taking world lighting — a sparse dotted outline, invisible in a cave. Four things
 * fix that, and they apply to all eleven hexes at once:
 *
 * <ol>
 *   <li><b>Density follows size.</b> Point count is derived from the shape's circumference, so a big
 *       ring gets more points instead of the same sixteen stretched further apart.</li>
 *   <li><b>A size floor.</b> Dust below about 1.5 reads as grit. Everything is lifted to at least
 *       {@code vfx.min-dust-size}, and impacts higher still.</li>
 *   <li><b>A self-lit accent layer.</b> Every Nth point also emits the palette's accent particle,
 *       which ignores world lighting and carries a little velocity, so shapes stay legible
 *       underground and read as moving rather than static.</li>
 *   <li><b>Forced sends.</b> {@link VfxLevel#CAST} and {@link VfxLevel#MAJOR} set Paper's
 *       {@code force} flag, so they survive a client set to "decreased" particles and are visible
 *       past the vanilla 32-block cutoff.</li>
 * </ol>
 *
 * <p>Jitter of a few hundredths of a block is added to every point, because a mathematically perfect
 * ring reads as a wireframe; a slightly irregular one reads as an effect.
 *
 * <p><b>Receivers are resolved once per shape</b>, not once per point, and a shape with nobody in
 * range is skipped before any maths runs. That is what pays for the higher densities.
 */
public final class HexShapes {

    /**
     * Hard ceiling on <b>particles</b> in a single shape, whatever the density works out to.
     *
     * <p>Density is applied per block of arc, so a 12-block-radius ring would otherwise ask for 450
     * particles. This bounds a single shape so one large effect cannot consume a whole tick's budget.
     */
    private static final int MAX_PARTICLES_PER_SHAPE = 120;

    /**
     * Hard ceiling on <b>spawn calls</b> in a single shape.
     *
     * <p>This is the number that actually governs server cost, and it is the easiest thing to get
     * wrong here. Every {@code spawnParticle} call becomes one particle packet <i>per receiver</i>,
     * so calls multiply by the audience while particles do not. Drawing a dense ring as 170 separate
     * one-particle calls costs 170 packets per nearby player; drawing the same ring as 40 calls of
     * three particles each costs 40, looks the same, and is what makes the higher densities
     * affordable at all.
     */
    private static final int MAX_ANCHORS = 40;
    /** A major impact may use more calls, since it is the one effect that is never dropped. */
    private static final int MAX_ANCHORS_MAJOR = 60;

    /** Positional jitter, in blocks, applied to every anchor. */
    private static final double JITTER = 0.05;

    private HexShapes() {
    }

    // ==============================================================================================
    //  Tunables, read live so /hexreload applies mid-session
    // ==============================================================================================

    private static double intensity() {
        HexConfig cfg = HexConfig.get();
        double v = cfg == null ? 1.0 : cfg.vfxIntensity();
        return Math.max(0.25, Math.min(2.0, v));
    }

    private static double densityPerBlock() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 6.0 : Math.max(0.5, cfg.vfxDensityPerBlock());
    }

    private static float minDustSize() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 1.6f : (float) Math.max(0.1, cfg.vfxMinDustSize());
    }

    private static boolean accentLayer() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.vfxAccentLayer();
    }

    private static int accentEvery() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 3 : Math.max(1, cfg.vfxAccentEvery());
    }

    /**
     * How to draw a shape of a given arc length: how many spawn calls, and how many particles each.
     *
     * <p>Splitting those two numbers is the whole trick. The caller asks for a density in particles
     * per block; this works out the cheapest arrangement of calls that delivers it, then widens each
     * call's spread to match the gap it has to cover. A tight shape stays crisp because its anchors
     * are close together and its spread is correspondingly tiny; a huge shape becomes a soft band
     * rather than a dotted outline, which is both cheaper and more readable at distance.
     *
     * @param callerPoints a floor, so a call site that deliberately wants a sparse shape keeps it
     */
    private record Plan(int anchors, int clump, double spread) {
    }

    private static Plan plan(int callerPoints, double arcLength, VfxLevel level) {
        double arc = Math.max(0, arcLength);
        int target = Math.max(callerPoints,
                (int) Math.ceil(arc * densityPerBlock() * intensity()));
        int particles = Math.max(1, Math.min(MAX_PARTICLES_PER_SHAPE, target));

        int maxAnchors = level == VfxLevel.MAJOR ? MAX_ANCHORS_MAJOR : MAX_ANCHORS;
        int anchors = Math.max(1, Math.min(particles, maxAnchors));
        int clump = Math.max(1, (int) Math.round(particles / (double) anchors));

        // Spread covers the gap between anchors, so clumps merge into a continuous band instead of
        // reading as beads on a string.
        double spacing = anchors > 0 ? arc / anchors : 0;
        double spread = Math.min(0.9, spacing * 0.45);
        return new Plan(anchors, clump, spread);
    }

    /** Dust size for a level, never below the configured floor. Impacts get a heavier grain. */
    private static float resolveSize(float callerSize, VfxLevel level) {
        float floor = level == VfxLevel.MAJOR ? Math.max(2.2f, minDustSize()) : minDustSize();
        return Math.max(callerSize, floor);
    }

    // ==============================================================================================
    //  Emission core
    // ==============================================================================================

    /**
     * Everyone who should be sent an effect at {@code loc}, or {@code null} if the world is gone.
     *
     * <p>An empty list means nobody is in range, and every drawing method bails on that before doing
     * any work. Resolved once per shape.
     */
    private static List<Player> receivers(Location loc, VfxLevel level) {
        World w = loc.getWorld();
        if (w == null) return null;
        double range = level.viewDistance();
        double rangeSq = range * range;
        List<Player> out = new ArrayList<>();
        for (Player p : w.getPlayers()) {
            Location pl = p.getLocation();
            double dx = pl.getX() - loc.getX();
            double dy = pl.getY() - loc.getY();
            double dz = pl.getZ() - loc.getZ();
            if (dx * dx + dy * dy + dz * dz <= rangeSq) out.add(p);
        }
        return out;
    }

    /**
     * The single place particles leave this class. Charges the budget for the whole group, then
     * sends it with the level's {@code force} flag to a pre-resolved receiver list.
     */
    private static <T> void emit(World w, List<Player> rec, Location at, Particle particle,
                                 int count, double spreadX, double spreadY, double spreadZ,
                                 double extra, T data, VfxLevel level) {
        if (w == null || rec == null || rec.isEmpty() || count <= 0) return;
        if (!VfxBudget.tryEmit(count, level)) return;
        try {
            w.spawnParticle(particle, rec, null, at.getX(), at.getY(), at.getZ(),
                    count, spreadX, spreadY, spreadZ, extra, data, level.force());
        } catch (Exception ignored) {
            // A particle that will not accept its data must never break an ability.
        }
    }

    /**
     * One anchor of a shape: a small clump of palette dust, plus the accent sprinkle when this
     * index is due one.
     */
    private static void anchor(World w, List<Player> rec, Location at, HexPalette palette,
                               Particle.DustTransition dust, int index, Plan plan, VfxLevel level) {
        Location j = jitter(at);
        emit(w, rec, j, Particle.DUST_COLOR_TRANSITION, plan.clump(),
                plan.spread(), plan.spread(), plan.spread(), 0, dust, level);

        if (accentLayer() && index % accentEvery() == 0) {
            // A little spread and a little speed: this is the layer that makes a shape look alive
            // rather than plotted, and being self-lit it is also the layer that survives darkness.
            emit(w, rec, j, palette.accent(), 1,
                    Math.max(0.08, plan.spread()), Math.max(0.08, plan.spread()),
                    Math.max(0.08, plan.spread()), 0.012, null, level);
        }
    }

    private static Location jitter(Location at) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return at.clone().add(
                (r.nextDouble() - 0.5) * 2 * JITTER,
                (r.nextDouble() - 0.5) * 2 * JITTER,
                (r.nextDouble() - 0.5) * 2 * JITTER);
    }

    // ==============================================================================================
    //  Point scatter
    // ==============================================================================================

    /**
     * A random location within {@code radius} blocks horizontally of {@code center} and up to
     * {@code yUp} blocks above it — the scatter used to spread a burst of impacts, cuts or explosions
     * around a point instead of stacking them all on the centre.
     */
    public static Location randomAround(Location center, double radius, double yUp) {
        double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
        double dist = ThreadLocalRandom.current().nextDouble() * radius;
        double dy = ThreadLocalRandom.current().nextDouble() * yUp;
        return center.clone().add(Math.cos(angle) * dist, dy, Math.sin(angle) * dist);
    }

    // ==============================================================================================
    //  Primitives (pre-overhaul signatures preserved, internals rebuilt)
    // ==============================================================================================

    /** A flat ring of palette dust in the XZ plane at {@code center}. */
    public static void ring(Location center, double radius, int points, HexPalette palette, float size) {
        ring(center, radius, points, palette, size, VfxLevel.CAST);
    }

    public static void ring(Location center, double radius, int points, HexPalette palette,
                            float size, VfxLevel level) {
        World w = center.getWorld();
        List<Player> rec = receivers(center, level);
        if (w == null || rec == null || rec.isEmpty()) return;

        Plan plan = plan(points, 2 * Math.PI * Math.abs(radius), level);
        Particle.DustTransition dust = palette.transition(resolveSize(size, level));
        for (int i = 0; i < plan.anchors(); i++) {
            double a = (2 * Math.PI * i) / plan.anchors();
            Location p = center.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
            anchor(w, rec, p, palette, dust, i, plan, level);
        }
    }

    /** A filled disc of palette dust (concentric rings) in the XZ plane. */
    public static void filledDisc(Location center, double radius, int rings, int pointsPerRing,
                                  HexPalette palette, float size) {
        filledDisc(center, radius, rings, pointsPerRing, palette, size, VfxLevel.CAST);
    }

    public static void filledDisc(Location center, double radius, int rings, int pointsPerRing,
                                  HexPalette palette, float size, VfxLevel level) {
        for (int r = 1; r <= rings; r++) {
            ring(center, radius * r / rings, Math.max(3, pointsPerRing * r / rings), palette, size, level);
        }
    }

    /** A hollow sphere shell of palette dust using a spiral distribution of {@code points}. */
    public static void sphere(Location center, double radius, int points, HexPalette palette, float size) {
        sphere(center, radius, points, palette, size, VfxLevel.CAST);
    }

    public static void sphere(Location center, double radius, int points, HexPalette palette,
                              float size, VfxLevel level) {
        World w = center.getWorld();
        List<Player> rec = receivers(center, level);
        if (w == null || rec == null || rec.isEmpty()) return;

        // Surface area rather than circumference: a sphere needs points in two dimensions.
        Plan plan = plan(points, Math.sqrt(4 * Math.PI * radius * radius) * 2, level);
        int n = Math.max(2, plan.anchors());
        Particle.DustTransition dust = palette.transition(resolveSize(size, level));
        double phi = Math.PI * (3.0 - Math.sqrt(5.0)); // golden angle
        for (int i = 0; i < n; i++) {
            double y = 1 - (i / (double) (n - 1)) * 2; // 1..-1
            double r = Math.sqrt(Math.max(0, 1 - y * y));
            double theta = phi * i;
            Location p = center.clone().add(
                    Math.cos(theta) * r * radius, y * radius, Math.sin(theta) * r * radius);
            anchor(w, rec, p, palette, dust, i, plan, level);
        }
    }

    /** A vertical rising helix of palette dust. */
    public static void helix(Location base, double radius, double height, int points, double turns,
                             HexPalette palette, float size) {
        helix(base, radius, height, points, turns, palette, size, VfxLevel.CAST);
    }

    public static void helix(Location base, double radius, double height, int points, double turns,
                             HexPalette palette, float size, VfxLevel level) {
        World w = base.getWorld();
        List<Player> rec = receivers(base, level);
        if (w == null || rec == null || rec.isEmpty()) return;

        double arc = Math.hypot(2 * Math.PI * Math.abs(radius) * Math.max(0.1, turns), height);
        Plan plan = plan(points, arc, level);
        Particle.DustTransition dust = palette.transition(resolveSize(size, level));
        for (int i = 0; i < plan.anchors(); i++) {
            double t = (double) i / plan.anchors();
            double a = turns * 2 * Math.PI * t;
            Location p = base.clone().add(Math.cos(a) * radius, height * t, Math.sin(a) * radius);
            anchor(w, rec, p, palette, dust, i, plan, level);
        }
    }

    /** A straight line of palette dust from {@code from} to {@code to}. */
    public static void line(Location from, Location to, int points, HexPalette palette, float size) {
        line(from, to, points, palette, size, VfxLevel.CAST);
    }

    public static void line(Location from, Location to, int points, HexPalette palette,
                            float size, VfxLevel level) {
        World w = from.getWorld();
        if (w == null || to.getWorld() != w) return;
        List<Player> rec = receivers(from, level);
        if (rec == null || rec.isEmpty()) return;

        double length = from.distance(to);
        Plan plan = plan(points, length, level);
        Particle.DustTransition dust = palette.transition(resolveSize(size, level));
        Vector step = to.toVector().subtract(from.toVector())
                .multiply(1.0 / Math.max(1, plan.anchors()));
        Location p = from.clone();
        for (int i = 0; i <= plan.anchors(); i++) {
            anchor(w, rec, p, palette, dust, i, plan, level);
            p.add(step);
        }
    }

    /** An upward-opening cone ring (a ring lifted and widened) of palette dust. */
    public static void cone(Location apex, double radius, double height, int points,
                            HexPalette palette, float size) {
        ring(apex.clone().add(0, height, 0), radius, points, palette, size, VfxLevel.CAST);
    }

    // ==============================================================================================
    //  Timing helpers (single-frame steps of a staggered effect)
    // ==============================================================================================

    /**
     * One frame of rings growing outward. Given the current step, draws the ring for that step.
     *
     * <p>Kept because many call sites drive it from their own task. New code should prefer
     * {@link #shockwave}, which owns its own timing and therefore cannot be called once and left
     * looking like a single static ring — the failure mode this helper invites.
     */
    public static void expandingRings(Location center, double maxRadius, int step, int steps,
                                      HexPalette palette) {
        if (steps <= 0) return;
        double t = Math.min(1.0, (step + 1) / (double) steps);
        ring(center, maxRadius * VfxAnimator.easeOutCubic(t), 0, palette, 1.0f, VfxLevel.CAST);
    }

    /** One frame of rings shrinking inward (a charge-up or a pull telegraph). */
    public static void collapsingRings(Location center, double maxRadius, int step, int steps,
                                       HexPalette palette) {
        if (steps <= 0) return;
        double t = Math.min(1.0, (step + 1) / (double) steps);
        ring(center, maxRadius * (1.0 - VfxAnimator.easeInQuad(t)), 0, palette, 1.0f, VfxLevel.CAST);
    }

    // ==============================================================================================
    //  New primitives
    // ==============================================================================================

    /**
     * A spray of palette dust and accent particles from one point.
     *
     * <p>The workhorse of the overhaul. A burst of 20 with spread and speed reads as an event; the
     * same 20 particles placed individually with no spread read as a pattern.
     */
    public static void burst(Location loc, HexPalette palette, int count, double spread,
                             double speed, VfxLevel level) {
        World w = loc.getWorld();
        List<Player> rec = receivers(loc, level);
        if (w == null || rec == null || rec.isEmpty()) return;

        int n = Math.max(1, (int) Math.round(count * intensity()));
        emit(w, rec, loc, Particle.DUST_COLOR_TRANSITION, n, spread, spread, spread, 0,
                palette.transition(resolveSize(0, level)), level);
        if (accentLayer()) {
            emit(w, rec, loc, palette.accent(), Math.max(1, n / 2), spread, spread, spread, speed, null, level);
        }
    }

    /**
     * A beam from one point to another.
     *
     * <p>Uses {@link Particle#TRAIL}, which is a self-lit particle that genuinely travels from its
     * spawn point to a target over a duration. That single emit replaces the dozens of static dust
     * points the old {@link #line} needed, and unlike them it moves, which is what makes a beam read
     * as fired rather than drawn. A dust core is layered under it for colour body, and the whole
     * thing falls back to a dense {@code line} if {@code TRAIL} rejects its data.
     */
    public static void beam(Location from, Location to, HexPalette palette, VfxLevel level) {
        World w = from.getWorld();
        if (w == null || to.getWorld() != w) return;
        List<Player> rec = receivers(from, level);
        if (rec == null || rec.isEmpty()) return;

        double length = from.distance(to);
        if (length < 0.1) return;

        int strands = Math.max(2, (int) Math.round(Math.min(8, length / 3.0) * intensity()));
        boolean drewTrail = false;
        try {
            for (int i = 0; i < strands; i++) {
                if (!VfxBudget.tryEmit(1, level)) break;
                Location spawn = jitter(from);
                w.spawnParticle(Particle.TRAIL, rec, null, spawn.getX(), spawn.getY(), spawn.getZ(),
                        1, 0, 0, 0, 0, new Particle.Trail(to, palette.color1(), 12), level.force());
                drewTrail = true;
            }
        } catch (Exception ignored) {
            drewTrail = false;
        }

        // Colour body along the beam, and the fallback when TRAIL is unavailable.
        line(from, to, drewTrail ? 0 : (int) Math.ceil(length * 4), palette,
                drewTrail ? 1.2f : 1.8f, level);
    }

    /** A vertical column of palette dust and accent, rising from {@code loc}. */
    public static void pillar(Location loc, double height, HexPalette palette, VfxLevel level) {
        World w = loc.getWorld();
        List<Player> rec = receivers(loc, level);
        if (w == null || rec == null || rec.isEmpty()) return;

        Plan plan = plan(0, height, level);
        int steps = Math.max(2, plan.anchors());
        Particle.DustTransition dust = palette.transition(resolveSize(0, level));
        for (int i = 0; i < steps; i++) {
            double y = height * i / (double) steps;
            Location p = loc.clone().add(0, y, 0);
            // Widen toward the top so it reads as a plume, not a wire.
            double r = 0.12 + 0.25 * (i / (double) steps);
            p.add((ThreadLocalRandom.current().nextDouble() - 0.5) * r, 0,
                    (ThreadLocalRandom.current().nextDouble() - 0.5) * r);
            anchor(w, rec, p, palette, dust, i, plan, level);
        }
        if (accentLayer()) {
            emit(w, rec, loc.clone().add(0, height * 0.5, 0), palette.accent(),
                    Math.max(3, (int) (6 * intensity())), 0.25, height * 0.4, 0.25, 0.04, null, level);
        }
    }

    /**
     * Debris kicked off the ground in a radius, using real block textures.
     *
     * <p>Block-crack particles are the cheapest way to make an area effect feel like it touched the
     * world, because they are visibly made of the terrain rather than of coloured dust.
     */
    public static void groundCrack(Location loc, double radius, BlockData block, VfxLevel level) {
        World w = loc.getWorld();
        List<Player> rec = receivers(loc, level);
        if (w == null || rec == null || rec.isEmpty() || block == null) return;

        int count = Math.max(4, (int) Math.round(radius * 6 * intensity()));
        emit(w, rec, loc, Particle.BLOCK_CRUMBLE, count, radius * 0.6, 0.15, radius * 0.6, 0.0,
                block, level);
        emit(w, rec, loc, Particle.DUST_PILLAR, Math.max(2, count / 3), radius * 0.5, 0.05,
                radius * 0.5, 0.0, block, level);
    }

    /** {@link #groundCrack} using the hex's own identity block. */
    public static void groundCrack(Location loc, double radius, HexPalette palette, VfxLevel level) {
        groundCrack(loc, radius, palette.edgeBlock(), level);
    }

    /**
     * A ring that actually expands over time, out to {@code maxRadius} across {@code ticks}.
     *
     * <p>Eased so it leaves fast and settles, which is how a real shockwave reads and what makes the
     * area it covers legible to someone standing in it.
     */
    public static VfxAnimator.Clip shockwave(Location loc, double maxRadius, int ticks,
                                             HexPalette palette, VfxLevel level, UUID owner) {
        Location fixed = loc.clone();
        return VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
            double r = maxRadius * VfxAnimator.easeOutCubic(progress);
            ring(fixed, r, 0, palette, 1.4f, level);
        });
    }

    public static VfxAnimator.Clip shockwave(Location loc, double maxRadius, int ticks,
                                             HexPalette palette) {
        return shockwave(loc, maxRadius, ticks, palette, VfxLevel.CAST, null);
    }

    /** A helix that converges inward over {@code ticks} — a charge-up. */
    public static VfxAnimator.Clip spiralIn(Location center, double startRadius, double height,
                                            int ticks, HexPalette palette, VfxLevel level, UUID owner) {
        Location fixed = center.clone();
        return VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
            double r = startRadius * (1.0 - VfxAnimator.easeInQuad(progress));
            helix(fixed, r, height, 0, 1.5, palette, 1.3f, level);
        });
    }

    /** A helix that opens outward over {@code ticks} — a release. */
    public static VfxAnimator.Clip spiralOut(Location center, double endRadius, double height,
                                             int ticks, HexPalette palette, VfxLevel level, UUID owner) {
        Location fixed = center.clone();
        return VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
            double r = endRadius * VfxAnimator.easeOutCubic(progress);
            helix(fixed, r, height, 0, 1.5, palette, 1.3f, level);
        });
    }

    /**
     * Palette motes that follow an entity for {@code ticks} — a projectile or dash trail.
     *
     * <p>Ends early and by itself if the entity dies or despawns, which is the case an ad hoc
     * repeating task usually forgets.
     */
    public static VfxAnimator.Clip trail(Entity entity, HexPalette palette, int ticks, VfxLevel level) {
        if (entity == null) return null;
        UUID owner = entity instanceof Player p ? p.getUniqueId() : null;
        return VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
            if (!entity.isValid() || entity.isDead()) return;
            Location at = entity.getLocation().add(0, entity.getHeight() * 0.5, 0);
            burst(at, palette, 3, 0.12, 0.02, level);
        });
    }

    /**
     * Slow orbiting motes around an entity for {@code ticks} — the readable "you have a buff" tell.
     *
     * <p>Deliberately few particles moving slowly: a buff needs to be identifiable at a glance
     * without competing with the ability effects around it.
     */
    public static VfxAnimator.Clip aura(Entity entity, HexPalette palette, int ticks, double radius,
                                        VfxLevel level) {
        if (entity == null) return null;
        UUID owner = entity instanceof Player p ? p.getUniqueId() : null;
        return VfxAnimator.play(ticks, owner, level, (tick, progress) -> {
            if (!entity.isValid() || entity.isDead()) return;
            if (tick % 3 != 0) return; // orbit at 7 Hz, not 20: slower reads calmer
            World w = entity.getWorld();
            Location base = entity.getLocation().add(0, entity.getHeight() * 0.55, 0);
            List<Player> rec = receivers(base, level);
            if (w == null || rec == null || rec.isEmpty()) return;

            double spin = tick * 0.12;
            for (int i = 0; i < 3; i++) {
                double a = spin + i * (2 * Math.PI / 3);
                Location p = base.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
                emit(w, rec, p, palette.accent(), 1, 0.02, 0.02, 0.02, 0.0, null, level);
            }
        });
    }

    /**
     * A bright flash frame at {@code loc}.
     *
     * <p>{@link Particle#FLASH} takes a {@link Color} on 1.21.11 and silently requires it — passing
     * none is what made the existing impact polish unreliable. Tinting it to the palette is also a
     * free identity win.
     */
    public static void flash(Location loc, HexPalette palette, int count, VfxLevel level) {
        World w = loc.getWorld();
        List<Player> rec = receivers(loc, level);
        if (w == null || rec == null || rec.isEmpty()) return;
        emit(w, rec, loc, Particle.FLASH, Math.max(1, count), 0, 0, 0, 0, palette.color1(), level);
    }
}
