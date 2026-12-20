package me.Beheld.hexedAlpha.LuxHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.Visibility;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.text.MeterBar;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.Impact;
import me.Beheld.hexedAlpha.core.vfx.VfxAnimator;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import me.Beheld.hexedAlpha.core.vfx.PrivateVfx;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Light;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Lux Hex ("Dawnbreaker"): holy light, and the natural predator of the stealth hexes.
 *
 * <p>Three actives, one resource and a curse that is the whole point of the hex. <b>Radiance</b> fills
 * in the light and drains in the dark, so Lux is strongest where its enemies are weakest. <b>Sunlance</b>
 * strips invisibility from every source at once. <b>Unveiled</b> means the wielder can never hide: the
 * hex trades its own stealth away to take everyone else's.
 */
public class LuxHexListener implements Listener {

    /** Marks a forged Dawnbreaker. */
    public static final NamespacedKey hasLuxHexKey = new NamespacedKey("hexed", "hasluxhex");

    public static final long SUNLANCE_COOLDOWN_MS = 45_000;
    public static final long HALO_COOLDOWN_MS = 90_000;
    public static final long JUDGEMENT_COOLDOWN_MS = 75_000;

    // --- Radiance ---
    private static final double RADIANCE_MAX = 100.0;
    private static final double RADIANCE_GAIN_PER_SECOND = 5.0;
    private static final double RADIANCE_DRAIN_PER_SECOND = 3.0;
    private static final int RADIANCE_LIGHT_THRESHOLD = 12;
    private static final int RADIANCE_DARK_THRESHOLD = 5;

    // --- Sunlance ---
    private static final double SUNLANCE_RANGE = 30.0;
    private static final double SUNLANCE_RAY_SIZE = 0.6;
    private static final double SUNLANCE_DAMAGE = 6.0;
    private static final int SUNLANCE_REVEAL_TICKS = 160;
    private static final double SUNLANCE_RADIANCE_COST = 40.0;

    // --- Halo ---
    private static final double HALO_RADIUS = 8.0;
    private static final int HALO_ABSORPTION_AMPLIFIER = 1;
    private static final int HALO_ABSORPTION_SECONDS = 10;
    private static final int HALO_GLOW_SECONDS = 8;

    // --- Judgement ---
    private static final double JUDGEMENT_RANGE = 24.0;
    private static final int JUDGEMENT_SECONDS = 10;
    private static final double JUDGEMENT_RETURN_FRACTION = 0.5;
    private static final double JUDGEMENT_MAX_RETURN = 20.0;

    // --- Passives ---
    private static final int UNDEAD_FIRE_TICKS = 80;
    private static final int TRACE_SECONDS = 3;

    // --- Dawnward ---
    private static final double DAWNWARD_RADIUS = 24.0;
    /**
     * Spawn reasons Dawnward suppresses.
     *
     * <p>Deliberately only the two that represent the world deciding to spawn something. Spawners,
     * spawn eggs, commands, raids and trial spawners are things a player built or asked for, and a
     * passive that silently broke them would read as the plugin being broken.
     */
    private static final List<String> DAWNWARD_REASONS = List.of("NATURAL", "REINFORCEMENTS");

    // --- Sunbound (curse) ---
    private static final double SUNBOUND_PENALTY = 3.0;
    private static final int SUNBOUND_DARK_BLOCK_LIGHT = 5;
    private static final int SUNBOUND_DARK_SKY_LIGHT = 5;
    /** Action-bar marker for the curse. Config-driven; see {@link #buildSunboundIndicator}. */
    private static final String SUNBOUND_SYMBOL = "☼";

    // --- Lanternbearer ---
    private static final int LANTERN_LIGHT_LEVEL = 12;
    private static final int LANTERN_INTERVAL_TICKS = 20;
    private static final int LANTERN_LIFETIME_SECONDS = 600;
    private static final int LANTERN_MAX_ACTIVE = 40;
    private static final double LANTERN_RECHARGE_RADIUS = 4.0;
    private static final double LANTERN_RECHARGE_PER_SECOND = 4.0;
    /** How often a lantern emits its route marker, in passive passes (one pass per second). */
    private static final int LANTERN_MOTE_EVERY_PASSES = 2;

    /** The resource-pack bar glyph, shared with Incendium's Heat and Sanguis's Blood. */
    /** Default Radiance bar colour: a warm yellow, overridable by {@code radiance.bar-color}. */
    private static final TextColor RADIANCE_BAR_COLOR = TextColor.color(0xFFD93B);

    private static final double DOUBLE_SNEAK_MS = 400;

    private static LuxHexListener instance;

    private final JavaPlugin plugin;

    /** Radiance per player, 0..max. Not persisted: it refills from standing in the light. */
    private final Map<UUID, Double> radiance = new HashMap<>();
    /**
     * Wielders the Sunbound curse currently holds, recomputed once a second by the passive task.
     *
     * <p>Cached rather than measured inside the damage handler for the same reason Sculk caches
     * Lightbound: a light lookup on every melee swing on the server is wasted work, and a curse that
     * flickers within a single tick would be impossible to read.
     */
    private final Set<UUID> sunbound = new HashSet<>();
    /**
     * Players currently holding a Dawnbreaker, refreshed once a second by the passive task.
     *
     * <p>Exists so {@link #onCreatureSpawn} does not have to walk every online player on every mob
     * spawn. Natural spawning is one of the highest-frequency events on a server, so that handler
     * has to be cheap: it iterates this set (almost always empty or tiny) instead.
     */
    private final Set<UUID> dawnwardHolders = new HashSet<>();
    /** Counts passive passes, so lantern route markers can run slower than the pass itself. */
    private int passivePass;
    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Caster -> their live Judgement mark. One per caster. */
    private final Map<UUID, Judgement> judgements = new HashMap<>();
    /** Owner -> the light blocks they have placed, oldest first. */
    private final Map<UUID, Deque<Location>> lanterns = new HashMap<>();
    /** When each owner last placed a lantern, so the interval is per player. */
    private final Map<UUID, Long> lastLantern = new HashMap<>();

    private BukkitTask passiveTask;

    /** One live Judgement: who is marked, how much they have dealt, and the task counting it down. */
    private static final class Judgement {
        UUID target;
        double dealt;
        BukkitTask task;
    }

    public LuxHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        registerInvokers();
        startPassiveTask();
    }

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
    private void registerInvokers() {
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("sunlance",
                (borrower, scale) -> {
                    castSunlance(borrower, true);
                    return true;
                });
    }

    public static LuxHexListener getInstance() {
        return instance;
    }

    public static boolean isLuxHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasLuxHexKey, PersistentDataType.BOOLEAN);
    }

    /** Actives and most passives want the blade in hand. */
    /** @return whether this player has Lux's shareable passives, a borrowed pact included. */
    private static boolean passivesActive(Player player) {
        return PassiveShare.or(holdsHex(player), player, "lux");
    }

    private static boolean holdsHex(Player player) {
        return isLuxHexed(player.getInventory().getItemInMainHand());
    }

    /** The Unveiled curse follows the weapon, not the hand. */
    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isLuxHexed(item)) return true;
        }
        return isLuxHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("lux");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("lux")) return false;
        return cfg.flag("lux", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("lux", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("lux", ability, key, def);
    }

    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("lux", ability, key, def);
    }

    private void guarded(String feature, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!me.Beheld.hexedAlpha.core.AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Lux feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Lux VFX error (ignored): " + e.getMessage());
        }
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private void sendRegionDenied(Player player) {
        player.sendMessage(deny("the light will not reach here"));
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Dawnbreaker", HexColors.LUX,
                Component.text(text, NamedTextColor.GRAY));
    }

    /** @return whether the caster may act on this entity: never allies, spectators or creative. */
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

    // ==============================================================================================
    //  Radiance
    // ==============================================================================================

    private double radianceOf(UUID id) {
        return radiance.getOrDefault(id, 0.0);
    }

    private void setRadiance(UUID id, double value) {
        double max = num("radiance", "max", RADIANCE_MAX);
        double clamped = Math.max(0.0, Math.min(max, value));
        if (clamped <= 0.0) {
            radiance.remove(id);
        } else {
            radiance.put(id, clamped);
        }
    }

    /**
     * Fills in the light, drains in the dark, holds in between.
     *
     * <p>Sky light is only counted during the day: an open field reads 15 at midnight, and counting it
     * would mean Lux never drains outdoors, which removes the whole point of the resource.
     */
    private void tickRadiance(Player player) {
        UUID id = player.getUniqueId();
        Block feet = player.getLocation().getBlock();

        int sky = player.getWorld().isDayTime() ? feet.getLightFromSky() : 0;
        int effective = Math.max(sky, feet.getLightFromBlocks());

        double delta;
        if (effective >= integer("radiance", "light-threshold", RADIANCE_LIGHT_THRESHOLD)) {
            delta = num("radiance", "gain-per-second", RADIANCE_GAIN_PER_SECOND);
        } else if (effective < integer("radiance", "dark-threshold", RADIANCE_DARK_THRESHOLD)) {
            delta = -num("radiance", "drain-per-second", RADIANCE_DRAIN_PER_SECOND);
        } else {
            // Between the two thresholds it holds steady, deliberately: a dim corridor is neither a
            // refuelling station nor a penalty.
            delta = 0.0;
        }

        // Standing by your own lantern refuels you. Taken as whichever of the two rates is HIGHER
        // rather than summed, so a lantern placed in a lit room is not a second source of income;
        // and because it is a max rather than an addition, a lantern also cancels a drain instead of
        // merely slowing it. This makes the existing coincidence deliberate: a lantern is light level
        // 12, which is exactly the Radiance light threshold, so standing on one always refuelled you
        // and standing four blocks away never did.
        if (featureOn("lanternbearer") && nearOwnLantern(player)) {
            delta = Math.max(delta, num("lanternbearer", "recharge-per-second",
                    LANTERN_RECHARGE_PER_SECOND));
        }

        if (delta != 0.0) setRadiance(id, radianceOf(id) + delta);
    }

    /**
     * @return whether the player is within {@code recharge-radius} of one of <b>their own</b> lanterns
     *
     * <p>Only your own: another player's lanterns light your way but do not refuel you, so a lit
     * shared base is not a free Radiance tap for every Lux holder standing in it.
     */
    private boolean nearOwnLantern(Player player) {
        Deque<Location> mine = lanterns.get(player.getUniqueId());
        if (mine == null || mine.isEmpty()) return false;

        double radius = num("lanternbearer", "recharge-radius", LANTERN_RECHARGE_RADIUS);
        double radiusSq = radius * radius;
        Location at = player.getLocation();
        for (Location lantern : mine) {
            if (lantern.getWorld() == null || !lantern.getWorld().equals(at.getWorld())) continue;
            // +0.5 so the distance is measured from the middle of the light block, not its corner.
            if (lantern.clone().add(0.5, 0.5, 0.5).distanceSquared(at) <= radiusSq) return true;
        }
        return false;
    }

    /**
     * A faint mote on each live lantern, so allies can follow a lit route.
     *
     * <p>This is the visible half of the Lanternbearer rework. The light itself is invisible to a
     * player running fullbright, which is most of them, so without a marker a lantern trail is only
     * a server-side effect and reads as nothing at all. AMBIENT level, so it is confined to a slice
     * of the particle budget and is the first thing dropped when the server is busy.
     */
    private void tickLanternMotes() {
        if (!flag("lanternbearer", "route-motes", true)) return;
        for (Deque<Location> mine : lanterns.values()) {
            for (Location lantern : mine) {
                if (lantern.getWorld() == null) continue;
                safeVfx(() -> HexShapes.burst(lantern.clone().add(0.5, 0.6, 0.5),
                        HexPalette.LUX, 2, 0.08, 0.01, VfxLevel.AMBIENT));
            }
        }
    }

    /**
     * The Radiance meter, in yellow.
     *
     * <p>The same one-glyph {@code hexedalpha:cinder} bar Incendium's Heat and Sanguis's Blood use,
     * tinted, so it measures and sits identically on the action bar. Only the colour differs, and
     * that is read from config.
     */
    public Component buildRadianceBar(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("radiance")) return Component.empty();

        double max = num("radiance", "max", RADIANCE_MAX);
        double value = Math.max(0.0, Math.min(max, radianceOf(player.getUniqueId())));
        return MeterBar.build("lux", "radiance", value, max, RADIANCE_BAR_COLOR,
                MeterBar.DEFAULT_FONT);
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> looses Sunlance, <b>sneak + F</b> raises the Halo. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        // Cancelled for any holder either way, so the blade simply has no offhand swap rather than one
        // that works only sometimes.
        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("halo", player, () -> castHalo(player));
        } else {
            guarded("sunlance", player, () -> castSunlance(player));
        }
    }

    /** Double sneak passes Judgement. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("judgement", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);   // first tap; wait for the second
            return;
        }
        lastSneak.remove(id);
        guarded("judgement", player, () -> castJudgement(player));
    }

    // ==============================================================================================
    //  Sunlance
    // ==============================================================================================

    /**
     * A lance of daylight down the crosshair. The reveal is the point; the damage is incidental.
     *
     * <p>Costs Radiance, and the check happens <b>before</b> the cooldown starts: being refused for
     * want of light must not also cost the cooldown.
     */
    private void castSunlance(Player caster) {
        castSunlance(caster, false);
    }

    private void castSunlance(Player caster, boolean borrowed) {
        if (!featureOn("sunlance")) {
            caster.sendMessage(deny("Sunlance is disabled"));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (!borrowed && cooldowns != null && cooldowns.isActive(caster, "sunlance")) {
            AbilityFeedback.denyCooldown(caster, "Sunlance", "sunlance",
                    cooldowns.remainingSeconds(caster, "sunlance"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        // A borrowed Sunlance pays no Radiance: the borrower has no meter to pay from, so charging
        // it would mean the ability could never actually be copied. Mimic's own cooldown and its
        // power scale are the price instead.
        double cost = borrowed ? 0.0 : num("sunlance", "radiance-cost", SUNLANCE_RADIANCE_COST);
        double have = radianceOf(caster.getUniqueId());
        if (!borrowed && have < cost) {
            caster.sendMessage(deny(String.format("not enough Radiance — %.0f of %.0f", have, cost)));
            safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, 0.6f));
            return;   // no cooldown started
        }

        double range = num("sunlance", "range", SUNLANCE_RANGE);
        LivingEntity hit = LookUtil.rayEntity(caster, range,
                num("sunlance", "ray-size", SUNLANCE_RAY_SIZE), e -> isEnemy(caster, e));

        if (!borrowed) setRadiance(id(caster), have - cost);
        if (!borrowed && cooldowns != null) {
            cooldowns.start(caster, "sunlance",
                    HexConfig.get() == null ? SUNLANCE_COOLDOWN_MS
                            : HexConfig.get().cooldownMs("lux", "sunlance", SUNLANCE_COOLDOWN_MS));
        }

        Location eye = caster.getEyeLocation();
        Location end = hit != null ? hit.getEyeLocation() : eye.clone().add(eye.getDirection().multiply(range));

        if (hit != null) {
            // Normal damage, so armour applies: this is a reveal, not an execute.
            hit.setNoDamageTicks(0);
            hit.damage(num("sunlance", "damage", SUNLANCE_DAMAGE), caster);

            if (hit instanceof Player target) {
                int revealTicks = integer("sunlance", "reveal-ticks", SUNLANCE_REVEAL_TICKS);
                // Strips EVERY source at once: the vanilla effect here, and the packet-based ones
                // because they consult Visibility.isSuspended on their next pass.
                Visibility.suspend(target, revealTicks);
                target.addPotionEffect(new PotionEffect(
                        PotionEffectType.GLOWING, revealTicks, 0, false, false, true));
                target.sendMessage(deny("the dawn has found you"));
            }
            safeVfx(() -> Impact.at(hit, caster, Impact.Size.MEDIUM, HexPalette.LUX));
        }

        final Location beamEnd = end;
        final LivingEntity revealed = hit;
        safeVfx(() -> {
            // The lance proper: a solid, full-bright shroomlight beam that tapers out, with a
            // travelling TRAIL core through it. The old single dust line was 28 static dots and read
            // as a dotted guide rather than as a beam being fired.
            VfxModels.stretchedBeam(eye, beamEnd, HexPalette.LUX.edgeBlock(), 0.16, 8,
                    "lux", caster.getUniqueId(), VfxLevel.MAJOR);
            HexShapes.beam(eye, beamEnd, HexPalette.LUX, VfxLevel.MAJOR);

            // Impact: a ground wash and a flash frame at the far end.
            HexShapes.shockwave(beamEnd, 2.4, 10, HexPalette.LUX, VfxLevel.MAJOR,
                    caster.getUniqueId());
            HexShapes.flash(beamEnd, HexPalette.LUX, 1, VfxLevel.MAJOR);

            // A revealed player gets light peeling down over them, which is the readable cue that
            // this is the counter-stealth ability and not merely a damage beam.
            if (revealed != null) {
                Location crown = revealed.getLocation().add(0, revealed.getHeight() + 0.4, 0);
                VfxAnimator.play(12, caster.getUniqueId(), VfxLevel.MAJOR, (tick, progress) -> {
                    double drop = (revealed.getHeight() + 0.4) * progress;
                    HexShapes.ring(crown.clone().subtract(0, drop, 0), 0.55, 0,
                            HexPalette.LUX, 1.5f, VfxLevel.MAJOR);
                });
            }

            AbilitySounds.note(caster, Sound.BLOCK_BEACON_ACTIVATE, 0.9f, 1.8f);
            AbilitySounds.note(beamEnd, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.35f, 1.6f);
        });

        caster.sendMessage(Glyphs.statusLine("Sunlance", HexColors.LUX,
                Component.text(hit == null ? "the light found nothing" : "revealed", NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Halo
    // ==============================================================================================

    /** Shelter for allies, exposure for everyone else. */
    private void castHalo(Player caster) {
        if (!featureOn("halo")) {
            caster.sendMessage(deny("Halo is disabled"));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns != null && cooldowns.isActive(caster, "halo")) {
            AbilityFeedback.denyCooldown(caster, "Halo", "halo",
                    cooldowns.remainingSeconds(caster, "halo"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        double radius = num("halo", "radius", HALO_RADIUS);
        int absorbTicks = (int) (num("halo", "absorption-seconds", HALO_ABSORPTION_SECONDS) * 20);
        int absorbAmp = integer("halo", "absorption-amplifier", HALO_ABSORPTION_AMPLIFIER);
        int glowTicks = (int) (num("halo", "glow-seconds", HALO_GLOW_SECONDS) * 20);

        int shielded = 0;
        int exposed = 0;

        // The caster always counts as an ally of themselves.
        caster.addPotionEffect(new PotionEffect(
                PotionEffectType.ABSORPTION, absorbTicks, absorbAmp, false, false, true));
        shielded++;

        for (Entity entity : caster.getWorld().getNearbyEntities(caster.getLocation(), radius, radius, radius)) {
            if (!(entity instanceof Player other) || other.equals(caster)) continue;
            if (other.getLocation().distance(caster.getLocation()) > radius) continue;
            if (other.getGameMode() == GameMode.CREATIVE || other.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }

            if (isEnemy(caster, other)) {
                other.addPotionEffect(new PotionEffect(
                        PotionEffectType.GLOWING, glowTicks, 0, false, false, true));
                exposed++;
            } else {
                other.addPotionEffect(new PotionEffect(
                        PotionEffectType.ABSORPTION, absorbTicks, absorbAmp, false, false, true));
                safeVfx(() -> HexShapes.ring(other.getLocation().add(0, 2.2, 0), 0.45, 12,
                        HexPalette.LUX, 0.9f));
                shielded++;
            }
        }

        if (cooldowns != null) {
            cooldowns.start(caster, "halo",
                    HexConfig.get() == null ? HALO_COOLDOWN_MS
                            : HexConfig.get().cooldownMs("lux", "halo", HALO_COOLDOWN_MS));
        }

        Location at = caster.getLocation();
        safeVfx(() -> {
            HexShapes.expandingRings(at, radius, 3, 3, HexPalette.LUX);
            HexShapes.ring(at.clone().add(0, 2.4, 0), 0.5, 14, HexPalette.LUX, 1.0f);
            AbilitySounds.note(at, Sound.BLOCK_BEACON_POWER_SELECT, 0.9f, 1.4f);
            AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.6f);
        });

        caster.sendMessage(Glyphs.statusLine("Halo", HexColors.LUX,
                Component.text(shielded + " shielded, " + exposed + " exposed", NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Judgement
    // ==============================================================================================

    /**
     * Marks a player, counts everything they deal, and hands a share of it back.
     *
     * <p>Deliberately self-inflicted: a marked player who stops swinging takes nothing. The mark pays
     * out only when it ends, so killing them first cancels it entirely.
     */
    private void castJudgement(Player caster) {
        if (!featureOn("judgement")) {
            caster.sendMessage(deny("Judgement is disabled"));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns != null && cooldowns.isActive(caster, "judgement")) {
            AbilityFeedback.denyCooldown(caster, "Judgement", "judgement",
                    cooldowns.remainingSeconds(caster, "judgement"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        LivingEntity aimed = LookUtil.rayEntity(caster, num("judgement", "target-range", JUDGEMENT_RANGE),
                0.8, e -> e instanceof Player && isEnemy(caster, e));
        if (!(aimed instanceof Player target)) {
            caster.sendMessage(deny("no one stands in judgement"));
            return;
        }

        clearJudgement(caster.getUniqueId());   // one mark per caster

        Judgement mark = new Judgement();
        mark.target = target.getUniqueId();
        judgements.put(caster.getUniqueId(), mark);

        int seconds = integer("judgement", "duration-seconds", JUDGEMENT_SECONDS);
        UUID casterId = caster.getUniqueId();

        final int[] ticks = {0};
        mark.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                Player marked = Bukkit.getPlayer(mark.target);
                if (marked == null || !marked.isOnline() || marked.isDead()) {
                    // Died or left before the reckoning: nothing is owed. That is the ability's risk.
                    clearJudgement(casterId);
                    return;
                }
                if (ticks[0]++ >= seconds * 4) {
                    resolveJudgement(casterId, mark);
                    return;
                }
                safeVfx(() -> {
                    if (!VfxBudget.tryGlobal()) return;
                    double a = ticks[0] * 0.5;
                    Location orbit = marked.getLocation().add(
                            Math.cos(a) * 0.7, 2.3, Math.sin(a) * 0.7);
                    orbit.getWorld().spawnParticle(Particle.DUST, orbit, 2, 0.05, 0.05, 0.05, 0.0,
                            HexPalette.LUX.dust(0.9f));
                });
            } catch (Exception e) {
                clearJudgement(casterId);
                plugin.getLogger().log(Level.WARNING, "Lux feature 'judgement' failed", e);
            }
        }, 5L, 5L);

        caster.sendMessage(Glyphs.statusLine("Judgement", HexColors.LUX,
                Component.text(target.getName() + " is weighed", NamedTextColor.GRAY)));
        target.sendMessage(deny("you are weighed"));
        safeVfx(() -> {
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 0.7f);
            HexShapes.ring(target.getLocation().add(0, 2.3, 0), 0.7, 16, HexPalette.LUX, 1.0f);
        });

        if (cooldowns != null) {
            cooldowns.start(caster, "judgement",
                    HexConfig.get() == null ? JUDGEMENT_COOLDOWN_MS
                            : HexConfig.get().cooldownMs("lux", "judgement", JUDGEMENT_COOLDOWN_MS));
        }
    }

    /** Pays the mark out. True damage, so armour cannot blunt what they themselves dealt. */
    private void resolveJudgement(UUID casterId, Judgement mark) {
        judgements.remove(casterId);
        if (mark.task != null) mark.task.cancel();

        Player caster = Bukkit.getPlayer(casterId);
        Player target = Bukkit.getPlayer(mark.target);
        if (caster == null || target == null || target.isDead()) return;

        double owed = Math.min(
                mark.dealt * num("judgement", "return-fraction", JUDGEMENT_RETURN_FRACTION),
                num("judgement", "max-return", JUDGEMENT_MAX_RETURN));
        if (owed <= 0) {
            caster.sendMessage(Glyphs.statusLine("Judgement", HexColors.LUX,
                    Component.text("nothing was owed", NamedTextColor.GRAY)));
            return;
        }

        Combat.trueDamage(target, owed, caster);
        caster.sendMessage(Glyphs.statusLine("Judgement", HexColors.LUX,
                Component.text(String.format("%.1f hearts returned", owed / 2.0), NamedTextColor.GRAY)));

        safeVfx(() -> {
            Location at = target.getLocation().add(0, 1, 0);
            HexShapes.collapsingRings(at, 2.0, 3, 3, HexPalette.LUX);
            AbilitySounds.note(at, Sound.BLOCK_BELL_USE, 1.0f, 1.4f);
            AbilitySounds.note(at, Sound.ITEM_TRIDENT_THUNDER, 0.4f, 1.8f);
        });
    }

    private void clearJudgement(UUID casterId) {
        Judgement mark = judgements.remove(casterId);
        if (mark != null && mark.task != null) mark.task.cancel();
    }

    /** Counts what a marked player deals. MONITOR: we only observe, never alter. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMarkedDealsDamage(EntityDamageByEntityEvent event) {
        if (judgements.isEmpty()) return;

        Player dealer = resolveAttacker(event);
        if (dealer == null) return;

        for (Judgement mark : judgements.values()) {
            if (mark.target.equals(dealer.getUniqueId())) {
                mark.dealt += event.getFinalDamage();
            }
        }
    }

    /** @return the player behind a hit, following a projectile back to its shooter. */
    private static Player resolveAttacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player direct) return direct;
        if (damager instanceof Projectile shot && shot.getShooter() instanceof Player owner) return owner;
        return null;
    }

    // ==============================================================================================
    //  Passives
    // ==============================================================================================

    /** Melee on the undead sets them alight; the hex is holy before it is anything else. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMeleeUndead(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (!passivesActive(player) || !hexOn() || !featureOn("passives")) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        guarded("undead-fire", player, () -> {
            if (!Tag.ENTITY_TYPES_UNDEAD.isTagged(victim.getType())) return;
            victim.setFireTicks(integer("passives", "undead-fire-ticks", UNDEAD_FIRE_TICKS));
            safeVfx(() -> victim.getWorld().spawnParticle(Particle.FLAME,
                    victim.getLocation().add(0, 1, 0), 10, 0.3, 0.4, 0.3, 0.02));
        });
    }

    /**
     * Shows the holder where a shot came from.
     *
     * <p>Drawn with {@link PrivateVfx} so only the holder sees it: a public line would tell the shooter
     * they had been spotted, which is the opposite of the point.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShot(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!passivesActive(player) || !hexOn() || !featureOn("passives")) return;
        if (!(event.getDamager() instanceof Projectile shot)) return;
        if (!(shot.getShooter() instanceof LivingEntity shooter)) return;

        guarded("shot-trace", player, () -> {
            int seconds = integer("passives", "trace-seconds", TRACE_SECONDS);
            final int[] left = {seconds * 4};
            Bukkit.getScheduler().runTaskTimer(plugin, task -> {
                if (left[0]-- <= 0 || !player.isOnline() || !shooter.isValid()) {
                    task.cancel();
                    return;
                }
                safeVfx(() -> {
                    Location from = player.getEyeLocation();
                    org.bukkit.util.Vector toShooter =
                            shooter.getEyeLocation().toVector().subtract(from.toVector());
                    double length = toShooter.length();
                    if (length < 0.1) return;
                    PrivateVfx.line(player, from, toShooter.normalize(), length, 14,
                            HexPalette.LUX, 0.7f);
                });
            }, 1L, 5L);
        });
    }

    // ==============================================================================================
    //  Lanternbearer
    // ==============================================================================================

    /**
     * Drops light into the dark as the holder sneaks through it.
     *
     * <p>Real {@code LIGHT} blocks, which makes this the one feature here that writes to the world, so
     * every placement is tracked and reverted: on expiry, on quit, on death, and on disable. A leaked
     * light block is invisible and permanent, which is the worst combination.
     */
    private void tickLanternbearer(Player player) {
        if (!featureOn("lanternbearer")) return;
        if (!player.isSneaking()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long interval = integer("lanternbearer", "interval-ticks", LANTERN_INTERVAL_TICKS) * 50L;
        if (now - lastLantern.getOrDefault(id, 0L) < interval) return;

        Block feet = player.getLocation().getBlock();
        if (feet.getLightFromSky() != 0) return;
        if (feet.getLightFromBlocks() >= 7) return;
        if (feet.getType() != Material.AIR && feet.getType() != Material.CAVE_AIR) return;
        if (!regionAllows(feet.getLocation())) return;

        RegionGuard guard = RegionGuard.get();
        if (guard != null && !guard.canModifyTerrain(player, feet.getLocation())) return;

        lastLantern.put(id, now);
        Deque<Location> mine = lanterns.computeIfAbsent(id, k -> new ArrayDeque<>());

        int max = integer("lanternbearer", "max-active", LANTERN_MAX_ACTIVE);
        while (mine.size() >= max) {
            removeLantern(mine.pollFirst());
        }

        try {
            Light light = (Light) Material.LIGHT.createBlockData();
            light.setLevel(integer("lanternbearer", "light-level", LANTERN_LIGHT_LEVEL));
            // applyPhysics = false: a light block should not trigger updates on its neighbours.
            feet.setBlockData(light, false);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Lux feature 'lanternbearer' failed for "
                    + player.getName(), e);
            return;
        }

        Location placed = feet.getLocation();
        mine.addLast(placed);

        safeVfx(() -> {
            // Through the shared layer rather than a raw spawnParticle, so the placement sparkle
            // gets the budget, the force flag and the receiver culling like everything else.
            HexShapes.burst(placed.clone().add(0.5, 0.5, 0.5), HexPalette.LUX, 5, 0.12, 0.02,
                    VfxLevel.CAST);
            AbilitySounds.note(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.25f, 1.9f);
        });

        int lifetime = integer("lanternbearer", "lifetime-seconds", LANTERN_LIFETIME_SECONDS);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Deque<Location> still = lanterns.get(id);
            if (still != null) still.remove(placed);
            removeLantern(placed);
        }, lifetime * 20L);
    }

    /** Reverts one light block, and only if it is still ours. */
    private void removeLantern(Location loc) {
        if (loc == null) return;
        try {
            Block block = loc.getBlock();
            // Someone may have broken or replaced it; only clear a block that is still a light.
            if (block.getType() == Material.LIGHT) block.setType(Material.AIR, false);
        } catch (Exception e) {
            plugin.getLogger().warning("Lux: could not revert a light block at " + loc
                    + " (" + e.getMessage() + ")");
        }
    }

    private void clearLanterns(UUID id) {
        Deque<Location> mine = lanterns.remove(id);
        if (mine == null) return;
        for (Location loc : mine) removeLantern(loc);
    }

    // ==============================================================================================
    //  Unveiled  (the curse)
    // ==============================================================================================

    /**
     * While Lux is <b>carried</b>, the wielder can never be invisible.
     *
     * <p>Driven from the passive task rather than an event, so a player who logs in already carrying
     * the blade is forbidden on the next pass without anything having to fire.
     *
     * <p><b>The night glow is gone.</b> It used to apply {@code GLOWING} for the whole night, which
     * meant every player in render distance saw the carrier outlined through terrain for half of
     * every day, purely for owning the weapon. No other curse in the plugin reveals position: they
     * are situational stat costs you can play around (Sculk's Lightbound, Altum's Parched,
     * Incendium's Doused, Aranea's Hollow Bones). A permanent position reveal is a different and much
     * larger category of cost, so it was replaced by {@link #tickSunbound}, which is a stat cost in
     * the same shape as the others.
     */
    private void tickUnveiled(Player player, boolean carried) {
        UUID id = player.getUniqueId();

        if (!carried || !featureOn("unveiled")) {
            Visibility.allow(id);
            return;
        }

        Visibility.forbid(id);
        if (player.hasPotionEffect(PotionEffectType.INVISIBILITY)) {
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
        }
    }

    /**
     * Strips the two effects older versions of Lux applied, so an upgrade does not leave them stuck.
     *
     * <p>Both were applied with {@code ambient = true, particles = false, icon = false}, and nothing
     * else in the plugin applies either effect that way: Sunlance and Halo both use
     * {@code ambient = false, icon = true}. Matching on that signature is what lets this remove
     * Lux's own leftovers without touching a potion, a beacon or another plugin's effect, which a
     * blind {@code removePotionEffect} would have done.
     *
     * <p>Runs from the passive pass rather than on join, so it also catches a player who was already
     * online when the server reloaded onto the new version.
     */
    private void stripLegacyEffects(Player player) {
        try {
            clearIfOurs(player, PotionEffectType.GLOWING);
            clearIfOurs(player, PotionEffectType.NIGHT_VISION);
        } catch (Exception ignored) {
            // Housekeeping only; never worth interrupting the pass for.
        }
    }

    private void clearIfOurs(Player player, PotionEffectType type) {
        PotionEffect effect = player.getPotionEffect(type);
        if (effect == null) return;
        if (effect.isAmbient() && !effect.hasParticles() && !effect.hasIcon()) {
            player.removePotionEffect(type);
        }
    }

    // ==============================================================================================
    //  Sunbound - the curse: the blade is dulled wherever the light cannot reach
    // ==============================================================================================

    private int sunboundInt(String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("lux", "sunbound", key, def);
    }

    /**
     * Refreshes one player's Sunbound state and plays the transition cue.
     *
     * <p>Only the <b>transition</b> makes a sound, matching Lightbound: a per-tick cue for simply
     * standing in a dark cave would be a drone, and what the player needs to hear is the change.
     */
    private void tickSunbound(Player player, boolean held) {
        UUID id = player.getUniqueId();
        boolean now;
        try {
            now = held && featureOn("sunbound") && standingInDarkness(player);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Lux 'sunbound' light check failed for " + player.getName(), e);
            return;   // leave the previous state alone rather than guessing at it
        }

        boolean was = sunbound.contains(id);
        if (now == was) return;
        if (now) {
            sunbound.add(id);
        } else {
            sunbound.remove(id);
        }

        if (!flag("sunbound", "sound", true)) return;
        try {
            // One tone both ways, pitched apart so the two edges are told apart by ear alone.
            AbilitySounds.note(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.35f, now ? 0.6f : 1.7f);
        } catch (Exception ignored) {
            // A sound fault must never cost the state change above.
        }
    }

    /**
     * Whether the block the player stands in is dark enough to dull the blade.
     *
     * <p>The exact inverse of Sculk's {@code standingInLight}, so the two curses are a matched pair
     * and a player who understands one understands the other. Both tests are on <b>server-side</b>
     * light, which is the point: a client running fullbright sees a bright cave but is still standing
     * in darkness as far as the server is concerned, so the curse cannot be bypassed by a setting.
     *
     * <ul>
     *   <li><b>Block light</b> below the threshold counts as darkness everywhere, at any hour, in any
     *       dimension. Lighting the room is the deliberate counter and should work.</li>
     *   <li><b>Sky light</b> only rescues you during the overworld day. Sky light is stored as the
     *       light the sky <i>would</i> cast at noon, so an open field still reads 15 at midnight;
     *       without the daytime gate, standing outdoors at night would wrongly count as lit. The
     *       Nether and the End have no day cycle, so they never rescue you.</li>
     * </ul>
     */
    private boolean standingInDarkness(Player player) {
        Block feet = player.getLocation().getBlock();

        if (feet.getLightFromBlocks() >= sunboundInt("dark-block-light", SUNBOUND_DARK_BLOCK_LIGHT)) {
            return false;
        }

        World world = player.getWorld();
        if (world.getEnvironment() == World.Environment.NORMAL && world.isDayTime()
                && feet.getLightFromSky() >= sunboundInt("dark-sky-light", SUNBOUND_DARK_SKY_LIGHT)) {
            return false;
        }
        return true;
    }

    /** @return whether the curse is currently gripping this player. */
    public boolean isSunbound(Player player) {
        return player != null && sunbound.contains(player.getUniqueId());
    }

    /**
     * The action-bar marker, composed by {@code HexCooldownDisplay} onto the slot line.
     *
     * <p>Returns {@link Component#empty()} for everyone the curse is not holding, which is how the
     * caller decides whether to reserve the space. <b>Never</b> carries a font of its own: font is an
     * inherited style in Adventure, and the display pins the whole line to the default font after
     * appending this.
     *
     * <p>The symbol is config-driven for the same reason Lightbound's and Doused's are: a codepoint
     * that renders as a box under the server's pack looks exactly like a bug, and the owner needs to
     * be able to change it without a rebuild.
     */
    public Component buildSunboundIndicator(Player player) {
        if (player == null || !isSunbound(player)) return Component.empty();
        // Re-checked rather than trusted: the cache is up to a second stale, and a player who has
        // just sheathed the blade should not still be carrying the marker.
        if (!holdsHex(player)) return Component.empty();

        HexConfig cfg = HexConfig.get();
        String symbol = cfg == null ? SUNBOUND_SYMBOL
                : cfg.string("lux", "sunbound", "symbol", SUNBOUND_SYMBOL);
        return Component.text(symbol + " ", HexColors.LUX)
                .append(Glyphs.name("Sunbound", HexColors.LUX));
    }

    /**
     * Applies the Sunbound penalty to the wielder's melee hits.
     *
     * <p>Mirrors Sculk's Lightbound handler exactly, including its reasoning: {@code HIGH} and
     * {@code ignoreCancelled} so protection plugins have already had their say but {@code MONITOR}
     * readers still see the final number, and plain {@code setDamage} rather than
     * {@code DamageModifier}, which is deprecated in this API and throws on write.
     *
     * <p>The cause allowlist is what keeps this off everything that is not a sword swing, so
     * Sunlance, Judgement's returned damage and any projectile are all unaffected.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSunboundDamage(EntityDamageByEntityEvent event) {
        try {
            org.bukkit.event.entity.EntityDamageEvent.DamageCause cause = event.getCause();
            if (cause != org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && cause != org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                return;
            }
            if (!(event.getDamager() instanceof Player player)) return;
            if (!sunbound.contains(player.getUniqueId())) return;
            if (!hexOn() || !featureOn("sunbound")) return;
            if (!holdsHex(player)) return;

            double penalty = num("sunbound", "damage-penalty", SUNBOUND_PENALTY);
            if (penalty <= 0) return;

            event.setDamage(Math.max(0.0, event.getDamage() - penalty));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Lux 'sunbound' failed", e);
        }
    }

    // ==============================================================================================
    //  Dawnward - hostile mobs cannot rise near the light
    // ==============================================================================================

    /**
     * Suppresses natural hostile spawns near a Dawnbreaker holder.
     *
     * <p>This replaced a permanent Night Vision passive. Night Vision was dead weight, because most
     * players run fullbright and a client setting already gives them everything the effect did. What
     * light actually controls that a client cannot touch is <b>mob spawning</b>, so the passive now
     * does that directly.
     *
     * <p>Only {@code NATURAL} and {@code REINFORCEMENTS} are blocked by default, and the list is
     * configurable. Spawners, spawn eggs, {@code /summon}, raids and trial spawners are all things a
     * player deliberately caused, and silently breaking them would read as a plugin bug rather than
     * as a perk.
     *
     * <p>Hot path: natural spawning is one of the busiest events on a server, so this returns on a
     * set lookup before doing any distance maths, and never walks the online player list.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCreatureSpawn(org.bukkit.event.entity.CreatureSpawnEvent event) {
        try {
            if (dawnwardHolders.isEmpty()) return;
            if (!(event.getEntity() instanceof org.bukkit.entity.Monster)) return;
            if (!hexOn() || !featureOn("dawnward")) return;
            if (!dawnwardReasons().contains(event.getSpawnReason().name())) return;

            Location at = event.getLocation();
            if (at.getWorld() == null) return;
            double radius = num("dawnward", "radius", DAWNWARD_RADIUS);
            double radiusSq = radius * radius;

            for (UUID id : dawnwardHolders) {
                Player holder = Bukkit.getPlayer(id);
                if (holder == null || !holder.isOnline()) continue;
                if (!at.getWorld().equals(holder.getWorld())) continue;
                if (holder.getLocation().distanceSquared(at) <= radiusSq) {
                    event.setCancelled(true);
                    return;
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Lux 'dawnward' failed", e);
        }
    }

    /** @return the spawn reasons Dawnward suppresses, read live so /hexreload applies. */
    private List<String> dawnwardReasons() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return DAWNWARD_REASONS;
        List<String> configured = cfg.stringList("lux", "dawnward", "spawn-reasons", DAWNWARD_REASONS);
        return configured == null || configured.isEmpty() ? DAWNWARD_REASONS : configured;
    }

    /** The event half of Unveiled: refuse the effect at the moment anything tries to apply it. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInvisibility(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getNewEffect() == null) return;
        if (event.getNewEffect().getType() != PotionEffectType.INVISIBILITY) return;
        if (!hexOn() || !featureOn("unveiled")) return;
        if (!carriesHex(player)) return;

        event.setCancelled(true);
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Visibility.sweep();
            passivePass++;
            dawnwardHolders.clear();

            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    boolean held = holdsHex(player);
                    boolean carried = carriesHex(player);

                    // Unveiled follows the WEAPON; everything else wants it in hand. It is the
                    // CURSE, so it is never widened for a borrower.
                    tickUnveiled(player, carried);

                    // Dawnward is a passive and is hoisted above the holder gate below, which also
                    // guards Sunbound (the curse), Radiance (a resource) and Lanternbearer (a
                    // utility). None of those three is shareable, and Radiance is the reason the
                    // rest of this pass must keep asking the strict question: a borrower has no
                    // meter to fill.
                    if (hexOn() && featureOn("dawnward")
                            && PassiveShare.or(held, player, "lux")) {
                        dawnwardHolders.add(player.getUniqueId());
                    }

                    // Clear anything the old Night Vision / night-glow version left applied. Cheap,
                    // and it has to run for players who are NOT holding the blade too, since that is
                    // exactly who would otherwise be stuck with a leftover effect.
                    stripLegacyEffects(player);

                    if (!held || !hexOn()) {
                        // Not holding it: the curse cannot grip, so drop any stale state rather than
                        // leaving the marker and the damage penalty on a sheathed blade.
                        sunbound.remove(player.getUniqueId());
                        continue;
                    }

                    tickSunbound(player, true);
                    if (featureOn("radiance")) tickRadiance(player);
                    tickLanternbearer(player);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Lux passive pass failed for " + player.getName(), e);
                }
            }

            // Route markers run slower than the pass, and iterate lanterns rather than players, so
            // a trail stays marked whether or not its owner is still holding the blade.
            if (passivePass % LANTERN_MOTE_EVERY_PASSES == 0) {
                try {
                    tickLanternMotes();
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Lux lantern route markers failed", e);
                }
            }
        }, 20L, 20L);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        clearPlayer(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // Lights do not follow you between worlds, and a mark across worlds can never resolve.
        UUID id = event.getPlayer().getUniqueId();
        clearLanterns(id);
        clearJudgement(id);
    }

    /** Everything keyed to one player. */
    public void clearPlayer(UUID id) {
        radiance.remove(id);
        sunbound.remove(id);
        dawnwardHolders.remove(id);
        lastSneak.remove(id);
        lastLantern.remove(id);
        clearJudgement(id);
        clearLanterns(id);
        Visibility.clear(id);
    }

    /** Called from {@code LuxHex.onDisable()}. */
    public void shutdown() {
        try {
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }
            for (UUID casterId : new ArrayList<>(judgements.keySet())) {
                clearJudgement(casterId);
            }
            // Light blocks are real world state: they must all go, for every owner.
            for (UUID owner : new ArrayList<>(lanterns.keySet())) {
                clearLanterns(owner);
            }
            radiance.clear();
            sunbound.clear();
            dawnwardHolders.clear();
            lastSneak.clear();
            lastLantern.clear();
            Visibility.clearAll();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Lux shutdown failed", e);
        }
    }

    private static UUID id(Player player) {
        return player.getUniqueId();
    }
}
