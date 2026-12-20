package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.event.HexAbilityCastEvent;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.TreeType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Creaking;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockReceiveGameEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Pallor, the "Heart of the Creaking": the Creaking's own rules turned into a weapon.
 *
 * <p>Quick while unobserved, slowed while stared at, and able to inflict that same stillness on
 * others. The whole hex turns on one question asked repeatedly: is anyone looking at you.
 *
 * <p><b>The answer now has three states, not two.</b> Watched costs you Slowness, unwatched pays
 * Speed, and <b>being invisible counts as unwatched however many people are staring</b>, which is
 * what ties the movement state to the two new passives: hostile mobs cannot see the holder at all,
 * and none of the holder's potion effects show particles, so an invisible Pallor holder is genuinely
 * invisible rather than a cloud of swirls.
 *
 * <p><b>Sprinting is deliberately still allowed while watched.</b> Cancelling the sprint toggle as
 * well as applying Slowness made being looked at a near-total shutdown of a hex whose entire
 * identity is movement.
 *
 * <p><b>Two things here write state that outlives a tick</b> and so have explicit teardown on quit,
 * death, world change and disable: a placed {@code CREAKING_HEART}, which is a real block in the
 * world, and the sessions behind Rootbound, Stare-down and the Resin Heart channel.
 */
public class PallorHexListener implements Listener {

    /** Marks an axe the Pallor hex has been forged onto. */
    public static final NamespacedKey hasPallorHexKey = new NamespacedKey("hexed", "has_pallor_hex");
    /** Tags a Creaking Heart block we placed, so a natural one is never consumed. */
    private static final NamespacedKey HEART_OWNER = new NamespacedKey("hexedalpha", "pallor_heart");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long ROOTBOUND_COOLDOWN_MS = 45_000;
    /** Five minutes, and it starts when the heart is PLACED rather than when the channel begins. */
    public static final long RESIN_HEART_COOLDOWN_MS = 300_000;
    public static final long STARE_DOWN_COOLDOWN_MS = 90_000;

    // --- Observed: one state, two sides ---
    private static final int CHECK_INTERVAL_TICKS = 5;
    private static final double WATCH_RANGE = 32.0;
    private static final double WATCH_CONE_DEGREES = 35.0;
    private static final int WATCHED_SLOWNESS_AMPLIFIER = 0;
    private static final int UNWATCHED_SPEED_AMPLIFIER = 1;

    // --- Rootbound ---
    private static final double ROOTBOUND_RANGE = 16.0;
    private static final int ROOTBOUND_BASE_SECONDS = 3;
    private static final int ROOTBOUND_SECONDS_PER_HIT = 1;
    private static final int ROOTBOUND_MAX_EXTENSIONS = 5;

    // --- Resin Heart ---
    private static final double HEART_PLACE_RANGE = 5.0;
    private static final int HEART_DURATION_SECONDS = 120;
    private static final int HEART_CHANNEL_SECONDS = 25;
    private static final double HEART_MAX_MOVE = 1.5;
    private static final int HEART_INTERRUPT_COOLDOWN_SECONDS = 30;
    private static final double HEART_REVIVE_HEALTH = 8.0;

    // --- Stare-down ---
    private static final int STARE_MAX_SECONDS = 10;
    private static final double STARE_RANGE = 24.0;
    private static final double STARE_CONE_DEGREES = 12.0;
    private static final double STARE_BREAK_CONE_DEGREES = 20.0;
    private static final double STARE_DAMAGE_REDUCTION = 0.5;

    // --- Pale Grove ---
    private static final int GROW_COOLDOWN_SECONDS = 10;

    private static final long DOUBLE_SNEAK_MS = 400;
    /** A sneak this soon after a stare begins is the second tap of the gesture, not a cancel. */
    private static final long STARE_CANCEL_GRACE_MS = 600;

    private static PallorHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Holders currently unseen or invisible, recomputed every check interval. */
    private final Set<UUID> unwatched = new HashSet<>();
    /** Holders currently being watched, which is the cursed side of the same state. */
    private final Set<UUID> observed = new HashSet<>();
    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Rooted entity -> the session holding it. */
    private final Map<UUID, PallorRootSession> roots = new HashMap<>();
    /** Holder -> their stare, which freezes both ends. */
    private final Map<UUID, PallorStareSession> stares = new HashMap<>();
    /** Holder -> the Resin Heart they are growing. */
    private final Map<UUID, PallorHeartChannelSession> channels = new HashMap<>();
    /** Holder -> when their stare began, for the cancel grace. */
    private final Map<UUID, Long> stareStarted = new HashMap<>();
    /** Holder -> their placed heart. One each. */
    private final Map<UUID, Location> hearts = new HashMap<>();
    /** Holder -> when their heart expires. */
    private final Map<UUID, Long> heartExpiry = new HashMap<>();
    /** Holder -> when they may next force-grow a sapling. */
    private final Map<UUID, Long> nextGrow = new HashMap<>();
    /** Everyone currently holding the axe, refreshed by the watch pass. */
    private final Set<UUID> holders = new HashSet<>();

    /** Unnoticed and Hidden Effects, registered from here so Pallor is wired up in one place. */
    private final PallorPassives passives;

    private BukkitTask watchTask;

    public PallorHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        this.passives = new PallorPassives(plugin);
        plugin.getServer().getPluginManager().registerEvents(passives, plugin);
        registerInvokers();
        startTasks();
    }

    public static PallorHexListener getInstance() {
        return instance;
    }

    public static boolean isPallorHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasPallorHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isPallorHexed(player.getInventory().getItemInMainHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("pallor");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("pallor")) return false;
        return cfg.flag("pallor", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("pallor", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("pallor", ability, key, def);
    }

    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("pallor", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("pallor", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Heart of the Creaking", HexColors.PALLOR,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private void sendRegionDenied(Player player) {
        player.sendMessage(deny("the pale wood will not take root here"));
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
            plugin.getLogger().warning("Pallor VFX error (ignored): " + e.getMessage());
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
                    "Pallor feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Unwatched + Observed: the one question this hex turns on
    // ==============================================================================================

    /**
     * @return every enemy player looking at {@code holder} within {@code range}
     *
     * <p>Shared by the passive and the curse, which ask the same question at two different distances.
     * Both need line of sight, which {@link LookUtil} enforces: a cone test alone would count someone
     * staring at a wall with the holder behind it.
     */
    private List<Player> watchers(Player holder, double range, double cone) {
        return LookUtil.lookedAtBy(holder, range, cone, viewer -> {
            if (viewer.getGameMode() == GameMode.SPECTATOR) return false;
            Trust trust = Trust.get();
            // A trusted ally watching you is not a threat, so they do not break Unwatched.
            return trust == null || trust.canHarm(viewer, holder);
        });
    }

    /**
     * Refreshes one player's watched state and applies whichever side of it is live.
     *
     * <p><b>One range and one cone now, not two.</b> The passive used to ask "is anyone within 32
     * blocks looking at me" and the curse "is anyone within 10", which meant a band between the two
     * where the holder was neither quick nor slowed, for no reason a player could ever discover. It
     * is one question with two answers.
     *
     * <p><b>The two sides are still gated separately, and that is the whole reason for the
     * parameter.</b> The Speed is a passive and travels to a bonded partner; the Slowness is the
     * curse and does not. Handing a borrower the slowness along with the speed is the one thing the
     * brief rules out.
     *
     * <p><b>Invisibility beats being looked at.</b> Someone staring straight at an invisible holder
     * cannot see them, so the holder counts as unwatched. That is what makes the movement state and
     * the two new passives one idea rather than three: Hidden Effects keeps the invisibility real,
     * and this turns it into speed.
     *
     * @param applyCurse whether to resolve the watched side too. False for a borrower.
     */
    private void tickWatched(Player player, boolean applyCurse) {
        UUID id = player.getUniqueId();
        if (!featureOn("observed")) {
            unwatched.remove(id);
            observed.remove(id);
            return;
        }

        double range = num("observed", "watch-range", WATCH_RANGE);
        double cone = num("observed", "watch-cone-degrees", WATCH_CONE_DEGREES);
        int interval = Math.max(1,
                integer("observed", "check-interval-ticks", CHECK_INTERVAL_TICKS));
        // Three intervals, so the effect survives one missed pass and then falls off by itself when
        // the axe is put away, rather than needing to be hunted down and removed.
        int duration = interval * 3;

        boolean hidden = isInvisible(player) || watchers(player, range, cone).isEmpty();

        if (hidden) {
            unwatched.add(id);
            observed.remove(id);
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, duration,
                    integer("observed", "unwatched-speed-amplifier", UNWATCHED_SPEED_AMPLIFIER),
                    true, false, false));
            return;
        }

        unwatched.remove(id);
        if (!applyCurse) {
            // A borrower is never cursed. Drop any stale entry so someone who was watched while
            // holding Pallor and is now merely borrowing it does not stay slowed.
            observed.remove(id);
            return;
        }

        boolean was = observed.add(id);
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, duration,
                integer("observed", "watched-slowness-amplifier", WATCHED_SLOWNESS_AMPLIFIER),
                true, false, false));
        // THE SPRINT LOCK IS GONE. Slowness and a cancelled sprint toggle together were a near-total
        // shutdown of a hex whose whole identity is movement, and the two read as one punishment.
        if (was) {
            safeVfx(() -> AbilitySounds.note(player, Sound.ENTITY_CREAKING_ACTIVATE, 0.4f, 1.3f));
        }
    }

    /**
     * @return whether the holder cannot be seen at all
     *
     * <p>Both halves are checked because they are different things: the potion is an effect a player
     * drank, and the entity flag is what {@code Visibility} and other plugins set directly.
     */
    private static boolean isInvisible(Player player) {
        try {
            return player.isInvisible() || player.hasPotionEffect(PotionEffectType.INVISIBILITY);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** @return whether the holder is currently unobserved, for the damage bonus. */
    public boolean isUnwatched(Player player) {
        return player != null && unwatched.contains(player.getUniqueId());
    }

    /**
     * The action-bar marker: an open eye when watched, a closed one when not.
     *
     * <p><b>Never</b> carries a font of its own, since the display pins the whole line after
     * appending this. Symbols are config-driven for the same reason every other marker's is: a
     * codepoint that renders as a box under the server's pack looks exactly like a bug.
     */
    public Component buildWatchIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("observed")) return Component.empty();

        HexConfig cfg = HexConfig.get();
        boolean hidden = unwatched.contains(player.getUniqueId());
        String open = cfg == null ? "◉" : cfg.string("pallor", "observed", "symbol-watched", "◉");
        String shut = cfg == null ? "—" : cfg.string("pallor", "observed", "symbol-unwatched", "─");

        return Component.text((hidden ? shut : open) + " ", HexColors.PALLOR)
                .append(Glyphs.name(hidden ? "Unwatched" : "Watched", HexColors.PALLOR));
    }

    /**
     * The countdown shown to whoever this hex is holding still, and to the holder holding them.
     *
     * <p>Composed here and sent by {@code HexCooldownDisplay}, which is the only action-bar writer in
     * the plugin. That matters more than usual here: a rooted or stared-down player may hold no hex
     * at all, so this is one of the two things the display will send to a non-holder, and a second
     * writer would race it and leave the two lines flickering against each other. Augurium's marks
     * take the same route for the same reason.
     */
    public Component buildRestraintIndicator(Player player) {
        if (player == null || !hexOn()) return Component.empty();
        UUID id = player.getUniqueId();

        PallorRootSession rooted = roots.get(id);
        if (rooted != null && rooted.isActive()) {
            return Component.text("Rooted " + tenths(rooted.ticksRemaining()) + "s",
                    HexColors.PALLOR);
        }
        for (PallorRootSession session : roots.values()) {
            if (!session.isActive() || !id.equals(session.holderId())) continue;
            return Component.text("Roots " + tenths(session.ticksRemaining()) + "s  "
                    + session.extensionsUsed() + "/" + session.maxExtensions(), HexColors.PALLOR);
        }
        for (PallorStareSession stare : stares.values()) {
            if (!stare.holds(id)) continue;
            return Component.text("Stared down " + tenths(stare.ticksRemaining()) + "s",
                    HexColors.PALLOR);
        }
        return Component.empty();
    }

    /** Ticks as seconds to one decimal, because "Rooted 2.4s" is the brief's own wording. */
    private static String tenths(int ticks) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0, ticks) / 20.0);
    }

    /**
     * The holder's blows feed their own root, and may earn a mob's grudge.
     *
     * <p><b>The Unwatched damage bonus is gone, and that fixed the root.</b> The extension used to be
     * called from the end of this handler, below an early return for any holder who was not
     * Unwatched. Hitting someone you have rooted is exactly the moment they are looking at you, so
     * the roots in practice never grew at all. Nothing is conditional on the watched state here now.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!hexOn()) return;

            // Dealing damage ends a heart channel, whatever it was dealt with and whoever it hit.
            interruptChannel(player.getUniqueId(), "you struck something");

            EntityDamageEvent.DamageCause cause = event.getCause();
            if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                return;
            }
            if (!holdsHex(player)) return;

            // Only consulted when `retaliate` is on; with it off a struck mob still cannot see them.
            passives.noteRetaliation(event.getEntity());

            PallorRootSession root = roots.get(event.getEntity().getUniqueId());
            if (root != null && root.isActive()) root.feed(player);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor melee hook failed", e);
        }
    }

    /**
     * Half damage to anyone a stare is holding, and any hit ends a heart channel.
     *
     * <p>The reduction is applied to the event's base damage on a genuine vanilla damage event, so
     * armour and resistance still resolve on top of it in the usual order. It is deliberately not
     * done with {@code DamageModifier}, which is deprecated in this Paper version and throws.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent event) {
        try {
            UUID id = event.getEntity().getUniqueId();
            interruptChannel(id, "you were hit");

            if (!hexOn() || !featureOn("stare_down")) return;
            for (PallorStareSession stare : stares.values()) {
                if (!stare.holds(id)) continue;
                double reduction = num("stare_down", "damage-reduction", STARE_DAMAGE_REDUCTION);
                reduction = Math.max(0.0, Math.min(1.0, reduction));
                if (reduction <= 0) return;
                event.setDamage(event.getDamage() * (1.0 - reduction));
                return;
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor damage hook failed", e);
        }
    }

    /**
     * Casting anything ends a heart channel.
     *
     * <p>{@code HexAbilityCastEvent} fires from {@code CooldownManager.start}, so this covers every
     * hex rather than only this one. The heart's own key is skipped: by the time its cooldown starts
     * the channel has already completed, and interrupting it then would delete the heart it just
     * grew.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAbilityCast(HexAbilityCastEvent event) {
        try {
            if (event.getPlayer() == null) return;
            if ("resin_heart".equals(event.getAbilityKey())) return;
            interruptChannel(event.getPlayer().getUniqueId(), "you cast something");
        } catch (Exception ignored) {
            // Never let an observer break someone else's cast.
        }
    }

    /**
     * With {@code block-actions} on, a rooted target cannot swing either.
     *
     * <p>Off by default, because a root that also disarms is a stun, and the brief wants someone who
     * can still fight back from where they stand.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onRootedAttack(EntityDamageByEntityEvent event) {
        try {
            PallorRootSession root = roots.get(event.getDamager().getUniqueId());
            if (root != null && root.isActive() && root.blocksActions()) event.setCancelled(true);
        } catch (Exception ignored) {
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> roots, <b>sneak + F</b> plants the heart. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("resin_heart", player, () -> castResinHeart(player));
        } else {
            guarded("rootbound", player, () -> castRootbound(player));
        }
    }

    /** Double sneak begins a stare-down. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("stare_down", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("stare_down", player, () -> castStareDown(player));
    }

    // ==============================================================================================
    //  Rootbound
    // ==============================================================================================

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
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("rootbound",
                (borrower, scale) -> {
                    castRootbound(borrower, true);
                    return true;
                });
    }

    private void castRootbound(Player caster) {
        castRootbound(caster, false);
    }

    private void castRootbound(Player caster, boolean borrowed) {
        if (!featureOn("rootbound")) return;
        if (!borrowed && cooldowns != null && cooldowns.isActive(caster, "rootbound")) {
            AbilityFeedback.denyCooldown(caster, "Heart of the Creaking", "rootbound",
                    cooldowns.remainingSeconds(caster, "rootbound"));
            return;
        }

        double range = num("rootbound", "range", ROOTBOUND_RANGE);
        LivingEntity target = LookUtil.rayEntity(caster, range, 0.6, e -> isEnemy(caster, e));
        if (target == null) {
            caster.sendMessage(deny("nothing in your sight to hold"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "rootbound"));
            return;   // no cooldown started
        }
        if (!regionAllows(target.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        if (cooldowns != null) {
            if (!borrowed) cooldowns.start(caster, "rootbound", cooldownMs("rootbound", ROOTBOUND_COOLDOWN_MS));
        }

        int baseTicks = Math.max(1,
                (int) Math.round(num("rootbound", "base-seconds", ROOTBOUND_BASE_SECONDS) * 20));
        int perHit = (int) Math.round(
                num("rootbound", "seconds-per-hit", ROOTBOUND_SECONDS_PER_HIT) * 20);
        int maxExtensions = integer("rootbound", "max-extensions", ROOTBOUND_MAX_EXTENSIONS);
        boolean blockActions = flag("rootbound", "block-actions", false);

        final UUID targetId = target.getUniqueId();
        cancelRoot(targetId);   // a second cast on the same body replaces the first

        PallorRootSession session = new PallorRootSession(plugin, caster, target, baseTicks,
                perHit, maxExtensions, blockActions, () -> roots.remove(targetId));
        roots.put(targetId, session);

        caster.sendMessage(Glyphs.statusLine("Rootbound", HexColors.PALLOR,
                Component.text("held for " + (baseTicks / 20.0) + "s, up to "
                        + maxExtensions + " more from your hits", NamedTextColor.GRAY)));
        if (target instanceof Player victim) {
            victim.sendMessage(deny("roots have you"));
        }
    }

    /** Releases a rooted entity. Idempotent, and the only place a root is ended from outside. */
    private void cancelRoot(UUID id) {
        PallorRootSession session = roots.remove(id);
        if (session != null) session.stop();
    }

    // ==============================================================================================
    //  Resin Heart
    // ==============================================================================================

    /**
     * Starts the channel that grows a Creaking Heart.
     *
     * <p><b>Pressing again cancels.</b> A 25 second commitment with no way out would be worse than
     * no ability, since the holder may simply have changed their mind about fighting here.
     */
    private void castResinHeart(Player caster) {
        if (!featureOn("resin_heart")) return;
        UUID casterId = caster.getUniqueId();

        PallorHeartChannelSession live = channels.get(casterId);
        if (live != null && live.isActive()) {
            live.interrupt("you let it go");
            return;
        }
        if (cooldowns != null && cooldowns.isActive(caster, "resin_heart")) {
            AbilityFeedback.denyCooldown(caster, "Heart of the Creaking", "resin_heart",
                    cooldowns.remainingSeconds(caster, "resin_heart"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        int channelTicks = Math.max(1, (int) Math.round(
                num("resin_heart", "channel-seconds", HEART_CHANNEL_SECONDS) * 20));
        double maxMove = num("resin_heart", "max-move", HEART_MAX_MOVE);

        channels.put(casterId, new PallorHeartChannelSession(plugin, caster, channelTicks, maxMove,
                this::placeHeart, reason -> channelInterrupted(casterId, reason)));

        caster.sendMessage(Glyphs.statusLine("Resin Heart", HexColors.PALLOR,
                Component.text("growing for " + (channelTicks / 20) + "s: no blows given or taken, "
                        + "no casting, stay where you are", NamedTextColor.GRAY)));
    }

    /**
     * An interrupted channel: no heart, and a short lockout.
     *
     * <p>The short cooldown matters. Without it a holder could re-start the channel the instant it
     * broke, which would make every interrupt a free retry and the whole window of vulnerability
     * decorative.
     */
    private void channelInterrupted(UUID casterId, String reason) {
        channels.remove(casterId);
        Player caster = Bukkit.getPlayer(casterId);
        if (caster == null || !caster.isOnline()) return;
        if (cooldowns != null) {
            cooldowns.start(caster, "resin_heart", integer("resin_heart",
                    "interrupt-cooldown-seconds", HEART_INTERRUPT_COOLDOWN_SECONDS) * 1000L);
        }
        caster.sendMessage(deny("the heart did not take: " + reason));
    }

    /** @return the live channel for the action bar and the interrupts to find. */
    private void interruptChannel(UUID id, String reason) {
        PallorHeartChannelSession session = channels.get(id);
        if (session != null && session.isActive()) session.interrupt(reason);
    }

    /**
     * Plants the real Creaking Heart, once the channel has finished.
     *
     * <p>The heart is a genuine block, so it is tracked and reverted on expiry, quit, death and
     * disable; a leaked one would sit there spawning Creakings forever.
     *
     * <p><b>The cooldown starts here</b>, not when the channel began, so the five minutes are five
     * minutes of having had a checkpoint rather than of having tried for one.
     */
    private void placeHeart(Player caster) {
        channels.remove(caster.getUniqueId());
        if (!featureOn("resin_heart")) return;

        double range = num("resin_heart", "place-range", HEART_PLACE_RANGE);
        Block target = caster.getTargetBlockExact((int) Math.ceil(range));
        if (target == null) {
            caster.sendMessage(deny("nowhere to set it"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "resin_heart"));
            return;
        }

        // Only ever into air, and only where terrain edits are allowed.
        Block spot = target.getRelative(BlockFace.UP);
        if (spot.getType() != Material.AIR && spot.getType() != Material.CAVE_AIR) {
            caster.sendMessage(deny("no room above that block"));
            return;
        }
        if (!regionAllows(spot.getLocation())) {
            sendRegionDenied(caster);
            return;
        }
        RegionGuard guard = RegionGuard.get();
        if (guard != null && !guard.canModifyTerrain(caster, spot.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        UUID id = caster.getUniqueId();
        clearHeart(id);   // one per player: planting again replaces

        try {
            spot.setType(Material.CREAKING_HEART, false);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Pallor 'resin_heart' could not place for " + caster.getName(), e);
            return;
        }

        // Only now: a channel that ran its 25 seconds and then could not place the block has cost
        // the holder the window, and charging them the full five minutes for it as well would be
        // charging twice for one failure.
        if (cooldowns != null) {
            cooldowns.start(caster, "resin_heart", cooldownMs("resin_heart", RESIN_HEART_COOLDOWN_MS));
        }

        Location at = spot.getLocation();
        hearts.put(id, at);
        int seconds = integer("resin_heart", "duration-seconds", HEART_DURATION_SECONDS);
        heartExpiry.put(id, System.currentTimeMillis() + seconds * 1000L);

        safeVfx(() -> {
            HexShapes.pillar(at.clone().add(0.5, 1.0, 0.5), 2.0, HexPalette.PALLOR, VfxLevel.MAJOR);
            AbilitySounds.note(at, Sound.BLOCK_CREAKING_HEART_IDLE, 1.0f, 0.7f);
        });

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            // Only clear it if it is still the same heart: a replant already cleaned the old one.
            Location still = hearts.get(id);
            if (still != null && still.equals(at)) clearHeart(id);
        }, seconds * 20L);

        caster.sendMessage(Glyphs.statusLine("Resin Heart", HexColors.PALLOR,
                Component.text("planted for " + seconds + "s", NamedTextColor.GRAY)));
    }

    /**
     * Catches a fatal blow and sends the holder back to their heart.
     *
     * <p><b>Implemented on the damage event, not on {@code PlayerDeathEvent}.</b> That event is not
     * cancellable: by the time it fires the player is already dead. Cancelling the damage that would
     * have killed them is also what puts this <i>before</i> a totem, since vanilla only pops a totem
     * while actually applying lethal damage, so the holder keeps theirs. The void is excluded because
     * teleporting out of it is a different problem and cancelling void damage strands players.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethalDamage(EntityDamageEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID) return;
            if (!hexOn() || !featureOn("resin_heart")) return;

            UUID id = player.getUniqueId();
            Location heart = hearts.get(id);
            if (heart == null) return;
            Long expiry = heartExpiry.get(id);
            if (expiry == null || System.currentTimeMillis() >= expiry) {
                clearHeart(id);
                return;
            }
            if (event.getFinalDamage() < player.getHealth()) return;   // survivable
            if (heart.getWorld() == null || !heart.getWorld().equals(player.getWorld())) return;

            Location safe = findSafe(heart);
            if (safe == null) return;   // nowhere to land: let the death happen rather than clip them

            event.setCancelled(true);
            player.setHealth(Math.max(1.0,
                    Math.min(num("resin_heart", "revive-health", HEART_REVIVE_HEALTH),
                            player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null
                                    ? 20.0
                                    : player.getAttribute(
                                            org.bukkit.attribute.Attribute.MAX_HEALTH).getValue())));
            player.setFireTicks(0);
            player.teleport(safe);
            clearHeart(id);

            safeVfx(() -> {
                HexShapes.burst(safe.clone().add(0, 1, 0), HexPalette.PALLOR, 24, 0.5, 0.1,
                        VfxLevel.MAJOR);
                AbilitySounds.note(safe, Sound.BLOCK_CREAKING_HEART_BREAK, 1.0f, 0.8f);
            });
            player.sendMessage(deny("the heart broke in your place"));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor 'resin_heart' revive failed", e);
        }
    }

    /** @return a standable spot at or above {@code where}, block-centred, or {@code null}. */
    private Location findSafe(Location where) {
        for (int up = 0; up <= 2; up++) {
            Location candidate = where.clone().add(0, up, 0);
            if (!candidate.getBlock().getType().isSolid()
                    && !candidate.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
                // Block-centred: a player hitbox is 0.6 wide, so a corner can leave them in a wall.
                return new Location(candidate.getWorld(),
                        candidate.getBlockX() + 0.5, candidate.getY(), candidate.getBlockZ() + 0.5,
                        where.getYaw(), where.getPitch());
            }
        }
        return null;
    }

    private void clearHeart(UUID id) {
        Location at = hearts.remove(id);
        heartExpiry.remove(id);
        if (at == null) return;
        try {
            Block block = at.getBlock();
            // Only clear a block that is still a heart: someone may have broken or replaced it.
            if (block.getType() == Material.CREAKING_HEART) block.setType(Material.AIR, false);
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor: could not revert a Creaking Heart at " + at
                    + " (" + e.getMessage() + ")");
        }
    }

    /**
     * Keeps a planted heart from doing its vanilla job of spawning Creakings.
     *
     * <p>The ability is a checkpoint, not a mob spawner, and a player who plants one in their base
     * should not come back to a pack of Creakings.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreakingSpawn(CreatureSpawnEvent event) {
        try {
            if (!(event.getEntity() instanceof Creaking)) return;
            if (hearts.isEmpty()) return;

            Location at = event.getLocation();
            for (Location heart : hearts.values()) {
                if (heart.getWorld() == null || !heart.getWorld().equals(at.getWorld())) continue;
                // Vanilla spawns a heart's Creaking within a short radius of the block.
                if (heart.distanceSquared(at) <= 32 * 32) {
                    event.setCancelled(true);
                    return;
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor creaking-spawn block failed", e);
        }
    }

    // ==============================================================================================
    //  Stare-down
    // ==============================================================================================

    /**
     * Locks eyes with one foe: neither of you moves, and neither of you takes full damage.
     *
     * <p><b>One named target, picked once.</b> The old version swept every entity in range on a
     * timer and pinned whatever happened to be in the cone, which meant it silently held several
     * people at once and re-chose its victim mid-stare. A stare is between two people.
     */
    private void castStareDown(Player caster) {
        if (!featureOn("stare_down")) return;
        UUID casterId = caster.getUniqueId();

        PallorStareSession live = stares.get(casterId);
        if (live != null && live.isActive()) {
            // The second sneak of the gesture must not cancel the stare it just started.
            long started = stareStarted.getOrDefault(casterId, 0L);
            if (System.currentTimeMillis() - started > STARE_CANCEL_GRACE_MS) live.stop();
            return;
        }
        if (cooldowns != null && cooldowns.isActive(caster, "stare_down")) {
            AbilityFeedback.denyCooldown(caster, "Heart of the Creaking", "stare_down",
                    cooldowns.remainingSeconds(caster, "stare_down"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        double range = num("stare_down", "range", STARE_RANGE);
        double cone = num("stare_down", "cone-degrees", STARE_CONE_DEGREES);
        LivingEntity target = stareTarget(caster, range, cone);
        if (target == null) {
            caster.sendMessage(deny("no eyes meet yours"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "stare_down"));
            return;   // no cooldown started
        }

        if (cooldowns != null) {
            cooldowns.start(caster, "stare_down", cooldownMs("stare_down", STARE_DOWN_COOLDOWN_MS));
        }

        int seconds = integer("stare_down", "max-seconds", STARE_MAX_SECONDS);
        double breakCone = num("stare_down", "break-cone-degrees", STARE_BREAK_CONE_DEGREES);

        stares.put(casterId, new PallorStareSession(plugin, caster, target, seconds * 20,
                range, breakCone, true, () -> {
                    stares.remove(casterId);
                    stareStarted.remove(casterId);
                }));
        stareStarted.put(casterId, System.currentTimeMillis());

        safeVfx(() -> AbilitySounds.note(caster, Sound.ENTITY_CREAKING_ACTIVATE, 1.0f, 0.5f));
        caster.sendMessage(Glyphs.statusLine("Stare-down", HexColors.PALLOR,
                Component.text("neither of you moves for up to " + seconds + "s",
                        NamedTextColor.GRAY)));
    }

    /**
     * @return the nearest thing the holder is actually staring at, or {@code null}
     *
     * <p>Players only unless {@code allow-mobs} says otherwise: the ability is a duel, and freezing
     * yourself in place to hold a zombie still is a bad trade dressed up as an ability.
     */
    private LivingEntity stareTarget(Player caster, double range, double cone) {
        boolean allowMobs = flag("stare_down", "allow-mobs", false);
        LivingEntity best = null;
        double bestDistanceSq = Double.MAX_VALUE;
        for (Entity entity : caster.getWorld().getNearbyEntities(
                caster.getLocation(), range, range, range)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!allowMobs && !(entity instanceof Player)) continue;
            if (!isEnemy(caster, entity)) continue;
            // isLookingAt carries the line-of-sight test, so a foe behind a wall is not in your eyes.
            if (!LookUtil.isLookingAt(caster, entity, range, cone)) continue;
            double distanceSq = entity.getLocation().distanceSquared(caster.getLocation());
            if (distanceSq >= bestDistanceSq) continue;
            bestDistanceSq = distanceSq;
            best = living;
        }
        return best;
    }

    // ==============================================================================================
    //  Pale Grove
    // ==============================================================================================

    /** Right-click a pale oak sapling to grow it on the spot. */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteract(PlayerInteractEvent event) {
        try {
            if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
            // The event fires once per hand; without this the grow cooldown is consumed twice.
            if (event.getHand() != EquipmentSlot.HAND) return;
            if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;

            Player player = event.getPlayer();
            if (!holdsHex(player) || !hexOn() || !featureOn("pale_grove")) return;

            Block block = event.getClickedBlock();
            if (block == null || block.getType() != Material.PALE_OAK_SAPLING) return;

            UUID id = player.getUniqueId();
            long now = System.currentTimeMillis();
            long cd = integer("pale_grove", "grow-cooldown-seconds", GROW_COOLDOWN_SECONDS) * 1000L;
            if (now < nextGrow.getOrDefault(id, 0L)) return;

            if (!regionAllows(block.getLocation())) return;
            RegionGuard guard = RegionGuard.get();
            if (guard != null && !guard.canModifyTerrain(player, block.getLocation())) return;

            nextGrow.put(id, now + cd);
            event.setCancelled(true);

            Location at = block.getLocation();
            boolean grew;
            try {
                // generateTree replaces the sapling itself, so it is cleared first only on failure.
                grew = at.getWorld().generateTree(at, TreeType.PALE_OAK);
            } catch (Throwable t) {
                grew = false;
            }

            if (grew) {
                safeVfx(() -> {
                    HexShapes.pillar(at.clone().add(0.5, 0, 0.5), 3.0, HexPalette.PALLOR,
                            VfxLevel.CAST);
                    AbilitySounds.note(at, Sound.BLOCK_RESIN_PLACE, 1.0f, 0.8f);
                });
            } else {
                // The sapling had no room. Say so rather than silently eating the cooldown.
                nextGrow.remove(id);
                player.sendMessage(deny("no room for it to grow"));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor 'pale_grove' failed", e);
        }
    }

    /**
     * Silences the holder's footsteps while they stand on pale moss.
     *
     * <p>Game events are what sculk sensors, shriekers and Wardens listen to, so cancelling the
     * holder's step and land vibrations is what actually makes them quiet. The two events are both
     * handled because a block that listens receives {@link BlockReceiveGameEvent} while the broader
     * {@link GenericGameEvent} covers the rest.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGameEvent(GenericGameEvent event) {
        if (silencedStep(event.getEntity(), event.getEvent())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockGameEvent(BlockReceiveGameEvent event) {
        if (silencedStep(event.getEntity(), event.getEvent())) event.setCancelled(true);
    }

    private boolean silencedStep(Entity source, org.bukkit.GameEvent gameEvent) {
        try {
            if (!(source instanceof Player player)) return false;
            if (!holdsHex(player) || !hexOn() || !featureOn("pale_grove")) return false;

            if (gameEvent != org.bukkit.GameEvent.STEP && gameEvent != org.bukkit.GameEvent.HIT_GROUND) {
                return false;
            }
            Material under = player.getLocation().subtract(0, 0.1, 0).getBlock().getType();
            return under == Material.PALE_MOSS_BLOCK || under == Material.PALE_MOSS_CARPET;
        } catch (Exception ignored) {
            return false;
        }
    }

    // ==============================================================================================
    //  Tasks
    // ==============================================================================================

    /**
     * The one pass this hex needs.
     *
     * <p><b>The stare task is gone.</b> It existed because the old stare was swept from a timer; each
     * stare and each root now owns its own 1-tick session, which is both finer-grained than the old
     * 2-tick sweep and costs nothing at all when nobody is holding anyone.
     *
     * <p>It also watches for the moment someone picks the axe up, which is the only place the two new
     * passives can act retroactively: quieting the effects a player already had, and shaking off
     * whatever is already hunting them.
     */
    private void startTasks() {
        watchTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Set<UUID> nowHolding = new HashSet<>();
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    boolean held = holdsHex(player);
                    if (!PassiveShare.or(held, player, "pallor") || !hexOn()) {
                        UUID id = player.getUniqueId();
                        unwatched.remove(id);
                        observed.remove(id);
                        continue;
                    }
                    if (held) {
                        UUID id = player.getUniqueId();
                        nowHolding.add(id);
                        if (!holders.contains(id)) {
                            // Just picked it up. EntityTargetEvent only fires when a mob PICKS a
                            // target, so without this sweep anything already chasing them keeps
                            // chasing them, and effects they already had keep trailing particles.
                            passives.hideExisting(player);
                            passives.clearNearbyTargets(player);
                        }
                    }
                    tickWatched(player, held);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Pallor watch pass failed for " + player.getName(), e);
                }
            }
            // Whoever was holding it last pass and is not now has just put it away. Only worth
            // resolving when the owner has asked for the particles back; the default leaves them.
            for (UUID gone : holders) {
                if (nowHolding.contains(gone)) continue;
                Player player = Bukkit.getPlayer(gone);
                if (player != null && player.isOnline()) passives.restoreOnUnhold(player);
            }
            holders.clear();
            holders.addAll(nowHolding);
        }, CHECK_INTERVAL_TICKS, CHECK_INTERVAL_TICKS);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        clearPlayer(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // A heart in another world cannot catch a death here, and neither a stare nor a channel can
        // reach across one.
        clearHeart(id);
        endStare(id);
        interruptChannel(id, "you left the world");
    }

    /** Everything keyed to one player, from either end of every session. */
    public void clearPlayer(UUID id) {
        unwatched.remove(id);
        observed.remove(id);
        lastSneak.remove(id);
        nextGrow.remove(id);
        holders.remove(id);
        clearHeart(id);
        cancelRoot(id);
        endStare(id);
        passives.forget(id);

        PallorHeartChannelSession channel = channels.remove(id);
        if (channel != null) channel.stop();

        // Any root this player was maintaining on someone else is released too: the roots are the
        // holder's, and a holder who is gone is not holding anyone.
        for (PallorRootSession session : new ArrayList<>(roots.values())) {
            if (id.equals(session.holderId())) session.stop();
        }
        // And any stare either end of which was them.
        for (PallorStareSession stare : new ArrayList<>(stares.values())) {
            if (stare.holds(id)) stare.stop();
        }
    }

    /** Ends the stare this player owns, if any. */
    private void endStare(UUID id) {
        PallorStareSession stare = stares.remove(id);
        stareStarted.remove(id);
        if (stare != null) stare.stop();
    }

    /** Called from {@code PallorHex.onDisable()}. */
    public void shutdown() {
        try {
            if (watchTask != null) {
                watchTask.cancel();
                watchTask = null;
            }
            // Every session frees its own body and removes its own displays, which is why they are
            // stopped rather than merely forgotten: a dropped root leaves a player pinned for ever.
            for (PallorRootSession root : new ArrayList<>(roots.values())) {
                root.stop();
            }
            roots.clear();
            for (PallorStareSession stare : new ArrayList<>(stares.values())) {
                stare.stop();
            }
            stares.clear();
            for (PallorHeartChannelSession channel : new ArrayList<>(channels.values())) {
                channel.stop();
            }
            channels.clear();
            // Hearts are REAL blocks: every one must go, for every owner.
            for (UUID owner : new ArrayList<>(hearts.keySet())) {
                clearHeart(owner);
            }
            unwatched.clear();
            observed.clear();
            lastSneak.clear();
            stareStarted.clear();
            nextGrow.clear();
            holders.clear();
            passives.clearAll();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pallor shutdown failed", e);
        }
    }
}
