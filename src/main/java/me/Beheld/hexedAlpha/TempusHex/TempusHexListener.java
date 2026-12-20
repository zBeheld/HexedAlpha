package me.Beheld.hexedAlpha.TempusHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.HexPositionHistory;
import me.Beheld.hexedAlpha.core.Trust;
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
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BrewingStand;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Tempus, the "Hourglass Edge": time as a resource you borrow against.
 *
 * <p>Three actives, a cooldown passive, a utility and a curse. Rewind undoes the last few seconds,
 * Stasis holds a foe out of the fight and hands back what they would have taken, and the aura speeds
 * allies or slows enemies on alternating casts.
 *
 * <p><b>Borrowed Time is the only hex state in the plugin that survives a relog.</b> Each Rewind
 * costs a max-health heart for five minutes, and those stacks are written to the player's own PDC as
 * expiry timestamps so logging out cannot clear the debt. That makes the join handler and the
 * attribute key here load-bearing: see {@link #reapplyBorrowedTime}.
 */
public class TempusHexListener implements Listener {

    /** Marks a sword the Tempus hex has been forged onto. */
    public static final NamespacedKey hasTempusHexKey = new NamespacedKey("hexed", "has_tempus_hex");

    /** Stores Borrowed Time expiry timestamps on the player, newline-free and comma-separated. */
    private static final NamespacedKey BORROWED_KEY =
            new NamespacedKey("hexedalpha", "tempus_borrowed");
    /**
     * The MAX_HEALTH modifier key for Borrowed Time.
     *
     * <p>Must never be renamed. The modifier lives in the player's data file, so a changed key would
     * strand the old one there with nothing left that knows how to remove it, leaving a player
     * permanently short of hearts.
     */
    private static final NamespacedKey BORROWED_ATTR =
            new NamespacedKey("hexedalpha", "tempus_borrowed_time");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long REWIND_COOLDOWN_MS = 75_000;
    public static final long STASIS_COOLDOWN_MS = 60_000;
    public static final long TIME_AURA_COOLDOWN_MS = 30_000;

    // --- Rewind ---
    private static final double REWIND_SECONDS = 5.0;
    private static final int HISTORY_SECONDS = 6;
    private static final int SAMPLE_INTERVAL_TICKS = 5;

    // --- Stasis ---
    private static final int STASIS_DURATION_TICKS = 60;
    private static final double STASIS_RELEASE_FRACTION = 0.7;
    private static final double STASIS_MAX_STORED = 24.0;
    private static final int STASIS_ANCHOR_INTERVAL_TICKS = 2;

    // --- Time aura ---
    private static final int AURA_DURATION_SECONDS = 12;
    private static final double AURA_RADIUS = 6.0;
    private static final int AURA_HASTE_AMPLIFIER = 1;
    private static final int AURA_SLOW_AMPLIFIER = 0;
    private static final int AURA_FATIGUE_AMPLIFIER = 0;

    // --- Clockwise (passive) ---
    private static final double COOLDOWN_REDUCTION = 0.10;

    // --- Clockwork (utility) ---
    private static final double CLOCKWORK_RADIUS = 5.0;
    private static final double BREW_SPEED_MULTIPLIER = 2.0;
    private static final int CLOCKWORK_SCAN_INTERVAL_TICKS = 40;
    private static final int AGE_TICKS_PER_SCAN = 200;

    // --- Borrowed Time (curse) ---
    private static final double HEARTS_PER_STACK = 1.0;
    private static final int STACK_SECONDS = 300;
    private static final int MAX_STACKS = 5;

    private static final long DOUBLE_SNEAK_MS = 400;

    private static TempusHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Entities currently held in Stasis, and when each is released. */
    private final Map<UUID, Long> stasisUntil = new HashMap<>();
    /** Damage absorbed per entity while held. */
    private final Map<UUID, Double> stasisStored = new HashMap<>();
    /** Who cast the Stasis holding each entity, so the release is attributed. */
    private final Map<UUID, UUID> stasisCaster = new HashMap<>();
    /** The anchor task pinning each held entity in place. */
    private final Map<UUID, BukkitTask> stasisAnchors = new HashMap<>();
    /** Live auras: caster -> expiry, plus which mode each is running. */
    private final Map<UUID, Long> auraUntil = new HashMap<>();
    private final Map<UUID, Boolean> auraIsQuicken = new HashMap<>();
    /** Which mode the NEXT cast will be, per player. Starts on Quicken. */
    private final Map<UUID, Boolean> nextIsQuicken = new HashMap<>();
    /** Borrowed Time expiry timestamps per player, newest last. */
    private final Map<UUID, List<Long>> borrowed = new HashMap<>();

    private BukkitTask passiveTask;
    private int passivePass;

    public TempusHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        installCooldownScaler();
        registerInvokers();
        startPassiveTask();
    }

    public static TempusHexListener getInstance() {
        return instance;
    }

    public static boolean isTempusHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasTempusHexKey, PersistentDataType.BOOLEAN);
    }

    /** Actives and the Clockwise passive want the blade in hand. */
    private static boolean holdsHex(Player player) {
        return isTempusHexed(player.getInventory().getItemInMainHand());
    }

    /** Position history is buffered for anyone carrying the blade, since Rewind may be drawn fast. */
    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isTempusHexed(item)) return true;
        }
        return isTempusHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("tempus");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("tempus")) return false;
        return cfg.flag("tempus", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("tempus", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("tempus", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("tempus", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Hourglass Edge", HexColors.TEMPUS,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private void sendRegionDenied(Player player) {
        player.sendMessage(deny("time will not bend here"));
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
            plugin.getLogger().warning("Tempus VFX error (ignored): " + e.getMessage());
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
                    "Tempus feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> rewinds. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;
        guarded("rewind", player, () -> castRewind(player));
    }

    /** Double sneak toggles the aura between Quicken and Dilate. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("time_aura", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);   // first tap; wait for the second
            return;
        }
        lastSneak.remove(id);
        guarded("time_aura", player, () -> castTimeAura(player));
    }

    /** Sneak + hit freezes the target in a moment. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onSneakHit(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn()) return;
            if (!player.isSneaking()) return;
            if (!(event.getEntity() instanceof LivingEntity target)) return;
            if (!isEnemy(player, target)) return;
            guarded("stasis", player, () -> castStasis(player, target));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus sneak-hit routing failed", e);
        }
    }

    // ==============================================================================================
    //  Rewind
    // ==============================================================================================

    /**
     * Puts the caster back where, and how, they were a few seconds ago.
     *
     * <p>Restores location, facing, health and burning together, and zeroes fall distance, so the
     * ability is an undo rather than a teleport that happens to heal. Health is <b>set</b>, not
     * raised: if you were worse off five seconds ago, you get that back too. That is the deal.
     *
     * <p>Every failure path refuses <b>before</b> the cooldown starts, so being told no costs nothing.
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
    private void registerInvokers() {
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("rewind",
                (borrower, scale) -> {
                    castRewind(borrower, true);
                    return true;
                });
    }

    private void castRewind(Player caster) {
        castRewind(caster, false);
    }

    private void castRewind(Player caster, boolean borrowed) {
        if (!featureOn("rewind")) return;
        if (!borrowed && cooldowns != null && cooldowns.isActive(caster, "rewind")) {
            AbilityFeedback.denyCooldown(caster, "Hourglass Edge", "rewind",
                    cooldowns.remainingSeconds(caster, "rewind"));
            return;
        }

        UUID id = caster.getUniqueId();
        double seconds = num("rewind", "rewind-seconds", REWIND_SECONDS);
        HexPositionHistory.Snapshot snap = HexPositionHistory.at(id, seconds);

        if (snap == null) {
            caster.sendMessage(deny("there is not enough past to return to"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "rewind"));
            return;
        }
        Location back = snap.location();
        if (back.getWorld() == null || !back.getWorld().equals(caster.getWorld())) {
            caster.sendMessage(deny("that moment was in another world"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "rewind"));
            return;
        }
        if (!regionAllows(back)) {
            sendRegionDenied(caster);
            return;
        }

        Location safe = findSafe(back);
        if (safe == null) {
            caster.sendMessage(deny("that moment is buried now"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "rewind"));
            return;
        }

        if (cooldowns != null) {
            if (!borrowed) cooldowns.start(caster, "rewind", cooldownMs("rewind", REWIND_COOLDOWN_MS));
        }

        // Draw the path BEFORE moving: the buffer is about to be cleared, and the trail reads better
        // leading away from where the caster still is.
        final Location origin = caster.getLocation().clone();
        safeVfx(() -> drawRewindPath(caster, origin, safe));

        caster.teleport(safe);
        caster.setFallDistance(0f);
        caster.setFireTicks(snap.fireTicks());

        double max = maxHealthOf(caster);
        double target = Math.max(1.0, Math.min(snap.health(), max));
        caster.setHealth(target);

        // The buffer now describes a future that no longer happened. Keeping it would let a second
        // Rewind chain back through a path the player never actually took.
        HexPositionHistory.clear(id);

        addBorrowedTime(caster);

        safeVfx(() -> {
            HexShapes.spiralIn(safe, 2.2, 2.2, 14, HexPalette.TEMPUS, VfxLevel.MAJOR, id);
            HexShapes.burst(safe.clone().add(0, 1, 0), HexPalette.TEMPUS, 22, 0.5, 0.08,
                    VfxLevel.MAJOR);
            // Reversed pitch: the cue has to say "backwards", and a descending tick is the cheapest
            // way to say it.
            AbilitySounds.note(caster, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.8f);
            AbilitySounds.note(safe, Sound.UI_BUTTON_CLICK, 0.5f, 0.6f);
        });

        caster.sendMessage(Glyphs.statusLine("Rewind", HexColors.TEMPUS,
                Component.text(String.format("%.0fs undone", seconds), NamedTextColor.GRAY)));
    }

    /** Afterimages along the path the caster is being pulled back through. */
    private void drawRewindPath(Player caster, Location from, Location to) {
        List<Location> path = new ArrayList<>();
        for (HexPositionHistory.Snapshot s : HexPositionHistory.all(caster.getUniqueId())) {
            if (s.location().getWorld() != null && s.location().getWorld().equals(caster.getWorld())) {
                path.add(s.location());
            }
        }
        if (path.size() < 2) {
            HexShapes.beam(from, to, HexPalette.TEMPUS, VfxLevel.CAST);
            return;
        }
        for (int i = 1; i < path.size(); i++) {
            HexShapes.line(path.get(i - 1), path.get(i), 0, HexPalette.TEMPUS, 1.4f, VfxLevel.CAST);
        }
    }

    /**
     * @return a standable spot at or just above {@code where}, or {@code null} if there is none
     *
     * <p>Searches up to two blocks up, matching the spec, and block-centres the result. The centring
     * matters: a player hitbox is 0.6 wide, so a destination on a block corner can leave them clipped
     * into a wall.
     */
    private Location findSafe(Location where) {
        for (int up = 0; up <= 2; up++) {
            Location candidate = where.clone().add(0, up, 0);
            Block feet = candidate.getBlock();
            Block head = candidate.clone().add(0, 1, 0).getBlock();
            if (!feet.getType().isSolid() && !head.getType().isSolid()) {
                Location out = new Location(candidate.getWorld(),
                        candidate.getBlockX() + 0.5,
                        candidate.getY(),
                        candidate.getBlockZ() + 0.5);
                out.setYaw(where.getYaw());
                out.setPitch(where.getPitch());
                return out;
            }
        }
        return null;
    }

    private static double maxHealthOf(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.MAX_HEALTH);
            return inst == null ? 20.0 : inst.getValue();
        } catch (Throwable ignored) {
            return 20.0;
        }
    }

    // ==============================================================================================
    //  Stasis
    // ==============================================================================================

    /**
     * Holds a target out of the fight, then hands back most of what it spared them.
     *
     * <p>While held they are anchored, cannot attack, and <b>take no damage</b>; everything that would
     * have landed is summed and paid as one true-damage hit on release. The fraction is below 1 and
     * capped, so Stasis is a tempo tool rather than a damage multiplier: holding someone while four
     * allies unload is not supposed to be better than just letting the four allies hit them.
     *
     * <p>Bosses are immune. An Ender Dragon or a Warden pinned in place for three seconds would break
     * the encounter they belong to in ways no amount of tuning fixes.
     */
    private void castStasis(Player caster, LivingEntity target) {
        if (!featureOn("stasis")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "stasis")) {
            AbilityFeedback.denyCooldown(caster, "Hourglass Edge", "stasis",
                    cooldowns.remainingSeconds(caster, "stasis"));
            return;
        }
        if (!regionAllows(target.getLocation())) {
            sendRegionDenied(caster);
            return;
        }
        if (isBoss(target)) {
            caster.sendMessage(deny("that one does not answer to time"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "stasis"));
            return;
        }

        UUID targetId = target.getUniqueId();
        if (stasisUntil.containsKey(targetId)) {
            caster.sendMessage(deny("already held"));
            return;
        }

        int ticks = integer("stasis", "duration-ticks", STASIS_DURATION_TICKS);
        if (cooldowns != null) {
            cooldowns.start(caster, "stasis", cooldownMs("stasis", STASIS_COOLDOWN_MS));
        }

        stasisUntil.put(targetId, System.currentTimeMillis() + ticks * 50L);
        stasisStored.put(targetId, 0.0);
        stasisCaster.put(targetId, caster.getUniqueId());
        startStasisAnchor(target, ticks);

        if (target instanceof Player victim) {
            victim.sendMessage(deny("you are held in a single moment"));
        }

        final Location at = target.getLocation().clone();
        safeVfx(() -> {
            // A sepia shell, built from vanilla glass so it needs no resource pack.
            VfxModels.ringOfBlocks(at.clone().add(0, 1.0, 0), 0.75,
                    Material.TINTED_GLASS.createBlockData(), 6, 0.3, 4, ticks,
                    "tempus", caster.getUniqueId(), VfxLevel.CAST);
            HexShapes.sphere(at.clone().add(0, 1.0, 0), 1.1, 0, HexPalette.TEMPUS, 1.6f,
                    VfxLevel.CAST);
            AbilitySounds.note(at, Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f, 1.9f);
        });

        Bukkit.getScheduler().runTaskLater(plugin, () -> releaseStasis(targetId), ticks);

        caster.sendMessage(Glyphs.statusLine("Stasis", HexColors.TEMPUS,
                Component.text("held for " + (ticks / 20.0) + "s", NamedTextColor.GRAY)));
    }

    private boolean isBoss(LivingEntity target) {
        HexConfig cfg = HexConfig.get();
        boolean immune = cfg == null || cfg.flag("tempus", "stasis", "boss-immune", true);
        if (!immune) return false;
        return target instanceof EnderDragon || target instanceof Wither || target instanceof Warden;
    }

    private boolean inStasis(UUID id) {
        Long until = stasisUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) return false;
        return true;
    }

    /**
     * Pins the held entity in place.
     *
     * <p>Same approach as Aranea's Snare and Ice's Freeze: snap the position back on a short timer
     * rather than trying to zero velocity, which knockback would simply overwrite. Yaw and pitch are
     * preserved so the victim can still look around while held.
     */
    private void startStasisAnchor(LivingEntity target, int ticks) {
        UUID id = target.getUniqueId();
        cancelStasisAnchor(id);

        final Location anchor = target.getLocation().clone();
        long interval = integer("stasis", "anchor-interval-ticks", STASIS_ANCHOR_INTERVAL_TICKS);

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                if (!target.isValid() || target.isDead() || !inStasis(id)) {
                    cancelStasisAnchor(id);
                    return;
                }
                Location current = target.getLocation();
                current.setX(anchor.getX());
                current.setY(anchor.getY());
                current.setZ(anchor.getZ());
                target.teleport(current);
            } catch (Exception e) {
                cancelStasisAnchor(id);
                plugin.getLogger().log(Level.WARNING, "Tempus 'stasis' anchor failed", e);
            }
        }, 0L, Math.max(1L, interval));

        stasisAnchors.put(id, task);
    }

    /** Releases a pinned entity. Idempotent, and the only place an anchor task is cancelled. */
    private void cancelStasisAnchor(UUID id) {
        BukkitTask task = stasisAnchors.remove(id);
        if (task != null) task.cancel();
    }

    /** Ends a Stasis and pays out the stored damage. Safe to call for an id that is not held. */
    private void releaseStasis(UUID targetId) {
        try {
            if (!stasisUntil.containsKey(targetId)) return;
            stasisUntil.remove(targetId);
            cancelStasisAnchor(targetId);

            Double banked = stasisStored.remove(targetId);
            double stored = banked == null ? 0.0 : banked;
            UUID casterId = stasisCaster.remove(targetId);
            Entity entity = Bukkit.getEntity(targetId);
            if (!(entity instanceof LivingEntity target) || target.isDead()) return;

            safeVfx(() -> {
                HexShapes.burst(target.getLocation().add(0, 1, 0), HexPalette.TEMPUS, 20, 0.4, 0.12,
                        VfxLevel.MAJOR);
                AbilitySounds.note(target.getLocation(), Sound.BLOCK_GLASS_BREAK, 0.9f, 1.4f);
            });

            if (stored <= 0) return;
            Player caster = casterId == null ? null : Bukkit.getPlayer(casterId);
            Combat.trueDamage(target, stored, caster);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus 'stasis' release failed", e);
        }
    }

    /** A held entity takes nothing, and what it would have taken is banked. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStasisDamage(EntityDamageEvent event) {
        try {
            UUID id = event.getEntity().getUniqueId();
            if (!inStasis(id)) return;

            double fraction = num("stasis", "release-fraction", STASIS_RELEASE_FRACTION);
            double cap = num("stasis", "max-stored", STASIS_MAX_STORED);
            double current = stasisStored.getOrDefault(id, 0.0);
            // getFinalDamage is after armour, which is what the spec asks to bank.
            double banked = Math.min(cap, current + event.getFinalDamage() * fraction);
            stasisStored.put(id, banked);

            event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus 'stasis' absorb failed", e);
        }
    }

    /** A held entity cannot swing. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStasisAttack(EntityDamageByEntityEvent event) {
        try {
            if (inStasis(event.getDamager().getUniqueId())) event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus 'stasis' attack-block failed", e);
        }
    }

    /** A held entity cannot shoot either. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStasisProjectile(ProjectileLaunchEvent event) {
        try {
            if (event.getEntity().getShooter() instanceof Entity shooter
                    && inStasis(shooter.getUniqueId())) {
                event.setCancelled(true);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus 'stasis' projectile-block failed", e);
        }
    }

    // ==============================================================================================
    //  Quicken / Dilate
    // ==============================================================================================

    /**
     * Alternating aura: speeds allies on one cast, slows enemies on the next.
     *
     * <p>Alternating rather than chosen, so the hex has a rhythm the holder has to plan around
     * instead of simply picking the better one every time.
     */
    private void castTimeAura(Player caster) {
        if (!featureOn("time_aura")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "time_aura")) {
            AbilityFeedback.denyCooldown(caster, "Hourglass Edge", "time_aura",
                    cooldowns.remainingSeconds(caster, "time_aura"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;
        }

        UUID id = caster.getUniqueId();
        boolean quicken = nextIsQuicken.getOrDefault(id, true);
        int seconds = integer("time_aura", "duration-seconds", AURA_DURATION_SECONDS);

        if (cooldowns != null) {
            cooldowns.start(caster, "time_aura", cooldownMs("time_aura", TIME_AURA_COOLDOWN_MS));
        }

        auraUntil.put(id, System.currentTimeMillis() + seconds * 1000L);
        auraIsQuicken.put(id, quicken);
        nextIsQuicken.put(id, !quicken);   // the next cast is the other one

        double radius = num("time_aura", "radius", AURA_RADIUS);
        safeVfx(() -> {
            HexShapes.shockwave(caster.getLocation(), radius, 12, HexPalette.TEMPUS,
                    VfxLevel.MAJOR, id);
            AbilitySounds.note(caster, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f,
                    quicken ? 1.9f : 0.6f);
        });

        caster.sendMessage(Glyphs.statusLine(quicken ? "Quicken" : "Dilate", HexColors.TEMPUS,
                Component.text((quicken ? "allies hasten" : "foes slow") + " for " + seconds + "s",
                        NamedTextColor.GRAY)));
    }

    /** Refreshes the aura's effects once a second while it runs. */
    private void tickTimeAura(Player caster) {
        UUID id = caster.getUniqueId();
        Long until = auraUntil.get(id);
        if (until == null) return;
        if (System.currentTimeMillis() >= until) {
            auraUntil.remove(id);
            auraIsQuicken.remove(id);
            return;
        }

        boolean quicken = auraIsQuicken.getOrDefault(id, true);
        double radius = num("time_aura", "radius", AURA_RADIUS);

        for (Entity entity : caster.getWorld().getNearbyEntities(
                caster.getLocation(), radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (living.getLocation().distance(caster.getLocation()) > radius) continue;

            if (quicken) {
                // Allies: the caster, and anyone they may not harm.
                boolean ally = entity.equals(caster) || !isEnemy(caster, entity);
                if (!ally || !(entity instanceof Player)) continue;
                living.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 40,
                        integer("time_aura", "haste-amplifier", AURA_HASTE_AMPLIFIER),
                        true, false, true));
            } else {
                if (!isEnemy(caster, entity)) continue;
                living.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40,
                        integer("time_aura", "slow-amplifier", AURA_SLOW_AMPLIFIER),
                        true, false, true));
                living.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 40,
                        integer("time_aura", "fatigue-amplifier", AURA_FATIGUE_AMPLIFIER),
                        true, false, true));
            }
        }

        safeVfx(() -> HexShapes.ring(caster.getLocation(), radius, 0, HexPalette.TEMPUS, 1.2f,
                VfxLevel.AMBIENT));
    }

    /** @return which mode the next cast will use, for the action bar. */
    public Component buildAuraIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("time_aura")) return Component.empty();
        boolean quicken = nextIsQuicken.getOrDefault(player.getUniqueId(), true);
        return Component.text((quicken ? "» " : "« ") + (quicken ? "Quicken" : "Dilate"),
                HexColors.TEMPUS);
    }

    // ==============================================================================================
    //  Clockwise (passive)
    // ==============================================================================================

    /**
     * Shortens every <b>other</b> hex's cooldowns for the holder.
     *
     * <p>Installed as a single scaler on {@link CooldownManager} rather than as an edit at each cast
     * site. There are around thirty of those spread across ten listeners, and a passive that depended
     * on having touched every one would silently stop covering any ability added afterwards.
     *
     * <p>Tempus's own abilities are excluded, so the hex cannot shorten its own downtime.
     */
    private void installCooldownScaler() {
        CooldownManager.setScaler((player, abilityKey) -> {
            try {
                if (player == null || abilityKey == null) return 1.0;
                // The one scaler slot is not a problem here, which was the worry: this is a
                // single global lambda asked per cast, not a per-player installation, so answering
                // for a borrower costs nothing and cannot compound. It is also why Vinculum's old
                // borrowed entry had to use CooldownManager.reduce instead, and no longer does.
                if (!PassiveShare.or(holdsHex(player), player, "tempus")
                        || !hexOn() || !featureOn("passives")) {
                    return 1.0;
                }
                // Never its own: Clockwise is a reward for carrying Tempus into another hex's fight.
                if (TEMPUS_ABILITIES.contains(abilityKey)) return 1.0;

                double reduction = num("passives", "cooldown-reduction", COOLDOWN_REDUCTION);
                if (reduction <= 0) return 1.0;
                return 1.0 - Math.min(0.9, reduction);
            } catch (Exception ignored) {
                return 1.0;
            }
        });
    }

    private static final Set<String> TEMPUS_ABILITIES = Set.of("rewind", "stasis", "time_aura");

    // ==============================================================================================
    //  Clockwork (utility)
    // ==============================================================================================

    /**
     * Hurries the machinery and the livestock around the holder.
     *
     * <p>Brewing is advanced by nudging the stand's remaining time down, which is the only handle the
     * API offers; the multiplier therefore describes how much faster it finishes, not a rate the
     * server tracks. Scanned on a slow timer for the same reason Incendium's forge-heat is: walking
     * block space every tick for a convenience feature is not worth the cost.
     */
    private void tickClockwork(Player player) {
        if (!featureOn("clockwork")) return;

        double radius = num("clockwork", "radius", CLOCKWORK_RADIUS);
        double multiplier = num("clockwork", "brew-speed-multiplier", BREW_SPEED_MULTIPLIER);
        int ageTicks = integer("clockwork", "age-ticks-per-scan", AGE_TICKS_PER_SCAN);
        Location at = player.getLocation();
        int r = (int) Math.ceil(radius);

        // Brewing stands: scan the box once, not per tick.
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    Block b = at.clone().add(dx, dy, dz).getBlock();
                    if (b.getType() != Material.BREWING_STAND) continue;
                    if (!(b.getState() instanceof BrewingStand stand)) continue;
                    int left = stand.getBrewingTime();
                    if (left <= 0) continue;
                    // One scan's worth of extra progress, from the multiplier above baseline.
                    int gain = (int) (CLOCKWORK_SCAN_INTERVAL_TICKS * Math.max(0.0, multiplier - 1.0));
                    stand.setBrewingTime(Math.max(1, left - gain));
                    stand.update(true, false);
                    safeVfx(() -> HexShapes.burst(b.getLocation().add(0.5, 1.0, 0.5),
                            HexPalette.TEMPUS, 3, 0.15, 0.02, VfxLevel.AMBIENT));
                }
            }
        }

        // Baby animals.
        for (Entity entity : player.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (!(entity instanceof Ageable baby)) continue;
            if (baby.isAdult()) continue;
            baby.setAge(baby.getAge() + ageTicks);
            safeVfx(() -> HexShapes.burst(entity.getLocation().add(0, 0.6, 0),
                    HexPalette.TEMPUS, 2, 0.12, 0.01, VfxLevel.AMBIENT));
        }
    }

    // ==============================================================================================
    //  Borrowed Time (curse)
    // ==============================================================================================

    /**
     * Charges one stack of the debt: a max-health heart, for five minutes.
     *
     * <p>Stacks are written to the player's own PDC as expiry timestamps, so logging out does not
     * clear them. That is the whole point of the curse: Rewind is free in the moment and expensive
     * afterwards, and an escape hatch via disconnect would make it free in both.
     */
    private void addBorrowedTime(Player player) {
        if (!featureOn("borrowed_time")) return;

        UUID id = player.getUniqueId();
        int max = integer("borrowed_time", "max-stacks", MAX_STACKS);
        int seconds = integer("borrowed_time", "stack-seconds", STACK_SECONDS);

        List<Long> stacks = new ArrayList<>(activeStacks(id));
        if (stacks.size() >= max) {
            // Already at the ceiling: refresh the oldest rather than adding a stack that would be
            // invisible, so a rewind at max debt still costs something.
            stacks.remove(0);
        }
        stacks.add(System.currentTimeMillis() + seconds * 1000L);

        borrowed.put(id, stacks);
        writeStacks(player, stacks);
        applyBorrowedModifier(player, stacks.size());

        player.sendMessage(deny("the hourglass keeps a heart"));
        safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.5f));
    }

    /** @return the player's unexpired stacks, pruning any that have run out. */
    private List<Long> activeStacks(UUID id) {
        List<Long> stacks = borrowed.get(id);
        if (stacks == null) return List.of();
        long now = System.currentTimeMillis();
        stacks.removeIf(expiry -> expiry <= now);
        if (stacks.isEmpty()) borrowed.remove(id);
        return stacks;
    }

    /** Re-reads a player's debt from their PDC and re-applies it. Called on join. */
    private void reapplyBorrowedTime(Player player) {
        try {
            String raw = player.getPersistentDataContainer()
                    .get(BORROWED_KEY, PersistentDataType.STRING);
            List<Long> stacks = new ArrayList<>();
            if (raw != null && !raw.isBlank()) {
                long now = System.currentTimeMillis();
                for (String part : raw.split(",")) {
                    if (part.isBlank()) continue;
                    try {
                        long expiry = Long.parseLong(part.trim());
                        if (expiry > now) stacks.add(expiry);
                    } catch (NumberFormatException ignored) {
                        // A corrupt entry is dropped rather than failing the whole load: a player
                        // losing one stack of debt is far better than one stuck with broken hearts.
                    }
                }
            }
            if (stacks.isEmpty()) {
                borrowed.remove(player.getUniqueId());
                writeStacks(player, List.of());
                applyBorrowedModifier(player, 0);
                return;
            }
            borrowed.put(player.getUniqueId(), stacks);
            writeStacks(player, stacks);
            applyBorrowedModifier(player, stacks.size());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Tempus 'borrowed_time' reload failed for " + player.getName(), e);
        }
    }

    private void writeStacks(Player player, List<Long> stacks) {
        try {
            if (stacks.isEmpty()) {
                player.getPersistentDataContainer().remove(BORROWED_KEY);
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (Long expiry : stacks) {
                if (sb.length() > 0) sb.append(',');
                sb.append(expiry);
            }
            player.getPersistentDataContainer().set(BORROWED_KEY, PersistentDataType.STRING,
                    sb.toString());
        } catch (Exception ignored) {
            // PDC write failure costs persistence, not correctness, this session.
        }
    }

    /** Writes (or clears) the MAX_HEALTH penalty for a stack count. */
    private void applyBorrowedModifier(Player player, int stacks) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.MAX_HEALTH);
            if (inst == null) return;

            for (AttributeModifier m : inst.getModifiers()) {
                if (BORROWED_ATTR.equals(m.getKey())) inst.removeModifier(m);
            }
            if (stacks <= 0) return;

            double perStack = num("borrowed_time", "hearts-per-stack", HEARTS_PER_STACK) * 2.0;
            inst.addModifier(new AttributeModifier(BORROWED_ATTR, -perStack * stacks,
                    AttributeModifier.Operation.ADD_NUMBER));

            // Lowering max health does not lower current health, so a player can end up above their
            // own maximum until something else touches it.
            if (player.getHealth() > inst.getValue()) {
                player.setHealth(Math.max(1.0, inst.getValue()));
            }
        } catch (Throwable ignored) {
            // Attribute differences must never break the curse.
        }
    }

    private void stripBorrowedModifier(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.MAX_HEALTH);
            if (inst == null) return;
            for (AttributeModifier m : inst.getModifiers()) {
                if (BORROWED_ATTR.equals(m.getKey())) inst.removeModifier(m);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Expires stacks on time, and keeps the modifier in step with how many are left. */
    private void tickBorrowedTime(Player player) {
        UUID id = player.getUniqueId();
        List<Long> before = borrowed.get(id);
        if (before == null) return;
        int was = before.size();
        int now = activeStacks(id).size();
        if (now != was) {
            writeStacks(player, borrowed.getOrDefault(id, List.of()));
            applyBorrowedModifier(player, now);
            if (now == 0) {
                player.sendMessage(Glyphs.statusLine("Borrowed Time", HexColors.TEMPUS,
                        Component.text("the debt is paid", NamedTextColor.GRAY)));
            }
        }
    }

    /**
     * The action-bar marker: one hourglass per stack.
     *
     * <p>Shown whether or not the blade is in hand, because the debt applies either way and a penalty
     * a player cannot see is indistinguishable from a bug. <b>Never</b> carries a font of its own:
     * font is an inherited style in Adventure and the display pins the line after appending this.
     */
    public Component buildBorrowedIndicator(Player player) {
        if (player == null || !hexOn() || !featureOn("borrowed_time")) return Component.empty();
        int stacks = activeStacks(player.getUniqueId()).size();
        if (stacks <= 0) return Component.empty();

        HexConfig cfg = HexConfig.get();
        String symbol = cfg == null ? "⧖"
                : cfg.string("tempus", "borrowed_time", "symbol", "⧖");
        return Component.text(symbol.repeat(stacks) + " ", HexColors.TEMPUS)
                .append(Glyphs.name("Borrowed", HexColors.TEMPUS));
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        int capacity = HexPositionHistory.capacityFor(
                HISTORY_SECONDS, SAMPLE_INTERVAL_TICKS);

        // Position sampling runs on its own fast timer: a 1-second pass would give Rewind only five
        // places to land in its whole window, which reads as snapping to a grid rather than rewinding.
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    if (!hexOn() || !featureOn("rewind")) continue;
                    if (!carriesHex(player)) continue;
                    HexPositionHistory.sample(player, capacity);
                } catch (Exception ignored) {
                    // Sampling must never break the timer for everyone else.
                }
            }
        }, SAMPLE_INTERVAL_TICKS, SAMPLE_INTERVAL_TICKS);

        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            passivePass++;
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    tickBorrowedTime(player);

                    // The aura runs for its full duration whether or not the blade is still in hand.
                    // Gating it on holdsHex meant switching to a pickaxe silently cancelled a 12s
                    // buff the caster had already paid a 30s cooldown for.
                    if (hexOn()) tickTimeAura(player);

                    if (!holdsHex(player) || !hexOn()) continue;
                    if (passivePass % (CLOCKWORK_SCAN_INTERVAL_TICKS / 20) == 0) {
                        tickClockwork(player);
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Tempus passive pass failed for " + player.getName(), e);
                }
            }
        }, 20L, 20L);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // The debt is the one thing that survives a session, so it is reloaded here rather than
        // waiting for the passive pass to notice.
        reapplyBorrowedTime(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        HexPositionHistory.clear(id);
        lastSneak.remove(id);
        auraUntil.remove(id);
        auraIsQuicken.remove(id);
        releaseStasis(id);
        // The attribute modifier is stripped from the live player so it cannot be left in their data
        // file; the stack timestamps stay in the PDC and are re-applied on join.
        stripBorrowedModifier(player);
        borrowed.remove(id);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        HexPositionHistory.clear(id);
        releaseStasis(id);

        // The curse clears on death, so the debt is wiped from the PDC too, not just from memory.
        borrowed.remove(id);
        writeStacks(player, List.of());
        applyBorrowedModifier(player, 0);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // A snapshot in another world is not somewhere you can be sent back to.
        HexPositionHistory.clear(event.getPlayer().getUniqueId());
    }

    /** Called from {@code TempusHex.onDisable()}. */
    public void shutdown() {
        try {
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }
            CooldownManager.setScaler(null);

            for (UUID id : new ArrayList<>(stasisUntil.keySet())) {
                cancelStasisAnchor(id);
            }
            stasisUntil.clear();
            stasisStored.clear();
            stasisCaster.clear();

            // Attribute modifiers are written into player data, so every online player must be
            // stripped before the plugin stops being able to.
            for (Player player : Bukkit.getOnlinePlayers()) {
                stripBorrowedModifier(player);
            }

            HexPositionHistory.clearAll();
            lastSneak.clear();
            auraUntil.clear();
            auraIsQuicken.clear();
            borrowed.clear();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Tempus shutdown failed", e);
        }
    }
}
