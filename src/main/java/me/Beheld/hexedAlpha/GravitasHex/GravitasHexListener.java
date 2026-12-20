package me.Beheld.hexedAlpha.GravitasHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.text.MeterBar;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.Impact;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.EntityToggleSwimEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Gravitas, "The Lodestone": weight as a resource.
 *
 * <p>Three actives, one resource, two passives, a utility and a curse. <b>Mass</b> fills from falling
 * and from being hit, and is spent by Anchor; the curse, <b>Leaden</b>, is the price of carrying that
 * much weight and applies whether or not the mace is in hand.
 *
 * <p>Every number is read from config at the moment it is used rather than cached, so
 * {@code /hexreload} applies mid-fight. Every feature has its own {@code enabled} flag.
 *
 * <p><b>Two things here write state that outlives a tick</b> and therefore have explicit teardown on
 * quit, death, world change and disable: Orbit's display entities, and Downforce's and the knockback
 * passive's attribute modifiers. An attribute modifier in particular is written into player data and
 * survives a restart, so its {@link NamespacedKey} must outlive the feature that created it.
 */
public class GravitasHexListener implements Listener {

    /** Marks a mace the Gravitas hex has been forged onto. */
    public static final NamespacedKey hasGravitasHexKey =
            new NamespacedKey("hexed", "has_gravitas_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long METEOR_COOLDOWN_MS = 35_000;
    public static final long WELL_COOLDOWN_MS = 30_000;
    public static final long CRUSH_COOLDOWN_MS = 25_000;

    // --- Mass ---
    private static final double MASS_MAX = 100.0;
    private static final double MASS_PER_BLOCK_FALLEN = 1.0;
    private static final double MASS_PER_HIT_TAKEN = 5.0;
    private static final double MASS_DECAY_PER_SECOND = 1.0;
    private static final int MASS_DECAY_DELAY_SECONDS = 15;

    // --- Mass (the new gain) ---
    private static final double MASS_PER_SMASH = 10.0;

    // --- Weight (new: the enemy-side resource) ---
    private static final int WEIGHT_MAX_STACKS = 5;
    private static final int WEIGHT_GROUNDED_AT = 5;
    private static final int WEIGHT_DECAY_SECONDS = 8;
    private static final int WEIGHT_GROUNDED_SECONDS = 4;
    /** 3 hearts, on the next smash against a Grounded target only. */
    private static final double WEIGHT_GROUNDED_SMASH_BONUS = 6.0;

    // --- Meteor (replaces Anchor) ---
    private static final double METEOR_LAUNCH_HEIGHT = 8.0;
    private static final int METEOR_HANG_TICKS = 10;
    private static final double METEOR_SLAM_VELOCITY = -3.5;
    private static final double METEOR_MAX_RANGE = 12.0;
    private static final double METEOR_RADIUS = 4.0;
    private static final double METEOR_BASE_DAMAGE = 4.0;
    private static final double METEOR_PER_BLOCK = 0.25;
    private static final double METEOR_PER_MASS = 0.08;
    private static final double METEOR_MAX_DAMAGE = 18.0;
    private static final int METEOR_WEIGHT_ON_HIT = 2;
    private static final int METEOR_TIMEOUT_TICKS = 100;
    private static final int METEOR_NOFALL_TICKS = 200;

    // --- Gravity Well (replaces Orbit) ---
    private static final double WELL_RADIUS = 4.0;
    private static final int WELL_DURATION_SECONDS = 5;
    private static final int WELL_SLOWNESS_AMPLIFIER = 1;
    private static final int WELL_WEIGHT_PER_SECOND = 1;
    private static final double WELL_THROW_SPEED = 1.2;
    /** Ticks the thrown stone may fly before it opens wherever it is. */
    private static final int WELL_THROW_TICKS = 30;

    // --- Crush (replaces Downforce) ---
    private static final int CRUSH_WEIGHT = 3;
    private static final double CRUSH_AIRBORNE_DAMAGE = 4.0;

    // --- Passives ---
    private static final double KNOCKBACK_RESISTANCE = 0.6;
    private static final double MASS_AS_HEIGHT = 0.05;
    private static final double PULL_COST = 25.0;
    private static final double PULL_RADIUS = 4.0;
    private static final double PULL_BLOCKS = 1.0;

    // --- Heavy Hands (replaces Plumbline) ---
    private static final double HEAVY_HANDS_BONUS = 0.2;

    // --- Burdened (curse, replaces Leaden) ---
    private static final double BURDENED_SINK_VELOCITY = -0.08;

    /**
     * Keys for our attribute modifiers.
     *
     * <p>These must never be renamed. A modifier lives in the player's own data file, so a key that
     * changes leaves the old one stranded there with nothing left running that knows how to remove it,
     * which is exactly how Speed's removed passives left permanent speed boosts behind.
     */
    private static final NamespacedKey KB_KEY = new NamespacedKey("hexedalpha", "gravitas_kb");
    /**
     * The jump lock, still called {@code gravitas_downforce} although the ability is now Grounded.
     *
     * <p>Deliberate, and it must stay. The key names a modifier sitting in the player data of
     * everyone who was ever Downforced; renaming it to match the new ability would leave every one
     * of those stranded with nothing left running that knows how to remove it. The name is a
     * storage identifier, not a label.
     */
    private static final NamespacedKey JUMP_KEY = new NamespacedKey("hexedalpha", "gravitas_downforce");
    /** Meteor's hang. Removed by the session on every exit path, and swept on shutdown. */
    private static final NamespacedKey GRAVITY_KEY =
            new NamespacedKey("hexedalpha", "gravitas_meteor_gravity");
    /** Heavy Hands. */
    private static final NamespacedKey BREAK_KEY =
            new NamespacedKey("hexedalpha", "gravitas_heavy_hands");

    /** Default Mass bar colour: grey, overridable by {@code mass.bar-color}. */
    private static final TextColor MASS_BAR_COLOR = TextColor.color(0x9A9A9A);

    private static GravitasHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Mass per player, 0..max. Not persisted: it is meant to be spent in the fight that earned it. */
    private final Map<UUID, Double> mass = new HashMap<>();
    /** When each player last gained Mass, so decay can wait out the configured delay. */
    private final Map<UUID, Long> lastMassGain = new HashMap<>();
    /** Players mid-Meteor, who must take no fall damage when they land. */
    private final Map<UUID, Long> noFallUntil = new HashMap<>();
    /** Caster -> their in-flight Meteor. Gameplay, so it is a session, never an animator clip. */
    private final Map<UUID, GravitasMeteorSession> meteors = new HashMap<>();
    /** Caster -> their live Gravity Well. */
    private final Map<UUID, GravitasWellSession> wells = new HashMap<>();
    /** Everyone currently holding or carrying the mace, refreshed by the fast task. */
    private final Set<UUID> holders = new HashSet<>();
    private final Set<UUID> carriers = new HashSet<>();
    /** Weight stacks and the Grounded state. Counting only; this class enforces. */
    private final GravitasWeight weight = new GravitasWeight();
    /**
     * Targets whose jump is suppressed by standing in a Gravity Well, and until when.
     *
     * <p>A lease rather than a state: the well refreshes it every second and it lapses on its own
     * when the target walks out, so leaving the field cannot strand the modifier.
     */
    private final Map<UUID, Long> wellJumpUntil = new HashMap<>();
    /** Whether each player was on the ground last pass, for landing detection. */
    private final Set<UUID> wasOnGround = new HashSet<>();

    private BukkitTask passiveTask;
    /** Runs only while somebody is Grounded. See {@code startGroundedUpkeep}. */
    private BukkitTask groundedUpkeepTask;
    private int passivePass;
    /** One line per run about which mace-smash detection is live. See {@code isMaceSmash}. */
    private static boolean smashPathAnnounced;

    public GravitasHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        // From the constructor, as every other hex with an invoker does it.
        registerInvokers();
        startPassiveTask();
    }

    public static GravitasHexListener getInstance() {
        return instance;
    }

    /**
     * Lets Speculum's Mimic borrow the three actives.
     *
     * <p><b>No Gravitas ability had an invoker before this rework</b>, so Mimic could not mirror
     * this hex at all; it skipped it while choosing a target and the hex was simply invisible to
     * the ability.
     *
     * <p>Each invoker skips this hex's own cooldown check and never starts it: the borrower has
     * already paid Mimic's cooldown, and charging them the Lodestone's as well would lock them out
     * of an ability they do not have. Each returns <b>false</b> on an unmet requirement rather than
     * reporting a cast that did nothing, which is what the boolean on
     * {@code AbilityCastLog.Invoker} is for. Damage scaling is {@code MimicContext}'s job and the
     * caller has already opened it.
     */
    public void registerInvokers() {
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("meteor",
                (borrower, scale) -> castMeteor(borrower, true));
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("gravity_well",
                (borrower, scale) -> castGravityWell(borrower, true));
        // Crush needs something to crush, and a borrower has no melee target: it comes from the
        // crosshair, and "nothing in front of you" is a genuine refusal.
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("crush",
                (borrower, scale) -> {
                    LivingEntity target = crosshairTarget(borrower,
                            num("meteor", "max-range", METEOR_MAX_RANGE));
                    if (target == null) return false;
                    return castCrush(borrower, target, true);
                });
    }

    /** @return the living enemy the player is looking at within {@code range}, or {@code null}. */
    private LivingEntity crosshairTarget(Player player, double range) {
        try {
            Location eye = player.getEyeLocation();
            RayTraceResult hit = player.getWorld().rayTraceEntities(eye, eye.getDirection(), range,
                    0.5, e -> e instanceof LivingEntity && isEnemy(player, e));
            if (hit == null) return null;
            return hit.getHitEntity() instanceof LivingEntity living ? living : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isGravitasHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasGravitasHexKey, PersistentDataType.BOOLEAN);
    }

    /** Actives and the knockback passive want the mace in hand. */
    private static boolean holdsHex(Player player) {
        return isGravitasHexed(player.getInventory().getItemInMainHand());
    }

    /** The Leaden curse follows the weapon, not the hand. */
    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isGravitasHexed(item)) return true;
        }
        return isGravitasHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("gravitas");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("gravitas")) return false;
        return cfg.flag("gravitas", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("gravitas", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("gravitas", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("gravitas", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Lodestone", HexColors.GRAVITAS,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private void sendRegionDenied(Player player) {
        player.sendMessage(deny("the ground here will not take the blow"));
    }

    private boolean isEnemy(Player caster, Entity entity) {
        if (entity == null || entity.equals(caster)) return false;
        if (!(entity instanceof LivingEntity living) || living.isDead() || !living.isValid()) return false;
        if (entity instanceof Player other) {
            if (other.getGameMode() == GameMode.CREATIVE
                    || other.getGameMode() == GameMode.SPECTATOR) {
                return false;
            }
        }
        Trust trust = Trust.get();
        return trust == null || trust.canHarm(caster, living);
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Gravitas VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!me.Beheld.hexedAlpha.core.AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Gravitas feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Mass
    // ==============================================================================================

    private double massOf(UUID id) {
        return mass.getOrDefault(id, 0.0);
    }

    private void setMass(UUID id, double value) {
        double max = num("mass", "max", MASS_MAX);
        double clamped = Math.max(0.0, Math.min(max, value));
        if (clamped <= 0.0) {
            mass.remove(id);
        } else {
            mass.put(id, clamped);
        }
    }

    /** Adds Mass and resets the decay delay, so a fight keeps the meter alive. */
    private void gainMass(UUID id, double amount) {
        if (amount <= 0) return;
        setMass(id, massOf(id) + amount);
        lastMassGain.put(id, System.currentTimeMillis());
    }

    /**
     * Bleeds Mass away once the holder has been idle long enough.
     *
     * <p>The delay is the point: Mass is meant to be banked during a fight and spent in it, not
     * carried between fights. Without the delay, a slam would be impossible to set up, because the
     * weight earned from the fall would be gone before you landed.
     */
    private void tickMassDecay(UUID id) {
        if (massOf(id) <= 0) return;
        long delay = (long) integer("mass", "decay-delay-seconds", MASS_DECAY_DELAY_SECONDS) * 1000L;
        if (System.currentTimeMillis() - lastMassGain.getOrDefault(id, 0L) < delay) return;
        setMass(id, massOf(id) - num("mass", "decay-per-second", MASS_DECAY_PER_SECOND));
    }

    /**
     * The Mass meter, in grey.
     *
     * <p><b>This was indexing the wrong thing.</b> It computed {@code 0xE000 + round(value/max*182)},
     * but 182 is the bar texture's <i>pixel width</i>, which {@code HexCooldownDisplay} lays out
     * around the glyph. The glyph index runs 0 to 20, one step per 5%, which is what Incendium's Heat,
     * Sanguis's Blood and Lux's Radiance all use. The old maths asked for codepoints up to
     * {@code U+E0B6}, which no font here defines, so this bar could only ever render as a missing
     * glyph or as whatever happened to sit at that codepoint.
     *
     * <p>Otherwise the same one-glyph {@code hexedalpha:cinder} bar as Incendium's Heat and
     * Sanguis's Blood, tinted grey, so every meter in the plugin measures and sits the same way.
     */
    public Component buildMassBar(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("mass")) return Component.empty();

        double max = num("mass", "max", MASS_MAX);
        double value = Math.max(0.0, Math.min(max, massOf(player.getUniqueId())));
        return MeterBar.build("gravitas", "mass", value, max, MASS_BAR_COLOR,
                MeterBar.DEFAULT_FONT);
    }

    /** Mass rises when something hits you: being beaten on is how a lodestone gets heavy. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTakeHit(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn() || !featureOn("mass")) return;
            if (!(event.getDamager() instanceof LivingEntity)) return;
            gainMass(player.getUniqueId(), num("mass", "per-hit-taken", MASS_PER_HIT_TAKEN));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas mass-on-hit failed", e);
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> throws the Gravity Well, <b>sneak + F</b> launches the Meteor. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        // Cancelled for any holder either way, so the mace simply has no offhand swap rather than one
        // that works only sometimes.
        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("meteor", player, () -> castMeteor(player, false));
        } else {
            guarded("gravity_well", player, () -> castGravityWell(player, false));
        }
    }

    /**
     * Every hit the holder lands: Crush if it was a sneak, and a stack of Weight either way.
     *
     * <p><b>One handler, because the two would otherwise double-count.</b> A sneak hit that fires
     * Crush applies its own 3 Weight, and a separate "every hit adds 1" handler would quietly make
     * that 4. Here the sneak branch returns, so a Crush is worth exactly what the config says.
     *
     * <p><b>HIGHEST, which is after {@code onMaceSmash} at HIGH.</b> That ordering matters: if
     * Weight were added first, a hit that pushed a target to the Grounded threshold would arm the
     * smash bonus and then be able to consume it itself, giving one hit both the stack and the
     * reward for it.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHolderHit(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn()) return;
            if (!(event.getEntity() instanceof LivingEntity target)) return;
            if (!isEnemy(player, target)) return;

            if (player.isSneaking() && featureOn("crush")
                    && (cooldowns == null || !cooldowns.isActive(player, "crush"))) {
                guarded("crush", player, () -> castCrush(player, target, false));
                return;
            }
            guarded("weight", player,
                    () -> addWeight(player, target, integer("weight", "per-hit", 1)));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas hit routing failed", e);
        }
    }

    // ==============================================================================================
    //  Meteor
    // ==============================================================================================

    /**
     * Up, held for a moment, then down onto whatever the caster is looking at.
     *
     * <p><b>No height requirement.</b> Anchor demanded three blocks of air below the caster, which
     * meant the ability that was meant to open a fight could only be used from a position already
     * won. Meteor supplies its own height, so {@code min-height} is gone from the config and from
     * here.
     */
    private boolean castMeteor(Player caster, boolean mimicked) {
        if (!featureOn("meteor")) return false;
        if (!mimicked && cooldowns != null && cooldowns.isActive(caster, "meteor")) {
            AbilityFeedback.denyCooldown(caster, "The Lodestone", "meteor",
                    cooldowns.remainingSeconds(caster, "meteor"));
            return false;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return false;
        }

        UUID id = caster.getUniqueId();
        GravitasMeteorSession existing = meteors.remove(id);
        if (existing != null) existing.end();

        // Fall immunity is granted on the cast, not on the landing: the landing is exactly when the
        // damage event arrives, so a flag set then is already too late.
        int noFall = integer("meteor", "nofall-ticks", METEOR_NOFALL_TICKS);
        noFallUntil.put(id, System.currentTimeMillis() + noFall * 50L);

        double range = num("meteor", "max-range", METEOR_MAX_RANGE);
        GravitasMeteorSession session = new GravitasMeteorSession(plugin, caster, GRAVITY_KEY,
                num("meteor", "launch-height", METEOR_LAUNCH_HEIGHT),
                integer("meteor", "hang-ticks", METEOR_HANG_TICKS),
                num("meteor", "slam-velocity", METEOR_SLAM_VELOCITY),
                integer("meteor", "timeout-ticks", METEOR_TIMEOUT_TICKS),
                num("meteor", "radius", METEOR_RADIUS),
                () -> aimPoint(caster, range),
                impact -> guarded("meteor", caster,
                        () -> meteorImpact(caster, impact.at(), impact.blocksFallen())),
                () -> caster.sendMessage(deny("the meteor never came down")),
                () -> meteors.remove(id));
        meteors.put(id, session);

        if (!mimicked && cooldowns != null) {
            cooldowns.start(caster, "meteor", cooldownMs("meteor", METEOR_COOLDOWN_MS));
        }
        // The cast beat lives in the session, which starts on the same tick: see
        // GravitasVfx.meteorCast and meteorRise.
        return true;
    }

    /**
     * @return where the caster is aiming, capped at {@code range}
     *
     * <p>Taken at the END of the hang rather than at the cast, so the hang is aiming time rather
     * than a pause. A raytrace that hits nothing returns the far end of the look vector, which makes
     * an unaimed Meteor land ahead of the caster instead of refusing to fire.
     */
    private Location aimPoint(Player caster, double range) {
        try {
            Location eye = caster.getEyeLocation();
            RayTraceResult hit = caster.getWorld().rayTrace(eye, eye.getDirection(), range,
                    FluidCollisionMode.NEVER, true, 0.3,
                    e -> e != null && !e.equals(caster) && e instanceof LivingEntity);
            if (hit != null && hit.getHitPosition() != null) {
                return hit.getHitPosition().toLocation(caster.getWorld());
            }
            return eye.clone().add(eye.getDirection().multiply(range));
        } catch (Exception e) {
            return caster.getLocation();
        }
    }

    /** The landing: damage in a radius, Weight on everything hit, and Mass spent on the pull. */
    private void meteorImpact(Player caster, Location at, double blocksFallen) {
        if (at.getWorld() == null) return;
        if (!regionAllows(at)) {
            sendRegionDenied(caster);
            return;
        }

        double damage = num("meteor", "base-damage", METEOR_BASE_DAMAGE)
                + num("meteor", "per-block", METEOR_PER_BLOCK) * blocksFallen
                + num("meteor", "per-mass", METEOR_PER_MASS) * massOf(caster.getUniqueId());
        damage = Math.min(damage, num("meteor", "max-damage", METEOR_MAX_DAMAGE));

        double radius = num("meteor", "radius", METEOR_RADIUS);
        int weightOnHit = integer("meteor", "weight-on-hit", METEOR_WEIGHT_ON_HIT);

        for (Entity entity : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!isEnemy(caster, entity)) continue;
            try {
                living.setNoDamageTicks(0);
                living.damage(damage, caster);
                addWeight(caster, living, weightOnHit);
                GravitasVfx.meteorHit(living, caster);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Gravitas meteor impact failed", e);
            }
        }

        GravitasVfx.meteorImpact(caster, at, radius, blocksFallen,
                massOf(caster.getUniqueId()));
    }

    /**
     * No fall damage while a Meteor is in the air.
     *
     * <p>Also banks the fall that produced it, because landing with damage clears
     * {@code getFallDistance()} as part of resolving the hit, so {@link #trackLanding} would see
     * zero.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        try {
            if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
            if (!(event.getEntity() instanceof Player player)) return;
            if (!hexOn()) return;

            if (holdsHex(player) && featureOn("mass")) {
                bankFall(player, player.getFallDistance());
            }

            Long until = noFallUntil.get(player.getUniqueId());
            if (until == null) return;
            if (System.currentTimeMillis() >= until) {
                noFallUntil.remove(player.getUniqueId());
                return;
            }
            event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas fall-damage handling failed", e);
        }
    }

    private void clearMeteor(UUID id) {
        GravitasMeteorSession session = meteors.remove(id);
        if (session != null) session.end();
    }

    // ==============================================================================================
    //  Gravity Well
    // ==============================================================================================

    /**
     * A thrown lodestone that becomes a field: it grounds runners and drops arrows.
     *
     * <p>Replaces Orbit, which was three stones circling the holder and read as decoration. This
     * does the same job the stones were supposed to do, stopping projectiles, but as a place on the
     * ground that also holds people still, so it sets a target up for Meteor instead of only
     * protecting the caster.
     */
    private boolean castGravityWell(Player caster, boolean mimicked) {
        if (!featureOn("gravity_well")) return false;
        if (!mimicked && cooldowns != null && cooldowns.isActive(caster, "gravity_well")) {
            AbilityFeedback.denyCooldown(caster, "The Lodestone", "gravity_well",
                    cooldowns.remainingSeconds(caster, "gravity_well"));
            return false;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return false;
        }

        UUID id = caster.getUniqueId();
        GravitasWellSession existing = wells.remove(id);
        if (existing != null) existing.end();

        double speed = num("gravity_well", "throw-speed", WELL_THROW_SPEED);
        GravitasWellSession session = new GravitasWellSession(plugin, caster,
                caster.getEyeLocation(),
                caster.getEyeLocation().getDirection().multiply(speed),
                num("gravity_well", "radius", WELL_RADIUS),
                Math.max(20, integer("gravity_well", "duration-seconds", WELL_DURATION_SECONDS) * 20),
                WELL_THROW_TICKS,
                sampleGround(caster),
                this::isEnemy,
                target -> guarded("gravity_well", caster, () -> wellHold(caster, target)),
                () -> wells.remove(id));
        wells.put(id, session);

        if (!mimicked && cooldowns != null) {
            cooldowns.start(caster, "gravity_well",
                    cooldownMs("gravity_well", WELL_COOLDOWN_MS));
        }
        // The open beat fires when the stone lands, not here: see GravitasVfx.wellOpen.
        safeVfx(() -> AbilitySounds.note(caster, Sound.ITEM_MACE_SMASH_AIR, 0.6f, 1.2f));
        return true;
    }

    /** Once a second, to each enemy standing in a well: slowed, pinned, and one Weight heavier. */
    private void wellHold(Player caster, LivingEntity target) {
        int amplifier = integer("gravity_well", "slowness-amplifier", WELL_SLOWNESS_AMPLIFIER);
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, amplifier,
                true, false, true));
        // The jump suppression is a lease, refreshed every second the target stays in the field and
        // allowed to lapse when they leave. refreshJumpLocks is the single owner of the modifier.
        wellJumpUntil.put(target.getUniqueId(), System.currentTimeMillis() + 1_200L);
        applyJumpLock(target);
        addWeight(caster, target, integer("gravity_well", "weight-per-second", WELL_WEIGHT_PER_SECOND));
    }

    private void clearWell(UUID id) {
        GravitasWellSession session = wells.remove(id);
        if (session != null) session.end();
    }

    /** @return the block under the caster, for the thrown stone's appearance. */
    private BlockData sampleGround(Player player) {
        try {
            Block under = player.getLocation().clone().subtract(0, 1, 0).getBlock();
            if (under.getType().isSolid()) return under.getBlockData();
        } catch (Exception ignored) {
        }
        return Material.STONE.createBlockData();
    }

    // ==============================================================================================
    //  Crush, and the Weight it applies
    // ==============================================================================================

    /**
     * Drags a target down and loads them with Weight.
     *
     * <p><b>This no longer locks anyone down by itself.</b> Downforce applied the whole no-jump,
     * no-sprint, no-pearl state directly, on a 45 second cooldown. Crush instead applies most of the
     * Weight needed to get there, so the lockdown is something the holder builds toward with hits
     * and the well rather than something one button grants.
     */
    private boolean castCrush(Player caster, LivingEntity target, boolean mimicked) {
        if (!featureOn("crush") || target == null) return false;
        if (!mimicked && cooldowns != null && cooldowns.isActive(caster, "crush")) {
            AbilityFeedback.denyCooldown(caster, "The Lodestone", "crush",
                    cooldowns.remainingSeconds(caster, "crush"));
            return false;
        }
        if (!regionAllows(target.getLocation())) {
            sendRegionDenied(caster);
            return false;
        }

        boolean airborne = !target.isOnGround();
        addWeight(caster, target, integer("crush", "weight-applied", CRUSH_WEIGHT));

        // Dragged down. Re-applied is unnecessary here: it is one shove, not a flight.
        try {
            Vector v = target.getVelocity();
            target.setVelocity(new Vector(v.getX() * 0.4, Math.min(v.getY(), -1.4), v.getZ() * 0.4));
        } catch (Exception ignored) {
        }

        if (airborne) {
            double damage = num("crush", "airborne-damage", CRUSH_AIRBORNE_DAMAGE);
            if (damage > 0) {
                target.setNoDamageTicks(0);
                target.damage(damage, caster);
            }
        }

        if (!mimicked && cooldowns != null) {
            cooldowns.start(caster, "crush", cooldownMs("crush", CRUSH_COOLDOWN_MS));
        }
        GravitasVfx.crush(caster, target, airborne);
        caster.sendMessage(Glyphs.statusLine("Crush", HexColors.GRAVITAS,
                Component.text("weight " + weight.count(target.getUniqueId()) + "/"
                        + integer("weight", "grounded-at", WEIGHT_GROUNDED_AT),
                        NamedTextColor.GRAY)));
        return true;
    }

    /**
     * Adds Weight, and grounds the target if that was enough.
     *
     * <p>The one door into the resource, so the threshold is checked in exactly one place.
     */
    private void addWeight(Player caster, LivingEntity target, int count) {
        if (!featureOn("weight") || target == null || count <= 0) return;
        UUID id = target.getUniqueId();
        if (weight.isGrounded(id)) return;   // already down; stacks would be wasted

        int max = integer("weight", "max-stacks", WEIGHT_MAX_STACKS);
        long decay = Math.max(1, integer("weight", "decay-seconds", WEIGHT_DECAY_SECONDS)) * 1000L;
        int now = weight.add(id, count, max, decay);

        int threshold = integer("weight", "grounded-at", WEIGHT_GROUNDED_AT);
        if (now < threshold) {
            // Drawn here rather than on a timer: the count only changes when a stack lands.
            GravitasVfx.weightPips(target, now);
            return;
        }
        ground(caster, target);
    }

    /** Lands the Grounded state: the lockdown, for a few seconds, and nothing else. */
    private void ground(Player caster, LivingEntity target) {
        long ms = Math.max(1, integer("weight", "grounded-seconds", WEIGHT_GROUNDED_SECONDS)) * 1000L;
        weight.ground(target.getUniqueId(), ms);
        applyJumpLock(target);

        GravitasVfx.grounded(target);
        if (target instanceof Player victim) {
            victim.sendMessage(Glyphs.statusLine("Grounded", HexColors.GRAVITAS,
                    Component.text("too heavy to leave the ground", NamedTextColor.GRAY)));
        }
        caster.sendMessage(Glyphs.statusLine("Grounded", HexColors.GRAVITAS,
                Component.text(nameOf(target) + " is pinned for "
                        + weight.groundedSecondsLeft(target.getUniqueId()) + "s",
                        NamedTextColor.GRAY)));
    }

    private static String nameOf(LivingEntity target) {
        return target instanceof Player player ? player.getName()
                : target.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    // ==============================================================================================
    //  Grounded: the lockdown itself
    // ==============================================================================================

    /**
     * The jump lock, and the only writer of it.
     *
     * <p>Two things can suppress a jump now, Grounded and standing in a Gravity Well, so the
     * modifier is applied and removed from one place that asks whether <i>either</i> is true.
     * Two writers racing to remove each other's modifier is how one gets left behind permanently,
     * and an attribute modifier lives in the player's own data file.
     */
    private void refreshJumpLocks() {
        java.util.Set<UUID> watched = new HashSet<>(weight.grounded());
        watched.addAll(wellJumpUntil.keySet());
        long now = System.currentTimeMillis();
        for (UUID id : watched) {
            boolean well = wellJumpUntil.getOrDefault(id, 0L) > now;
            if (!well) wellJumpUntil.remove(id);
            boolean shouldHold = weight.isGrounded(id) || well;
            Entity entity = Bukkit.getEntity(id);
            if (!(entity instanceof LivingEntity living)) {
                if (!shouldHold) wellJumpUntil.remove(id);
                continue;
            }
            if (shouldHold) {
                applyJumpLock(living);
            } else {
                removeJumpLock(living);
            }
        }
    }

    /**
     * The 10-tick ring under everyone currently Grounded.
     *
     * <p>Its own timer, started lazily and stopped as soon as nobody is pinned, because the passive
     * pass runs at 20 ticks and a lock reminder at that rate reads as a stutter. Lazily so that a
     * server where nobody holds the mace pays nothing at all for it.
     */
    private void startGroundedUpkeep() {
        if (groundedUpkeepTask != null) return;
        if (weight.grounded().isEmpty()) return;
        groundedUpkeepTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            try {
                java.util.Set<UUID> pinned = weight.grounded();
                boolean any = false;
                for (UUID id : pinned) {
                    if (!weight.isGrounded(id)) continue;
                    Entity entity = Bukkit.getEntity(id);
                    if (entity instanceof LivingEntity living) {
                        GravitasVfx.groundedUpkeep(living);
                        any = true;
                    }
                }
                if (!any && groundedUpkeepTask != null) {
                    groundedUpkeepTask.cancel();
                    groundedUpkeepTask = null;
                }
            } catch (Exception e) {
                if (groundedUpkeepTask != null) {
                    groundedUpkeepTask.cancel();
                    groundedUpkeepTask = null;
                }
            }
        }, 10L, 10L);
    }

    private void applyJumpLock(LivingEntity target) {
        try {
            AttributeInstance jump = target.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump == null) return;
            for (AttributeModifier m : jump.getModifiers()) {
                if (JUMP_KEY.equals(m.getKey())) return;   // already held
            }
            // MULTIPLY_SCALAR_1 at -1.0 zeroes jump height whatever the base value is, which is more
            // robust than setting an absolute number for a mob with a different base.
            jump.addModifier(new AttributeModifier(JUMP_KEY, -1.0,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } catch (Throwable ignored) {
            // Attribute differences must never break the ability.
        }
    }

    private void removeJumpLock(LivingEntity target) {
        try {
            AttributeInstance jump = target.getAttribute(Attribute.JUMP_STRENGTH);
            if (jump == null) return;
            for (AttributeModifier m : jump.getModifiers()) {
                if (JUMP_KEY.equals(m.getKey())) jump.removeModifier(m);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Grounded refuses a sprint. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSprint(PlayerToggleSprintEvent event) {
        if (!event.isSprinting()) return;
        if (weight.isGrounded(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    /** Grounded refuses a riptide. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRiptide(PlayerRiptideEvent event) {
        if (weight.isGrounded(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    /** Grounded refuses a wind charge or an ender pearl: both are ways to leave the ground. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onEscapeItem(PlayerInteractEvent event) {
        try {
            Action action = event.getAction();
            if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
            // An air click arrives already "cancelled", and the event fires once per hand. Without
            // the hand check this refused the off-hand copy only.
            if (event.getHand() != EquipmentSlot.HAND) return;
            ItemStack used = event.getItem();
            if (used == null) return;
            if (used.getType() != Material.WIND_CHARGE && used.getType() != Material.ENDER_PEARL) return;
            if (!weight.isGrounded(event.getPlayer().getUniqueId())) return;

            event.setCancelled(true);
            event.getPlayer().sendMessage(deny("too heavy to leave the ground"));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas grounded escape-block failed", e);
        }
    }

    // ==============================================================================================
    //  Burdened (curse) and the glide/swim handlers
    // ==============================================================================================

    /**
     * Too heavy to glide, too heavy to swim up: but only while the mace is in your HAND.
     *
     * <p><b>This is the whole change from Leaden.</b> The curse used to test
     * {@code carriesHex(player)}, so carrying the Lodestone anywhere in your inventory banned the
     * elytra outright, which on an SMP means the weapon cannot be transported. It now tests
     * {@code holdsHex(player)}: the weight is still real, but it is a choice made in the moment and
     * reversed by switching item.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (!event.isGliding()) return;
            if (hexOn() && featureOn("burdened") && holdsHex(player)) {
                event.setCancelled(true);
                player.sendMessage(deny("too heavy to fly"));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas burdened glide-block failed", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwim(EntityToggleSwimEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (!event.isSwimming()) return;
            if (!hexOn() || !featureOn("burdened")) return;
            if (!holdsHex(player)) return;
            event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas burdened swim-block failed", e);
        }
    }

    /**
     * The sink, clamped every tick while in water.
     *
     * <p>Only ever downward, and only in water, so it cannot interfere with anything else. Drowning
     * is a real possibility and that is intended.
     */
    private void tickBurdened(Player player) {
        if (!hexOn() || !featureOn("burdened") || !holdsHex(player)) return;
        if (!player.isInWater()) return;
        try {
            Vector v = player.getVelocity();
            double sink = num("burdened", "sink-velocity", BURDENED_SINK_VELOCITY);
            if (v.getY() > sink) {
                player.setVelocity(new Vector(v.getX(), sink, v.getZ()));
            }
        } catch (Exception ignored) {
        }
    }

    // ==============================================================================================
    //  Passives
    // ==============================================================================================

    private void tickKnockbackResistance(Player player, boolean held) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
            if (inst == null) return;

            AttributeModifier existing = null;
            for (AttributeModifier m : inst.getModifiers()) {
                if (KB_KEY.equals(m.getKey())) {
                    existing = m;
                    break;
                }
            }
            boolean want = held && hexOn() && featureOn("passives");
            if (!want) {
                if (existing != null) inst.removeModifier(existing);
                return;
            }
            double value = num("passives", "knockback-resistance", KNOCKBACK_RESISTANCE);
            if (existing != null) {
                if (Math.abs(existing.getAmount() - value) < 1.0e-6) return;
                inst.removeModifier(existing);
            }
            inst.addModifier(new AttributeModifier(KB_KEY, value,
                    AttributeModifier.Operation.ADD_NUMBER));
        } catch (Throwable ignored) {
        }
    }

    /**
     * @return whether this hit was a mace smash
     *
     * <p><b>Exactly, if the server will say so.</b> 1.21 has a real {@code minecraft:mace_smash}
     * damage type, and comparing the damage source's type against it is the only answer that cannot
     * be fooled. The previous version <i>inferred</i> a smash from {@code ENTITY_ATTACK} plus a fall
     * distance over 1.5, which is a guess about vanilla's internals that nothing verified.
     *
     * <p><b>The inference is kept as a fallback rather than deleted, and it runs whenever the exact
     * test says no.</b> This was written without a server to check the mapping against. If a smash
     * does not carry that damage type here, trusting the exact test alone would silently switch off
     * Momentum Smash, the Mass gain and the pull, which is precisely how Pallor's Rootbound came to
     * be dead code: correct-looking, unreachable, and reported by nothing.
     *
     * <p>So the two failure modes were weighed rather than split. A false positive counts an
     * ordinary attack made while falling as a smash, which is exactly what the previous version
     * already did, so it is no worse than the status quo. A false negative kills three passives
     * outright. The fallback therefore stays in the path, and which test answered is logged once so
     * that the first smash anyone lands settles the question in the console.
     *
     * <p>{@code DamageType} is registry-backed and cannot be touched before the server's registries
     * exist, which is why the comparison is on the key string and there is no static field holding
     * {@code DamageType.MACE_SMASH}.
     */
    private boolean isMaceSmash(EntityDamageByEntityEvent event, Player player) {
        try {
            DamageSource source = event.getDamageSource();
            if (source != null) {
                DamageType type = source.getDamageType();
                if (type != null && "mace_smash".equals(type.key().value())) {
                    announceSmashPath("the mace_smash damage type");
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Registry or API differences fall through to the inference.
        }
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return false;
        if (player.getFallDistance() < 1.5f) return false;
        announceSmashPath("the fall-distance fallback");
        return true;
    }

    /** One line per server run, naming which detection is live. */
    private void announceSmashPath(String how) {
        if (smashPathAnnounced) return;
        smashPathAnnounced = true;
        plugin.getLogger().info("Gravitas: mace smashes are being detected by " + how + ".");
    }

    /**
     * Everything a mace smash does: the Mass bonus, the Grounded bonus, the Mass it earns, and the
     * pull.
     *
     * <p>One handler, because all four need the same "was that a smash" answer and splitting them
     * would mean four copies of a question that is already hard to answer.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMaceSmash(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn()) return;
            if (!(event.getEntity() instanceof LivingEntity victim)) return;
            if (!isMaceSmash(event, player)) return;

            double extra = 0.0;

            // Momentum Smash: Mass counts as extra fall height. An approximation of vanilla's curve,
            // which no API exposes, applied to the BONUS alone so the real smash damage is untouched.
            if (featureOn("passives")) {
                double extraHeight = num("passives", "mass-as-height", MASS_AS_HEIGHT)
                        * massOf(player.getUniqueId());
                if (extraHeight > 0) {
                    float fallDistance = Math.max(1.5f, player.getFallDistance());
                    extra += Math.max(0.0, smashDamageFor(fallDistance + extraHeight)
                            - smashDamageFor(fallDistance));
                }
            }

            // The Grounded bonus is consumed by this one smash, not granted for the whole lockdown.
            if (featureOn("weight") && weight.consumeSmashBonus(victim.getUniqueId())) {
                extra += num("weight", "grounded-smash-bonus", WEIGHT_GROUNDED_SMASH_BONUS);
                safeVfx(() -> Impact.at(victim, player, Impact.Size.LARGE, HexPalette.GRAVITAS));
            }

            if (extra > 0) event.setDamage(event.getDamage() + extra);

            if (featureOn("mass")) {
                gainMass(player.getUniqueId(), num("mass", "per-smash", MASS_PER_SMASH));
            }
            gravitysPull(player, victim.getLocation());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas mace-smash handling failed", e);
        }
    }

    /**
     * Gravity's Pull: a landed smash spends Mass and drags everything nearby one block inward.
     *
     * <p>Spends nothing and pulls nothing when there is not enough Mass, so it never half-fires.
     */
    private void gravitysPull(Player caster, Location at) {
        if (!featureOn("passives") || at.getWorld() == null) return;
        double cost = num("passives", "pull-cost", PULL_COST);
        if (massOf(caster.getUniqueId()) < cost) return;

        double radius = num("passives", "pull-radius", PULL_RADIUS);
        double blocks = num("passives", "pull-blocks", PULL_BLOCKS);
        boolean pulled = false;
        for (Entity entity : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!isEnemy(caster, entity)) continue;
            // Same world already, since they came from getNearbyEntities, so no distance throw.
            Vector toward = at.toVector().subtract(living.getLocation().toVector());
            toward.setY(0);
            if (toward.lengthSquared() < 1.0e-6) continue;
            try {
                living.setVelocity(living.getVelocity()
                        .add(toward.normalize().multiply(blocks * 0.3)));
                GravitasVfx.dragTrail(living, at);
                pulled = true;
            } catch (Exception ignored) {
            }
        }
        if (!pulled) return;

        setMass(caster.getUniqueId(), massOf(caster.getUniqueId()) - cost);
        GravitasVfx.pull(at, radius, caster.getUniqueId());
    }

    /** The vanilla mace fall-damage curve, as closely as it can be reproduced without the source. */
    private static double smashDamageFor(double blocks) {
        if (blocks <= 0) return 0;
        double damage = 0;
        double first = Math.min(blocks, 3.0);
        damage += first * 4.0;
        if (blocks > 3.0) {
            double second = Math.min(blocks - 3.0, 5.0);
            damage += second * 2.0;
        }
        if (blocks > 8.0) {
            damage += (blocks - 8.0) * 1.0;
        }
        return damage;
    }

    // ==============================================================================================
    //  Heavy Hands
    // ==============================================================================================

    /**
     * Breaks blocks faster while the mace is held.
     *
     * <p>Replaces Plumbline, which read the depth to ore under the holder's feet and had nothing to
     * do with the rest of the hex.
     *
     * <p><b>It speeds up everything, not just stone.</b> An attribute cannot be restricted to a
     * material, and the alternative, intercepting every block-break to adjust its progress, is a far
     * larger and more fragile piece of machinery than a mining bonus is worth. The config comment
     * says so plainly rather than letting an owner discover it.
     */
    private void tickHeavyHands(Player player, boolean held) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.BLOCK_BREAK_SPEED);
            if (inst == null) return;

            AttributeModifier existing = null;
            for (AttributeModifier m : inst.getModifiers()) {
                if (BREAK_KEY.equals(m.getKey())) {
                    existing = m;
                    break;
                }
            }
            boolean want = held && hexOn() && featureOn("heavy_hands");
            if (!want) {
                if (existing != null) inst.removeModifier(existing);
                return;
            }
            double value = num("heavy_hands", "break-speed-bonus", HEAVY_HANDS_BONUS);
            if (existing != null) {
                if (Math.abs(existing.getAmount() - value) < 1.0e-6) return;
                inst.removeModifier(existing);
            }
            inst.addModifier(new AttributeModifier(BREAK_KEY, value,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        } catch (Throwable ignored) {
        }
    }

    private void stripHeavyHands(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.BLOCK_BREAK_SPEED);
            if (inst == null) return;
            for (AttributeModifier m : inst.getModifiers()) {
                if (BREAK_KEY.equals(m.getKey())) inst.removeModifier(m);
            }
        } catch (Throwable ignored) {
        }
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        // --- Fast task: only the two things that genuinely need per-tick resolution ---------------
        //
        // Leaden has to clamp velocity every tick to stop a swimmer rising, and fall distance has to
        // be read on the exact tick a holder lands. Both were on the 20-tick pass and neither worked.
        // It iterates the cached holder/carrier sets rather than every online player, so the cost is
        // proportional to how many people actually carry the mace, which is normally none.
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (UUID id : new ArrayList<>(carriers)) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !player.isOnline()) continue;
                try {
                    tickBurdened(player);
                } catch (Exception ignored) {
                    // One player's curse must not stop the sweep.
                }
            }
            for (UUID id : new ArrayList<>(holders)) {
                Player player = Bukkit.getPlayer(id);
                if (player == null || !player.isOnline()) continue;
                try {
                    trackLanding(player);
                } catch (Exception ignored) {
                }
            }
        }, 1L, 1L);

        // --- Slow task: everything that is fine once a second -------------------------------------
        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            passivePass++;
            holders.clear();
            carriers.clear();

            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    UUID id = player.getUniqueId();
                    boolean held = holdsHex(player);

                    if (held) holders.add(id);
                    if (carriesHex(player)) carriers.add(id);

                    // Widened for the borrow. tickKnockbackResistance applies or removes from
                    // this one boolean, so the modifier comes off a borrower by the same path it
                    // comes off a holder who sheathes the mace. The cached holder and carrier sets
                    // above are NOT widened: they drive Mass and the Leaden curse.
                    tickKnockbackResistance(player, PassiveShare.or(held, player, "gravitas"));

                    // Heavy Hands follows the same borrow rule as knockback resistance, and
                    // applies or removes from one boolean so it comes off by the same path.
                    tickHeavyHands(player, PassiveShare.or(held, player, "gravitas"));

                    if (!held || !hexOn()) continue;
                    if (featureOn("mass")) {
                        tickMassDecay(id);
                        GravitasVfx.massMotes(player, massOf(id));
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Gravitas passive pass failed for " + player.getName(), e);
                }
            }

            // Grounded and the wells both suppress a jump, so one pass owns the modifier and
            // decides, per target, whether either is still true.
            try {
                refreshJumpLocks();
                startGroundedUpkeep();
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Gravitas jump-lock upkeep failed", e);
            }
        }, 20L, 20L);
    }

    /**
     * Banks Mass for a fall.
     *
     * <p><b>The old version sampled {@code isOnGround()} once a second</b>, so most falls were seen
     * entirely in the air or entirely on the ground but almost never on the transition between them,
     * and Mass from falling barely accumulated. It also tracked its own high-water mark across those
     * coarse samples, which drifted.
     *
     * <p>Now driven by the 1-tick holder task and read from {@link Player#getFallDistance()}, which
     * vanilla maintains exactly and resets on landing. Sampling it on the tick a holder goes from
     * airborne to grounded is both simpler and correct. {@link #onFallDamage} feeds the same method
     * for the case where the landing produces damage, since the value is cleared as part of that.
     */
    private void trackLanding(Player player) {
        UUID id = player.getUniqueId();
        boolean onGround = player.isOnGround();
        boolean was = wasOnGround.contains(id);

        if (onGround && !was) {
            bankFall(player, lastFallDistance.getOrDefault(id, 0.0f));
        }

        // Remember the last airborne reading: by the tick isOnGround flips true, vanilla has already
        // zeroed getFallDistance, so the value has to come from the tick before.
        if (!onGround) {
            lastFallDistance.put(id, player.getFallDistance());
            wasOnGround.remove(id);
        } else {
            lastFallDistance.remove(id);
            wasOnGround.add(id);
        }
    }

    /** Converts a fall distance into Mass. Safe to call twice for one landing: the second is a no-op. */
    private void bankFall(Player player, float fallDistance) {
        if (fallDistance <= 0.5f) return;
        if (!holdsHex(player) || !hexOn() || !featureOn("mass")) return;
        UUID id = player.getUniqueId();
        // Guard against the damage event and the tick task both crediting the same landing.
        long now = System.currentTimeMillis();
        if (now - lastFallCredit.getOrDefault(id, 0L) < 250L) return;
        lastFallCredit.put(id, now);

        gainMass(id, fallDistance * num("mass", "per-block-fallen", MASS_PER_BLOCK_FALLEN));
    }

    /** Last airborne fall distance per player, sampled before vanilla clears it on landing. */
    private final Map<UUID, Float> lastFallDistance = new HashMap<>();
    /** When each player was last credited for a fall, so one landing cannot be banked twice. */
    private final Map<UUID, Long> lastFallCredit = new HashMap<>();

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
        // The attribute modifiers are the one thing that would survive a relog, so they are stripped
        // from the live entity while it is still reachable.
        removeJumpLock(event.getPlayer());
        stripKnockback(event.getPlayer());
        stripHeavyHands(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        clearPlayer(event.getEntity().getUniqueId());
        removeJumpLock(event.getEntity());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // Mass survives a world change; a well cannot, since its field was left behind, and an
        // in-flight Meteor cannot either. A Meteor also holds a gravity modifier, and its end() is
        // the only thing that takes that off.
        UUID id = event.getPlayer().getUniqueId();
        clearWell(id);
        clearMeteor(id);
        noFallUntil.remove(id);
        lastFallDistance.remove(id);
    }

    /** Everything keyed to one player. */
    public void clearPlayer(UUID id) {
        mass.remove(id);
        lastMassGain.remove(id);
        noFallUntil.remove(id);
        wasOnGround.remove(id);
        lastFallDistance.remove(id);
        lastFallCredit.remove(id);
        holders.remove(id);
        carriers.remove(id);
        wellJumpUntil.remove(id);
        weight.forget(id);
        clearWell(id);
        clearMeteor(id);
    }

    /**
     * Last-resort removal of Meteor's gravity hold.
     *
     * <p>The session removes its own modifier on every exit path it has. This exists for the one
     * case it cannot cover: the plugin being disabled while a Meteor is mid-flight, where the task
     * is cancelled out from under the session. A gravity modifier left behind is written into player
     * data and would leave someone floating after a restart.
     */
    private void stripMeteorGravity(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.GRAVITY);
            if (inst == null) return;
            for (AttributeModifier m : inst.getModifiers()) {
                if (GRAVITY_KEY.equals(m.getKey())) inst.removeModifier(m);
            }
            player.setGravity(true);
        } catch (Throwable ignored) {
        }
    }

    private void stripKnockback(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
            if (inst == null) return;
            for (AttributeModifier m : inst.getModifiers()) {
                if (KB_KEY.equals(m.getKey())) inst.removeModifier(m);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Called from {@code GravitasHex.onDisable()}. */
    public void shutdown() {
        try {
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }
            if (groundedUpkeepTask != null) {
                groundedUpkeepTask.cancel();
                groundedUpkeepTask = null;
            }
            for (UUID owner : new ArrayList<>(wells.keySet())) {
                clearWell(owner);
            }
            // Ending a Meteor is what removes its gravity modifier, so this must run before the
            // sweep below rather than relying on it.
            for (UUID owner : new ArrayList<>(meteors.keySet())) {
                clearMeteor(owner);
            }
            // Attribute modifiers are written into player data, so every online holder must be
            // stripped before the plugin goes away and stops being able to.
            for (Player player : Bukkit.getOnlinePlayers()) {
                stripKnockback(player);
                removeJumpLock(player);
                stripHeavyHands(player);
                stripMeteorGravity(player);
            }
            // Anything Grounded or held by a well may be a mob, which the loop above does not cover.
            java.util.Set<UUID> pinned = new HashSet<>(weight.grounded());
            pinned.addAll(wellJumpUntil.keySet());
            for (UUID id : pinned) {
                Entity e = Bukkit.getEntity(id);
                if (e instanceof LivingEntity living) removeJumpLock(living);
            }
            mass.clear();
            lastMassGain.clear();
            noFallUntil.clear();
            wasOnGround.clear();
            lastFallDistance.clear();
            lastFallCredit.clear();
            holders.clear();
            carriers.clear();
            wellJumpUntil.clear();
            weight.clearAll();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Gravitas shutdown failed", e);
        }
    }
}
