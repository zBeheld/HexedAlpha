package me.Beheld.hexedAlpha.SculkHex;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * Renders a black hole (billboarded ItemDisplay using the resource-pack "black_hole" model)
 * and drags nearby entities gently toward it.
 *
 * <p>The core is bound and animated as a scaled ItemDisplay: bind the model
 * via {@code setItemModel}, then grow/collapse the scale through client-side interpolation
 * ({@code setInterpolationDelay}/{@code setInterpolationDuration} + {@code setTransformation}).
 * The animated sprite plus orbiting particles supply the motion, so no manual spin is needed.
 */
public class SculkBlackHoleTask extends BukkitRunnable {

    /** Default pull radius. Config-driven; see {@link #pullRadius()}. */
    private static final double PULL_RADIUS = 25.0;
    private static final int DURATION_TICKS = 100; // 5 seconds at 20 tps

    private static final float START_SCALE = 0.1f;
    private static final float FINAL_SCALE = 3.0f;
    private static final int GROW_TICKS = 10;
    private static final int COLLAPSE_TICKS = 10;

    private final Location center;
    private final ItemDisplay display;
    private final UUID casterId;

    private int ticks = 0;

    public SculkBlackHoleTask(Location center, ItemDisplay display, UUID casterId) {
        this.center = center;
        this.display = display;
        this.casterId = casterId;
    }

    @Override
    public void run() {
        // Final tick: clean up and stop.
        if (ticks >= DURATION_TICKS) {
            if (display.isValid()) {
                me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(display);
                display.remove();
            }
            cancel();
            return;
        }

        // Smooth grow on spawn, collapse at the end.
        if (ticks == 0) {
            scaleDisplay(FINAL_SCALE, GROW_TICKS);
        } else if (ticks == DURATION_TICKS - COLLAPSE_TICKS) {
            scaleDisplay(START_SCALE, COLLAPSE_TICKS);
        }

        double rotation = ticks * 0.15;

        renderVFX(rotation);
        pullEntities();

        ticks++;
    }

    // --- Orbit particles around the sphere ---

    private void renderVFX(double rotation) {
        // Orbit radius larger than the sphere so the rings surround it.
        final double orbit = 2.8;

        // Counter-rotating inner smoke ring: 6 particles.
        for (int i = 0; i < 6; i++) {
            double angle = -rotation + i * (Math.PI * 2 / 6);
            Location ringLoc = center.clone().add(
                    Math.cos(angle) * orbit, 0.1, Math.sin(angle) * orbit);
            center.getWorld().spawnParticle(Particle.SMOKE, ringLoc, 1, 0, 0, 0, 0.01);
        }

        // Outer portal ring: 10 particles.
        for (int i = 0; i < 10; i++) {
            double angle = rotation + i * (Math.PI * 2 / 10);
            Location portalLoc = center.clone().add(
                    Math.cos(angle) * orbit, 0.1, Math.sin(angle) * orbit);
            center.getWorld().spawnParticle(Particle.PORTAL, portalLoc, 1, 0, 0, 0, 0.05);

            // Bright accent so the dark sphere stands out against sky/terrain.
            center.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, portalLoc, 1, 0, 0, 0, 0);
        }

        // Enchant sparkle every 5 ticks.
        if (ticks % 5 == 0) {
            center.getWorld().spawnParticle(Particle.ENCHANT,
                    center.clone().add(0, 0.5, 0), 3, 0.2, 0.2, 0.2, 0.02);
        }
    }

    // --- Inward pull: capture victims and pin them at the core ---

    /**
     * @return the configured pull radius.
     *
     * <p>Read at play time so {@code /hexreload} applies mid-session. Note the pull <b>strength</b> is
     * distance-scaled (see {@code power} below) and always bottoms out at 0.10 at the rim, whatever the
     * radius: widening the field does not weaken the edge, but it does mean a distant victim is nudged
     * at 0.10/tick against drag and will barely move until they are well inside it.
     */
    private double pullRadius() {
        me.Beheld.hexedAlpha.core.HexConfig cfg = me.Beheld.hexedAlpha.core.HexConfig.get();
        return cfg == null ? PULL_RADIUS
                : cfg.number("sculk", "sculk_blackhole", "pull-radius", PULL_RADIUS);
    }

    private void pullEntities() {
        double R = pullRadius();
        boolean damageTick = ticks % 10 == 0; // one damaging swirl every half second
        Player caster = damageTick ? Bukkit.getPlayer(casterId) : null;
        // Magic damage bypasses armor; keep caster attribution when they're online.
        DamageSource swirlDamage = null;
        if (damageTick) {
            DamageSource.Builder builder = DamageSource.builder(DamageType.MAGIC);
            if (caster != null) builder.withCausingEntity(caster).withDirectEntity(caster);
            swirlDamage = builder.build();
        }

        for (Entity e : center.getWorld().getNearbyEntities(center, R, R, R)) {
            if (!(e instanceof LivingEntity le)) continue;
            if (e.getUniqueId().equals(casterId)) continue;
            if (me.Beheld.hexedAlpha.core.Trust.get() != null
                    && !me.Beheld.hexedAlpha.core.Trust.get().canHarm(casterId, le)) continue; // trusted players spared

            Vector toCenter = center.toVector().subtract(e.getLocation().toVector());
            double dist = toCenter.length();
            if (dist > R) continue;

            double CAPTURE = 1.5;
            if (dist <= CAPTURE) {
                // Captured: SET (not add) the velocity to a spring toward the exact center so
                // orbital momentum is killed and they hover pinned at the core.
                le.setVelocity(toCenter.multiply(0.5));
            } else {
                double power = 0.10 + 0.25 * (1.0 - dist / R);      // ~0.10 rim -> ~0.35 core
                Vector pull = toCenter.normalize().multiply(power);
                le.setVelocity(le.getVelocity().multiply(0.5).add(pull)); // damp so momentum can't build
            }

            // Black-hole debuffs, refreshed each tick so they wear off ~1.5s after escaping.
            le.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 30, 255, true, false));
            le.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 30, 0, true, false));
            le.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 30, 0, true, false));

            // 0.5 armor-bypassing damage per swirl, every 10 ticks.
            if (damageTick) {
                le.setNoDamageTicks(0); // bypass i-frames so the swirl lands each time
                // Flagged as ability damage. swirlDamage names the caster as the DIRECT entity, so
                // this surfaces as an EntityDamageByEntityEvent with the player as damager — the
                // exact shape the Lightbound curse filters on. Unflagged, a lit caster's 0.5 swirl
                // would have 2.0 subtracted from it and land as nothing at all.
                SculkHexListener.beginAbilityDamage();
                try {
                    le.damage(0.5, swirlDamage);
                } finally {
                    SculkHexListener.endAbilityDamage();
                }
            }
        }
    }

    /**
     * Smoothly scales the core ItemDisplay uniformly to {@code scale} over {@code durationTicks}
     * via client-side interpolation (0 = snap), no rotation — the swirl is the model's own baked
     * animation. Mirrors AltumHexListener.scaleDisplay.
     */
    private void scaleDisplay(float scale, int durationTicks) {
        if (!display.isValid()) return;
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(durationTicks);
        display.setTransformation(new Transformation(
                new Vector3f(0f, 0f, 0f),
                new Quaternionf(),
                new Vector3f(scale, scale, scale),
                new Quaternionf()));
    }

    /**
     * Spawns the billboarded ItemDisplay core using the resource-pack "black_hole" model, bound
     * through {@code setItemModel}. Starts at a tiny scale so
     * the task can interpolate it up to full size.
     */
    public static ItemDisplay spawnCore(Location center) {
        ItemStack orb = new ItemStack(Material.PAPER);              // base item is irrelevant
        ItemMeta meta = orb.getItemMeta();
        meta.setItemModel(NamespacedKey.minecraft("black_hole"));
        orb.setItemMeta(meta);

        ItemDisplay disp = (ItemDisplay) center.getWorld().spawnEntity(center, EntityType.ITEM_DISPLAY);
        disp.setItemStack(orb);
        disp.setBillboard(Display.Billboard.CENTER);               // faces player -> reads as a 3D sphere
        disp.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        disp.setBrightness(new Display.Brightness(15, 15));        // full-bright, unaffected by world light
        disp.setViewRange(3.0f);
        disp.setShadowRadius(0f);
        disp.setShadowStrength(0f);

        // Start tiny; the task interpolates up to full scale on the first tick.
        disp.setTransformation(new Transformation(
                new Vector3f(0f, 0f, 0f),
                new Quaternionf(),
                new Vector3f(START_SCALE, START_SCALE, START_SCALE),
                new Quaternionf()));
        return disp;
    }
}
