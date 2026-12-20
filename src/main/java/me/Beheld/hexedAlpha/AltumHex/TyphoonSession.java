package me.Beheld.hexedAlpha.AltumHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One live Typhoon: a vortex that drags everything nearby inward, lifts it, and hurls it skyward.
 *
 * <p><b>This is the original implementation, recovered.</b> An earlier pass rebuilt the ability from
 * its constants alone, because git, backups and the built jar were all unavailable — and that rebuild
 * silently lost the actual centrepiece. The real source was later found in
 * {@code src_backup_prerewrite.zip}, and the whirlpool rings, the full funnel and the launch
 * technique below all come from it rather than from a second guess.
 *
 * <p>Every tuning number is read from config at play time, so {@code /hexreload} reaches a vortex
 * mid-cast. The constants here are defaults only.
 */
final class TyphoonSession {

    // --- defaults; config overrides all of them ----------------------------------------------------
    static final double RANGE = 25.0;
    private static final double RADIUS = 6.0;              // visual funnel radius
    private static final double HEIGHT = 6.0;              // funnel height and vertical catch band
    private static final int RING_POINTS = 36;             // particles per funnel layer
    private static final int RING_LAYERS = 6;              // vertical layers up the funnel
    static final int SUCK_DURATION_TICKS = 38;
    static final double SUCK_RADIUS = 8.0;
    private static final double PULL_STRENGTH = 0.6;
    private static final double SWIRL_STRENGTH = 0.4;
    private static final double RISE_PER_TICK = 0.18;
    private static final double MAX_RISE = 5.0;
    private static final double RISE_VELOCITY_CAP = 0.5;
    private static final double SUCK_DAMAGE = 0.5;
    private static final int SUCK_DAMAGE_INTERVAL = 8;
    static final double SPIKE_DAMAGE = 5.0;   // 2.5 hearts, through armour
    static final double SPIKE_POWER = 3.0;
    static final boolean FALL_DAMAGE = false;
    static final int FALL_GRACE_TICKS = 200;

    // Ring growth: each ring snaps to START_SCALE then interpolates to WIDTH_MAX_SCALE.
    private static final int GROW_TICKS = 8;
    private static final int RING_STAGGER_GAP_TICKS = 2;
    private static final float START_SCALE = 0.5f;
    private static final float WIDTH_MAX_SCALE = 5.0f;
    private static final float HEIGHT_RATIO = 0.8f;
    private static final float MAX_HEIGHT_SCALE = 4.0f;
    private static final float BASE_LIFT = 1.0f;
    private static final List<String> DEFAULT_RING_MODELS =
            List.of("whirlpool_ring1", "whirlpool_ring2", "whirlpool_ring3");

    /** Hard lifetime: a thrown error or chunk unload can never strand a victim mid-pull. */
    private static final int SAFETY_MARGIN_TICKS = 40;

    /** The funnel body's two dust tones, from the original. */
    private static final Particle.DustOptions LIGHT_BLUE =
            new Particle.DustOptions(Color.fromRGB(120, 200, 255), 1.4f);
    private static final Particle.DustOptions PALE_BLUE =
            new Particle.DustOptions(Color.fromRGB(180, 230, 255), 1.2f);

    private final AltumHexListener owner;
    private final UUID casterId;
    private final Location centre;

    /** The three whirlpool ring displays, grown in one at a time. */
    private final List<ItemDisplay> rings = new ArrayList<>();
    /** Everyone the vortex has caught this cast; drives the strip and the spike. */
    private final Set<UUID> caught = new HashSet<>();
    /** Those already stripped, so the strip fires once per entity per cast, not every tick. */
    private final Set<UUID> stripped = new HashSet<>();

    private BukkitTask task;
    private int tick;
    private boolean ended;

    TyphoonSession(AltumHexListener owner, UUID casterId, Location centre) {
        this.owner = owner;
        this.casterId = casterId;
        this.centre = centre.clone();
        spawnRings();
        castSounds();
    }

    void setTask(BukkitTask task) {
        this.task = task;
    }

    boolean isExpired() {
        return ended || tick > suckDuration() + SAFETY_MARGIN_TICKS;
    }

    // --- config -------------------------------------------------------------------------------------

    private double num(String key, double def) {
        return owner.cfgNumber("typhoon", key, def);
    }

    private int integer(String key, int def) {
        return owner.cfgInteger("typhoon", key, def);
    }

    private int suckDuration() {
        return integer("suck-duration-ticks", SUCK_DURATION_TICKS);
    }

    private double suckRadius() {
        return num("suck-radius", SUCK_RADIUS);
    }

    // ================================================================================================
    //  The whirlpool rings
    // ================================================================================================

    /**
     * Spawns the three ring displays at zero scale.
     *
     * <p><b>These carry resource-pack item models.</b> {@code setItemModel} points at
     * {@code minecraft:whirlpool_ring1/2/3}; with the pack installed they render as whirlpool
     * geometry, and without it they render as scaled light blue stained glass. The model names are
     * config-driven so the fallback can be changed without a rebuild.
     */
    private void spawnRings() {
        World world = centre.getWorld();
        if (world == null) return;
        List<String> models = owner.typhoonRingModels(DEFAULT_RING_MODELS);
        owner.safeVfxPublic(() -> {
            for (String model : models) {
                ItemDisplay ring = spawnRing(world, model);
                if (ring != null) rings.add(ring);
            }
        });
    }

    private ItemDisplay spawnRing(World world, String modelName) {
        ItemStack glass = new ItemStack(Material.LIGHT_BLUE_STAINED_GLASS);
        glass.editMeta(m -> m.setItemModel(NamespacedKey.minecraft(modelName)));

        // Force the display upright: the spawn location carries the caster's yaw/pitch, and
        // Billboard.FIXED honours the entity's own rotation — so zero it before spawn AND on the
        // entity, or the funnel tilts to wherever the caster happened to be looking.
        Location spawnLoc = centre.clone();
        spawnLoc.setYaw(0f);
        spawnLoc.setPitch(0f);

        ItemDisplay ring = world.spawn(spawnLoc, ItemDisplay.class, d -> {
            d.setRotation(0f, 0f);
            d.setItemStack(glass);
            d.setBillboard(Display.Billboard.FIXED);   // flat; the swirl is the texture's own animation
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setShadowRadius(0f);
            d.setShadowStrength(0f);
            d.setViewRange(1.5f);
            d.setPersistent(false);
            // Zero scale = invisible until this ring's staggered growth window begins.
            d.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f), new Quaternionf(),
                    new Vector3f(0f, 0f, 0f), new Quaternionf()));
        });
        VfxSession.register(ring, "altum", casterId);
        return ring;
    }

    /**
     * Scales one ring on the X/Z plane, growing Y with it so the stacked swirl stays proportional.
     *
     * <p>The lift keeps the narrow tip planted at the spawn point, so the funnel grows straight up
     * rather than sinking into the ground as it scales.
     */
    private void scaleRing(ItemDisplay disp, float scaleXZ, int durationTicks) {
        disp.setInterpolationDelay(0);
        disp.setInterpolationDuration(durationTicks);
        float heightScale = Math.min(scaleXZ * HEIGHT_RATIO, MAX_HEIGHT_SCALE);
        float lift = heightScale * BASE_LIFT;
        disp.setTransformation(new Transformation(
                new Vector3f(0f, lift, 0f), new Quaternionf(),
                new Vector3f(scaleXZ, heightScale, scaleXZ), new Quaternionf()));
    }

    private void castSounds() {
        owner.safeVfxPublic(() -> {
            AbilitySounds.note(centre, Sound.AMBIENT_UNDERWATER_LOOP, 1.6f, 0.7f);
            AbilitySounds.note(centre, Sound.ENTITY_DOLPHIN_PLAY, 1.0f, 0.8f);
            AbilitySounds.note(centre, Sound.ENTITY_BREEZE_CHARGE, 1.0f, 0.49f);
        });
    }

    // ================================================================================================
    //  The vortex
    // ================================================================================================

    void tick() {
        if (ended) return;
        int t = tick++;

        Player caster = owner.onlinePlayer(casterId);
        if (caster == null) {          // caster gone: fizzle rather than pull with no attribution
            end();
            return;
        }

        growRings(t);

        // A soft watery churn while the whirlpool spins up, so it gurgles rather than appearing.
        if (t <= GROW_TICKS) {
            owner.safeVfxPublic(() ->
                    AbilitySounds.note(centre, Sound.ITEM_BUCKET_EMPTY, 0.35f, 1.5f));
        }

        if (t >= suckDuration()) {
            spikeAll(caster);
            end();
            return;
        }

        pullPhase(caster, t);
        drawFunnel(t);
    }

    private void growRings(int t) {
        for (int i = 0; i < rings.size(); i++) {
            int startTick = i * (GROW_TICKS + RING_STAGGER_GAP_TICKS);
            if (t != startTick) continue;
            ItemDisplay ring = rings.get(i);
            if (ring == null || !ring.isValid()) continue;
            owner.safeVfxPublic(() -> {
                // Two calls on purpose: the first snaps to the start scale with no interpolation,
                // the second starts the interpolation from there. Collapsed into one, the ring would
                // lerp from zero and the growth would read as a fade rather than a bloom.
                scaleRing(ring, START_SCALE, 0);
                scaleRing(ring, WIDTH_MAX_SCALE, GROW_TICKS);
            });
        }
    }

    /** Pull, swirl, lift and chip everything caught in the vortex. */
    private void pullPhase(Player caster, int t) {
        World world = centre.getWorld();
        double radius = suckRadius();
        double radiusSq = radius * radius;
        double height = num("height", HEIGHT);
        boolean damageTick = (t % integer("suck-damage-interval", SUCK_DAMAGE_INTERVAL)) == 0;

        // Velocity is applied every OTHER tick for players. Player movement is client-authoritative:
        // setVelocity every tick means the server and client fight each other twenty times a second,
        // which is what the rubber-banding was.
        boolean moveTick = (t % 2) == 0;

        for (Entity e : world.getNearbyEntities(centre, radius, height, radius)) {
            if (e.getUniqueId().equals(casterId)) continue;
            if (e instanceof Projectile proj) {
                proj.setVelocity(new Vector(0, -0.2, 0));   // knock projectiles out of the air
                continue;
            }
            if (!(e instanceof LivingEntity victim) || victim.isDead() || !victim.isValid()) continue;
            if (!Trust.get().canHarm(caster, victim)) continue;

            Location at = victim.getLocation();
            double dx = at.getX() - centre.getX();
            double dz = at.getZ() - centre.getZ();
            double dy = at.getY() - centre.getY();
            // getNearbyEntities takes an axis-aligned BOX, whose horizontal corners reach radius*1.41.
            // Without this, someone standing diagonally at 11 blocks was caught by an 8-block vortex.
            if (dx * dx + dz * dz > radiusSq) continue;
            if (dy < -2.0 || dy > height) continue;

            caught.add(victim.getUniqueId());
            stripEffects(victim);

            if (damageTick) {
                owner.trueDamage(victim, num("suck-damage", SUCK_DAMAGE), caster);
            }
            if (moveTick || !(victim instanceof Player)) {
                applyVortex(victim, t, radius);
            }
        }
    }

    /** First contact: tear off the configured effects, once. */
    private void stripEffects(LivingEntity victim) {
        if (!stripped.add(victim.getUniqueId())) return;

        boolean took = false;
        for (PotionEffectType type : owner.typhoonStrips()) {
            if (victim.hasPotionEffect(type)) {
                victim.removePotionEffect(type);
                took = true;
            }
        }
        if (!took) return;

        AbilitySounds.note(victim.getLocation(), Sound.ITEM_BUCKET_FILL, 0.8f, 0.6f);
        if (victim instanceof Player hit) {
            hit.sendMessage(Glyphs.statusLine("Typhoon", HexColors.ALTUM,
                    Component.text("the water tears your strength away", NamedTextColor.GRAY)));
        }
    }

    /**
     * Drags one victim toward the centre, spins them around it, and lifts them.
     *
     * <p>The pull <b>falls off with distance</b>: someone at the rim drifts in, someone at the centre
     * is held. A flat pull yanked edge victims as hard as centre ones, which is most of what made it
     * feel erratic.
     *
     * <p>The lift is driven toward a target height that depends only on elapsed ticks, never on how
     * many victims are caught — entity collision would otherwise sap some victims' climb and they
     * would rise at visibly different rates from the same cast.
     */
    private void applyVortex(LivingEntity victim, int t, double radius) {
        Location at = victim.getLocation();
        Vector toCentre = centre.toVector().subtract(at.toVector());
        toCentre.setY(0);
        double dist = toCentre.length();

        Vector velocity;
        if (dist > 1.0E-3) {
            double falloff = 1.0 - Math.min(1.0, dist / radius);
            // Clamped near the centre too, so a victim who reaches it is not flung back out.
            double pullMag = num("pull-strength", PULL_STRENGTH) * (0.3 + 0.7 * falloff);
            if (dist < 1.0) pullMag *= dist;

            Vector pull = toCentre.clone().normalize().multiply(pullMag);
            Vector swirl = new Vector(-toCentre.getZ(), 0, toCentre.getX())
                    .normalize().multiply(num("swirl-strength", SWIRL_STRENGTH) * falloff);
            velocity = pull.add(swirl);
        } else {
            velocity = new Vector(0, 0, 0);
        }

        // Do not shove them into terrain: a victim pressed against a wall rubber-bands or suffocates.
        // Cheap block check rather than a raycast — it only needs to catch the obvious case.
        Location next = at.clone().add(velocity.getX(), 0, velocity.getZ());
        if (!next.getBlock().isPassable()) {
            velocity.setX(0);
            velocity.setZ(0);
        }

        double targetY = centre.getY()
                + Math.min(t * num("rise-per-tick", RISE_PER_TICK), num("max-rise", MAX_RISE));
        double riseDy = targetY - at.getY();
        double cap = num("rise-velocity-cap", RISE_VELOCITY_CAP);
        velocity.setY(Math.max(-cap, Math.min(cap, riseDy)));

        if (victim instanceof Player) {
            // Blended rather than replaced: the player keeps some of their own motion, so their input
            // still matters and the client has far less to correct.
            victim.setVelocity(victim.getVelocity().multiply(0.6).add(velocity));
        } else {
            // Mobs are server-authoritative and have none of that problem.
            victim.setVelocity(velocity);
        }
    }

    // ================================================================================================
    //  The spike
    // ================================================================================================

    private void spikeAll(Player caster) {
        World world = centre.getWorld();
        double damage = num("spike-damage", SPIKE_DAMAGE);
        for (UUID id : caught) {
            if (id.equals(casterId)) continue;
            Entity e = Bukkit.getEntity(id);
            if (e instanceof LivingEntity victim && !victim.isDead() && victim.isValid()) {
                spikeVictim(victim, caster, damage);
            }
        }
        caught.clear();

        double radius = num("radius", RADIUS);
        owner.safeVfxPublic(() -> {
            AbilitySounds.note(centre, Sound.ENTITY_PLAYER_SPLASH, 1.5f, 0.6f);
            AbilitySounds.note(centre, Sound.ITEM_BUCKET_EMPTY, 1.5f, 0.5f);
            AbilitySounds.note(centre, Sound.ENTITY_DOLPHIN_SPLASH, 1.2f, 0.7f);
            Location up = centre.clone().add(0, 1, 0);
            world.spawnParticle(Particle.SPLASH, up, 80, radius * 0.5, 1.0, radius * 0.5, 0.4);
            world.spawnParticle(Particle.BUBBLE, up, 50, radius * 0.5, 1.0, radius * 0.5, 0.1);
        });
    }

    /**
     * Launches one victim skyward.
     *
     * <p>The order matters and is the original's: damage first (so armour, a raised shield or
     * lingering i-frames cannot eat it), then zero the fall distance, nudge them off the ground, and
     * set the velocity <b>last</b> this tick. The upward Y is then re-asserted on the next two ticks,
     * because on flat ground the server's own ground reconciliation otherwise swallows the launch
     * entirely — this is what makes the lift actually happen.
     */
    private void spikeVictim(LivingEntity victim, Player caster, double damage) {
        if (!FALL_DAMAGE) owner.suppressFallDamage(victim.getUniqueId());

        owner.trueDamage(victim, damage, caster);

        victim.setFallDistance(0f);
        victim.teleport(victim.getLocation().add(0, 0.35, 0));

        double power = num("spike-power", SPIKE_POWER);
        Vector v = victim.getVelocity();
        // Half their horizontal momentum is kept, so a running victim is thrown along their travel
        // rather than straight up off the spot.
        victim.setVelocity(new Vector(v.getX() * 0.5, power, v.getZ() * 0.5));

        final UUID id = victim.getUniqueId();
        for (int delay = 1; delay <= 2; delay++) {
            owner.runLater(() -> {
                Entity e = Bukkit.getEntity(id);
                if (e instanceof LivingEntity le && !le.isDead() && le.isValid()) {
                    le.setFallDistance(0f);
                    if (le.getVelocity().getY() < power) {
                        Vector cur = le.getVelocity();
                        le.setVelocity(new Vector(cur.getX(), power, cur.getZ()));
                    }
                }
            }, delay);
        }
    }

    // ================================================================================================
    //  Visuals
    // ================================================================================================

    /**
     * The funnel: stacked rings widening with height, twisting per layer into a spiral.
     *
     * <p>Every point of every layer is drawn. An earlier rebuild stepped the loop by 6, which meant
     * six points per layer instead of {@link #RING_POINTS} — thirty-six tiny particles spread over a
     * six-block funnel, which was effectively invisible.
     */
    private void drawFunnel(int t) {
        owner.safeVfxPublic(() -> {
            World world = centre.getWorld();
            double radius = num("radius", RADIUS);
            double height = num("height", HEIGHT);
            int layers = Math.max(1, integer("ring-layers", RING_LAYERS));
            int points = Math.max(1, integer("ring-points", RING_POINTS));
            double angleOffset = t * 0.4;

            for (int layer = 0; layer < layers; layer++) {
                double hy = height * layer / Math.max(1, layers - 1);
                double layerRadius = radius * (0.5 + 0.5 * (hy / height));  // narrow base, wide mouth
                double spin = angleOffset + layer * 0.5;                    // twist per layer
                for (int i = 0; i < points; i++) {
                    if (!VfxBudget.tryGlobal()) return;
                    double a = (2 * Math.PI * i / points) + spin;
                    Location p = centre.clone().add(
                            Math.cos(a) * layerRadius, hy, Math.sin(a) * layerRadius);
                    world.spawnParticle(Particle.DUST, p, 1, 0.05, 0.05, 0.05, 0.0, LIGHT_BLUE);
                    if ((i & 1) == 0 && VfxBudget.tryGlobal()) {
                        world.spawnParticle(Particle.DUST, p, 1, 0.05, 0.05, 0.05, 0.0, PALE_BLUE);
                    }
                    if (i % 6 == 0 && VfxBudget.tryGlobal()) {
                        world.spawnParticle(Particle.FALLING_WATER, p, 1, 0.05, 0.1, 0.05, 0.0);
                    }
                }
            }

            // Base spray plus a storm hum whose pitch climbs as the vortex spins up.
            if (VfxBudget.tryGlobal()) {
                world.spawnParticle(Particle.SPLASH, centre.clone().add(0, 0.2, 0),
                        10, radius * 0.6, 0.1, radius * 0.6, 0.05);
            }
            float pitch = (float) Math.min(2.0, 0.6 + 0.9 * ((double) t / suckDuration()));
            AbilitySounds.note(centre, Sound.ITEM_BUCKET_EMPTY, 0.5f, pitch);
        });
    }

    // ================================================================================================
    //  Teardown
    // ================================================================================================

    /** Cancels the task and removes every ring. Safe to call more than once. */
    void end() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        caught.clear();
        stripped.clear();
        // A leaked ItemDisplay at scale 5 is very visible, so unregister pairs every removal.
        for (ItemDisplay ring : rings) {
            if (ring == null) continue;
            VfxSession.unregister(ring);
            if (ring.isValid()) ring.remove();
        }
        rings.clear();
        // The task was cancelled from inside its own body, so nothing else will ever run to clear
        // this caster's registry entry. Without it the next cast is refused as already-turning.
        owner.forgetTyphoon(casterId);
    }
}
