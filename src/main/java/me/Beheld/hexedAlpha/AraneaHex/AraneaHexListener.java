package me.Beheld.hexedAlpha.AraneaHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;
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
import java.util.logging.Level;

/**
 * The Aranea Hex ("Silkstring"): a bow whose abilities are paid for in landed arrows.
 *
 * <p>Three Aranea arrows must connect before the next shot is <b>armed</b>. Firing an armed shot
 * spends the charge immediately, and the armed arrow runs its mode's ability wherever it lands. A
 * shot that never lands is simply gone — that is the risk the charge buys.
 *
 * <p>The armed mode travels <b>on the arrow</b>, not on the player. A player can fire an armed shot,
 * cycle modes while it is still in the air, and the arrow must still do what it was armed for; storing
 * the mode player-side would make it retroactively change mid-flight.
 */
public class AraneaHexListener implements Listener {

    /**
     * The thread the bow is currently spun to.
     *
     * <p>One entry today. The cycling, the display and the {@link #fireAbility} dispatch are all built
     * around the enum rather than around a boolean, so a second mode is one constant plus one method.
     */
    public enum Mode {
        GRAPPLER("Grappler", "grappler"),
        SNARE("Snare", "snare"),
        SILK_STEP("Silk Step", "silk_step"),
        INFESTATION("Infestation", "infestation");

        private final String displayName;
        private final String configKey;

        Mode(String displayName, String configKey) {
            this.displayName = displayName;
            this.configKey = configKey;
        }

        /**
         * The player-facing name.
         *
         * <p>Separate from {@link #name()} because the action bar renders through
         * {@code Glyphs.smallCaps}, and {@code SILK_STEP} would come out as {@code sɪʟᴋ_sᴛᴇᴘ} —
         * underscore and all.
         */
        public String displayName() {
            return displayName;
        }

        /** This mode's config section under {@code hexes.aranea.abilities}. */
        public String configKey() {
            return configKey;
        }
    }

    /** Marks a forged Silkstring. */
    public static final NamespacedKey hasAraneaHexKey =
            new NamespacedKey("hexed", "hasaraneahex");

    /** Marks an arrow as ours, so a vanilla arrow from another source never feeds the charge. */
    private static final NamespacedKey ARANEA_ARROW = new NamespacedKey("hexed", "aranea_arrow");
    /** Present only on an ARMED arrow, and holds the mode it was armed for. */
    private static final NamespacedKey ARANEA_MODE = new NamespacedKey("hexed", "aranea_mode");

    /** Player-side persistence. Entity PDC on a Player is written to playerdata, so it survives a relog. */
    private static final NamespacedKey PDC_CHARGE = new NamespacedKey("hexed", "aranea_charge");
    private static final NamespacedKey PDC_MODE = new NamespacedKey("hexed", "aranea_selected_mode");

    // --- Defaults. Every one of these is overridable in config and re-read at play time. ---
    public static final int REQUIRED_HITS = 3;
    /**
     * Bow force an armed shot needs to fire its ability. <b>Off by default.</b>
     *
     * <p>The gate is kept rather than deleted: the code path, the message and the config key all still
     * work, so raising this above zero re-enables the requirement without a rebuild. At zero the check
     * cannot fire, since {@code getForce()} is never negative.
     */
    private static final double MIN_DRAW = 0.0;
    private static final int ARROW_LIFETIME_TICKS = 200;

    private static final double MIN_DISTANCE = 3.0;
    private static final double MAX_DISTANCE = 60.0;

    /**
     * <b>Player</b> gravity per tick squared.
     *
     * <p>Not {@code 0.115}. That figure appears in most Bukkit "calculateVelocity" snippets and is the
     * <i>thrown potion</i> constant; using it for a player overshoots the arc badly at long range.
     */
    private static final double PLAYER_GRAVITY = 0.08;

    /**
     * Arc tuning, as a multiplier on distance. <b>Not block heights.</b>
     *
     * <p>These feed the vacuum-model parabola in {@link #ballisticLaunch}, and Minecraft's drag then
     * takes a large bite out of the result: the true peak lands near 40% of the computed gain. They
     * were called {@code arc-ratio} / {@code min-arc} / {@code max-arc} until the naming proved to be a
     * trap — an owner who set {@code max-arc: 12} reasonably expected a 12-block arc and got 6.
     */
    private static final double ARC_STRENGTH = 0.25;
    private static final double MIN_ARC_STRENGTH = 2.0;
    private static final double MAX_ARC_STRENGTH = 12.0;
    /** Per-tick acceleration toward the anchor. Must exceed what drag removes, or the pull stalls. */
    private static final double ACCEL = 0.28;
    private static final double MAX_SPEED = 1.9;
    /**
     * A <b>ceiling</b>, not a duration — every pull ends on arrival, so this only bounds the worst
     * case. 50 completed a 60-block grapple at tick 48; 60 leaves room for what a physics model does
     * not capture: clipping a block corner, turning mid-flight, or a spike of latency.
     */
    private static final int PULL_TICKS = 60;
    private static final double ARRIVE_DISTANCE = 2.0;
    private static final int NOFALL_TICKS = 400;

    /**
     * Vertical velocity added each tick to hold the arc up against gravity.
     *
     * <p>Without it a long pull sags: {@link #MAX_SPEED} caps <i>total</i> velocity, so as horizontal
     * speed builds the cap squeezes the vertical component out and gravity wins. Measured over flat
     * ground, a 60-block grapple touched down at 63% of the way and a 40-block one at 89% — the ground
     * itself was the obstruction, long before any terrain.
     */
    private static final double GRAVITY_HOLD = 0.08;
    /**
     * Distance at which the hold reaches full strength; below it the hold scales down linearly.
     *
     * <p>Applying the full hold at every range is what breaks short grapples: at full strength a
     * 5-block shot sailed past the anchor and landed at 155% of the distance. Scaling it keeps short
     * hops tight (peak 1.4 blocks at 5) while long shots get the lift they need.
     */
    private static final double GRAVITY_HOLD_RANGE = 40.0;
    /** Consecutive no-progress ticks before the thread lets go rather than grinding. */
    private static final int STALL_TICKS = 6;
    /** Progress smaller than this in one tick counts as no progress at all. */
    private static final double STALL_EPSILON = 0.05;
    /** Points per silk-line segment. Low because the line is redrawn for the whole flight. */
    private static final int LINE_POINTS = 10;

    // --- Snare ---
    private static final int SNARE_TICKS = 80;
    /** See the comment at the application site: high-amplifier Jump Boost is the "cannot jump" idiom. */
    private static final int SNARE_JUMP_AMPLIFIER = 128;
    /** Ticks between position snaps while rooted. Matches {@code IceHexListener}'s freeze anchor. */
    private static final int SNARE_ANCHOR_INTERVAL = 5;
    private static final int SNARE_WEB_COUNT = 6;
    private static final float SNARE_WEB_SCALE = 0.4f;

    // --- Silk Step ---
    private static final int MARK_DURATION_TICKS = 160;
    private static final double MAX_BLINK_DISTANCE = 40.0;
    private static final float MARK_SCALE = 0.6f;
    /** Blocks to search upward for a two-block gap before refusing a blink. */
    private static final int BLINK_CLEARANCE_SEARCH = 3;

    // --- Infestation ---
    private static final int SPIDER_COUNT = 3;
    /** Health Boost I: 12 base + 4 = 16 HP. */
    private static final int SPIDER_HEALTH_AMPLIFIER = 0;
    private static final int SPIDER_LIFETIME_SECONDS = 30;
    private static final int SPIDER_MAX_ACTIVE = 8;
    private static final double SPIDER_SEEK_RANGE = 16.0;
    private static final int SPIDER_FALL_GRACE_TICKS = 100;
    /** Marks a summoned spider and records whose it is. */
    private static final NamespacedKey SPIDER_OWNER = new NamespacedKey("hexed", "aranea_spider_owner");

    private static AraneaHexListener instance;

    private final JavaPlugin plugin;

    /** Charge per player, 0..required. Authoritative while online; written through to PDC on change. */
    private final Map<UUID, Integer> charge = new HashMap<>();
    /** Selected mode per player. Same write-through treatment as the charge. */
    private final Map<UUID, Mode> mode = new HashMap<>();
    /** Live Aranea arrows -> the tick they were launched on, for the expiry sweep. */
    private final Map<UUID, Long> liveArrows = new HashMap<>();
    /** Grapplers inside their post-pull fall grace. Mirrors Speed's set; deliberately not shared with it. */
    private final Set<UUID> noFallDamage = new HashSet<>();
    /**
     * The reel-in task per player, so a grapple can always be cancelled.
     *
     * <p>The single most dangerous thing in this feature. Each pull is a <b>1-tick repeating task</b>
     * that overwrites the player's velocity every tick; one that is never cancelled holds its player in
     * permanent flight, and there is nothing they can do about it. Every exit path — arrival, timeout,
     * world change, death, quit, a second grapple, plugin disable — must come through
     * {@link #cancelGrapple}.
     */
    private final Map<UUID, BukkitTask> activeGrapples = new HashMap<>();

    /**
     * Players this hex has rooted, and when the root lapses.
     *
     * <p>Tracked so a forced clear only strips effects <b>Snare</b> applied. Blanket-removing Slowness
     * would also take away a potion the target drank, which is this hex quietly breaking someone
     * else's item.
     */
    private final Map<UUID, Long> snared = new HashMap<>();
    /** Target -> the cobweb displays around them, so they can be reaped precisely. */
    private final Map<UUID, List<UUID>> snareWebs = new HashMap<>();
    /** Target -> the task pinning them in place. A leaked one teleports a player forever. */
    private final Map<UUID, BukkitTask> snareAnchors = new HashMap<>();

    /**
     * Shooter -> their one live armed target, whether still in flight or landed as a mark.
     *
     * <p><b>One per player across every mode.</b> Silk Step and Infestation share this machinery
     * entirely: they differ only in what F does once the target resolves. Firing any armed arrow
     * replaces whatever was live, so a player can never be holding two.
     */
    private final Map<UUID, ArmedTarget> armedTargets = new HashMap<>();

    /**
     * Owner -> their live spiders, oldest first.
     *
     * <p>A leaked summon is four hostile 28-HP mobs with no despawn timer, so every path that can end a
     * summon goes through {@link #despawnSpiders}. {@code setRemoveWhenFarAway(true)} is a backstop
     * only — a spider standing in a loaded chunk never despawns on its own.
     */
    private final Map<UUID, List<UUID>> spiders = new HashMap<>();
    /** Summoned spider -> when its fall grace lapses. */
    private final Map<UUID, Long> spiderFallGrace = new HashMap<>();

    /** The Hollow Bones curse. Owns its own task and every attribute modifier this hex sets. */
    private final AraneaPassives passives;

    private BukkitTask sweepTask;
    private BukkitTask spiderTask;

    /**
     * One player's armed target, across both of its phases.
     *
     * <p>The destination is <b>not</b> a static point. While {@link #arrowId} names a live arrow the
     * target is wherever that arrow is right now; once it lands the location freezes into
     * {@link #mark}. One task drives both phases, so there is exactly one thing to cancel.
     */
    private static final class ArmedTarget {
        /** Which mode armed it: decides what F does when the target resolves. */
        Mode mode;
        UUID arrowId;          // non-null while the arrow is still flying
        Location mark;         // set once it lands
        UUID displayId;        // the cobweb at the mark
        int remainingTicks;    // mark lifetime, counted down once landed
        BukkitTask task;
    }

    public AraneaHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        // A hard kill leaves arrow entries behind in nothing but memory, but players who were online
        // at the time still have their charge in PDC — load it for anyone already on.
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            loadPlayer(online);
            // A hard kill can leave a player rooted by a snare that will never be lifted, since the
            // effects outlive the plugin. Strip anything carrying our exact amplifiers.
            removeIfOurs(online, PotionEffectType.SLOWNESS, 255);
            removeIfOurs(online, PotionEffectType.JUMP_BOOST, SNARE_JUMP_AMPLIFIER);
        }
        this.passives = new AraneaPassives(plugin);
        // Strips attribute modifiers a crash left behind, BEFORE anything re-applies them.
        passives.sweepOnEnable(plugin.getServer());
        passives.start();

        startSweep();
        startSpiderSeek();
        // A hard kill leaves summoned spiders alive with no despawn timer and nothing else to remove
        // them. Reap anything still carrying our owner tag.
        sweepStraySpiders();
    }

    public static AraneaHexListener getInstance() {
        return instance;
    }

    public static boolean isAraneaHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasAraneaHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isAraneaHexed(player.getInventory().getItemInMainHand());
    }

    /**
     * @return whether the bow is anywhere in this player's inventory.
     *
     * <p>The Hollow Bones curse follows the weapon rather than the hand, matching Ice's Preserved and
     * Strength's Unbowed: stowing the bow does not shake the curse off.
     */
    static boolean carriesAranea(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isAraneaHexed(item)) return true;
        }
        return isAraneaHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("aranea");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("aranea")) return false;
        return cfg.flag("aranea", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("aranea", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("aranea", ability, key, def);
    }

    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("aranea", ability, key, def);
    }

    private int requiredHits() {
        return Math.max(1, integer("charge", "required-hits", REQUIRED_HITS));
    }

    private void guarded(String feature, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!me.Beheld.hexedAlpha.core.AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aranea feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Aranea VFX error (ignored): " + e.getMessage());
        }
    }

    // ==============================================================================================
    //  Charge and mode state
    // ==============================================================================================

    private int chargeOf(Player player) {
        return charge.getOrDefault(player.getUniqueId(), 0);
    }

    /** Sets the charge and writes it straight through to PDC, so a crash cannot lose it. */
    private void setCharge(Player player, int value) {
        int clamped = Math.max(0, Math.min(requiredHits(), value));
        charge.put(player.getUniqueId(), clamped);
        try {
            player.getPersistentDataContainer().set(PDC_CHARGE, PersistentDataType.INTEGER, clamped);
        } catch (Exception e) {
            plugin.getLogger().warning("Aranea: could not persist charge for " + player.getName()
                    + " (" + e.getMessage() + ")");
        }
    }

    private Mode modeOf(Player player) {
        return mode.getOrDefault(player.getUniqueId(), Mode.GRAPPLER);
    }

    /**
     * The next mode that is actually switched on, wrapping at the end.
     *
     * <p>A disabled mode is skipped rather than selectable-and-inert: landing three hits and then
     * discovering the mode does nothing is a far worse experience than never being offered it. Returns
     * the current mode unchanged when nothing else is enabled.
     */
    private Mode nextEnabledMode(Mode from) {
        Mode[] all = Mode.values();
        for (int step = 1; step <= all.length; step++) {
            Mode candidate = all[(from.ordinal() + step) % all.length];
            if (featureOn(candidate.configKey())) return candidate;
        }
        return from;
    }

    private void setMode(Player player, Mode value) {
        mode.put(player.getUniqueId(), value);
        try {
            player.getPersistentDataContainer().set(PDC_MODE, PersistentDataType.STRING, value.name());
        } catch (Exception e) {
            plugin.getLogger().warning("Aranea: could not persist mode for " + player.getName()
                    + " (" + e.getMessage() + ")");
        }
    }

    /** Reads a player's stored charge and mode back out of PDC on join. */
    private void loadPlayer(Player player) {
        try {
            PersistentDataContainer pdc = player.getPersistentDataContainer();
            Integer stored = pdc.get(PDC_CHARGE, PersistentDataType.INTEGER);
            if (stored != null) {
                charge.put(player.getUniqueId(), Math.max(0, Math.min(requiredHits(), stored)));
            }
            String storedMode = pdc.get(PDC_MODE, PersistentDataType.STRING);
            if (storedMode != null) {
                try {
                    mode.put(player.getUniqueId(), Mode.valueOf(storedMode));
                } catch (IllegalArgumentException removedMode) {
                    // A mode that existed in an older build and no longer does. Fall back rather than
                    // leaving the player on a mode the dispatch cannot answer.
                    mode.put(player.getUniqueId(), Mode.GRAPPLER);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aranea feature 'load' failed for " + player.getName(), e);
        }
    }

    /**
     * Decides whether a landed unarmed arrow earns a charge.
     *
     * <p>By default <b>only hits on other players count</b>. Blocks, mobs, allies and the shooter
     * themselves all build nothing, which is a deliberate and very large balance decision: it makes
     * Aranea the most PvP-dependent hex in the roster, with no way to charge the bow alone and no use
     * at all in PvE. {@code players-only: false} restores the original behaviour without a rebuild.
     */
    private void chargeFromHit(Player shooter, ProjectileHitEvent event) {
        if (!flag("charge", "players-only", true)) {
            addCharge(shooter, 1);
            return;
        }

        if (!(event.getHitEntity() instanceof Player hit)) return;   // blocks and mobs build nothing
        if (hit.getUniqueId().equals(shooter.getUniqueId())) return; // no self-charging

        // Trust.get() is null before the trust system initialises, and canHarm() short-circuits true
        // when the trust system is switched off — so a null check here is not optional.
        Trust trust = Trust.get();
        if (trust != null && !trust.canHarm(shooter, hit)) return;   // a trusted ally is not a target

        if (hit.getGameMode() == GameMode.CREATIVE || hit.getGameMode() == GameMode.SPECTATOR) return;

        addCharge(shooter, 1);
    }

    /**
     * Adds charge from a landed arrow, with a rising chime per step and a spider chirp at full.
     *
     * <p>The audio is the point: it tells the player the next shot is live without making them watch
     * the action bar mid-fight.
     */
    private void addCharge(Player player, int amount) {
        int required = requiredHits();
        int before = chargeOf(player);
        if (before >= required) return;    // already armed; a landed arrow cannot overfill

        int after = Math.min(required, before + amount);
        setCharge(player, after);

        safeVfx(() -> {
            if (after >= required) {
                AbilitySounds.note(player, Sound.ENTITY_SPIDER_AMBIENT, 0.6f, 1.4f);
            } else {
                // 1.0, 1.3, 1.6 ... one step brighter per hit.
                AbilitySounds.note(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f,
                        (float) (1.0 + 0.3 * (after - 1)));
            }
        });
    }

    // ==============================================================================================
    //  Bow handling
    // ==============================================================================================

    /**
     * Tags every Aranea arrow, and arms it when the bow is charged and fully drawn.
     *
     * <p>Two filters that are not optional:
     *
     * <ul>
     *   <li><b>Bows only.</b> {@link EntityShootBowEvent} also fires for crossbows, and a multishot
     *       crossbow produces three arrows from one event — which would triple-charge the bow or fire
     *       the ability three times from one shot.</li>
     *   <li><b>Minimum draw.</b> A half-drawn grapple should not work, and without this the armed shot
     *       becomes a spammable utility tap. Below the threshold the arrow flies as an ordinary arrow
     *       and the charge is explicitly <b>not</b> spent — with a message, because a silently
     *       ordinary arrow after three hits of setup reads as a broken ability.</li>
     * </ul>
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!holdsHex(player)) return;
        if (!hexOn()) return;

        ItemStack bow = event.getBow();
        if (bow == null || bow.getType() != Material.BOW) return;   // crossbows excluded
        if (!(event.getProjectile() instanceof AbstractArrow arrow)) return;

        guarded("shoot", player, () -> {
            arrow.getPersistentDataContainer().set(ARANEA_ARROW, PersistentDataType.BYTE, (byte) 1);
            liveArrows.put(arrow.getUniqueId(), (long) arrow.getTicksLived());

            if (!featureOn("charge")) return;
            if (chargeOf(player) < requiredHits()) return;   // not charged: an ordinary tagged arrow

            double minDraw = num("charge", "min-draw", MIN_DRAW);
            if (minDraw > 0 && event.getForce() < minDraw) {
                player.sendMessage(Glyphs.statusLine("Silkstring", HexColors.ARANEA,
                        Component.text("draw fully to loose the thread", NamedTextColor.GRAY)));
                return;   // charge deliberately untouched
            }

            // Armed. The mode rides the arrow so a mid-flight mode switch cannot rewrite it.
            Mode armed = modeOf(player);
            arrow.getPersistentDataContainer().set(ARANEA_MODE, PersistentDataType.STRING, armed.name());
            setCharge(player, 0);

            // A deferred mode's target exists from the moment of firing, not from impact: the whole
            // point is that you can trigger it while the arrow is still in the air.
            if ((armed == Mode.SILK_STEP || armed == Mode.INFESTATION) && featureOn(armed.configKey())) {
                beginArmedTarget(player, arrow, armed);
            }
        });
    }

    /**
     * A landed arrow either spends or builds — never both.
     *
     * <p>An armed arrow runs its ability and adds nothing; an ordinary one adds a charge. Letting an
     * armed arrow also charge would mean a hit that both fires and refills, which collapses the whole
     * three-hit economy.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        PersistentDataContainer pdc = projectile.getPersistentDataContainer();
        if (!pdc.has(ARANEA_ARROW, PersistentDataType.BYTE)) return;

        liveArrows.remove(projectile.getUniqueId());

        ProjectileSource source = projectile.getShooter();
        if (!(source instanceof Player shooter)) return;
        if (!hexOn()) return;

        String armedMode = pdc.get(ARANEA_MODE, PersistentDataType.STRING);
        guarded("hit", shooter, () -> {
            if (armedMode == null) {
                if (featureOn("charge")) chargeFromHit(shooter, event);
                return;
            }
            try {
                fireAbility(shooter, Mode.valueOf(armedMode), event);
            } catch (IllegalArgumentException removedMode) {
                plugin.getLogger().warning("Aranea: arrow armed for unknown mode '" + armedMode
                        + "' — ignored.");
            }
        });
    }

    /** Per-mode dispatch. A new mode is one case here plus one enum constant. */
    private void fireAbility(Player shooter, Mode armedMode, ProjectileHitEvent event) {
        switch (armedMode) {
            case GRAPPLER -> grapple(shooter, event);
            case SNARE -> snare(shooter, event);
            case SILK_STEP, INFESTATION -> placeMark(shooter, armedMode, event);
        }
    }

    // ==============================================================================================
    //  Mode switching
    // ==============================================================================================

    /**
     * Cycles the thread. Cancels the swap so the offhand item never actually moves.
     *
     * <p>With a single mode this still fires the sound and re-renders — a key that appears to do
     * nothing reads as a broken binding, and the player has no way to tell "one mode" from "not
     * working".
     */
    /**
     * The offhand key does three different jobs, resolved in strict priority order.
     *
     * <ol>
     *   <li><b>A live Silk Step</b> — arrow in flight or a landed mark — blinks to it. Cycling here
     *       would throw away something the player paid three hits for.</li>
     *   <li><b>A grapple in flight</b> cancels the pull. Before this, pressing F mid-grapple silently
     *       cycled the mode instead, which was a bug: the player has no other way to abort a pull.</li>
     *   <li>Otherwise, cycle the mode.</li>
     * </ol>
     *
     * <p>The consequence is that a live arrow or mark <b>blocks mode switching</b> for up to the
     * arrow's flight time plus the mark's lifetime.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        guarded("swap-hands", player, () -> {
            if (armedDestination(player) != null) {
                useArmedTarget(player);
                return;
            }
            if (activeGrapples.containsKey(player.getUniqueId())) {
                cancelGrapple(player.getUniqueId());
                safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.7f, 0.9f));
                return;
            }

            setMode(player, nextEnabledMode(modeOf(player)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_PLACE, 0.7f, 1.5f));
            // The action bar is rewritten every tick by HexCooldownDisplay, so the new mode appears on
            // its own; this line is the immediate confirmation that the key registered.
            player.sendActionBar(buildModeIndicator(player));
        });
    }

    // ==============================================================================================
    //  Grappler
    // ==============================================================================================

    /**
     * Pulls the shooter to where their arrow struck.
     *
     * <p><b>Velocity, never teleport.</b> A teleport desyncs the client, passes through terrain and
     * feels like a glitch rather than a movement ability.
     */
    private void grapple(Player player, ProjectileHitEvent event) {
        if (!featureOn("grappler")) return;

        Location anchor = event.getHitBlock() != null
                ? event.getHitBlock().getLocation().add(0.5, 0.5, 0.5)
                : event.getEntity().getLocation();
        if (anchor.getWorld() == null || !anchor.getWorld().equals(player.getWorld())) return;

        Vector pull = anchor.toVector().subtract(player.getLocation().toVector());
        double dist = pull.length();

        double min = num("grappler", "min-distance", MIN_DISTANCE);
        double max = num("grappler", "max-distance", MAX_DISTANCE);
        if (dist < min || dist > max) {
            // Refunded, not eaten. The shot landed exactly where it was aimed; the geometry refused it,
            // which is not something the player can be asked to pay three hits for.
            setCharge(player, requiredHits());
            player.sendMessage(Glyphs.statusLine("Grappler", HexColors.ARANEA,
                    Component.text(dist < min
                            ? String.format("too close — %.1f blocks, need %.1f", dist, min)
                            : String.format("too far — %.1f blocks, max %.1f", dist, max),
                            NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.5f));
            return;
        }

        UUID id = player.getUniqueId();

        // Chaining a second grapple must not leave two tasks fighting over the same player's velocity.
        cancelGrapple(id);

        // Added at the START of the pull, not the end: the fall begins the moment the player leaves
        // the ground, and a grapple that breaks early still has to not kill them. 400 ticks because a
        // 60-block flight plus the descent after it comfortably outlasts a shorter window, and taking
        // fall damage at the end of your own grapple reads as a bug.
        noFallDamage.add(id);
        int grace = integer("grappler", "nofall-ticks", NOFALL_TICKS);
        Bukkit.getScheduler().runTaskLater(plugin, () -> noFallDamage.remove(id), grace);

        // Arc scales with distance, so a short grapple stays flat and a long one climbs.
        double arcStrength = Math.min(
                num("grappler", "max-arc-strength", MAX_ARC_STRENGTH),
                Math.max(num("grappler", "min-arc-strength", MIN_ARC_STRENGTH),
                        dist * num("grappler", "arc-strength", ARC_STRENGTH)));
        Vector launch = ballisticLaunch(player.getLocation(), anchor, arcStrength);
        if (finite(launch)) {
            player.setVelocity(launch);
        }

        impact(player, anchor);
        startPull(player, anchor, dist);
    }

    /** @return whether every component is a real number, so a bad solve can never reach setVelocity. */
    private static boolean finite(Vector v) {
        return Double.isFinite(v.getX()) && Double.isFinite(v.getY()) && Double.isFinite(v.getZ());
    }

    /**
     * A launch velocity that arcs from {@code from} to {@code to}, climbing by {@code arcStrength}.
     *
     * <p>{@code arcStrength} is a <b>vacuum-model</b> height, not the height the player will actually
     * reach. Drag removes roughly 60% of it on the way up, so a strength of 12 peaks near 6 blocks.
     *
     * <p>Solves the parabola through both points under {@link #PLAYER_GRAVITY}. This gets the
     * <i>shape</i> of the flight right; it does not get the player there on its own, because Minecraft
     * applies 0.91x horizontal drag every airborne tick and the classic formula assumes a vacuum. A
     * pure impulse is down to 39% of its speed after ten ticks and 15% after twenty, which is why
     * {@link #startPull} keeps accelerating afterwards.
     *
     * <p><b>Both degenerate branches are load-bearing.</b> The solve divides by the horizontal distance
     * and square-roots a discriminant: a straight-up grapple has no horizontal solution at all, and an
     * unsolvable arc yields {@code NaN}. Either would reach {@code setVelocity} as an undefined
     * velocity and throw the player to an undefined position.
     */
    private static Vector ballisticLaunch(Location from, Location to, double arcStrength) {
        double gravity = PLAYER_GRAVITY;
        double endGain = to.getY() - from.getY();
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double horizDist = Math.sqrt(dx * dx + dz * dz);

        if (horizDist < 1.0E-4) {
            // Straight up (or straight down): there is no horizontal component to solve for.
            return new Vector(0, Math.sqrt(Math.max(0.1, endGain) * gravity * 2.0), 0);
        }

        double peakStrength = Math.max(arcStrength, endGain + arcStrength);
        double a = -horizDist * horizDist / (4 * peakStrength);
        double b = horizDist;
        double c = -endGain;
        double disc = b * b - 4 * a * c;
        if (disc < 0 || a == 0) {
            // No real arc reaches the anchor. A flat shove is a poor grapple but a defined one, and
            // the per-tick pull will still drag the player most of the way there.
            return to.toVector().subtract(from.toVector()).normalize().multiply(1.2).setY(0.5);
        }

        double slope = -b / (2 * a) - Math.sqrt(disc) / (2 * a);
        if (slope == 0 || !Double.isFinite(slope)) {
            return to.toVector().subtract(from.toVector()).normalize().multiply(1.2).setY(0.5);
        }
        // sqrt(2*g*h), not sqrt(g*h). Reaching height h under gravity g needs the factor of two; the
        // one-factor form is a common transcription of this formula and launches low by sqrt(2), which
        // is not merely cosmetic — a flattened arc clips terrain between the player and the anchor,
        // and the pull task then grinds them into it instead of failing.
        double vy = Math.sqrt(2.0 * peakStrength * gravity);
        double vh = vy / slope;
        return new Vector(vh * dx / horizDist, vy, vh * dz / horizDist);
    }

    /**
     * Fights the drag for the rest of the flight.
     *
     * <p><b>Adds</b> acceleration to the player's current velocity rather than replacing it. Replacing
     * it would overwrite the ballistic arc every tick and flatten the whole thing back into the dragged
     * shove this rework exists to remove; adding preserves the arc and tops it up against the 0.91x
     * that Minecraft takes out each tick.
     *
     * <p>The silk line is drawn from inside this same task rather than from one of its own. That makes
     * the rope's lifetime <i>exactly</i> the pull's lifetime with no bookkeeping: it cannot outlive the
     * flight, and there is only one task to cancel.
     */
    private void startPull(Player player, Location anchor, double launchDistance) {
        UUID id = player.getUniqueId();
        Location target = anchor.clone();

        BukkitTask[] handle = new BukkitTask[1];
        handle[0] = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int ticks = 0;
            /** Distance to the anchor last tick, for the stall detector. */
            double lastRemaining = Double.MAX_VALUE;
            int stalled = 0;

            @Override
            public void run() {
                try {
                    Player p = Bukkit.getPlayer(id);
                    int maxTicks = integer("grappler", "pull-ticks", PULL_TICKS);
                    double arrive = num("grappler", "arrive-distance", ARRIVE_DISTANCE);

                    if (p == null || !p.isOnline() || p.isDead()
                            || target.getWorld() == null
                            || !p.getWorld().equals(target.getWorld())
                            || ticks++ >= maxTicks) {
                        cancelGrapple(id);
                        return;
                    }

                    Vector toAnchor = target.toVector().subtract(p.getLocation().toVector());
                    double remaining = toAnchor.length();
                    // Stopping short of the block matters: keep pushing into it and the player stutters
                    // against the face instead of arriving.
                    if (remaining <= arrive) {
                        cancelGrapple(id);
                        return;
                    }

                    // Stall detection. A pull that keeps accelerating into a wall grinds the player
                    // against it for the rest of pull-ticks; letting go instead is the graceful failure.
                    // Cancelling leaves their velocity untouched, so they carry their momentum away
                    // rather than stopping dead, and the fall-damage grace is already running.
                    if (remaining > lastRemaining - STALL_EPSILON) {
                        if (++stalled >= integer("grappler", "stall-ticks", STALL_TICKS)) {
                            cancelGrapple(id);
                            safeVfx(() -> AbilitySounds.note(p, Sound.BLOCK_WOOL_BREAK, 0.7f, 0.9f));
                            return;
                        }
                    } else {
                        stalled = 0;
                    }
                    lastRemaining = remaining;

                    Vector velocity = p.getVelocity()
                            .add(toAnchor.normalize().multiply(num("grappler", "accel", ACCEL)));

                    // Hold the arc up against gravity, scaled by how far this grapple was aimed.
                    // Applied BEFORE the cap so a hold that would exceed max-speed is trimmed with
                    // everything else rather than sneaking past it.
                    double holdRange = Math.max(1.0,
                            num("grappler", "gravity-hold-range", GRAVITY_HOLD_RANGE));
                    double hold = num("grappler", "gravity-hold", GRAVITY_HOLD)
                            * Math.min(1.0, launchDistance / holdRange);
                    velocity.setY(velocity.getY() + hold);

                    double cap = num("grappler", "max-speed", MAX_SPEED);
                    if (velocity.length() > cap) {
                        velocity = velocity.normalize().multiply(cap);
                    }
                    if (finite(velocity)) {
                        p.setVelocity(velocity);
                    }

                    // Recomputed from the player's live eye position, so the rope tracks them the whole
                    // way rather than hanging behind where the flight started.
                    safeVfx(() -> HexShapes.line(p.getEyeLocation(), target, LINE_POINTS,
                            HexPalette.ARANEA, 0.6f));
                } catch (Exception e) {
                    // A throwing repeating task would otherwise keep throwing every tick forever.
                    cancelGrapple(id);
                    plugin.getLogger().log(Level.WARNING, "Aranea feature 'grappler pull' failed", e);
                }
            }
        }, 1L, 1L);

        activeGrapples.put(id, handle[0]);
    }

    /** Ends a pull, however it ended. Idempotent, and the only place a pull task is cancelled. */
    private void cancelGrapple(UUID id) {
        BukkitTask task = activeGrapples.remove(id);
        if (task != null) task.cancel();
    }

    /**
     * Breaks a pull when someone else lands a hit on the traveller.
     *
     * <p>Being dragged helplessly across a fight is worse than being dropped mid-flight: it takes the
     * player's control away at exactly the moment they need it. Self-damage and environmental damage do
     * not break it — only another player connecting, directly or with a projectile.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGrappleInterrupt(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!activeGrapples.containsKey(victim.getUniqueId())) return;
        if (!flag("grappler", "break-on-damage", true)) return;

        guarded("grappler-break", victim, () -> {
            Entity damager = event.getDamager();
            Player attacker = null;
            if (damager instanceof Player direct) {
                attacker = direct;
            } else if (damager instanceof Projectile shot
                    && shot.getShooter() instanceof Player owner) {
                attacker = owner;   // an arrow counts as its shooter, not as scenery
            }
            if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;

            cancelGrapple(victim.getUniqueId());
            victim.sendMessage(Glyphs.statusLine("Grappler", HexColors.ARANEA,
                    Component.text("the thread snaps", NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(victim, Sound.BLOCK_WOOL_BREAK, 0.9f, 0.7f));
        });
    }

    /**
     * The burst of silk at the attachment point, and the attach cues.
     *
     * <p>World particles rather than {@code PrivateVfx} on purpose: a grapple is a loud, committed
     * movement and an opponent deserves to see where it is going. The rope itself is drawn by
     * {@link #startPull}, one segment per tick of the actual pull.
     */
    private void impact(Player player, Location anchor) {
        safeVfx(() -> {
            anchor.getWorld().spawnParticle(Particle.ITEM, anchor, 12, 0.2, 0.2, 0.2, 0.0,
                    new ItemStack(Material.WHITE_WOOL));
            AbilitySounds.note(anchor, Sound.ENTITY_SPIDER_STEP, 0.8f, 0.6f);
            AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 1.0f, 1.2f);
        });
    }

    /** Consumes the post-grapple fall grace. Mirrors {@code SpeedHexListener.onFallDamage}. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!noFallDamage.remove(player.getUniqueId())) return;

        event.setCancelled(true);
        safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.6f, 1.6f));
    }

    // ==============================================================================================
    //  The action bar
    // ==============================================================================================

    /**
     * {@code Mode ɢʀᴀᴘᴘʟᴇʀ  ●●○} — the mode and the charge, on one line.
     *
     * <p>Every part is a <b>sibling</b> under {@link Component#empty()}. Font is an inherited style in
     * Adventure: building this by appending onto a font-carrying component would push that font onto
     * everything after it and render the rest as tofu. That bug has shipped in this plugin twice, so
     * nothing font-carrying is allowed to be a parent here.
     *
     * <p>{@code Glyphs.smallCaps} returns a plain {@code String} of Unicode small-cap codepoints — it
     * sets no font of its own — so the mode name is safe inside an ordinary text component.
     */
    public Component buildModeIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        Mode current = modeOf(player);
        int required = requiredHits();
        int have = Math.min(required, chargeOf(player));

        StringBuilder pips = new StringBuilder(required);
        for (int i = 0; i < required; i++) {
            pips.append(i < have ? '●' : '○');   // filled / hollow circle
        }
        // Full charge turns the pips green: the one piece of state worth reading at a glance.
        NamedTextColor pipColour = have >= required ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY;

        return Component.empty()
                .append(Component.text("Mode ", NamedTextColor.GRAY))
                .append(Component.text(Glyphs.smallCaps(current.displayName()), HexColors.ARANEA))
                .append(Component.text("  "))
                .append(Component.text(pips.toString(), pipColour));
    }

    // ==============================================================================================
    //  Snare
    // ==============================================================================================

    /**
     * Roots whoever the armed arrow hits.
     *
     * <p>A <b>root</b>, not a stun: no blindness, no nausea, no damage. The target keeps their camera
     * and can still shoot back — they simply cannot relocate. Knockback is untouched, so the arrow
     * still shoves them.
     *
     * <p>Snare is the only mode that can be wasted on hitting the <i>wrong thing</i> rather than on
     * missing: a block or a mob spends the charge and does nothing.
     */
    private void snare(Player shooter, ProjectileHitEvent event) {
        if (!featureOn("snare")) return;

        if (!(event.getHitEntity() instanceof Player hit)) {
            shooter.sendMessage(Glyphs.statusLine("Snare", HexColors.ARANEA,
                    Component.text("the silk found no one", NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(shooter, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.6f));
            return;
        }
        Trust trust = Trust.get();
        if (trust != null && !trust.canHarm(shooter, hit)) {
            shooter.sendMessage(Glyphs.statusLine("Snare", HexColors.ARANEA,
                    Component.text("you will not bind an ally", NamedTextColor.GRAY)));
            return;
        }

        int ticks = Math.max(1, integer("snare", "snare-ticks", SNARE_TICKS));

        // Amplifier 255 pins horizontal movement outright while leaving the camera free.
        hit.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 255, false, false, true));

        // The long-standing Bukkit idiom for "cannot jump": a high amplifier wraps when the effect is
        // encoded for the client and the jump impulse comes out negative. It is config-driven because
        // it cannot be verified without a live client, and because its FAILURE MODE IS LOUD — if the
        // wrap ever stops happening this launches the target skyward instead of pinning them. Set it
        // below zero to apply Slowness alone.
        int jumpAmp = integer("snare", "jump-amplifier", SNARE_JUMP_AMPLIFIER);
        if (jumpAmp >= 0) {
            hit.addPotionEffect(new PotionEffect(
                    PotionEffectType.JUMP_BOOST, ticks, jumpAmp, false, false, true));
        }

        snared.put(hit.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
        anchorSnare(hit, ticks);
        spawnWebs(shooter, hit, ticks);

        safeVfx(() -> {
            AbilitySounds.note(hit.getLocation(), Sound.BLOCK_WOOL_PLACE, 1.0f, 0.6f);
            AbilitySounds.note(hit, Sound.ENTITY_SPIDER_AMBIENT, 0.7f, 1.2f);
        });
        shooter.sendMessage(Glyphs.statusLine("Snare", HexColors.ARANEA,
                Component.text(hit.getName() + " is bound", NamedTextColor.GRAY)));

        UUID targetId = hit.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> endSnare(targetId, false), ticks);
    }

    /**
     * Pins the target to the spot they were struck on.
     *
     * <p>Slowness 255 stops them <b>walking</b>, but it does nothing about being <b>moved</b>: knockback,
     * an explosion or a Grappler pull would all drag a rooted player straight out of the snare, which
     * makes the root read as broken. The fix is the same one {@code IceHexListener} uses for Freeze — a
     * repeating task that writes the anchor's coordinates back onto the player and teleports them.
     *
     * <p>Only <b>X, Y and Z</b> are overwritten. The live yaw and pitch are carried through untouched,
     * so the target keeps their camera and can still fight back; this is a root, not a stun.
     *
     * <p>The snap cadence is a trade: at the shipped 5 ticks a hard knockback visibly slides the target
     * before yanking them back, exactly as Freeze does today. Lower {@code anchor-interval-ticks} to
     * tighten it, at the cost of more teleport packets per rooted player.
     */
    private void anchorSnare(Player target, int ticks) {
        if (!flag("snare", "anchor", true)) return;

        UUID id = target.getUniqueId();
        cancelSnareAnchor(id);   // a re-snare must not leave two tasks fighting over one player

        Location anchor = target.getLocation().clone();
        int interval = Math.max(1, integer("snare", "anchor-interval-ticks", SNARE_ANCHOR_INTERVAL));

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                if (!target.isOnline() || target.isDead() || !target.isValid()
                        || !snared.containsKey(id)) {
                    cancelSnareAnchor(id);
                    return;
                }
                Location current = target.getLocation();
                current.setX(anchor.getX());
                current.setY(anchor.getY());
                current.setZ(anchor.getZ());
                target.teleport(current);
            } catch (Exception e) {
                cancelSnareAnchor(id);
                plugin.getLogger().log(Level.WARNING,
                        "Aranea mode 'snare' anchor failed for " + target.getName(), e);
            }
        }, 0L, interval);

        snareAnchors.put(id, task);
    }

    /** Releases a pinned player. Idempotent, and the only place an anchor task is cancelled. */
    private void cancelSnareAnchor(UUID targetId) {
        BukkitTask task = snareAnchors.remove(targetId);
        if (task != null) task.cancel();
    }

    /** Cobwebs around the target's feet and torso, growing in over three ticks. */
    private void spawnWebs(Player shooter, Player target, int ticks) {
        safeVfx(() -> {
            List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < SNARE_WEB_COUNT; i++) {
                double angle = (2 * Math.PI * i) / SNARE_WEB_COUNT;
                Location at = target.getLocation().add(
                        Math.cos(angle) * 0.45, (i % 2 == 0) ? 0.1 : 0.9, Math.sin(angle) * 0.45);
                BlockDisplay web = target.getWorld().spawn(at, BlockDisplay.class);
                web.setBlock(Material.COBWEB.createBlockData());
                // Owner is the SHOOTER, so VfxCleanup reaps these if they log out mid-snare.
                VfxSession.register(web, "aranea", shooter.getUniqueId());
                web.setPersistent(false);
                web.setViewRange(1.0f);
                scaleWeb(web, 0.0f, 0);
                scaleWeb(web, SNARE_WEB_SCALE, 3);
                ids.add(web.getUniqueId());
            }
            snareWebs.put(target.getUniqueId(), ids);
        });
    }

    /** Interpolates a cobweb display to a uniform scale, centred on its own origin. */
    private static void scaleWeb(BlockDisplay display, float scale, int durationTicks) {
        scaleWeb(display, scale, durationTicks, 0f);
    }

    /**
     * Interpolates a cobweb display to a scale and a yaw.
     *
     * <p>The spin goes in the transformation's <b>left rotation</b>, not in the entity's own yaw.
     * Entity rotation is not interpolated, so driving the spin that way would step the model round in
     * visible jumps; a transformation rotation rides the same client-side lerp as the scale.
     */
    private static void scaleWeb(BlockDisplay display, float scale, int durationTicks, float angle) {
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(durationTicks);
        display.setTransformation(new Transformation(
                new Vector3f(-scale / 2f, -scale / 2f, -scale / 2f),
                new AxisAngle4f(angle, 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f(0f, 0f, 1f, 0f)));
    }

    /**
     * Ends a root.
     *
     * @param stripEffects whether to force the potion effects off. {@code false} for natural expiry —
     *                     the effects have already run out, and vanilla restores any weaker Slowness
     *                     the target was hiding underneath ours. {@code true} only for a forced end
     *                     (quit, disable), and even then only effects whose amplifier matches what we
     *                     applied, so a target's own potion survives.
     */
    private void endSnare(UUID targetId, boolean stripEffects) {
        snared.remove(targetId);
        cancelSnareAnchor(targetId);

        List<UUID> webs = snareWebs.remove(targetId);
        if (webs != null) {
            for (UUID web : webs) removeDisplay(web);
        }

        if (!stripEffects) return;
        Player target = Bukkit.getPlayer(targetId);
        if (target == null) return;
        removeIfOurs(target, PotionEffectType.SLOWNESS, 255);
        removeIfOurs(target, PotionEffectType.JUMP_BOOST,
                integer("snare", "jump-amplifier", SNARE_JUMP_AMPLIFIER));
    }

    /** Removes an effect only when its amplifier is the one we applied. */
    private void removeIfOurs(Player target, PotionEffectType type, int amplifier) {
        PotionEffect current = target.getPotionEffect(type);
        if (current != null && current.getAmplifier() == amplifier) {
            target.removePotionEffect(type);
        }
    }

    // ==============================================================================================
    //  Silk Step
    // ==============================================================================================

    /**
     * Registers the blink destination at <b>launch</b>, and starts the task that drives both phases.
     *
     * <p>One Silk Step per player: firing a new one replaces whatever was live, display and all.
     */
    private void beginArmedTarget(Player shooter, AbstractArrow arrow, Mode armed) {
        UUID id = shooter.getUniqueId();
        clearArmedTarget(id, false);

        ArmedTarget step = new ArmedTarget();
        step.mode = armed;
        step.arrowId = arrow.getUniqueId();
        armedTargets.put(id, step);

        step.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                tickArmedTarget(id);
            } catch (Exception e) {
                clearArmedTarget(id, false);
                plugin.getLogger().log(Level.WARNING,
                        "Aranea mode '" + armed.configKey() + "' failed", e);
            }
        }, 1L, 1L);
    }

    /** Runs whichever mode the live target was armed for. */
    private void useArmedTarget(Player player) {
        ArmedTarget step = armedTargets.get(player.getUniqueId());
        if (step == null || step.mode == null) return;
        switch (step.mode) {
            case SILK_STEP -> blink(player);
            case INFESTATION -> infest(player);
            default -> { }
        }
    }

    /** Drives the trail while flying and the mark once landed; expires the mark at the end. */
    private void tickArmedTarget(UUID shooterId) {
        ArmedTarget step = armedTargets.get(shooterId);
        if (step == null) return;

        if (step.arrowId != null) {
            Entity arrow = Bukkit.getEntity(step.arrowId);
            if (arrow == null || arrow.isDead() || !arrow.isValid()) {
                // Gone without an impact we saw (despawn, or the sweep reaped it). Nothing to mark.
                clearArmedTarget(shooterId, true);
                return;
            }
            // The trail is the counterplay: an opponent must be able to tell an armed Silk Step arrow
            // from an ordinary one while it is still in the air.
            safeVfx(() -> {
                if (!VfxBudget.tryGlobal()) return;
                Location at = arrow.getLocation();
                at.getWorld().spawnParticle(Particle.DUST, at, 1, 0.0, 0.0, 0.0, 0.0,
                        HexPalette.ARANEA.dust(0.8f));
            });
            return;
        }

        if (step.mark == null) {
            clearArmedTarget(shooterId, false);
            return;
        }

        step.remainingTicks--;
        if (step.remainingTicks <= 0) {
            clearArmedTarget(shooterId, true);
            return;
        }

        int total = Math.max(1,
                integer(step.mode.configKey(), "mark-duration-ticks", MARK_DURATION_TICKS));
        double fraction = Math.max(0.0, Math.min(1.0, step.remainingTicks / (double) total));

        // The display shrinks as the window closes, so the time left is readable at a glance.
        if (step.displayId != null && step.remainingTicks % 4 == 0) {
            Entity display = Bukkit.getEntity(step.displayId);
            if (display instanceof BlockDisplay web) {
                // Spin derived from elapsed time rather than accumulated, so a dropped tick cannot
                // leave the rotation permanently behind.
                float angle = (float) ((total - step.remainingTicks) * 0.10);
                safeVfx(() -> scaleWeb(web, (float) (MARK_SCALE * fraction), 4, angle));
            }
        }

        // ...and a pulse, so the mark is findable without line of sight to the display.
        if (step.remainingTicks % 10 == 0) {
            safeVfx(() -> {
                if (!VfxBudget.tryGlobal()) return;
                step.mark.getWorld().spawnParticle(Particle.DUST, step.mark.clone().add(0, 0.5, 0),
                        6, 0.3, 0.3, 0.3, 0.0, HexPalette.ARANEA.dust(1.0f));
            });
        }
    }

    /** The armed arrow landed: freeze the destination and raise the mark. */
    private void placeMark(Player shooter, Mode armedMode, ProjectileHitEvent event) {
        if (!featureOn(armedMode.configKey())) return;

        ArmedTarget step = armedTargets.get(shooter.getUniqueId());
        if (step == null) {
            // The arrow was never registered (the feature was toggled off mid-flight).
            shooter.sendMessage(Glyphs.statusLine(armedMode.displayName(), HexColors.ARANEA,
                    Component.text("the thread did not take", NamedTextColor.GRAY)));
            return;
        }

        // The arrow's own resting position, whether it stuck in a block or in someone. Using the
        // hit block's centre instead would shift the mark off the surface the player actually aimed at.
        Location mark = event.getEntity().getLocation();
        step.arrowId = null;
        step.mark = mark.clone();
        step.remainingTicks = Math.max(1,
                integer(armedMode.configKey(), "mark-duration-ticks", MARK_DURATION_TICKS));

        safeVfx(() -> {
            BlockDisplay web = mark.getWorld().spawn(mark, BlockDisplay.class);
            web.setBlock(Material.COBWEB.createBlockData());
            VfxSession.register(web, "aranea", shooter.getUniqueId());
            web.setPersistent(false);
            web.setViewRange(1.0f);
            scaleWeb(web, 0.0f, 0);
            scaleWeb(web, MARK_SCALE, 3);
            step.displayId = web.getUniqueId();

            // Everyone nearby hears it: a mark is public information.
            AbilitySounds.note(mark, Sound.BLOCK_WOOL_PLACE, 0.9f, 1.6f);
        });

        shooter.sendMessage(Glyphs.statusLine(armedMode.displayName(), HexColors.ARANEA,
                Component.text(armedMode == Mode.INFESTATION
                        ? "mark set — press F to hatch"
                        : "mark set — press F to step", NamedTextColor.GRAY)));
    }

    /**
     * The live blink destination, resolved at the moment it is asked for.
     *
     * <p>While the arrow flies this is wherever the arrow <i>is now</i>, not where it was fired; once
     * it lands it is the frozen mark. Both answer the same F press.
     *
     * @return the destination, or {@code null} if this player has nothing to step to.
     */
    private Location armedDestination(Player player) {
        ArmedTarget step = armedTargets.get(player.getUniqueId());
        if (step == null) return null;

        if (step.arrowId != null) {
            Entity arrow = Bukkit.getEntity(step.arrowId);
            if (arrow == null || arrow.isDead() || !arrow.isValid()) return null;
            return arrow.getLocation();
        }
        return step.mark == null ? null : step.mark.clone();
    }

    /**
     * Steps to the live destination.
     *
     * <p>Refusals here are deliberately <b>free</b>: out of range, wrong world or a blocked landing all
     * leave the target intact. A Silk Step costs three landed player hits, and consuming one because
     * the destination happened to be inside a patch of tall grass would read as a bug rather than as a
     * rule.
     */
    private void blink(Player player) {
        if (!featureOn("silk_step")) return;
        UUID id = player.getUniqueId();
        ArmedTarget step = armedTargets.get(id);
        Location dest = armedDestination(player);
        if (step == null || dest == null) return;

        if (dest.getWorld() == null || !dest.getWorld().equals(player.getWorld())) {
            player.sendMessage(Glyphs.statusLine("Silk Step", HexColors.ARANEA,
                    Component.text("that thread is in another world", NamedTextColor.GRAY)));
            return;
        }

        double max = num("silk_step", "max-blink-distance", MAX_BLINK_DISTANCE);
        double dist = player.getLocation().distance(dest);
        if (dist > max) {
            // Measured live, so a fast arrow can outrun the range while still in the air. The number is
            // shown so the limit is learnable rather than mysterious.
            player.sendMessage(Glyphs.statusLine("Silk Step", HexColors.ARANEA,
                    Component.text(String.format("too far — %.1f blocks, max %.1f", dist, max),
                            NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.6f));
            return;
        }

        Location landing = safeLanding(dest);
        if (landing == null) {
            player.sendMessage(Glyphs.statusLine("Silk Step", HexColors.ARANEA,
                    Component.text("nowhere to stand there", NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.6f));
            return;   // target deliberately NOT consumed
        }

        // Their own facing, not the arrow's. Reorienting a player mid-fight is disorienting and they
        // did not ask for it.
        landing.setYaw(player.getLocation().getYaw());
        landing.setPitch(player.getLocation().getPitch());

        // teleport() zeroes velocity, so the momentum is captured first and re-applied next tick. This
        // is what makes grapple-then-blink carry through, and it matters most when blinking to an
        // arrow mid-flight, which is nearly always done while already moving.
        Vector momentum = player.getVelocity();
        Location origin = player.getLocation();

        consumeArmedArrow(step);
        clearArmedTarget(id, false);

        player.teleport(landing);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && !player.isDead() && finite(momentum)) {
                player.setVelocity(momentum);
            }
        });

        noFallDamage.add(id);
        Bukkit.getScheduler().runTaskLater(plugin, () -> noFallDamage.remove(id),
                integer("silk_step", "nofall-ticks", NOFALL_TICKS));

        safeVfx(() -> {
            // Both ends, so opponents at either side hear it.
            AbilitySounds.note(origin, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.8f);
            AbilitySounds.note(landing, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.8f);
            HexShapes.ring(origin, 0.8, 12, HexPalette.ARANEA, 1.0f);
            HexShapes.ring(landing, 0.8, 12, HexPalette.ARANEA, 1.0f);
        });
    }

    /**
     * Finds a spot at or just above {@code dest} with two passable blocks.
     *
     * <p>An arrow in flight is in open air by definition, so the mid-flight case nearly always passes
     * on the first try — but "nearly" is not "always": an arrow can sit inside tall grass or water,
     * and the block above it may be solid.
     *
     * @return a usable landing, or {@code null} if there is none within reach.
     */
    private Location safeLanding(Location dest) {
        for (int up = 0; up <= BLINK_CLEARANCE_SEARCH; up++) {
            Location candidate = dest.clone().add(0, up, 0);
            Block at = candidate.getBlock();
            Block above = candidate.clone().add(0, 1, 0).getBlock();
            if (at.isPassable() && above.isPassable()) return candidate;
        }
        return null;
    }

    /** Consumes the arrow when a blink catches it mid-flight. */
    private void consumeArmedArrow(ArmedTarget step) {
        if (step.arrowId == null) return;
        Entity arrow = Bukkit.getEntity(step.arrowId);
        if (arrow != null && arrow.isValid()) arrow.remove();
        liveArrows.remove(step.arrowId);
        step.arrowId = null;
    }

    /**
     * Ends a player's Silk Step and reaps its display.
     *
     * @param expired whether to play the shooter's "it lapsed" cue. Silent when the step ended because
     *                it was used or replaced.
     */
    private void clearArmedTarget(UUID shooterId, boolean expired) {
        ArmedTarget step = armedTargets.remove(shooterId);
        if (step == null) return;
        if (step.task != null) step.task.cancel();
        removeDisplay(step.displayId);

        if (!expired) return;
        Player shooter = Bukkit.getPlayer(shooterId);
        if (shooter == null) return;
        safeVfx(() -> AbilitySounds.note(shooter, Sound.BLOCK_WOOL_BREAK, 0.4f, 1.2f));
    }

    /** Removes a tracked display, unregistering it first so {@link VfxSession} stops counting it. */
    private void removeDisplay(UUID displayId) {
        if (displayId == null) return;
        try {
            Entity entity = Bukkit.getEntity(displayId);
            if (entity != null) {
                VfxSession.unregister(entity);
                entity.remove();
            } else {
                // Never spawned, or already gone: drop the bookkeeping either way.
                VfxSession.untrack(displayId);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Aranea: could not remove display " + displayId
                    + " (" + e.getMessage() + ")");
        }
    }

    // ==============================================================================================
    //  Infestation
    // ==============================================================================================

    /**
     * Hatches a nest of cave spiders at the armed target.
     *
     * <p>Shares Silk Step's targeting wholesale — same launch registration, same two phases, same
     * live range check. The only divergence is here, at the moment F resolves it.
     */
    private void infest(Player player) {
        if (!featureOn("infestation")) return;
        UUID id = player.getUniqueId();
        ArmedTarget step = armedTargets.get(id);
        Location dest = armedDestination(player);
        if (step == null || dest == null) return;

        if (dest.getWorld() == null || !dest.getWorld().equals(player.getWorld())) {
            player.sendMessage(Glyphs.statusLine("Infestation", HexColors.ARANEA,
                    Component.text("that thread is in another world", NamedTextColor.GRAY)));
            return;
        }

        double max = num("silk_step", "max-blink-distance", MAX_BLINK_DISTANCE);
        double dist = player.getLocation().distance(dest);
        if (dist > max) {
            player.sendMessage(Glyphs.statusLine("Infestation", HexColors.ARANEA,
                    Component.text(String.format("too far — %.1f blocks, max %.1f", dist, max),
                            NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.6f));
            return;
        }

        // Refused WITHOUT consuming, same rule as a blocked blink landing: the target cost three
        // landed player hits and the region is not something the shot did wrong.
        RegionGuard guard = RegionGuard.get();
        if (guard != null && !guard.abilitiesAllowed(dest)) {
            player.sendMessage(Glyphs.statusLine("Infestation", HexColors.ARANEA,
                    Component.text("the silk will not take root here", NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_BREAK, 0.5f, 0.6f));
            return;
        }

        consumeArmedArrow(step);
        clearArmedTarget(id, false);
        summonSpiders(player, dest);
    }

    /** Spawns the nest, caps the player's total, and starts the lifetime timer. */
    private void summonSpiders(Player owner, Location at) {
        UUID ownerId = owner.getUniqueId();
        int count = Math.max(1, integer("infestation", "spider-count", SPIDER_COUNT));
        int amplifier = integer("infestation", "health-boost-amplifier", SPIDER_HEALTH_AMPLIFIER);
        int lifetime = Math.max(1, integer("infestation", "lifetime-seconds", SPIDER_LIFETIME_SECONDS));
        int maxActive = Math.max(count, integer("infestation", "max-active", SPIDER_MAX_ACTIVE));

        List<UUID> mine = spiders.computeIfAbsent(ownerId, k -> new ArrayList<>());

        // Trim the OLDEST first, so a second cast replaces rather than stacking to 8, 12, 16. Without
        // this a player with charge to spare floods the area and the server.
        while (mine.size() + count > maxActive && !mine.isEmpty()) {
            despawnSpider(mine.remove(0));
        }

        List<UUID> fresh = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double angle = (2 * Math.PI * i) / count;
            Location spot = at.clone().add(Math.cos(angle) * 1.2, 0.2, Math.sin(angle) * 1.2);
            try {
                CaveSpider spider = at.getWorld().spawn(spot, CaveSpider.class);

                // Health Boost raises the MAXIMUM only; without the setHealth below the spider stands
                // at 12 of 28 and the boost buys nothing.
                spider.addPotionEffect(new PotionEffect(PotionEffectType.HEALTH_BOOST,
                        PotionEffect.INFINITE_DURATION, amplifier, false, false, false));
                AttributeInstance maxHealth = spider.getAttribute(Attribute.MAX_HEALTH);
                if (maxHealth != null) spider.setHealth(maxHealth.getValue());

                spider.getPersistentDataContainer().set(
                        SPIDER_OWNER, PersistentDataType.STRING, ownerId.toString());
                spider.setRemoveWhenFarAway(true);
                spider.setCanPickupItems(false);
                spider.customName(Component.text(owner.getName() + "'s Brood", HexColors.ARANEA));
                spider.setCustomNameVisible(false);

                fresh.add(spider.getUniqueId());
                mine.add(spider.getUniqueId());
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                        "Aranea mode 'infestation' failed for " + owner.getName(), e);
            }
        }

        // A mid-flight summon drops its brood from whatever height the arrow was at, which is one of
        // the mode's better uses. Without this grace it kills its own spiders on landing.
        int grace = integer("infestation", "fall-grace-ticks", SPIDER_FALL_GRACE_TICKS);
        if (grace > 0) {
            for (UUID sid : fresh) spiderFallGrace.put(sid, System.currentTimeMillis() + grace * 50L);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (UUID sid : fresh) {
                despawnSpider(sid);
                List<UUID> list = spiders.get(ownerId);
                if (list != null) list.remove(sid);
            }
            List<UUID> list = spiders.get(ownerId);
            if (list != null && list.isEmpty()) spiders.remove(ownerId);
        }, lifetime * 20L);

        safeVfx(() -> {
            HexShapes.expandingRings(at, 2.0, 2, 2, HexPalette.ARANEA);
            at.getWorld().spawnParticle(Particle.ITEM, at, 20, 0.4, 0.4, 0.4, 0.0,
                    new ItemStack(Material.COBWEB));
            // Four spiders appearing should be loud, and audible to whoever they are appearing next to.
            AbilitySounds.note(at, Sound.ENTITY_SPIDER_AMBIENT, 1.0f, 0.7f);
            AbilitySounds.note(at, Sound.BLOCK_WOOL_BREAK, 0.8f, 1.4f);
        });

        owner.sendMessage(Glyphs.statusLine("Infestation", HexColors.ARANEA,
                Component.text(fresh.size() + " hatched", NamedTextColor.GRAY)));
    }

    /** @return the owner recorded on a summoned spider, or {@code null} if it is not one of ours. */
    private static UUID readSpiderOwner(Entity entity) {
        String raw = entity.getPersistentDataContainer().get(SPIDER_OWNER, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    /**
     * Keeps a summoned spider off its owner and off anyone the owner trusts.
     *
     * <p>Non-player targets are cancelled outright, so the brood ignores mobs and animals entirely.
     * That is deliberate: letting them fight mobs would make Infestation a mob grinder on top of a
     * combat tool.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSpiderTarget(EntityTargetLivingEntityEvent event) {
        if (!(event.getEntity() instanceof CaveSpider spider)) return;
        UUID ownerId = readSpiderOwner(spider);
        if (ownerId == null) return;   // a wild cave spider: leave vanilla alone

        try {
            if (!(event.getTarget() instanceof Player target)) {
                event.setCancelled(true);
                return;
            }
            if (target.getUniqueId().equals(ownerId)) {
                event.setCancelled(true);
                return;
            }
            if (!huntable(ownerId, target)) event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea mode 'infestation' targeting failed", e);
        }
    }

    /**
     * The damage half of the same rule.
     *
     * <p>Cancelling the target event alone is not enough: a cancelled target can be re-acquired on the
     * very next tick, so a spider that brushes its owner would still land hits between rejections.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSpiderDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof CaveSpider spider)) return;
        UUID ownerId = readSpiderOwner(spider);
        if (ownerId == null) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        try {
            if (victim.getUniqueId().equals(ownerId) || !huntable(ownerId, victim)) {
                event.setCancelled(true);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea mode 'infestation' damage guard failed", e);
        }
    }

    /** A summoned spider must survive the drop from a mid-air summon. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpiderFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof CaveSpider spider)) return;
        Long until = spiderFallGrace.get(spider.getUniqueId());
        if (until == null) return;
        if (System.currentTimeMillis() > until) {
            spiderFallGrace.remove(spider.getUniqueId());
            return;
        }
        event.setCancelled(true);
    }

    /**
     * Suppresses drops and XP from summoned spiders.
     *
     * <p>Four spiders per charge, repeatable, is otherwise an unlimited source of string and
     * experience — a farm rather than an ability. On by default for that reason.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSpiderDeath(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        UUID ownerId = readSpiderOwner(dead);
        if (ownerId == null) return;

        try {
            forgetSpider(ownerId, dead.getUniqueId());
            if (!flag("infestation", "suppress-drops", true)) return;
            event.getDrops().clear();
            event.setDroppedExp(0);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea mode 'infestation' death handling failed", e);
        }
    }

    /** @return whether the owner is allowed to set their brood on this player. */
    private boolean huntable(UUID ownerId, Player candidate) {
        if (candidate.getUniqueId().equals(ownerId)) return false;
        if (candidate.getGameMode() == GameMode.CREATIVE
                || candidate.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null) return true;   // owner offline: their spiders are on their way out anyway
        Trust trust = Trust.get();
        return trust == null || trust.canHarm(owner, candidate);
    }

    /**
     * Pushes idle spiders onto nearby enemies.
     *
     * <p>Vanilla cave spider aggro is short-ranged and they mill about otherwise, which reads as the
     * ability having done nothing.
     */
    private void startSpiderSeek() {
        spiderTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (spiders.isEmpty()) return;
            try {
                double range = num("infestation", "seek-range", SPIDER_SEEK_RANGE);
                for (Map.Entry<UUID, List<UUID>> entry : new HashMap<>(spiders).entrySet()) {
                    UUID ownerId = entry.getKey();
                    for (UUID sid : new ArrayList<>(entry.getValue())) {
                        Entity entity = Bukkit.getEntity(sid);
                        if (!(entity instanceof CaveSpider spider) || !spider.isValid()) {
                            forgetSpider(ownerId, sid);
                            continue;
                        }
                        if (spider.getTarget() != null && spider.getTarget().isValid()) continue;

                        Player nearest = null;
                        double best = range * range;
                        for (Player candidate : spider.getWorld().getPlayers()) {
                            if (!huntable(ownerId, candidate)) continue;
                            double d2 = candidate.getLocation().distanceSquared(spider.getLocation());
                            if (d2 < best) {
                                best = d2;
                                nearest = candidate;
                            }
                        }
                        if (nearest != null) spider.setTarget(nearest);
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Aranea mode 'infestation' seek failed", e);
            }
        }, 20L, 20L);
    }

    /** Drops one spider from an owner's list, tidying the owner entry when it empties. */
    private void forgetSpider(UUID ownerId, UUID spiderId) {
        spiderFallGrace.remove(spiderId);
        List<UUID> list = spiders.get(ownerId);
        if (list == null) return;
        list.remove(spiderId);
        if (list.isEmpty()) spiders.remove(ownerId);
    }

    /** Removes one spider with a puff, so the effect ending is visible rather than silent. */
    private void despawnSpider(UUID spiderId) {
        spiderFallGrace.remove(spiderId);
        try {
            Entity entity = Bukkit.getEntity(spiderId);
            if (entity == null || !entity.isValid()) return;
            Location at = entity.getLocation();
            entity.remove();
            safeVfx(() -> {
                if (!VfxBudget.tryGlobal()) return;
                at.getWorld().spawnParticle(Particle.DUST, at.add(0, 0.4, 0), 12, 0.3, 0.3, 0.3, 0.0,
                        HexPalette.ARANEA.dust(1.0f));
            });
        } catch (Exception e) {
            plugin.getLogger().warning("Aranea: could not despawn spider " + spiderId
                    + " (" + e.getMessage() + ")");
        }
    }

    /** Removes every spider belonging to one owner. */
    private void despawnSpiders(UUID ownerId) {
        List<UUID> list = spiders.remove(ownerId);
        if (list == null) return;
        for (UUID sid : list) despawnSpider(sid);
    }

    /**
     * Reaps summoned spiders left behind by a hard kill.
     *
     * <p>They carry {@link #SPIDER_OWNER} and no despawn timer of their own, so nothing else in the
     * server would ever remove them. Scans loaded chunks only — an unloaded one cannot hold a ticking
     * mob, and it will be swept when it loads if this runs again.
     */
    private void sweepStraySpiders() {
        int removed = 0;
        try {
            for (World world : plugin.getServer().getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    for (Entity entity : chunk.getEntities()) {
                        if (!(entity instanceof CaveSpider)) continue;
                        if (readSpiderOwner(entity) == null) continue;
                        entity.remove();
                        removed++;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea spider sweep failed", e);
        }
        if (removed > 0) {
            plugin.getLogger().info("Aranea: reaped " + removed + " orphaned summoned spider(s).");
        }
    }

    // ==============================================================================================
    //  Hollow Bones
    // ==============================================================================================

    /**
     * Throws the wielder further than they should go.
     *
     * <p>Paper's {@code io.papermc.paper.event.entity.EntityKnockbackEvent}, not the Bukkit class of
     * the same name — that one is deprecated for removal and exposes neither {@code setKnockback}
     * nor a cause, so it cannot do this at all.
     *
     * <p>Scaling the event is preferred over a negative {@code KNOCKBACK_RESISTANCE} modifier: the
     * attribute's documented range starts at 0.0, so a negative value may simply be clamped away and
     * the curse would silently do nothing. The attribute path is still available behind
     * {@code use-attribute}, for a server that verifies it works.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        try {
            boolean explosion = event.getCause() == EntityKnockbackEvent.Cause.EXPLOSION;
            double multiplier = passives.knockbackMultiplier(player, explosion);
            if (Math.abs(multiplier - 1.0) < 1.0E-9) return;
            event.setKnockback(event.getKnockback().multiply(multiplier));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aranea curse 'hollow_bones' failed for " + player.getName(), e);
        }
    }

    // ==============================================================================================
    //  Lifecycle
    // ==============================================================================================

    /**
     * Expires arrows that will never land.
     *
     * <p>The leak this exists for is untracked entries, not the arrows themselves — Minecraft removes a
     * stray arrow on its own, but the map entry keyed by its UUID would sit there forever. An armed
     * arrow that expires costs its charge, which was already spent at the moment of firing, so nothing
     * needs refunding here.
     */
    private void startSweep() {
        sweepTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (liveArrows.isEmpty()) return;
            try {
                int lifetime = integer("charge", "arrow-lifetime-ticks", ARROW_LIFETIME_TICKS);
                for (UUID arrowId : new ArrayList<>(liveArrows.keySet())) {
                    Entity entity = Bukkit.getEntity(arrowId);
                    if (entity == null || entity.isDead() || !entity.isValid()
                            || entity.getTicksLived() > lifetime) {
                        liveArrows.remove(arrowId);
                        if (entity != null && entity.isValid()) entity.remove();
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Aranea feature 'arrow sweep' failed", e);
            }
        }, 20L, 20L);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadPlayer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Already written through to PDC on every change; this only drops the in-memory copy.
        UUID id = event.getPlayer().getUniqueId();
        charge.remove(id);
        mode.remove(id);
        noFallDamage.remove(id);
        cancelGrapple(id);      // a pull whose player has left would tick forever against a null
        clearArmedTarget(id, false);  // a leaked mark leaves a cobweb display in the world for good
        endSnare(id, true);     // ...and a leaked snare leaves someone rooted with no way out
        despawnSpiders(id);     // ...and a leaked brood is hostile mobs that never despawn
        passives.clearPlayer(id);  // ...and a leaked attribute modifier survives the relog
    }

    /** Death resets the charge. The selected mode is a preference and survives. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        cancelGrapple(id);
        clearArmedTarget(id, false);
        endSnare(id, false);   // death clears potion effects already
        despawnSpiders(id);
        passives.clearPlayer(id);
        guarded("death-reset", player, () -> setCharge(player, 0));
    }

    /** A mark in another world can never be reached, so it is dropped rather than left to expire. */
    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        cancelGrapple(id);
        clearArmedTarget(id, false);
        passives.clearPlayer(id);
    }

    /** Cancels every scheduled task this hex owns. Called from {@code AraneaHex.onDisable()}. */
    public void shutdown() {
        try {
            if (sweepTask != null) {
                sweepTask.cancel();
                sweepTask = null;
            }
            for (UUID id : new ArrayList<>(activeGrapples.keySet())) {
                cancelGrapple(id);
            }
            for (UUID id : new ArrayList<>(armedTargets.keySet())) {
                clearArmedTarget(id, false);
            }
            for (UUID id : new ArrayList<>(snared.keySet())) {
                endSnare(id, true);
            }
            // Belt and braces: an anchor whose snare entry was already dropped would otherwise keep
            // teleporting its player for the life of the server.
            for (UUID id : new ArrayList<>(snareAnchors.keySet())) {
                cancelSnareAnchor(id);
            }
            for (UUID id : new ArrayList<>(spiders.keySet())) {
                despawnSpiders(id);
            }
            if (spiderTask != null) {
                spiderTask.cancel();
                spiderTask = null;
            }
            passives.shutdown(plugin.getServer());
            liveArrows.clear();
            noFallDamage.clear();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea shutdown failed", e);
        }
    }
}
