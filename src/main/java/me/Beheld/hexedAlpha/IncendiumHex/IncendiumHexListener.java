package me.Beheld.hexedAlpha.IncendiumHex;

import me.Beheld.hexedAlpha.HexCooldownDisplay;
import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Incendium — the "relentless aggressor" fire hex. Two passives (Lava Strider + Cinderborn
 * fire immunity) and two intertwined engines:
 *   • HEAT — a per-player 0..100 meter that scales every fire hit and, at max, ignites a
 *     Wildfire overdrive. It rises on fire hits / standing in fire and bleeds when disengaged.
 *   • CINDER — per-victim stacks that burn over time, escalate with the caster's Heat, and
 *     spread to nearby foes (contagion) when heavily stacked.
 * Three abilities feed the engines: Fireball (sneak + F), Immolate/Detonate
 * (sneak-right), and Meteor Strike (swap-hands / F).
 */
public class IncendiumHexListener implements Listener {

    /** Marks a weapon that has absorbed the Incendium Hex. */
    public static final NamespacedKey hasIncendiumHexKey =
            new NamespacedKey("hexed", "hasincendiumhex");

    // === Passive: Cinderborn (permanent fire resistance) ===
    private static final int PASSIVE_TASK_INTERVAL = 1;      // per-tick scan (lava swim/heat must be smooth)
    private static final int FIRE_RES_REFRESH_INTERVAL = 20; // re-apply fire resistance every second
    private static final int FIRE_RES_DURATION_TICKS = 60;   // outlasts the refresh so it never lapses

    // === Passive: Lava Strider (swim through lava under your own control) ===
    private static final double LAVA_SWIM_SPEED = 0.5;       // horizontal, per tick
    private static final double LAVA_VERTICAL_SPEED = 0.1;   // rise and dive rate

    // === CORE SYSTEM A — HEAT ===
    private static final double HEAT_MAX = 100.0;
    /**
     * Default for {@code passives.heat-damage-bonus}, now <b>0.0 — Heat no longer scales damage</b>.
     *
     * <p>It used to reach x1.5 at full Heat, with a further +0.35 in Wildfire. That made every
     * configured damage number a floor rather than the amount delivered, and since a player casting
     * abilities is building Heat by definition, the configured value was the one they were least
     * likely to experience — which is why repeated tuning passes on this hex kept missing.
     *
     * <p>Heat still does everything else: it fills the bar, it gates Meteor Strike, and at maximum it
     * triggers Wildfire. Wildfire now grants <b>only</b> the halved cooldowns.
     *
     * <p>Kept as a config key rather than deleted, so the scaling can be brought back with
     * {@code /hexreload} if it is ever wanted again.
     */
    private static final double HEAT_DAMAGE_SCALE = 0.0;
    /**
     * Heat per landing melee hit — the <b>default</b> behind {@code passives.heat-gain-per-hit}.
     *
     * <p>Every heat and damage figure below is now a config default rather than the value actually
     * used. They were previously read straight from the constant at the call site, which meant
     * editing config.yml changed nothing at all and retuning the hex needed a rebuild.
     */
    private static final double HEAT_GAIN_PER_HIT = 10.0;    // 10 melee hits to Wildfire
    private static final double HEAT_GAIN_STANDING_IN_FIRE = 0.0; // fire/lava no longer builds Heat — only landing hits do
    private static final double HEAT_DECAY_PER_TICK = 0.25;  // Heat bled per tick when not dealing fire damage
    private static final long HEAT_DECAY_GRACE_MS = 600;     // delay after the last fire hit before decay resumes
    // Wildfire overdrive at full Heat.
    private static final int WILDFIRE_DURATION_TICKS = 60;   // 3s of overdrive
    private static final double WILDFIRE_COOLDOWN_FACTOR = 0.5;   // ability cooldowns halved during Wildfire
    private static final double WILDFIRE_DAMAGE_BONUS = 0.0;      // Wildfire is cooldowns only now
    private static final double WILDFIRE_EXIT_HEAT = 0.0;        // Heat drops to 0 when Wildfire ends

    // === CORE SYSTEM B — CINDER STACKS (pure Detonate fuel — no DoT, no spread, no heat) ===
    private static final int CINDER_MAX_STACKS = 10;
    /** Attacker -> landed melee hits, for the every-Nth-hit Cinder grant. */
    private final Map<UUID, Integer> meleeCinderCounts = new HashMap<>();
    /** Stacks lapse this long after their last refresh. Config-driven; halved from 100 (5s). */
    /** Stacks lapse this long after their last refresh. Config-driven. */
    private static final int CINDER_DECAY_TICKS = 100;           // 5s without a refresh
    private static final int VICTIM_FIRE_TICKS = 60;             // visual fire applied to Cinder victims (3s)
    private static final float CINDER_LABEL_SCALE = 0.8f;       // size of the floating stack-count text
    private static final TextColor CINDER_LABEL_COLOR = TextColor.color(255, 140, 0); // ember orange

    // --- Fireball (replaced Conflagration) ---
    public static final long FIREBALL_COOLDOWN_MS = 30_000;
    private static final double FIREBALL_DAMAGE = 4.0;            // 2 hearts, through armor
    private static final double FIREBALL_HEAT_GAIN = 25.0;        // a quarter of the 0-100 Heat bar
    private static final double FIREBALL_SPEED = 2.6;             // projectile velocity multiplier
    /**
     * Radius of the proximity sweep around a live fireball.
     *
     * <p>A vanilla {@code Fireball} has a small fixed bounding box and no API resizes it, so a
     * near-miss that visually clips the target passes straight through. The sweep is the hitbox.
     */
    private static final double FIREBALL_HITBOX_RADIUS = 1.5;
    /** Hard lifetime for the sweep task. An uncancelled 1-tick task per fireball is a leak. */
    private static final int FIREBALL_MAX_LIFETIME_TICKS = 100;
    /**
     * Cinder a Fireball applies. <b>The item lore deliberately says 3.</b>
     *
     * <p>Not a mistake and not drift: the discrepancy is intentional, so do not "correct" either side
     * to match the other. See the matching note in {@code HexLore.incendiumBody}.
     */
    private static final int FIREBALL_CINDER_STACKS = 2;
    /** Marks a projectile as this ability's, so the damage handler never matches on shooter alone. */
    private static final NamespacedKey FIREBALL_KEY = new NamespacedKey("hexed", "incendium_fireball");
    /**
     * Marks a fireball launched on behalf of <b>another hex</b>, and carries the damage it should
     * land.
     *
     * <p>The value is the payload, so the projectile itself says what it is for and the hit path
     * needs no cross-hex lookup. Its presence also means "no Heat, no Cinder": those are Incendium's
     * own economy and another hex must not feed or spend them.
     */
    private static final NamespacedKey FIREBALL_PLAIN_KEY =
            new NamespacedKey("hexedalpha", "fireball_plain_damage");

    /**
     * Cinder applied by Meteor Strike and its mini-meteors.
     *
     * <p>Was {@code METEOR_CINDER_PER_HIT}: despite the name it was always shared with the
     * meteor paths, so deleting it with Conflagration would have broken them. Renamed rather than
     * removed.
     */
    private static final int METEOR_CINDER_PER_HIT = 2;

    // === Melee: holder's sword swings also ignite ===
    private static final int MELEE_CINDER_PER_HIT = 1;            // stacks granted when a melee hit scores
    /** Landed melee hits per Cinder stack. Was every hit; now every other one. */
    private static final int MELEE_CINDER_INTERVAL = 2;

    // === ABILITY 2 — Immolate / Detonate (sneak + RIGHT, when not armed) ===
    public static final long DETONATE_COOLDOWN_MS = 45_000;
    /**
     * The Doused action-bar symbol.
     *
     * <p>ASCII by default. Ice's Preserved uses U+2744 and Altum's Parched U+25C6, both of which
     * appear to render, but neither has been confirmed on a client from here and U+2614 is a less
     * certain codepoint than either. Config-driven so it can be swapped without a rebuild.
     */
    private static final String DOUSED_SYMBOL = "~";

    /** Detonate's double-click window. Mirrors {@code SpeedHexListener.DASH_DOUBLE_CLICK_MS}. */
    private static final long DETONATE_DOUBLE_CLICK_MS = 400;
    private static final double DETONATE_RADIUS = 6.0;
    private static final double DETONATE_DAMAGE_PER_STACK = 0.6667; // 3 stacks per heart; 10 stacks = 3.33 hearts
    private static final double DETONATE_EXECUTE_THRESHOLD = 6.0; // mobs at/below this health after the burst are executed
    private static final boolean DETONATE_EXECUTE_PLAYERS = false; // players are never instakilled (tunable)
    private static final double DETONATE_MULTI_TARGET_HEAT = 20.0; // Heat spike when 2+ targets pop
    private static final double DETONATE_SINGLE_TARGET_HEAT = 15.0; // 0 or 1 target popped

    // === ABILITY 3 — Meteor Strike (swap-hands / F) ===
    public static final long METEOR_COOLDOWN_MS = 12_000;
    private static final double METEOR_TARGET_RANGE = 30.0;       // auto-lock reach
    /** Ticks of descent during which the impact point stops following the target. */
    private static final int METEOR_LOCK_IN_TICKS = 10;
    private static final double METEOR_SPAWN_HEIGHT = 30.0;       // blocks above the ground the meteor spawns
    private static final double METEOR_FALL_SPEED = 1.5;          // blocks/tick of vertical descent (sets the fall duration)
    private static final float FIREBALL_ROCK_SCALE = 0.55f;     // magma rock riding a fireball
    private static final int FIREBALL_RIDE_TICKS = 140;         // hard stop, so a stray shot cannot ride forever
    private static final float METEOR_SCALE = 2.5f;             // main meteor BlockDisplay uniform scale (centered)
    private static final double METEOR_DIAGONAL_OFFSET = 0.0;     // 0 = spawn straight above and fall vertically (no diagonal)
    private static final int METEOR_INTERP_TICKS = 3;           // BlockDisplay teleport-interpolation for a smooth glide
    /** Points of trail emitted per tick, spread along the segment the model visibly covered. */
    private static final int METEOR_TRAIL_STEPS = 3;
    private static final double METEOR_RING_RADIUS = 8.0;         // telegraph ring radius (follows the victim)
    private static final double METEOR_EXPLODE_RADIUS = 4.0;      // main blast radius on ground impact
    private static final double METEOR_DAMAGE = 6.0;            // main impact; 3 hearts
    private static final double METEOR_CRATER_RADIUS = 2.5;       // shallow terrain crater carved on main impact
    private static final int METEOR_DEBRIS_COUNT = 10;          // magma chunks flung up out of the crater
    // Mini-meteor aftershock: a 10s rain of smaller meteors around the impact point.
    private static final int METEOR_MINI_DURATION_TICKS = 200;    // 10s of aftershocks
    private static final int METEOR_MINI_INTERVAL_TICKS = 18;     // spawn cadence
    private static final float METEOR_MINI_SCALE = 1.0f;        // mini meteor scale
    private static final double METEOR_MINI_RADIUS = 6.0;        // spawn-scatter radius around the impact
    private static final double METEOR_MINI_EXPLODE_RADIUS = 2.5; // mini blast radius
    private static final double METEOR_MINI_DAMAGE = 1.0;       // each aftershock, through armour; half a heart
    private static final double METEOR_HEAT_GAIN = 10.0;        // main impact; matches a melee hit
    /**
     * Heat per mini-meteor impact.
     *
     * <p>Deliberately far below the main impact. The aftershock spawns a mini every 18 ticks for 200
     * ticks — about eleven of them — and each runs the same hit path. At the melee rate one cast
     * would hand back over 100 Heat and re-trigger Wildfire on its own, making the melee nerf moot.
     */
    private static final double METEOR_MINI_HEAT_GAIN = 2.0;

    private final JavaPlugin plugin;
    private int passiveTick = 0;

    // --- Heat state ---
    private final Map<UUID, Double> heat = new HashMap<>();
    private final Map<UUID, Long> lastHeatGainMs = new HashMap<>();
    private final Map<UUID, Integer> wildfireTicksLeft = new HashMap<>();

    // --- Cinder state (all keyed by victim UUID) ---
    private final Map<UUID, Integer> cinderStacks = new HashMap<>();
    private final Map<UUID, UUID> cinderCaster = new HashMap<>();       // victim -> original caster
    private final Map<UUID, Long> cinderLastRefreshMs = new HashMap<>();
    private final Map<UUID, Integer> cinderTickCounter = new HashMap<>();
    // Floating "stack count" TextDisplay above each Cinder-stacked entity's head.
    private final Map<UUID, TextDisplay> cinderLabels = new HashMap<>();

    /** Smelter and Forge Heat. Registered separately; held here so the passive task can drive it. */
    private IncendiumWorkshop workshop;

    /** Detonate's first right-click, awaiting its second. */
    private final Map<UUID, Long> lastDetonateClick = new HashMap<>();

    /** Live fireball sweep tasks, keyed by projectile, so every one of them can be cancelled. */
    private final Map<UUID, BukkitTask> fireballSweeps = new HashMap<>();
    /**
     * Fireballs whose damage has already been applied.
     *
     * <p>The sweep and the vanilla {@link ProjectileHitEvent} path can both fire for the same
     * projectile in the same tick; this is what stops one fireball landing twice.
     */
    private final Set<UUID> consumedFireballs = new HashSet<>();

    /** Doused: the last tick each carrier was wet, so the entry cue fires once and not per tick. */
    private final Map<UUID, Boolean> dousedWet = new HashMap<>();
    /** Doused: when the rain hiss last played for each carrier, so it stays at most one per 5s. */
    private final Map<UUID, Long> dousedRainCue = new HashMap<>();
    /** Doused: whether each carrier is currently wet or rained on, for the Heat bar indicator. */
    private final Map<UUID, Boolean> dousedActive = new HashMap<>();

    // --- Meteor Strike: live meteors keyed by caster, so they can never be orphaned ---
    private final Map<UUID, Meteor> activeMeteors = new HashMap<>();

    /**
     * Tracks one Meteor Strike sequence: the tracked victim, the main falling BlockDisplay + its
     * fall task, the full-duration ring task, the mini-meteor aftershock scheduler, and every
     * in-flight mini display/task and impact-debris falling block — so the whole thing can be torn
     * down atomically and can never be orphaned.
     */
    private static final class Meteor {
        LivingEntity victim;             // tracked victim (null = fixed aimed-ground fallback, no tracking)
        Location lockedCentre;           // set once tracking stops; the impact no longer follows
        BlockDisplay display;            // main falling meteor (null once it has exploded)
        int taskId = -1;                 // main fall task
        int ringTaskId = -1;             // full-duration telegraph-ring task (cast -> end of shower)
        int miniTaskId = -1;             // mini-shower scheduler task
        final List<Integer> miniFallTaskIds = new ArrayList<>();   // each in-flight mini's fall task
        final List<BlockDisplay> miniDisplays = new ArrayList<>(); // each in-flight mini's display
        final List<FallingBlock> debris = new ArrayList<>();       // magma debris flung from the crater
    }

    /** The live listener instance, so HexCooldownDisplay can pull each holder's cinder bar. */
    private static IncendiumHexListener instance;

    public IncendiumHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        registerInvokers();
        startPassiveTask();
        startCinderTask();
    }

    /** The active instance (set on construction), or null before the plugin enables. */
    /** Wired by {@code HexedAlpha} right after the workshop is constructed. */
    public void setWorkshop(IncendiumWorkshop workshop) {
        this.workshop = workshop;
    }

    public static IncendiumHexListener getInstance() {
        return instance;
    }

    /** True if the given item is an Incendium Blade (the hexed weapon). */
    public static boolean isIncendiumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasIncendiumHexKey, PersistentDataType.BOOLEAN);
    }

    /** Convenience: is the player holding an Incendium Blade in their main hand? */
    private boolean holdsHex(Player player) {
        return isIncendiumHexed(player.getInventory().getItemInMainHand());
    }

    /**
     * @return whether the blade is anywhere in this player's inventory, off-hand included.
     *
     * <p>The gate for the <b>survival</b> passives. Autosmelt needs a pickaxe in the main hand, so the
     * blade can never be there and the feature could not fire at all; fire immunity and lava swimming
     * dropped the instant the player held a bucket or a block, which is most of the time anyone is
     * actually in lava. Combat passives stay on {@link #holdsHex} — heat, Cinder and the abilities all
     * still want the sword in hand.
     */
    private boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isIncendiumHexed(item)) return true;
        }
        return isIncendiumHexed(player.getInventory().getItemInOffHand());
    }

    /**
     * @return whether the blade is anywhere in this player's inventory. For {@link IncendiumWorkshop}.
     *
     * <p>Was main-hand only, which made the smelter unreachable: mining requires a pickaxe in that hand.
     */
    boolean holdsIncendium(Player player) {
        return carriesHex(player);
    }

    /** Cosmetics guard, shared with {@link IncendiumWorkshop}. */
    void safeVfxPublic(Runnable vfx) {
        safeVfx(vfx);
    }

    /**
     * @return whether the blade is anywhere in this player's inventory.
     *
     * <p>The Doused curse follows the weapon rather than the grip, so it cannot be dodged by
     * pocketing the blade — which is the whole point of a curse.
     */
    // ============================================================
    // Block placement: the consumable can't be placed
    // ============================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (IncendiumHexItem.isIncendiumHex(event.getItemInHand())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Incendium Hex cannot be placed. Use it in an anvil with a weapon.",
                    NamedTextColor.RED));
        }
    }

    // ============================================================
    // Passives + Heat engine: one per-tick scan over every holder
    // ============================================================

    private void startPassiveTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            passiveTick++;
            boolean refreshFireRes = (passiveTick % FIRE_RES_REFRESH_INTERVAL == 0);
            // This task runs EVERY tick, so anything specified "per second" has to say so explicitly.
            boolean oncePerSecond = (passiveTick % 20 == 0);
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                // Cinderborn and Lava Strider are SURVIVAL passives, so they follow the weapon rather
                // than the hand: a player swimming in lava is usually holding a bucket or a block.
                boolean holds = carriesHex(player);
                // The passives, borrowers included. `holds` stays the strict answer for the Heat
                // engine below: Heat is a resource, and a borrower who banked it would be filling a
                // meter they cannot read or spend.
                boolean passives = PassiveShare.or(holds, player, "incendium");

                if (passives) {
                    // Cinderborn: keep Fire Resistance topped up so it never flickers off.
                    if (refreshFireRes) {
                        player.addPotionEffect(new PotionEffect(
                                PotionEffectType.FIRE_RESISTANCE, FIRE_RES_DURATION_TICKS, 0,
                                true, false, true));
                    }

                    // Lava Strider. The method does its own submersion checks; calling it for any
                    // carrier keeps the conditions in one place.
                    applyLavaSwim(player);
                }

                // Doused and Forge Heat both want a slower cadence than this per-tick task, so
                // they gate on the shared tick counter rather than each running a timer of its own.
                if (oncePerSecond) {
                    tickDoused(player);
                }
                if (workshop != null && passives
                        && (passiveTick % workshop.scanIntervalTicks()) == 0) {
                    workshop.tickForgeHeat(player);
                }

                // Heat: Wildfire drain / normal decay / (gated) standing-in-fire gain. Run this for
                // holders AND anyone the heat map still knows about, so Heat keeps decaying after the
                // blade is put away instead of freezing. tickHeat only grants Heat to holders and
                // always applies decay, removing the entry once it hits 0. The bar stays visible only
                // while holding (HexCooldownDisplay), but the underlying value still bleeds down.
                if (holds || heat.getOrDefault(player.getUniqueId(), 0.0) > 0) {
                    tickHeat(player);
                }
            }
        }, PASSIVE_TASK_INTERVAL, PASSIVE_TASK_INTERVAL);
    }

    /**
     * Lava Strider: replaces lava's movement model with a swim the player actually steers.
     *
     * <p>The previous version inferred intent from the player's <i>velocity</i>, which does not work:
     * lava clamps motion so hard that there is almost nothing left to read, and steering by look
     * direction meant the player drifted wherever the camera pointed whether they were pressing a key
     * or not. This reads the <b>raw movement input</b> instead, via {@code Player#getCurrentInput()},
     * so the swim responds to the keys held and nothing else.
     *
     * <p><b>Velocity is replaced, not added to.</b> That is the opposite of the rule for the Aranea
     * grapple and Altum's Typhoon, and the difference is real: those pull a player <i>against</i> their
     * own input, so preserving momentum is what keeps them feeling controllable. This <i>is</i> the
     * movement model while it runs, so any residual velocity is lava's damping fighting the swim.
     * Do not "fix" this to an add.
     *
     * <p>Pitch drives the vertical: look up to rise, look down to dive, sneak to sink. That is how
     * vanilla water swimming already behaves, so it needs no teaching.
     */
    private void applyLavaSwim(Player player) {
        Location feet = player.getLocation();

        // All four conditions, in cheapest-first order.
        if (player.isInsideVehicle()) return;
        if (feet.getBlock().getType() != Material.LAVA) return;
        // Head submerged too: wading up to the waist should behave completely normally.
        if (feet.clone().add(0, 0.6, 0).getBlock().getType() != Material.LAVA) return;
        // Standing on the floor of a pool is walking, not swimming.
        if (feet.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) return;

        Input in;
        try {
            in = player.getCurrentInput();
        } catch (Exception unsupported) {
            return;   // no input snapshot on this server: leave lava alone entirely
        }
        if (in == null) return;

        float forward = (in.isForward() ? 1f : 0f) - (in.isBackward() ? 1f : 0f);
        float strafe = (in.isLeft() ? 1f : 0f) - (in.isRight() ? 1f : 0f);

        HexConfig cfg = HexConfig.get();
        double speedMul = cfg == null ? LAVA_SWIM_SPEED
                : cfg.number("incendium", "passives", "lava-swim-speed", LAVA_SWIM_SPEED);
        double vertical = cfg == null ? LAVA_VERTICAL_SPEED
                : cfg.number("incendium", "passives", "lava-vertical-speed", LAVA_VERTICAL_SPEED);

        double yawRad = Math.toRadians(feet.getYaw());
        double dx = (-forward * Math.sin(yawRad) + strafe * Math.cos(yawRad)) * speedMul;
        double dz = (forward * Math.cos(yawRad) + strafe * Math.sin(yawRad)) * speedMul;
        double dy = (-feet.getPitch() / 90.0) * vertical;
        if (in.isSneak()) dy = -vertical;

        player.setFireTicks(0);
        player.setVelocity(new Vector(dx, dy, dz));
        // Cleared every tick, so surfacing after a deep dive never lands as fall damage.
        player.setFallDistance(0f);

        // Cosmetic only, and deliberately quiet: this is a state a player sits in for a long time, so
        // anything louder becomes an irritation rather than an effect.
        if (passiveTick % 4 == 0) {
            final Location fx = feet.clone().add(0, 0.4, 0);
            safeVfx(() -> fx.getWorld().spawnParticle(Particle.LAVA, fx, 1, 0.2, 0.2, 0.2, 0.0));
        }
        if (passiveTick % 20 == 0) {
            safeVfx(() -> player.playSound(player.getLocation(), Sound.BLOCK_LAVA_AMBIENT, 0.2f, 1.0f));
        }
    }

    /** Per-tick Heat bookkeeping for one holder: Wildfire drain, decay, and fire/lava gain. */
    private void tickHeat(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();

        if (isInWildfire(player)) {
            // Drain Heat across the Wildfire window down toward the exit value.
            double drainPerTick = (HEAT_MAX - WILDFIRE_EXIT_HEAT) / WILDFIRE_DURATION_TICKS;
            double cur = heat.getOrDefault(id, HEAT_MAX);
            heat.put(id, Math.max(WILDFIRE_EXIT_HEAT, cur - drainPerTick));

            int left = wildfireTicksLeft.getOrDefault(id, 0) - 1;
            if (left <= 0) {
                wildfireTicksLeft.remove(id);
                heat.put(id, WILDFIRE_EXIT_HEAT);
                safeVfx(() -> AbilitySounds.note(
                        player.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 1.0f, 0.8f));
            } else {
                wildfireTicksLeft.put(id, left);
                // The player visibly blazes throughout Wildfire.
                final Location aura = player.getLocation().add(0, 1, 0);
                final World world = player.getWorld();
                safeVfx(() -> {
                    world.spawnParticle(Particle.FLAME, aura, 12, 0.4, 0.8, 0.4, 0.02);
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, aura, 6, 0.4, 0.8, 0.4, 0.02);
                });
            }
        } else {
            // Normal decay once the grace window since the last fire hit has elapsed.
            long last = lastHeatGainMs.getOrDefault(id, 0L);
            if (now - last >= HEAT_DECAY_GRACE_MS) {
                double cur = heat.getOrDefault(id, 0.0);
                if (cur > 0) heat.put(id, Math.max(0.0, cur - HEAT_DECAY_PER_TICK));
            }
        }

        // Standing in fire/lava no longer feeds the engine (HEAT_GAIN_STANDING_IN_FIRE = 0): the
        // guard keeps fire from even refreshing the decay-grace timer, so burning has zero effect
        // on Heat. Bumping the constant above 0 re-enables the old behavior.
        if (HEAT_GAIN_STANDING_IN_FIRE > 0 && (player.isInLava() || player.getFireTicks() > 0)) {
            addHeat(player, HEAT_GAIN_STANDING_IN_FIRE);
        }
    }

    // ============================================================
    // Cinderborn damage safety net + Blazing-Rush fall suppression
    // ============================================================

    /**
     * Belt-and-suspenders for the permanent fire resistance: even if the potion effect somehow
     * lapses, cancel every fire/lava damage cause outright for a hex holder.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFireDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        // Survival passive: follows the weapon, not the hand, and travels to a bonded partner.
        if (!PassiveShare.or(carriesHex(player), player, "incendium")) return;
        switch (event.getCause()) {
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> event.setCancelled(true);
            default -> { /* not a fire cause; leave it */ }
        }
    }

    /**
     * Melee ignite: when the DAMAGER is an Incendium hex holder, apply Cinder to the VICTIM and
     * feed the holder's Heat — the blade itself ignites on every swing. Cinder is applied to the
     * target only; the holder can NEVER receive stacks here (we act solely on outgoing hits and
     * guard victim != holder, and addCinder/contagion both exclude the caster). The vanilla hit
     * damage stands on its own; we add no instant damage, so i-frames are never an issue.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMeleeDealt(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return; // only the holder's outgoing melee
        if (!holdsHex(player)) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        if (victim.getUniqueId().equals(player.getUniqueId())) return; // never the holder themselves
        // Cinder on every Nth landed hit rather than every one. Counted per ATTACKER, not per
        // victim: "every 2 melee hits" is a property of how fast the wielder is swinging, and a
        // per-pair counter would let someone alternate targets to bank a stack on each.
        HexConfig cinderCfg = HexConfig.get();
        int interval = cinderCfg == null ? MELEE_CINDER_INTERVAL
                : Math.max(1, cinderCfg.integer("incendium", "passives",
                        "melee-cinder-interval", MELEE_CINDER_INTERVAL));
        int swing = meleeCinderCounts.merge(player.getUniqueId(), 1, Integer::sum);
        if (swing % interval == 0) {
            addCinder(victim, player, MELEE_CINDER_PER_HIT);
        }
        addHeat(player, HexConfig.get().number(
                "incendium", "passives", "heat-gain-per-hit", HEAT_GAIN_PER_HIT));
        victim.setFireTicks(VICTIM_FIRE_TICKS);
        // Push the Heat bar immediately so it jumps the instant the hit lands.
        refreshHeatBar(player);
    }

    // ============================================================
    // Ability inputs
    // ============================================================

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return; // ignore the off-hand duplicate event

        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        Action action = event.getAction();
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (!right || !player.isSneaking()) return;

        // Sneak + DOUBLE right-click fires Detonate. The window matches Speed Dash's exactly — one
        // double-click feel across the plugin, not two.
        //
        // The first click is NOT cancelled, deliberately: players still open chests, place blocks and
        // use items while sneaking, and swallowing every sneak-right-click on this weapon would break
        // all of it. Only the second click, which actually casts, is consumed.
        UUID clicker = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - lastDetonateClick.getOrDefault(clicker, 0L) > DETONATE_DOUBLE_CLICK_MS) {
            lastDetonateClick.put(clicker, now);
            return;
        }
        lastDetonateClick.remove(clicker);

        event.setCancelled(true);
        detonate(player);
    }

    /**
     * The offhand key drives both projectile abilities: <b>F</b> calls a meteor, <b>sneak + F</b>
     * throws a fireball. The swap is cancelled for any holder either way, so the blade simply has no
     * offhand swap rather than one that works only sometimes.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;
        event.setCancelled(true);
        if (player.isSneaking()) {
            fireball(player);
        } else {
            meteorStrike(player);
        }
    }

    // ============================================================
    // ABILITY 1 — Fireball
    // ============================================================

    /**
     * Fireball — a single projectile for 3 hearts through armour, a third of the Heat bar and four
     * Cinder stacks.
     *
     * <p><b>Yield 0 and incendiary off are not optional.</b> This plugin is claim-safe by design:
     * nothing in it modifies terrain. A fireball that cratered ground or lit fires would be the only
     * griefing tool in the roster, and the first thing a server admin would ban the plugin over.
     *
     * <p>The projectile is tagged in its PDC rather than identified by shooter, so a fireball a
     * player threw by some other means — a dispenser, another plugin, a ghast they reflected — can
     * never be mistaken for this ability's.
     *
     * <p>Heat and Cinder are granted on <b>hit</b>, in {@link #onFireballHit}. Missing costs the
     * cooldown and yields nothing, which is what makes aiming matter.
     */
    /**
     * Offers this hex's mimicable abilities to {@code AbilityCastLog}, for Speculum's Mimic.
     *
     * <p>Opt-in by design. An invoker is a public promise that an ability is safe for someone else to
     * fire, so a hex lists only what it is willing to lend rather than Speculum reaching into private
     * cast methods by reflection.
     *
     * <p>The borrowed cast deliberately <b>skips the cooldown check and does not start one</b>: the
     * borrower already paid Mimic's cooldown, and charging them this hex's as well would mean a single
     * copy locked them out of an ability they do not even have. Damage scaling is handled by
     * {@code MimicContext}, which the caller has already opened.
     */
    public void registerInvokers() {
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("fireball",
                (borrower, scale) -> {
                    fireball(borrower, true);
                    return true;
                });
    }

    private void fireball(Player player) {
        fireball(player, false);
    }

    private void fireball(Player player, boolean borrowed) {
        if (!HexConfig.get().isEnabled("incendium")) return;
        if (!HexConfig.get().flag("incendium", "fireball", "enabled", true)) {
            player.sendMessage(Component.text("Fireball is disabled.", NamedTextColor.RED));
            return;
        }

        CooldownManager cd = HexedAlpha.getInstance().getCooldownManager();
        if (!borrowed && cd.isActive(player, "fireball")) {
            AbilityFeedback.denyCooldown(player, "Fireball", "fireball", cd.remainingSeconds(player, "fireball"));
            return;
        }

        try {
            double speed = HexConfig.get().number("incendium", "fireball", "speed", FIREBALL_SPEED);
            Fireball projectile = spawnHexFireball(player, speed, null, Material.MAGMA_BLOCK);
            if (projectile == null) return;

            if (!borrowed) cd.start(player, "fireball", effectiveCooldown(player,
                    HexConfig.get().cooldownMs("incendium", "fireball", FIREBALL_COOLDOWN_MS)));
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Incendium 'fireball' failed for " + player.getName(), e);
        }
    }

    /**
     * Throws this hex's fireball on behalf of another one.
     *
     * <p>Built for Vorax's Maw, which brings a fire charge back up. The projectile, its widened
     * hitbox, both of its hit routes and all of its cleanup are this hex's; what the caller supplies
     * is the damage and the colour of the rock riding it.
     *
     * <p><b>No Heat and no Cinder</b>, and the damage is armour-ignoring, as the brief specifies.
     * Starting no cooldown here is deliberate too: the borrowing hex has already charged for it.
     *
     * @param rideBlock the block tumbling along with it, so another hex's shot reads as theirs
     * @return the live projectile, or {@code null} if it could not be launched
     */
    public Fireball launchPlainFireball(Player caster, double damage, Material rideBlock) {
        if (caster == null) return null;
        try {
            double speed = HexConfig.get() == null ? FIREBALL_SPEED
                    : HexConfig.get().number("incendium", "fireball", "speed", FIREBALL_SPEED);
            return spawnHexFireball(caster, speed, damage,
                    rideBlock == null ? Material.MAGMA_BLOCK : rideBlock);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Incendium shared fireball failed for " + caster.getName(), e);
            return null;
        }
    }

    /**
     * The one place a hex fireball is created, tagged, tracked and dressed.
     *
     * <p>Extracted so that a second hex throwing one cannot drift from this one: the spawn offset,
     * the zeroed yield, the suppressed fire spread, the proximity sweep and the riding rock are all
     * decided here exactly once.
     *
     * @param plainDamage {@code null} for Incendium's own payload (Heat, Cinder and its own damage),
     *                    or the armour-ignoring amount another hex's shot should land
     */
    private Fireball spawnHexFireball(Player player, double speed, Double plainDamage,
                                      Material rideBlock) {
        Vector look = player.getEyeLocation().getDirection().normalize();
        // Spawned a block out so it cannot collide with the caster on its first tick.
        Location spawn = player.getEyeLocation().add(look.clone().multiply(1.0));

        Fireball projectile = player.getWorld().spawn(spawn, Fireball.class);
        projectile.setShooter(player);
        projectile.setDirection(look.clone().multiply(speed));
        projectile.setYield(0f);           // no crater
        projectile.setIsIncendiary(false); // no fire spread
        projectile.getPersistentDataContainer().set(
                FIREBALL_KEY, PersistentDataType.BYTE, (byte) 1);
        if (plainDamage != null) {
            projectile.getPersistentDataContainer().set(
                    FIREBALL_PLAIN_KEY, PersistentDataType.DOUBLE, plainDamage);
        }

        startFireballSweep(projectile, player);

        safeVfx(() -> {
            AbilitySounds.note(player.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.8f);
            AbilitySounds.note(player.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 0.7f, 0.6f);

            // Hand flare, so the cast reads from the caster's side too.
            me.Beheld.hexedAlpha.core.vfx.HexShapes.burst(
                    player.getEyeLocation().add(look.clone().multiply(0.6)),
                    me.Beheld.hexedAlpha.core.vfx.HexPalette.INCENDIUM, 14, 0.18, 0.06,
                    me.Beheld.hexedAlpha.core.vfx.VfxLevel.CAST);

            // A tumbling rock riding the projectile. Vanilla's own fireball model is small and dim;
            // this is what makes the shot read as a thrown object at distance, with no pack needed.
            rideFireball(projectile, player, rideBlock);
        });
        return projectile;
    }

    /**
     * Attaches a tumbling, full-bright magma block to a live fireball, plus a flame trail.
     *
     * <p>Follows the projectile by teleporting the display each tick with a short teleport
     * interpolation, so the client glides it rather than stepping it. The clip ends as soon as the
     * projectile dies, and its cleanup removes the display, so an exploding or despawning fireball
     * can never leave geometry behind.
     */
    private void rideFireball(org.bukkit.entity.Fireball projectile, Player caster,
                              Material rideBlock) {
        if (projectile == null || !projectile.isValid()) return;
        final BlockDisplay rock = createRidingDisplay(projectile.getWorld(),
                projectile.getLocation(), FIREBALL_ROCK_SCALE, rideBlock);
        rock.setTeleportDuration(2);

        me.Beheld.hexedAlpha.core.vfx.VfxAnimator.play(
                FIREBALL_RIDE_TICKS, caster == null ? null : caster.getUniqueId(),
                me.Beheld.hexedAlpha.core.vfx.VfxLevel.CAST,
                (tick, progress) -> {
                    if (!projectile.isValid() || projectile.isDead() || !rock.isValid()) return;
                    rock.teleport(projectile.getLocation());
                    spinMeteor(rock, FIREBALL_ROCK_SCALE, tick * 3);
                },
                () -> {
                    me.Beheld.hexedAlpha.core.vfx.VfxSession.untrack(rock.getUniqueId());
                    if (rock.isValid()) rock.remove();
                });
    }

    /**
     * Widens the fireball's effective hitbox with a per-tick proximity sweep.
     *
     * <p>The projectile's own bounding box is small and fixed, so this looks for anything within
     * {@code hitbox-radius} and detonates on the first valid target. Damage goes through
     * {@link #onFireballHit} by dealing an attributed hit with the projectile as the damager — that
     * handler already zeroes the armour modifiers, and duplicating that logic here is how the two
     * paths would drift apart.
     *
     * <p>The task is cancelled on a hit, on the projectile dying, at {@code max-lifetime-ticks}, and
     * on plugin disable. It is tracked in a map because a 1-tick task per fireball that outlives its
     * projectile is a leak that compounds with every cast.
     */
    private void startFireballSweep(Fireball projectile, Player caster) {
        UUID projectileId = projectile.getUniqueId();
        HexConfig cfg = HexConfig.get();
        double radius = cfg.number("incendium", "fireball", "hitbox-radius", FIREBALL_HITBOX_RADIUS);
        int maxTicks = cfg.integer("incendium", "fireball", "max-lifetime-ticks",
                FIREBALL_MAX_LIFETIME_TICKS);

        final int[] ticks = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                if (++ticks[0] > maxTicks || !projectile.isValid() || projectile.isDead()
                        || consumedFireballs.contains(projectileId)) {
                    endFireballSweep(projectileId);
                    return;
                }
                for (Entity entity : projectile.getWorld().getNearbyEntities(
                        projectile.getLocation(), radius, radius, radius)) {
                    if (!(entity instanceof LivingEntity victim)) continue;
                    if (victim.getUniqueId().equals(caster.getUniqueId())) continue;
                    if (victim.isDead() || !victim.isValid()) continue;
                    if (!Trust.get().canHarm(caster, victim)) continue;

                    // No damage number here: applyFireballHit owns the amount, and the hardcoded
                    // 1.0 that used to sit on this line WAS the half-a-heart bug.
                    applyFireballHit(projectile, victim, caster);
                    return;
                }
            } catch (Exception e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Incendium 'fireball' sweep failed for " + caster.getName(), e);
                endFireballSweep(projectileId);
            }
        }, 1L, 1L);
        fireballSweeps.put(projectileId, task);
    }

    private void endFireballSweep(UUID projectileId) {
        BukkitTask task = fireballSweeps.remove(projectileId);
        if (task != null) task.cancel();
    }

    /**
     * Lands a tagged Fireball, from <b>either</b> route.
     *
     * <p>Called by the proximity sweep and by the vanilla collision handler, so the two can never
     * diverge. Damage goes through {@link Combat#trueDamage}, which applies it directly.
     *
     * <p>The previous implementation zeroed {@code EntityDamageEvent.DamageModifier.ARMOR} and
     * friends and set {@code BASE} to the configured amount. That never worked: the whole
     * {@code DamageModifier} enum is deprecated in this Paper version and its setter is declared to
     * throw {@code UnsupportedOperationException}, so the damage that actually landed was whatever
     * raw amount the caller had passed in — for the sweep, a hardcoded {@code 1.0}, half a heart.
     */
    private void applyFireballHit(Fireball projectile, LivingEntity victim, Player caster) {
        // Another hex's shot: its own armour-ignoring amount, and none of this hex's economy. The
        // branch is here rather than at the call site because both hit routes come through here, and
        // a second one of these would be the thing that drifts.
        Double plain = projectile.getPersistentDataContainer()
                .get(FIREBALL_PLAIN_KEY, PersistentDataType.DOUBLE);
        if (plain != null) {
            Combat.trueDamage(victim, plain, caster);
            Location where = victim.getLocation();
            safeVfx(() -> {
                where.getWorld().spawnParticle(Particle.FLAME, where.clone().add(0, 1, 0), 18,
                        0.35, 0.45, 0.35, 0.04);
                where.getWorld().spawnParticle(Particle.LARGE_SMOKE, where.clone().add(0, 1, 0), 10,
                        0.3, 0.4, 0.3, 0.02);
                AbilitySounds.note(where, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.1f);
            });
            consumedFireballs.add(projectile.getUniqueId());
            endFireballSweep(projectile.getUniqueId());
            if (projectile.isValid()) projectile.remove();
            return;
        }

        HexConfig cfg = HexConfig.get();
        double damage = cfg.number("incendium", "fireball", "damage", FIREBALL_DAMAGE)
                * heatMultiplier(caster);
        Combat.trueDamage(victim, damage, caster);

        victim.setFireTicks(VICTIM_FIRE_TICKS);

        int stacks = cfg.integer("incendium", "fireball", "cinder-stacks", FIREBALL_CINDER_STACKS);
        // Clamped here rather than trusting the config: addCinder caps the total, but a wild
        // per-hit value would still be nonsense to reason about.
        addCinder(victim, caster, Math.max(0, Math.min(CINDER_MAX_STACKS, stacks)));

        addHeat(caster, cfg.number("incendium", "fireball", "heat-gain", FIREBALL_HEAT_GAIN));
        refreshHeatBar(caster);

        Location at = victim.getLocation();
        safeVfx(() -> {
            at.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, 1, 0), 24, 0.4, 0.5, 0.4, 0.05);
            at.getWorld().spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 1, 0), 8, 0.3, 0.4, 0.3, 0.02);
            // Pitched up so it never reads as a real explosion — there is no terrain damage.
            AbilitySounds.note(at, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.4f);
        });

        consumedFireballs.add(projectile.getUniqueId());
        endFireballSweep(projectile.getUniqueId());
        if (projectile.isValid()) projectile.remove();
    }

    /**
     * The vanilla collision route: fires when the fireball strikes something the sweep missed.
     *
     * <p>The event is always <b>cancelled</b>. Vanilla fireball damage is not wanted at all — the
     * real damage is applied by {@link #applyFireballHit} — and cancelling is also what makes a
     * trusted victim take nothing.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFireballHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Fireball projectile)) return;
        if (!projectile.getPersistentDataContainer().has(FIREBALL_KEY, PersistentDataType.BYTE)) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        if (!(projectile.getShooter() instanceof Player caster)) return;

        // Vanilla's own fireball damage never applies, whatever happens next.
        event.setCancelled(true);

        if (victim.getUniqueId().equals(caster.getUniqueId())) return;
        // One fireball, one hit: the sweep and this handler can both reach here in the same tick.
        if (consumedFireballs.contains(projectile.getUniqueId())) return;

        try {
            if (!Trust.get().canHarm(caster, victim)) {
                // Trusted: the shot passes through harmlessly, and is spent so it cannot hit again.
                consumedFireballs.add(projectile.getUniqueId());
                endFireballSweep(projectile.getUniqueId());
                if (projectile.isValid()) projectile.remove();
                return;
            }
            applyFireballHit(projectile, victim, caster);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Incendium 'fireball' hit failed for " + caster.getName(), e);
        }
    }

    // ============================================================
    // ABILITY 2 — Immolate / Detonate
    // ============================================================

    /**
     * Detonate — consume the Cinder on every burning enemy within range for a stack-scaled,
     * Heat-scaled burst. Low-health MOBS left below the execute threshold are killed outright;
     * players take the full burst but are never instakilled (unless DETONATE_EXECUTE_PLAYERS).
     * Multi-target pops grant a large Heat spike that can tip the caster into Wildfire.
     */
    private void detonate(Player player) {
        CooldownManager cd = HexedAlpha.getInstance().getCooldownManager();
        if (cd.isActive(player, "detonate")) {
            AbilityFeedback.denyCooldown(player, "Detonate", "detonate", cd.remainingSeconds(player, "detonate"));
            return;
        }

        final World world = player.getWorld();
        final UUID casterId = player.getUniqueId();

        // Gather burning enemies (those carrying Cinder) within range.
        List<LivingEntity> targets = new ArrayList<>();
        for (Entity e : world.getNearbyEntities(player.getLocation(),
                DETONATE_RADIUS, DETONATE_RADIUS, DETONATE_RADIUS)) {
            if (e.getUniqueId().equals(casterId)) continue;
            if (!(e instanceof LivingEntity le) || le.isDead() || !le.isValid()) continue;
            if (!Trust.get().canHarm(player, le)) continue; // trusted players are spared
            if (cinderStacks.getOrDefault(le.getUniqueId(), 0) <= 0) continue;
            targets.add(le);
        }

        if (targets.isEmpty()) {
            player.sendMessage(Component.text("No burning targets to detonate.", NamedTextColor.RED));
            return; // no cooldown spent on a whiff
        }

        if (!HexConfig.get().isEnabled("incendium")) return; // hex disabled in config
        if (!HexConfig.get().flag("incendium", "detonate", "enabled", true)) {
            player.sendMessage(Component.text("Detonate is disabled.", NamedTextColor.RED));
            return;
        }
        cd.start(player, "detonate", effectiveCooldown(player, HexConfig.get().cooldownMs("incendium", "detonate", DETONATE_COOLDOWN_MS)));
        player.sendMessage(Component.text(
                "You detonate the embers!", NamedTextColor.GOLD, TextDecoration.BOLD));

        int popped = 0;
        for (LivingEntity victim : targets) {
            UUID vid = victim.getUniqueId();
            int stacks = cinderStacks.getOrDefault(vid, 0);
            if (stacks <= 0) continue;
            clearCinder(vid); // consume all stacks

            double perStack = HexConfig.get().number(
                    "incendium", "detonate", "damage-per-stack", DETONATE_DAMAGE_PER_STACK);
            double burst = perStack * stacks * heatMultiplier(player);
            dealTrueDamage(victim, burst, player); // through-armor: the full burst lands
            victim.setFireTicks(VICTIM_FIRE_TICKS);

            // Execute: low-health mobs are finished; players are spared by default.
            boolean executable = !victim.isDead()
                    && (!(victim instanceof Player) || DETONATE_EXECUTE_PLAYERS)
                    && victim.getHealth() <= DETONATE_EXECUTE_THRESHOLD;
            if (executable) {
                dealTrueDamage(victim, 1000.0, player); // attributed lethal blow so the kill credits the caster
            }
            popped++;

            final Location fx = victim.getLocation().add(0, 0.8, 0);
            safeVfx(() -> {
                world.spawnParticle(Particle.EXPLOSION_EMITTER, fx, 1, 0, 0, 0, 0);
                world.spawnParticle(Particle.FLAME, fx, 40, 0.6, 0.6, 0.6, 0.08);
                world.spawnParticle(Particle.LAVA, fx, 12, 0.5, 0.5, 0.5, 0.0);
                AbilitySounds.note(fx, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.0f);
                AbilitySounds.note(fx, Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.7f);
            });
        }

        // Multi-pop Heat spike (can tip into Wildfire); a single pop still feeds normally.
        HexConfig heatCfg = HexConfig.get();
        addHeat(player, popped >= 2
                ? heatCfg.number("incendium", "detonate", "heat-gain-multi", DETONATE_MULTI_TARGET_HEAT)
                : heatCfg.number("incendium", "detonate", "heat-gain-single", DETONATE_SINGLE_TARGET_HEAT));
    }

    // ============================================================
    // ABILITY 3 — Meteor Strike
    // ============================================================

    /** Orange ember dust shared by the meteor's telegraph ring and its fiery trail. */
    private static final Particle.DustOptions METEOR_DUST =
            new Particle.DustOptions(Color.fromRGB(255, 140, 0), 1.6f);

    /**
     * Meteor Strike — requires Wildfire to cast. Ray-traces a living victim from the eye (else falls
     * back to the aimed ground point with no tracking). A large MAGMA_BLOCK BlockDisplay spawns
     * straight overhead and falls VERTICALLY, re-homing its X/Z onto the victim's current position
     * each tick so it follows them down, passing THROUGH entities. It explodes only on reaching the
     * ground at the victim's column — Heat-scaled, caster-attributed damage + Cinder in
     * {@link #METEOR_EXPLODE_RADIUS}, a shallow terrain crater, and magma debris flung up — then a
     * 10s rain of mini-meteors that also tracks the victim. A single full-duration task draws the big
     * orange ring (centered on the victim) from cast through the entire shower. Gameplay/cleanup run
     * outside any VFX guard, and a hard fail-safe guarantees nothing (display, falling block, task)
     * is ever orphaned.
     */
    private void meteorStrike(Player player) {
        // 1) Wildfire gate — only castable during Wildfire overdrive. No cooldown spent on denial.
        if (!isInWildfire(player)) {
            player.sendMessage(Component.text("Meteor Strike requires Wildfire!", NamedTextColor.RED));
            final Location dl = player.getLocation();
            safeVfx(() -> {
                AbilitySounds.note(dl, Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 0.8f);
                AbilitySounds.note(dl, Sound.BLOCK_LAVA_EXTINGUISH, 0.6f, 1.2f);
            });
            return;
        }

        CooldownManager cd = HexedAlpha.getInstance().getCooldownManager();
        if (cd.isActive(player, "meteor_strike")) {
            AbilityFeedback.denyCooldown(player, "Meteor Strike", "meteor_strike", cd.remainingSeconds(player, "meteor_strike"));
            return;
        }

        final World world = player.getWorld();
        final UUID casterId = player.getUniqueId();
        final Location eye = player.getEyeLocation();
        final Vector look = eye.getDirection().normalize();

        // 2) Victim acquisition: the NEAREST enemy player, not whatever is under the crosshair.
        // Nearest rather than best-aimed is the whole point — the ability locks on, it is not aimed.
        final double targetRange = HexConfig.get().number(
                "incendium", "meteor_strike", "target-range", METEOR_TARGET_RANGE);
        final LivingEntity victim = nearestEnemy(player, targetRange);
        if (victim == null) {
            // No cooldown burned on an empty field: twelve seconds lost to a whiff that was never
            // the player's aim reads as a bug, not as a cost.
            player.sendMessage(Component.text(
                    "No target within " + (int) targetRange + " blocks.", NamedTextColor.RED));
            return;
        }

        // Fallback aim point (used when no entity is targeted, and as the ring/shower center then):
        // the aimed block, else the point under the crosshair, snapped to the ground.
        RayTraceResult br = world.rayTraceBlocks(eye, look, METEOR_TARGET_RANGE);
        Location aim = (br != null && br.getHitPosition() != null)
                ? br.getHitPosition().toLocation(world)
                : eye.clone().add(look.clone().multiply(METEOR_TARGET_RANGE));
        final Location fallback = groundImpactAt(world, aim.getX(), aim.getZ());
        final int lockInTicks = HexConfig.get().integer(
                "incendium", "meteor_strike", "lock-in-ticks", METEOR_LOCK_IN_TICKS);

        if (!HexConfig.get().isEnabled("incendium")) return; // hex disabled in config
        if (!HexConfig.get().flag("incendium", "meteor_strike", "enabled", true)) {
            player.sendMessage(Component.text("Meteor Strike is disabled.", NamedTextColor.RED));
            return;
        }
        cd.start(player, "meteor_strike", effectiveCooldown(player, HexConfig.get().cooldownMs("incendium", "meteor_strike", METEOR_COOLDOWN_MS)));
        player.sendMessage(Component.text(
                "You call down a Meteor Strike!", NamedTextColor.GOLD, TextDecoration.BOLD));

        // Activation cue — a layered fiery cast sound at the caster the moment it's cast.
        final Location castLoc = player.getLocation();
        safeVfx(() -> {
            AbilitySounds.note(castLoc, Sound.ENTITY_BLAZE_SHOOT, 1.6f, 0.7f);
            AbilitySounds.note(castLoc, Sound.ITEM_FIRECHARGE_USE, 1.4f, 0.8f);
            AbilitySounds.note(castLoc, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 0.5f);
            AbilitySounds.note(castLoc, Sound.BLOCK_FIRE_AMBIENT, 1.2f, 0.6f);
        });

        // Set up the tracked sequence. A fresh cast supersedes any lingering one.
        final Meteor handle = new Meteor();
        handle.victim = victim;
        endMeteor(casterId);
        activeMeteors.put(casterId, handle);

        // The starting column (above the victim if tracking, else the fixed aim point).
        final Location origin0 = meteorCenter(handle, fallback, world);
        final Location start = new Location(world, origin0.getX(),
                groundImpactAt(world, origin0.getX(), origin0.getZ()).getY() + METEOR_SPAWN_HEIGHT, origin0.getZ());
        final BlockDisplay meteor = createMagmaDisplay(world, start, METEOR_SCALE);
        handle.display = meteor;

        // Sky whoosh as it streaks in.
        final Location whoosh = start.clone();
        safeVfx(() -> {
            AbilitySounds.note(whoosh, Sound.ENTITY_GHAST_SHOOT, 1.2f, 0.7f);
            AbilitySounds.note(whoosh, Sound.ENTITY_BLAZE_SHOOT, 1.2f, 0.5f);
        });

        final int maxFallTicks = Math.max(1, (int) Math.ceil(METEOR_SPAWN_HEIGHT / METEOR_FALL_SPEED)) + 6;

        // 3) Full-duration ring task: draws the big orange ring centered on the victim every tick,
        // from cast through the ENTIRE mini-meteor shower (independent of the fall task below).
        final int ringLifetime = maxFallTicks + METEOR_MINI_DURATION_TICKS + 40;
        final int[] ringPhase = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            handle.ringTaskId = task.getTaskId();
            if (!player.isOnline()) { task.cancel(); endMeteor(casterId); return; }
            ringPhase[0]++;
            if (ringPhase[0] > ringLifetime) { task.cancel(); return; }
            Location c = meteorCenter(handle, fallback, world);
            final Location ringCenter = new Location(world, c.getX(), c.getY() + 0.1, c.getZ());
            final int ph = ringPhase[0];
            safeVfx(() -> drawMeteorRing(world, ringCenter, ph));
        }, 0L, 1L);

        // 4) Main fall task: descend vertically, snapping X/Z onto the victim's current column so it
        // follows them straight down. Explodes at ground level on the victim's column.
        final Location pos = start.clone();
        final Location render = start.clone();   // mirrors what the client draws; see advanceRender
        final int[] tick = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            handle.taskId = task.getTaskId();
            tick[0]++;

            if (!meteor.isValid()) { task.cancel(); endMeteor(casterId); return; }

            // Current target column. Tracking stops for the last lock-in ticks of the descent so the
            // target has a window to move out of the way — without it the ability cannot be played
            // around at all, which is the difference between hard to dodge and undodgeable.
            if (handle.lockedCentre == null && (maxFallTicks - tick[0]) <= lockInTicks) {
                handle.lockedCentre = meteorCenter(handle, fallback, world).clone();
            }
            Location c = handle.lockedCentre != null
                    ? handle.lockedCentre
                    : meteorCenter(handle, fallback, world);
            double tx = c.getX();
            double tz = c.getZ();
            int groundY = world.getHighestBlockYAt((int) Math.floor(tx), (int) Math.floor(tz)) + 1;

            // Move straight down, homing X/Z onto the (possibly moving) victim. The per-tick teleport
            // is visually lerped by the display's teleport-interpolation, so it glides. NO entity hit.
            pos.setX(tx);
            pos.setZ(tz);
            pos.setY(pos.getY() - METEOR_FALL_SPEED);
            meteor.teleport(pos);

            // Trail drawn along the path the MODEL covered this tick, not the server position.
            final Location from = advanceRender(render, pos);
            final Location to = render.clone();
            final int phase = tick[0];
            safeVfx(() -> {
                drawMeteorTrail(world, from, to, true);
                spinMeteor(meteor, METEOR_SCALE, phase);
            });

            // Impact at ground level on the victim's column (or the time cap) — never mid-air on the
            // entity, so it always reaches the ground and the blast catches the standing victim.
            boolean reachedGround = pos.getY() <= groundY || pos.getBlock().getType().isSolid();
            if (reachedGround || tick[0] >= maxFallTicks) {
                task.cancel();
                final Location boom = new Location(world, tx, groundY, tz);

                // The model is still rendered ~3 blocks up, so removing it here made the rock vanish
                // in mid-air while the blast went off below it. Send it to the impact point and give
                // the client's own interpolation time to carry it down before it goes. Gameplay fires
                // immediately either way — only the visual is deferred.
                if (meteor.isValid()) {
                    meteor.teleport(boom);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (meteor.isValid()) {
                            me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(meteor);
                            meteor.remove();
                        }
                    }, METEOR_INTERP_TICKS + 1L);
                }
                handle.display = null;
                meteorExplode(player, handle, boom);            // gameplay outside safeVfx
                startMiniMeteorShower(player, handle, fallback); // 10s aftershock, tracks the victim
            }
        }, 0L, 1L);

        // Hard fail-safe spanning the WHOLE sequence: fall + the 10s shower + a mini's own fall + a
        // generous margin. Nothing — main, ring, mini, or debris — can ever be left orphaned.
        final long hardLifetime = maxFallTicks + METEOR_MINI_DURATION_TICKS + maxFallTicks + 60L;
        Bukkit.getScheduler().runTaskLater(plugin, () -> endMeteor(casterId), hardLifetime);
    }

    /** The current sequence center: the victim's live location if tracking, else the fixed fallback. */
    /**
     * @return the nearest enemy player within range, or {@code null}.
     *
     * <p>By distance, never by crosshair angle: this ability auto-locks, so aim is not part of it.
     * Creative and spectator players are watching, not fighting.
     */
    private LivingEntity nearestEnemy(Player caster, double range) {
        double bestSq = range * range;
        Player best = null;
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (other.getGameMode() == org.bukkit.GameMode.CREATIVE
                    || other.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            if (other.isDead()) continue;
            if (!Trust.get().canHarm(caster, other)) continue;
            double d = other.getLocation().distanceSquared(caster.getLocation());
            if (d < bestSq) {
                bestSq = d;
                best = other;
            }
        }
        return best;
    }

    private Location meteorCenter(Meteor m, Location fallback, World world) {
        if (m.victim != null && !m.victim.isDead() && m.victim.isValid()
                && m.victim.getWorld().equals(world)) {
            return m.victim.getLocation();
        }
        return fallback;
    }

    /** Spawns a centered, interpolation-smoothed magma BlockDisplay of the given scale at {@code loc}. */
    private BlockDisplay createMagmaDisplay(World world, Location loc, float scale) {
        return createRidingDisplay(world, loc, scale, Material.MAGMA_BLOCK);
    }

    /**
     * The same display, in whatever block the caller wants.
     *
     * <p>Exists so another hex borrowing the fireball can have its shot read as its own: the Maw's
     * fire charge rides dark red nether wart rather than magma. Everything else about the display,
     * including the full-bright glow that is the reason the ability reads at all, is identical.
     */
    private BlockDisplay createRidingDisplay(World world, Location loc, float scale,
                                             Material block) {
        BlockDisplay d = world.spawn(loc, BlockDisplay.class);
        d.setBlock((block == null ? Material.MAGMA_BLOCK : block).createBlockData());
        // translation = -scale/2 on each axis so the scaled model straddles its location.
        d.setTransformation(new Transformation(
                new Vector3f(-scale / 2f, -scale / 2f, -scale / 2f),
                new AxisAngle4f(0f, 0f, 0f, 1f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f(0f, 0f, 0f, 1f)));
        d.setTeleportDuration(METEOR_INTERP_TICKS); // smooth, lerped motion between per-tick teleports

        // Full-bright and outlined. Without this the rock takes world lighting, so a meteor falling
        // at night or into shade arrived as a dark silhouette against a dark sky -- the single
        // cheapest reason the ability read as underwhelming. The glow outline also keeps it legible
        // against bright terrain, which brightness alone does not.
        try {
            d.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            // A display's yaw/pitch rotates its rendering on top of its Transformation. The spawn
            // location here comes from a meteor or a fireball, so it carries that entity's facing,
            // which would fight the tumble applied by spinMeteor. Harmless on a cube, wrong in
            // principle, and the exact trap that sent the Sunlance beam off at 90 degrees.
            d.setRotation(0f, 0f);
            d.setGlowing(true);
            d.setGlowColorOverride(me.Beheld.hexedAlpha.core.vfx.HexPalette.INCENDIUM.color1());
            d.setShadowRadius(0f);
            d.setShadowStrength(0f);
        } catch (Throwable ignored) {
            // Visual polish only: an API difference here must never stop the meteor flying.
        }

        // Track for orphan-sweep/disable cleanup; every meteor removal pairs an untrack.
        me.Beheld.hexedAlpha.core.vfx.VfxSession.register(d, "incendium", null);
        return d;
    }

    /**
     * Tumbles a falling meteor display.
     *
     * <p>A rock that falls without rotating reads as a texture being dragged down the screen; one
     * that tumbles reads as an object. The transform is re-sent with a short interpolation so the
     * client tweens between frames, which is both smoother and cheaper than sending one per tick.
     *
     * @param phase the meteor's tick counter, so each meteor tumbles independently
     */
    private void spinMeteor(BlockDisplay d, float scale, int phase) {
        if (d == null || !d.isValid()) return;
        try {
            float yaw = (float) Math.toRadians(phase * 11.0);
            float pitch = (float) Math.toRadians(phase * 7.0);
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(METEOR_INTERP_TICKS);
            d.setTransformation(new Transformation(
                    new Vector3f(-scale / 2f, -scale / 2f, -scale / 2f),
                    new org.joml.Quaternionf().rotateY(yaw).rotateX(pitch),
                    new Vector3f(scale, scale, scale),
                    new org.joml.Quaternionf()));
        } catch (Throwable ignored) {
            // Never let a transform failure escape into the descent loop.
        }
    }

    /**
     * Advances a mirror of the position the CLIENT is drawing, and returns the segment covered.
     *
     * <p>The displays carry {@code setTeleportDuration(METEOR_INTERP_TICKS)}, so each per-tick
     * teleport is lerped client-side and the rendered rock settles a fixed distance behind the server
     * position — about 3 blocks at the main meteor's fall speed. Trails spawned at the server
     * position therefore ran a clear 3 blocks ahead of the rock for the whole descent.
     *
     * <p>Running the same lerp here is one vector of arithmetic per tick, and it self-corrects if the
     * fall speed or the interpolation window are ever retuned.
     *
     * @param render mutated in place to the new rendered position
     * @return where the render position was before this call
     */
    private Location advanceRender(Location render, Location serverPos) {
        Location before = render.clone();
        render.add((serverPos.getX() - render.getX()) / METEOR_INTERP_TICKS,
                   (serverPos.getY() - render.getY()) / METEOR_INTERP_TICKS,
                   (serverPos.getZ() - render.getZ()) / METEOR_INTERP_TICKS);
        return before;
    }

    /**
     * Draws one tick of trail spread along the segment the model visibly travelled.
     *
     * <p>Counts are divided across the segment, so the particle budget is unchanged; what changes is
     * that the fire is continuous and sits on the rock instead of clumping every {@code fall-speed}
     * blocks and leading it.
     */
    private void drawMeteorTrail(World world, Location from, Location to, boolean main) {
        for (int i = 0; i < METEOR_TRAIL_STEPS; i++) {
            double t = (i + 1) / (double) METEOR_TRAIL_STEPS;
            Location at = from.clone().add(
                    (to.getX() - from.getX()) * t,
                    (to.getY() - from.getY()) * t,
                    (to.getZ() - from.getZ()) * t);
            if (main) {
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE,
                        at.clone().add(0, METEOR_SCALE / 2f, 0), 2, 0.5, 0.4, 0.5, 0.03);
                world.spawnParticle(Particle.FLAME, at, 5, 0.5, 0.5, 0.5, 0.03);
                world.spawnParticle(Particle.LAVA, at, 1, 0.4, 0.4, 0.4, 0.0);
                world.spawnParticle(Particle.DUST, at, 3, 0.5, 0.5, 0.5, 0.0, METEOR_DUST);
            } else {
                world.spawnParticle(Particle.FLAME, at, 2, 0.25, 0.25, 0.25, 0.02);
                world.spawnParticle(Particle.LAVA, at, 1, 0.2, 0.2, 0.2, 0.0);
                world.spawnParticle(Particle.DUST, at, 1, 0.25, 0.25, 0.25, 0.0, METEOR_DUST);
            }
        }
    }

    /** The ground impact (one block above the top solid block) under an X/Z column. */
    private Location groundImpactAt(World world, double x, double z) {
        int gy = world.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z));
        return new Location(world, x, gy + 1, z);
    }

    /**
     * Starts the 10s mini-meteor aftershock: every {@link #METEOR_MINI_INTERVAL_TICKS} a smaller
     * meteor rains down at a random offset within {@link #METEOR_MINI_RADIUS} of the victim's CURRENT
     * position (so the shower follows them). The scheduler stops after
     * {@link #METEOR_MINI_DURATION_TICKS}; in-flight minis finish and self-clean, and the hard
     * fail-safe sweeps anything left.
     */
    private void startMiniMeteorShower(Player caster, Meteor handle, Location fallback) {
        final UUID casterId = caster.getUniqueId();
        final World world = caster.getWorld();
        final int[] elapsed = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            handle.miniTaskId = task.getTaskId();
            // Stop if the caster left (their quit handler also tears the whole sequence down).
            if (!caster.isOnline()) {
                task.cancel();
                endMeteor(casterId);
                return;
            }
            elapsed[0] += METEOR_MINI_INTERVAL_TICKS;
            if (elapsed[0] > METEOR_MINI_DURATION_TICKS) {
                task.cancel();
                return;
            }
            // Scatter around the victim's CURRENT location.
            spawnMiniMeteor(caster, handle, meteorCenter(handle, fallback, world));
        }, METEOR_MINI_INTERVAL_TICKS, METEOR_MINI_INTERVAL_TICKS);
    }

    /** Spawns and flies one mini-meteor: straight down (no diagonal), passes through entities, ground-only impact. */
    private void spawnMiniMeteor(Player caster, Meteor handle, Location center) {
        final World world = center.getWorld();

        // Random scatter within the radius (sqrt for uniform disc) around the victim, snapped to ground.
        double ang = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
        double r = Math.sqrt(ThreadLocalRandom.current().nextDouble()) * METEOR_MINI_RADIUS;
        final Location miniGround =
                groundImpactAt(world, center.getX() + Math.cos(ang) * r, center.getZ() + Math.sin(ang) * r);

        // Spawn straight above (DIAGONAL_OFFSET = 0) and fall vertically.
        final Location start = miniGround.clone().add(
                Math.cos(ang) * METEOR_DIAGONAL_OFFSET, METEOR_SPAWN_HEIGHT, Math.sin(ang) * METEOR_DIAGONAL_OFFSET);
        final BlockDisplay mini = createMagmaDisplay(world, start, METEOR_MINI_SCALE);
        handle.miniDisplays.add(mini);

        safeVfx(() -> AbilitySounds.note(start, Sound.ENTITY_BLAZE_SHOOT, 0.8f, 1.2f));

        final int steps = Math.max(1, (int) Math.ceil(METEOR_SPAWN_HEIGHT / METEOR_FALL_SPEED));
        final Vector stepVec = miniGround.toVector().subtract(start.toVector()).multiply(1.0 / steps);
        final Location pos = start.clone();
        final Location render = start.clone();   // same interpolation lag as the main meteor
        final int[] tick = {0};

        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!handle.miniFallTaskIds.contains(task.getTaskId())) {
                handle.miniFallTaskIds.add(task.getTaskId());
            }
            tick[0]++;

            if (!mini.isValid()) {
                task.cancel();
                handle.miniFallTaskIds.remove((Integer) task.getTaskId());
                handle.miniDisplays.remove(mini);
                return;
            }

            pos.add(stepVec);
            mini.teleport(pos);

            final Location miniFrom = advanceRender(render, pos);
            final Location miniTo = render.clone();
            final int miniPhase = tick[0];
            safeVfx(() -> {
                drawMeteorTrail(world, miniFrom, miniTo, false);
                spinMeteor(mini, METEOR_MINI_SCALE, miniPhase);
            });

            boolean reachedGround = pos.getY() <= miniGround.getY()
                    || pos.getBlock().getType().isSolid();
            if (reachedGround || tick[0] >= steps + 6) {
                task.cancel();
                handle.miniFallTaskIds.remove((Integer) task.getTaskId());
                if (mini.isValid()) {
                    mini.teleport(miniGround);   // let it visibly land before it is taken away
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (mini.isValid()) {
                            me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(mini);
                            mini.remove();
                        }
                    }, METEOR_INTERP_TICKS + 1L);
                }
                handle.miniDisplays.remove(mini);
                miniMeteorExplode(caster, miniGround.clone()); // gameplay outside safeVfx
            }
        }, 0L, 1L);
    }

    /**
     * Animated ground telegraph: a slowly rotating outer ring + a counter-rotating inner ring of
     * orange DUST + FLAME that pulse, plus occasional LAVA drips. {@code phase} increments each tick
     * to drive the rotation/pulse. Denser/livelier to suit the bigger {@link #METEOR_RING_RADIUS}.
     */
    private void drawMeteorRing(World world, Location center, int phase) {
        final int points = 48;
        final double rot = phase * 0.12;                       // slow rotation
        final double pulse = 0.88 + 0.12 * Math.sin(phase * 0.3); // gentle breathing
        final double outer = METEOR_RING_RADIUS * pulse;
        final double inner = METEOR_RING_RADIUS * 0.6 * pulse;
        for (int i = 0; i < points; i++) {
            double a = 2 * Math.PI * i / points + rot;
            Location o = center.clone().add(Math.cos(a) * outer, 0, Math.sin(a) * outer);
            world.spawnParticle(Particle.DUST, o, 1, 0.04, 0.04, 0.04, 0.0, METEOR_DUST);
            world.spawnParticle(Particle.FLAME, o, 1, 0.02, 0.02, 0.02, 0.0);
            // Inner ring counter-rotates, half the points.
            if (i % 2 == 0) {
                double a2 = -a;
                Location in = center.clone().add(Math.cos(a2) * inner, 0.05, Math.sin(a2) * inner);
                world.spawnParticle(Particle.DUST, in, 1, 0.03, 0.03, 0.03, 0.0, METEOR_DUST);
            }
        }
        // Lava drips flung off the outer ring.
        if (phase % 3 == 0) {
            for (int i = 0; i < 6; i++) {
                double a = 2 * Math.PI * i / 6 + rot;
                Location d = center.clone().add(Math.cos(a) * outer, 0.1, Math.sin(a) * outer);
                world.spawnParticle(Particle.LAVA, d, 1, 0.05, 0.05, 0.05, 0.0);
            }
        }
    }

    /**
     * Main meteor impact: GAMEPLAY first (outside any VFX guard) — Heat-scaled, caster-attributed
     * damage with i-frames cleared + Cinder to every living entity in the blast (never the caster),
     * a shallow terrain crater, and magma debris flung up. Then a guarded explosion VFX/sound burst.
     */
    private void meteorExplode(Player caster, Meteor handle, Location loc) {
        final World world = loc.getWorld();

        // Gameplay — NOT inside safeVfx, so a particle error can never skip the damage/terrain.
        for (Entity e : world.getNearbyEntities(loc,
                METEOR_EXPLODE_RADIUS, METEOR_EXPLODE_RADIUS, METEOR_EXPLODE_RADIUS)) {
            if (e.getUniqueId().equals(caster.getUniqueId())) continue;
            if (!(e instanceof LivingEntity le) || le.isDead() || !le.isValid()) continue;
            if (!Trust.get().canHarm(caster, le)) continue; // trusted players are spared
            // dealFireHit clears i-frames, deals Heat-scaled damage attributed to the caster, sets
            // fire, applies Cinder (so it feeds Detonate), and feeds the caster's Heat.
            HexConfig mcfg = HexConfig.get();
            dealFireHit(le, caster,
                    mcfg.number("incendium", "meteor_strike", "damage", METEOR_DAMAGE),
                    METEOR_CINDER_PER_HIT,
                    mcfg.number("incendium", "meteor_strike", "heat-gain", METEOR_HEAT_GAIN));
        }
        // Region protection: skip the terrain crater where the caster can't build (no-block-damage
        // explosion). The magma debris is entity-only, so it still plays.
        RegionGuard rg = HexedAlpha.getInstance().getRegionGuard();
        if (rg == null || rg.canModifyTerrain(caster, loc)) {
            carveCrater(world, loc);             // break a shallow bowl of terrain
        }
        spawnMeteorDebris(world, handle, loc);   // fling magma chunks up out of the crater

        // VFX/sound — guarded.
        safeVfx(() -> {
            world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 2, 0.3, 0.3, 0.3, 0.0);
            world.spawnParticle(Particle.FLAME, loc, 80, 1.0, 0.6, 1.0, 0.15);
            world.spawnParticle(Particle.LAVA, loc, 30, 1.0, 0.5, 1.0, 0.0);
            world.spawnParticle(Particle.LARGE_SMOKE, loc, 30, 1.0, 0.6, 1.0, 0.05);
            world.spawnParticle(Particle.DUST, loc, 40, 1.0, 0.6, 1.0, 0.0, METEOR_DUST);
            AbilitySounds.note(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.4f, 0.7f);
            AbilitySounds.note(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1.2f);
            AbilitySounds.note(loc, Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.6f);
        });
    }

    /**
     * Carves a shallow bowl-shaped crater within {@link #METEOR_CRATER_RADIUS} of the impact: breaks
     * the top 1-2 terrain layers (deeper near the center), skipping air/liquids and unbreakable
     * blocks (bedrock, barriers, command blocks, portals, …). Breaks apply physics (applyPhysics =
     * true) so neighbor updates fire and unsupported attached blocks fall away, like a TNT blast; a
     * follow-up pass then sweeps any decorations left floating. The block edits are gameplay; only
     * the break particle is guarded. No region/claim plugin is present in this project, so blocks are
     * edited directly — if one were added, gate each break behind its build-permission check here.
     */
    private void carveCrater(World world, Location center) {
        final int cx = center.getBlockX();
        final int surfaceY = center.getBlockY() - 1; // impact loc is the air block above the surface
        final int cz = center.getBlockZ();
        final int rad = (int) Math.ceil(METEOR_CRATER_RADIUS);
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > METEOR_CRATER_RADIUS) continue;
                int depth = dist < METEOR_CRATER_RADIUS * 0.5 ? 2 : 1; // bowl: deeper at the center
                for (int dy = 0; dy < depth; dy++) {
                    Block b = world.getBlockAt(cx + dx, surfaceY - dy, cz + dz);
                    Material type = b.getType();
                    if (type.isAir() || b.isLiquid() || isUnbreakable(type)) continue;
                    final BlockData data = b.getBlockData();
                    final Location bl = b.getLocation().add(0.5, 0.5, 0.5);
                    b.setType(Material.AIR, true); // gameplay: terrain edit WITH physics (TNT-like)
                    safeVfx(() -> world.spawnParticle(Particle.BLOCK, bl, 12, 0.3, 0.3, 0.3, 0.0, data));
                }
            }
        }
        // Sweep up any now-unsupported decorations (grass, flowers, saplings, crops, snow, torches…)
        // left floating over the crater, so nothing hangs in the air after the blast.
        breakFloatingDecorations(world, center);
    }

    /**
     * Breaks non-solid decoration blocks (tall grass, flowers, saplings, crops, snow layers,
     * torches, etc.) sitting on now-empty space over/around the crater, with physics, so the blast
     * never leaves floating vegetation. Full/solid blocks and {@link #isUnbreakable} blocks are left
     * alone, so structures beyond the crater aren't touched.
     */
    private void breakFloatingDecorations(World world, Location center) {
        final int cx = center.getBlockX();
        final int surfaceY = center.getBlockY() - 1;
        final int cz = center.getBlockZ();
        final int rad = (int) Math.ceil(METEOR_CRATER_RADIUS) + 1; // +1 to catch the crater rim
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    Block b = world.getBlockAt(cx + dx, surfaceY + 1 + dy, cz + dz);
                    Material m = b.getType();
                    if (m.isAir() || m.isSolid() || isUnbreakable(m)) continue;
                    // A non-solid decoration resting directly on now-empty space is floating: clear it.
                    if (b.getRelative(0, -1, 0).getType().isAir()) {
                        b.setType(Material.AIR, true);
                    }
                }
            }
        }
    }

    /** Blocks the meteor must never destroy. */
    private boolean isUnbreakable(Material m) {
        return switch (m) {
            case BEDROCK, BARRIER, COMMAND_BLOCK, CHAIN_COMMAND_BLOCK, REPEATING_COMMAND_BLOCK,
                 STRUCTURE_BLOCK, STRUCTURE_VOID, JIGSAW, END_PORTAL, END_PORTAL_FRAME,
                 END_GATEWAY, NETHER_PORTAL, LIGHT, OBSIDIAN, CRYING_OBSIDIAN, REINFORCED_DEEPSLATE
                    -> true;
            default -> false;
        };
    }

    /**
     * Flings {@link #METEOR_DEBRIS_COUNT} magma chunks up and out of the crater as impact debris.
     * Uses FallingBlocks with cancelDrop(true)/dropItem(false)/hurtEntities(false) so they never
     * place a block, drop an item, or damage anyone — they arc up and vanish on landing. All are
     * tracked on the handle so the fail-safe/cleanup can remove any still airborne.
     */
    @SuppressWarnings("deprecation") // spawnFallingBlock(Location, BlockData) is the available API here
    private void spawnMeteorDebris(World world, Meteor handle, Location loc) {
        final BlockData magma = Material.MAGMA_BLOCK.createBlockData();
        for (int i = 0; i < METEOR_DEBRIS_COUNT; i++) {
            Location spawn = loc.clone().add(
                    (ThreadLocalRandom.current().nextDouble() - 0.5) * 1.5, 0.5,
                    (ThreadLocalRandom.current().nextDouble() - 0.5) * 1.5);
            FallingBlock fb = world.spawnFallingBlock(spawn, magma);
            fb.setDropItem(false);
            fb.setCancelDrop(true);
            fb.setHurtEntities(false);
            double a = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
            double outward = 0.25 + ThreadLocalRandom.current().nextDouble() * 0.35;
            double up = 0.45 + ThreadLocalRandom.current().nextDouble() * 0.4;
            fb.setVelocity(new Vector(Math.cos(a) * outward, up, Math.sin(a) * outward));
            handle.debris.add(fb);
        }
    }

    /**
     * Mini meteor impact: same shape as {@link #meteorExplode} but smaller radius/damage and no
     * crater/debris. Gameplay runs outside any VFX guard; skipped if the caster has logged off.
     */
    private void miniMeteorExplode(Player caster, Location loc) {
        if (!caster.isOnline()) return; // caster gone: no gameplay/VFX (sequence is being torn down)
        final World world = loc.getWorld();

        for (Entity e : world.getNearbyEntities(loc,
                METEOR_MINI_EXPLODE_RADIUS, METEOR_MINI_EXPLODE_RADIUS, METEOR_MINI_EXPLODE_RADIUS)) {
            if (e.getUniqueId().equals(caster.getUniqueId())) continue;
            if (!(e instanceof LivingEntity le) || le.isDead() || !le.isValid()) continue;
            if (!Trust.get().canHarm(caster, le)) continue; // trusted players are spared
            HexConfig mcfg = HexConfig.get();
            dealFireHit(le, caster,
                    mcfg.number("incendium", "meteor_strike", "mini-damage", METEOR_MINI_DAMAGE),
                    METEOR_CINDER_PER_HIT,
                    mcfg.number("incendium", "meteor_strike", "mini-heat-gain", METEOR_MINI_HEAT_GAIN));
        }

        safeVfx(() -> {
            world.spawnParticle(Particle.EXPLOSION, loc, 1, 0.2, 0.2, 0.2, 0.0);
            world.spawnParticle(Particle.FLAME, loc, 24, 0.5, 0.4, 0.5, 0.08);
            world.spawnParticle(Particle.LAVA, loc, 8, 0.4, 0.3, 0.4, 0.0);
            world.spawnParticle(Particle.DUST, loc, 14, 0.5, 0.4, 0.5, 0.0, METEOR_DUST);
            AbilitySounds.note(loc, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.3f);
            AbilitySounds.note(loc, Sound.ITEM_FIRECHARGE_USE, 0.7f, 1.0f);
        });
    }

    /**
     * Tears down a caster's entire meteor sequence — main + ring + mini scheduler + every in-flight
     * mini + all impact debris — cancelling all tasks and removing all displays/falling blocks.
     * Idempotent.
     */
    private void endMeteor(UUID casterId) {
        Meteor m = activeMeteors.remove(casterId);
        if (m == null) return;
        if (m.taskId != -1) Bukkit.getScheduler().cancelTask(m.taskId);
        if (m.ringTaskId != -1) Bukkit.getScheduler().cancelTask(m.ringTaskId);
        if (m.miniTaskId != -1) Bukkit.getScheduler().cancelTask(m.miniTaskId);
        for (int id : m.miniFallTaskIds) Bukkit.getScheduler().cancelTask(id);
        m.miniFallTaskIds.clear();
        if (m.display != null && m.display.isValid()) {
            me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(m.display);
            m.display.remove();
        }
        for (BlockDisplay d : m.miniDisplays) {
            if (d != null && d.isValid()) {
                me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(d);
                d.remove();
            }
        }
        m.miniDisplays.clear();
        for (FallingBlock fb : m.debris) {
            if (fb != null && !fb.isDead()) fb.remove();
        }
        m.debris.clear();
    }

    /** Removes every active meteor sequence (main + minis). Called on plugin disable. */
    public void endAllMeteors() {
        for (UUID id : new ArrayList<>(activeMeteors.keySet())) {
            endMeteor(id);
        }
    }

    // ============================================================
    // Cinder engine: stack bookkeeping ONLY (pure Detonate fuel)
    // ============================================================

    /**
     * Cinder stacks do nothing on their own — no DoT, no spread, no heat. They just sit on the
     * enemy as a counter that {@link #detonate} reads for its damage. This task only expires
     * stale stacks (decay after {@link #CINDER_DECAY_TICKS} without a refresh) and drops them off
     * dead/invalid entities.
     */
    private void startCinderTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (cinderStacks.isEmpty()) return;
            long now = System.currentTimeMillis();
            // Iterate a snapshot of keys so clearCinder() can't ConcurrentModify the map.
            // Read once per sweep rather than per victim.
            HexConfig decayCfg = HexConfig.get();
            int decayTicks = decayCfg == null ? CINDER_DECAY_TICKS
                    : Math.max(1, decayCfg.integer("incendium", "passives",
                            "cinder-decay-ticks", CINDER_DECAY_TICKS));
            for (UUID vid : new ArrayList<>(cinderStacks.keySet())) {
                Integer stacksObj = cinderStacks.get(vid);
                if (stacksObj == null || stacksObj <= 0) {
                    clearCinder(vid);
                    continue;
                }

                Entity ent = Bukkit.getEntity(vid);
                if (!(ent instanceof LivingEntity victim) || victim.isDead() || !victim.isValid()) {
                    clearCinder(vid);
                    continue;
                }

                // Decay: drop the stacks if they haven't been refreshed recently.
                long lastRefresh = cinderLastRefreshMs.getOrDefault(vid, 0L);
                if (now - lastRefresh > decayTicks * 50L) {
                    clearCinder(vid); // also removes the floating label
                    continue;
                }

                // Still stacked and valid: keep the floating count above the head, current value.
                updateCinderLabel(victim, stacksObj);
            }
        }, 1L, 1L);
    }

    // ============================================================
    // CURSE — Doused
    // ============================================================

    /**
     * Water quenches the blade's bearer: standing in it burns and drains Heat, and rain corrodes the
     * helmet while draining Heat faster still.
     *
     * <p>Called once a second from the shared passive task, and gated on <b>carrying</b> rather than
     * holding — stowing the blade must not switch the curse off.
     */
    private void tickDoused(Player player) {
        UUID id = player.getUniqueId();
        if (!carriesHex(player) || !HexConfig.get().isEnabled("incendium")
                || !HexConfig.get().flag("incendium", "doused", "enabled", true)) {
            dousedWet.remove(id);
            dousedActive.remove(id);
            return;
        }

        try {
            HexConfig cfg = HexConfig.get();
            boolean inWater = player.isInWater()
                    || player.getLocation().getBlock().getType() == Material.WATER;
            boolean inRain = !inWater && isRainedOn(player);
            dousedActive.put(id, inWater || inRain);

            if (inWater) {
                // Plain damage(), not the through-armour path: this is environmental attrition, not
                // an execution, so armour and protection should matter.
                player.damage(cfg.number("incendium", "doused", "water-damage-per-second", 1.0));
                drainHeat(player, cfg.number("incendium", "doused", "water-heat-drain", 10.0));

                // Entry cue only: a hiss every second in the water would be maddening.
                if (!Boolean.TRUE.equals(dousedWet.put(id, true))) {
                    safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 1.0f));
                }
                return;
            }
            dousedWet.remove(id);

            if (inRain) {
                // No damage in rain, deliberately: the cost is durability and Heat, which is a
                // steady tax on operating in the open rather than a reason to log off.
                damageHelmet(player, cfg.integer("incendium", "doused", "rain-helmet-damage", 2));
                drainHeat(player, cfg.number("incendium", "doused", "rain-heat-drain", 15.0));

                long now = System.currentTimeMillis();
                if (now - dousedRainCue.getOrDefault(id, 0L) > 5000L) {
                    dousedRainCue.put(id, now);
                    safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_FIRE_EXTINGUISH, 0.4f, 1.6f));
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Incendium 'doused' failed for " + player.getName(), e);
        }
    }

    /** @return whether rain is actually falling on this player — a roof overhead means it is not. */
    private static boolean isRainedOn(Player player) {
        World world = player.getWorld();
        if (!world.hasStorm()) return false;
        Location at = player.getLocation();
        return world.getHighestBlockYAt(at.getBlockX(), at.getBlockZ()) <= at.getBlockY();
    }

    /**
     * Corrodes the worn helmet.
     *
     * <p>If no helmet is worn this does <b>nothing</b>, and that is the whole design rather than a
     * missing branch: dodging the durability cost means fighting bare-headed, which is its own
     * penalty. The curse balances itself.
     */
    private void damageHelmet(Player player, int amount) {
        if (amount <= 0) return;
        ItemStack helmet = player.getInventory().getHelmet();
        if (helmet == null || helmet.getType() == Material.AIR) return;
        if (helmet.getType().getMaxDurability() <= 0) return;   // not a damageable item

        // Paper's overload handles Unbreaking and fires the break event correctly; re-implementing
        // either by hand is how durability bugs get written.
        helmet.damage(amount, player);
    }

    /** Removes Heat, floor 0. The counterpart to {@link #addHeat}, used only by the Doused curse. */
    private void drainHeat(Player player, double amount) {
        if (amount <= 0) return;
        UUID id = player.getUniqueId();
        double current = heat.getOrDefault(id, 0.0);
        if (current <= 0) return;
        double next = Math.max(0.0, current - amount);
        if (next <= 0.0) {
            heat.remove(id);
        } else {
            heat.put(id, next);
        }
        refreshHeatBar(player);
    }

    // ============================================================
    // Heat / Cinder helpers
    // ============================================================

    /** Adds Heat to a player (no-op while in Wildfire, where Heat is draining), entering Wildfire at max. */
    private void addHeat(Player player, double amount) {
        UUID id = player.getUniqueId();
        lastHeatGainMs.put(id, System.currentTimeMillis());
        if (isInWildfire(player)) return; // Heat is draining during overdrive; ignore gains
        double next = Math.min(HEAT_MAX, heat.getOrDefault(id, 0.0) + amount);
        heat.put(id, next);
        if (next >= HEAT_MAX) enterWildfire(player);
    }

    /** Ignites Wildfire overdrive for the player. */
    private void enterWildfire(Player player) {
        UUID id = player.getUniqueId();
        if (isInWildfire(player)) return;
        wildfireTicksLeft.put(id, WILDFIRE_DURATION_TICKS);
        heat.put(id, HEAT_MAX);
        player.sendMessage(Component.text(
                "WILDFIRE! You blaze with overwhelming heat.", NamedTextColor.GOLD, TextDecoration.BOLD));
        final Location loc = player.getLocation().add(0, 1, 0);
        final World world = player.getWorld();
        safeVfx(() -> {
            world.spawnParticle(Particle.FLAME, loc, 60, 0.6, 1.0, 0.6, 0.1);
            world.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 30, 0.6, 1.0, 0.6, 0.1);
            AbilitySounds.note(loc, Sound.ENTITY_BLAZE_SHOOT, 1.4f, 0.7f);
            AbilitySounds.note(loc, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.4f);
        });
    }

    private boolean isInWildfire(Player player) {
        return wildfireTicksLeft.getOrDefault(player.getUniqueId(), 0) > 0;
    }

    /** Current fire-damage multiplier from Heat (plus the Wildfire bonus). */
    /**
     * @return the damage multiplier for this caster — <b>1.0 by default</b>, since both bonuses now
     *         ship at zero, so configured damage values are the damage that actually lands.
     */
    private double heatMultiplier(Player player) {
        HexConfig cfg = HexConfig.get();
        double heatBonus = cfg == null ? HEAT_DAMAGE_SCALE
                : cfg.number("incendium", "passives", "heat-damage-bonus", HEAT_DAMAGE_SCALE);
        double wildfireBonus = cfg == null ? WILDFIRE_DAMAGE_BONUS
                : cfg.number("incendium", "passives", "wildfire-damage-bonus", WILDFIRE_DAMAGE_BONUS);

        double h = heat.getOrDefault(player.getUniqueId(), 0.0);
        double m = 1.0 + (h / HEAT_MAX) * heatBonus;
        if (isInWildfire(player)) m += wildfireBonus;
        return m;
    }

    /** Cooldown after the Wildfire reduction, if active. */
    private long effectiveCooldown(Player player, long baseMs) {
        return isInWildfire(player) ? (long) (baseMs * WILDFIRE_COOLDOWN_FACTOR) : baseMs;
    }

    /**
     * Standard Incendium fire hit: Heat-scaled, armor-IGNORING damage with i-frames cleared, visual
     * fire, Cinder application, and Heat gain for the caster. Used by Meteor Strike and the
     * mini-meteor shower.
     *
     * <p>{@code heatGain} is a parameter rather than the shared constant it used to be, because
     * those two callers must not pay the same rate: one cast produces one main impact and roughly
     * eleven aftershocks, so a single figure either makes the main hit worthless or turns the shower
     * into a Wildfire generator on its own.
     */
    private void dealFireHit(LivingEntity victim, Player caster, double base, int cinder, double heatGain) {
        double dmg = base * heatMultiplier(caster);
        dealTrueDamage(victim, dmg, caster); // through-armor: the listed amount lands in full
        victim.setFireTicks(VICTIM_FIRE_TICKS);
        addCinder(victim, caster, cinder);
        addHeat(caster, heatGain);
        // Push the Heat bar immediately so it reflects the new Heat the instant the hit lands.
        refreshHeatBar(caster);
    }

    /**
     * Applies armor-IGNORING ("true") damage so a listed amount lands in full regardless of armor,
     * matching the other hexes' direct-setHealth pattern (Fulminare/Creeper). The caster is
     * registered as the damager (kill credit + knockback + hurt flash) via a 0-damage attributed
     * hit, then the full amount is removed via setHealth. Reaching 0 kills the victim credited to
     * the caster. Never damages the caster. Main thread only.
     */
    private void dealTrueDamage(LivingEntity victim, double amount, Player caster) {
        Combat.trueDamage(victim, amount, caster);
    }

    /** Forces an immediate cinder/Heat-bar redraw for the holder (the single action-bar writer). */
    private void refreshHeatBar(Player player) {
        HexCooldownDisplay cd = HexedAlpha.getInstance().getCooldownDisplay();
        if (cd != null) cd.refresh(player);
    }

    /** Applies Cinder stacks to a victim, attributing them to the caster. */
    private void addCinder(LivingEntity victim, Player caster, int amount) {
        if (victim.getUniqueId().equals(caster.getUniqueId())) return; // never stack the caster
        UUID vid = victim.getUniqueId();
        int next = Math.min(CINDER_MAX_STACKS, cinderStacks.getOrDefault(vid, 0) + amount);
        cinderStacks.put(vid, next);
        cinderCaster.put(vid, caster.getUniqueId());
        cinderLastRefreshMs.put(vid, System.currentTimeMillis());
        cinderTickCounter.putIfAbsent(vid, 0);
        victim.setFireTicks(VICTIM_FIRE_TICKS);
        // Spawn or update the floating stack-count above the victim's head.
        updateCinderLabel(victim, next);
    }

    /** Drops a victim from every Cinder map, removing its floating stack-count label too. */
    private void clearCinder(UUID victimId) {
        cinderStacks.remove(victimId);
        cinderCaster.remove(victimId);
        cinderLastRefreshMs.remove(victimId);
        cinderTickCounter.remove(victimId);
        removeCinderLabel(victimId);
    }

    /**
     * Spawns (or repositions + updates) the floating Cinder stack-count TextDisplay above the
     * victim's head. All display ops are wrapped so a failure can never abort the calling gameplay
     * or orphan a label — a freshly spawned display is tracked in the map BEFORE it is configured.
     * Main thread only.
     */
    private void updateCinderLabel(LivingEntity victim, int stacks) {
        UUID vid = victim.getUniqueId();
        try {
            TextDisplay label = cinderLabels.get(vid);
            if (label != null && !label.isValid()) { // stale (e.g. chunk unloaded) — drop and respawn
                cinderLabels.remove(vid);
                label = null;
            }
            Location head = victim.getLocation().add(0, victim.getHeight() + 0.4, 0);
            if (label == null) {
                label = victim.getWorld().spawn(head, TextDisplay.class);
                cinderLabels.put(vid, label); // track immediately so a later throw can't orphan it
                label.setBillboard(Display.Billboard.CENTER);
                label.setSeeThrough(true);
                label.setTransformation(new Transformation(
                        new Vector3f(0f, 0f, 0f), new AxisAngle4f(0f, 0f, 0f, 1f),
                        new Vector3f(CINDER_LABEL_SCALE, CINDER_LABEL_SCALE, CINDER_LABEL_SCALE),
                        new AxisAngle4f(0f, 0f, 0f, 1f)));
            } else {
                label.teleport(head);
            }
            label.text(Component.text(String.valueOf(stacks), CINDER_LABEL_COLOR, TextDecoration.BOLD));
        } catch (Exception e) {
            plugin.getLogger().warning("Cinder label error (ignored): " + e.getMessage());
        }
    }

    /** Removes a victim's floating stack-count label and drops it from the map. Idempotent. */
    private void removeCinderLabel(UUID victimId) {
        TextDisplay label = cinderLabels.remove(victimId);
        if (label == null) return;
        try {
            if (label.isValid()) label.remove();
        } catch (Exception e) {
            plugin.getLogger().warning("Cinder label removal error (ignored): " + e.getMessage());
        }
    }

    /** Removes every floating Cinder label. Called on plugin disable. */
    public void removeAllCinderLabels() {
        for (UUID vid : new ArrayList<>(cinderLabels.keySet())) {
            removeCinderLabel(vid);
        }
    }

    // ============================================================
    // Heat HUD — action bar rendered with the resource pack's
    // "hexedalpha:cinder" font (21 glyphs U+E000..U+E014 = the bar)
    // ============================================================

    /** Font supplying the Cinder/Heat bar glyphs (one per 5% from empty to full). */
    private static final Key CINDER_FONT = Key.key("hexedalpha", "cinder");

    /**
     * Maps the player's current Heat (0..HEAT_MAX) to the matching cinder-font glyph and wraps
     * it in that font. The glyph IS the whole bar (label baked into the texture), so it is a
     * single character with no prefix — that keeps it centered, hunger-bar width, right above the
     * hunger bar. A Wildfire cue is applied as a color tint on the glyph, never extra text.
     *
     * <p>Returns {@link Component#empty()} for a player who does NOT hold the Incendium hex, so
     * the single action-bar writer ({@code HexCooldownDisplay}) can append it unconditionally and
     * skip it when empty. This is the only public access point for the cinder bar.
     */
    public Component buildHeatBar(Player player) {
        if (!holdsHex(player)) return Component.empty();

        double heatVal = heat.getOrDefault(player.getUniqueId(), 0.0);
        double pct = Math.max(0.0, Math.min(100.0, heatVal / HEAT_MAX * 100.0));
        int level = (int) Math.round(pct / 100.0 * 20.0); // 0..20
        char glyph = (char) (0xE000 + level);

        Component bar = Component.text(String.valueOf(glyph)).font(CINDER_FONT);
        if (isInWildfire(player)) {
            bar = bar.color(NamedTextColor.RED); // tint-only Wildfire cue; no prefix characters
        }
        // NOTHING may be appended to this component. It carries hexedalpha:cinder, font is an
        // INHERITED style in Adventure, and that font defines only the bar glyphs from U+E000 up —
        // so any text appended here renders as missing-glyph boxes. The Doused indicator used to be
        // appended right there, which is why the bar garbled the moment a holder stood in water.
        //
        // It also has to stay exactly one glyph wide: HexCooldownDisplay builds a fixed 182px line
        // around it and cancels the glyph's +1 advance by hand, so extra characters here would shift
        // the cooldown slots off centre as well as corrupting them.
        return bar;
    }

    /**
     * The Doused readout, as a <b>separate</b> component for the cooldown line.
     *
     * <p>Kept out of {@link #buildHeatBar} for the two reasons above: font inheritance and the
     * fixed-width layout. {@code HexCooldownDisplay} appends this to the slot line, which is pinned
     * to {@code minecraft:default} and measured for centering — so it renders and fits.
     *
     * @return {@link Component#empty()} unless the holder is in water or rain.
     */
    public Component buildDousedIndicator(Player player) {
        if (player == null || !holdsHex(player)) return Component.empty();
        if (!Boolean.TRUE.equals(dousedActive.get(player.getUniqueId()))) return Component.empty();

        // The symbol is config-driven because its rendering cannot be verified without a client.
        // The shipped default is ASCII, which is certain to render in every font; U+2614 is a
        // Misc-Symbols codepoint that may come out as a box, and a box looks exactly like this bug.
        String symbol = HexConfig.get() == null ? DOUSED_SYMBOL
                : HexConfig.get().string("incendium", "doused", "symbol", DOUSED_SYMBOL);
        return Component.text(symbol + " ", HexColors.INCENDIUM)
                .append(Glyphs.name("Doused", HexColors.INCENDIUM));
    }

    // ============================================================
    // Robustness
    // ============================================================

    /**
     * Runs cosmetic effects guarded so a version-specific particle-data error or any other VFX
     * exception can never abort the gameplay logic around it.
     */
    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Incendium VFX error (ignored): " + e.getMessage());
        }
    }

    // ============================================================
    // Cleanup
    // ============================================================

    @EventHandler
    /** Cancels every live fireball sweep. Called from {@code IncendiumHex.onDisable()}. */
    public void cancelFireballSweeps() {
        for (BukkitTask task : fireballSweeps.values()) {
            if (task != null) task.cancel();
        }
        fireballSweeps.clear();
        consumedFireballs.clear();
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        // Per-player engine state.
        heat.remove(id);
        meleeCinderCounts.remove(id);
        lastHeatGainMs.remove(id);
        wildfireTicksLeft.remove(id);
        lastDetonateClick.remove(id);
        dousedWet.remove(id);
        dousedRainCue.remove(id);
        dousedActive.remove(id);
        if (workshop != null) workshop.clear(id);
        // Tear down any in-flight meteor this player launched, so its BlockDisplay can't linger.
        endMeteor(id);
        // Any Cinder the departing player was carrying as a victim.
        clearCinder(id);
        HexedAlpha.getInstance().getCooldownManager().clearAll(player);
    }
}
