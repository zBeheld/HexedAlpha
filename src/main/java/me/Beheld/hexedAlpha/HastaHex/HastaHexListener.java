package me.Beheld.hexedAlpha.HastaHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Modifiers;
import me.Beheld.hexedAlpha.core.SpeedSampler;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Hasta, "The Lance": three moves and a curse.
 *
 * <p><b>Simplified.</b> The hex has been through two passes. The first tied almost everything to
 * being mounted, which made it the weakest hex on a server where fights happen on foot. The second
 * fixed that but overcorrected into eight moving parts: a resource meter, three actives, a
 * two-stage throw, three passives and a breeding utility. This pass keeps the three things the hex
 * is actually about and deletes the rest.
 *
 * <ul>
 *   <li><b>Bank</b> closes distance, by storing speed and spending it.</li>
 *   <li><b>Harpoon</b> closes it the other way, dragging them onto the point.</li>
 *   <li><b>Skewer</b> is what a spear is for: everything in a line, at reach.</li>
 * </ul>
 *
 * <p>No resource bar, no passives, no mount bonuses. {@link SpeedSampler} survives because both
 * Bank and the Inertia curse are questions about how fast the holder is <i>actually</i> moving, and
 * that is the one thing reading a velocity cannot answer on a mount.
 */
public class HastaHexListener implements Listener {

    /** Marks a spear the Hasta hex has been forged onto. */
    public static final NamespacedKey hasHastaHexKey = new NamespacedKey("hexed", "has_hasta_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long BANK_COOLDOWN_MS = 20_000;
    public static final long HARPOON_COOLDOWN_MS = 25_000;
    public static final long SKEWER_COOLDOWN_MS = 18_000;

    // --- Bank ---
    /**
     * The least speed worth storing, in blocks per second.
     *
     * <p>Walking is about 4.3 and sprinting about 5.6, so this means you have to actually be
     * running. Banking a stroll would make the ability free, and the whole hex is about being in
     * motion.
     */
    private static final double BANK_MIN_BPS = 4.5;
    private static final int BANK_HOLD_SECONDS = 10;
    private static final double BANK_MIN_IMPULSE = 0.85;
    private static final double BANK_PER_BPS = 0.055;
    private static final double BANK_MAX_IMPULSE = 2.6;
    /**
     * Upward kick added to the release, and the reason it travels at all.
     *
     * <p>Ground friction is about 0.6 per tick against air drag's 0.91, so a dash that never leaves
     * the ground dies in three ticks however hard it is thrown: a flat impulse of 2.5 covers 6
     * blocks, and the same impulse with this lift covers 19. A player aiming downward still goes
     * down, because this is added to their look direction rather than replacing it.
     */
    private static final double BANK_LIFT = 0.35;
    private static final int BANK_FALL_IMMUNE_SECONDS = 3;

    // --- Harpoon ---
    private static final double HARPOON_RANGE = 24.0;
    private static final double HARPOON_SPEED = 2.6;
    /**
     * Ticks the reel may run. A timeout rather than a duration: the pull ends the moment the target
     * arrives, so a close hook never spends them all and costs nothing for the headroom.
     *
     * <p>Must stay above {@code range / pull-speed} or the hook catches people it cannot bring in.
     * At 24 blocks and 1.6 a tick the drag needs 15; the rest is margin for the arrival gap and for
     * a target knocked off the line on the way in.
     */
    private static final int HARPOON_PULL_TICKS = 20;
    /** Blocks per tick the victim is dragged. Was hardcoded at 1.2, which cannot cover 24. */
    private static final double HARPOON_PULL_SPEED = 1.6;
    private static final double HARPOON_STOP_DISTANCE = 1.5;
    /** Flat. The distance-scaled version was fiddly to read and fiddly to balance. */
    private static final double HARPOON_DAMAGE = 5.0;
    private static final double HARPOON_MISS_REFUND = 0.5;

    // --- Skewer ---
    private static final double SKEWER_RANGE = 6.0;
    private static final double SKEWER_RADIUS = 1.0;
    private static final double SKEWER_DAMAGE = 6.0;
    private static final int SKEWER_MAX_TARGETS = 4;

    // --- Inertia (curse) ---
    private static final double INERTIA_STILL_BPS = 0.1;
    private static final int INERTIA_STILL_SECONDS = 3;
    private static final double INERTIA_ARMOUR_PENALTY = 4.0;

    private static final NamespacedKey INERTIA_KEY =
            new NamespacedKey("hexedalpha", "hasta_inertia");

    private static final long DOUBLE_SNEAK_MS = 400;

    private static HastaHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Banked speed in blocks per second, and when the window to spend it shuts. */
    private final Map<UUID, Double> banked = new HashMap<>();
    private final Map<UUID, Long> bankedUntil = new HashMap<>();
    /** Live sessions, at most one of each per holder. */
    private final Map<UUID, HastaHarpoonSession> harpoons = new HashMap<>();
    /** Holders with fall immunity from a Bank release, and when it lapses. */
    private final Map<UUID, Long> fallImmune = new HashMap<>();
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** When each holder was last seen moving, for Inertia. */
    private final Map<UUID, Long> lastMoving = new HashMap<>();
    private final Set<UUID> inertiaApplied = new HashSet<>();

    private BukkitTask sweepTask;

    public HastaHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startSweep();
    }

    public static HastaHexListener getInstance() {
        return instance;
    }

    public static boolean isHastaHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasHastaHexKey, PersistentDataType.BOOLEAN);
    }

    /** @return whether the material is a spear, via the vanilla tag rather than a hand-kept list. */
    public static boolean isSpear(Material type) {
        try {
            return Tag.ITEMS_SPEARS.isTagged(type);
        } catch (Exception ignored) {
            // Tag unavailable on this server build: fall back to the name, which is stable.
            return type != null && type.name().endsWith("_SPEAR");
        }
    }

    private static boolean holdsHex(Player player) {
        return isHastaHexed(player.getInventory().getItemInMainHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("hasta");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("hasta")) return false;
        return cfg.flag("hasta", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("hasta", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("hasta", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("hasta", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Lance", HexColors.HASTA,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private boolean isEnemy(Player caster, Entity entity) {
        if (entity == null || entity.equals(caster)) return false;
        if (!(entity instanceof LivingEntity living) || living.isDead() || !living.isValid()) {
            return false;
        }
        // Your own mount is never a target, or the lance would spear the horse under you.
        if (entity.equals(caster.getVehicle())) return false;
        if (entity.equals(SpeedSampler.rootVehicle(caster))) return false;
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
            plugin.getLogger().warning("Hasta VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Hasta feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Action bar
    // ==============================================================================================

    /**
     * What is banked, and the Inertia warning.
     *
     * <p><b>No meter.</b> Banked speed is a single stored figure with a deadline, not a resource
     * that fills, so a bar would be inventing a scale that does not exist. The number and the
     * countdown are the whole state.
     */
    public Component buildBankIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        Component line = Component.empty();
        UUID id = player.getUniqueId();
        Double stored = banked.get(id);
        Long until = bankedUntil.get(id);

        if (stored != null && until != null && System.currentTimeMillis() < until) {
            long left = (until - System.currentTimeMillis() + 999) / 1000;
            line = Component.text(String.format("BANK %.1f b/s  %ds", stored, left),
                    HexColors.HASTA);
        }
        if (inertiaApplied.contains(id)) {
            Component mark = Component.text("INERTIA", NamedTextColor.RED);
            line = line.equals(Component.empty())
                    ? mark
                    : line.append(Component.text("  ")).append(mark);
        }
        return line;
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> banks speed, or spends what is banked. <b>Sneak + F</b> throws the Harpoon. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("harpoon", player, () -> castHarpoon(player));
        } else {
            guarded("bank", player, () -> castBank(player));
        }
    }

    /** Double sneak skewers. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("skewer", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("skewer", player, () -> castSkewer(player));
    }

    // ==============================================================================================
    //  Bank
    // ==============================================================================================

    /**
     * One button, two jobs: the first press stores, the second spends.
     *
     * <p>The cooldown starts on the <b>release</b>. Storing is free; what costs you twenty seconds
     * is actually using it, and a store that lapses unspent charges nothing.
     */
    private void castBank(Player caster) {
        if (!featureOn("bank")) return;
        UUID id = caster.getUniqueId();

        Double stored = banked.get(id);
        Long until = bankedUntil.get(id);
        boolean fresh = stored != null && until != null && System.currentTimeMillis() < until;

        if (stored != null && !fresh) {
            // Lapsed. Cleared and reported rather than silently reused, so the next press stores
            // instead of spending something the holder no longer has.
            clearBank(id);
            stored = null;
            caster.sendMessage(deny("the speed drained away"));
        }

        if (stored == null) {
            storeBank(caster);
            return;
        }
        releaseBank(caster, stored);
    }

    private void storeBank(Player caster) {
        if (cooldowns != null && cooldowns.isActive(caster, "bank")) {
            AbilityFeedback.denyCooldown(caster, "Bank", "bank",
                    cooldowns.remainingSeconds(caster, "bank"));
            return;
        }

        // Measured, not read off getVelocity(). On a mount that returns the rider's own velocity,
        // which is nearly zero, so a galloping horse would bank nothing.
        double bps = SpeedSampler.blocksPerSecond(caster);
        double minimum = num("bank", "min-bps", BANK_MIN_BPS);
        if (bps < minimum) {
            caster.sendMessage(deny(String.format("not moving fast enough (%.1f of %.1f b/s)",
                    bps, minimum)));
            safeVfx(() -> AbilitySounds.playDeny(caster, "bank"));
            return;   // no cooldown started
        }

        UUID id = caster.getUniqueId();
        int hold = integer("bank", "hold-seconds", BANK_HOLD_SECONDS);
        banked.put(id, bps);
        bankedUntil.put(id, System.currentTimeMillis() + hold * 1000L);

        safeVfx(() -> {
            HexShapes.ring(caster.getLocation().add(0, 0.1, 0), 1.0, 12, HexPalette.HASTA, 0.8f,
                    VfxLevel.CAST);
            AbilitySounds.note(caster, Sound.BLOCK_CONDUIT_ACTIVATE, 0.7f, 1.6f);
        });
        caster.sendMessage(Glyphs.statusLine("Bank", HexColors.HASTA,
                Component.text(String.format("held %.1f b/s, press again within %ds", bps, hold),
                        NamedTextColor.GRAY)));
    }

    /**
     * Spends the banked speed in one go.
     *
     * <p><b>A single impulse, which is what releasing it all at once means and what it should
     * always have been.</b> The old Bank's problem was never that it was an impulse: it was that
     * the impulse was 0.28 blocks per tick, which travels 0.7 blocks. Scaled properly, one throw
     * covers 9 blocks off a sprint, 12 off a gallop and 20 off an elytra dive.
     *
     * <p>The {@link #BANK_LIFT} is load-bearing, not polish. Ground friction is roughly 0.6 per
     * tick where air drag is 0.91, so a flat release never gets off the floor and dies almost
     * immediately however large it is.
     */
    private void releaseBank(Player caster, double storedBps) {
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        UUID id = caster.getUniqueId();
        clearBank(id);
        cooldowns.start(caster, "bank", cooldownMs("bank", BANK_COOLDOWN_MS));

        double impulse = Math.min(num("bank", "max-impulse", BANK_MAX_IMPULSE),
                num("bank", "min-impulse", BANK_MIN_IMPULSE)
                        + num("bank", "per-bps", BANK_PER_BPS) * storedBps);

        Vector aim = caster.getEyeLocation().getDirection();
        if (aim.lengthSquared() < 1.0E-6) aim = new Vector(0, 0, 1);
        Vector launch = aim.normalize().multiply(impulse);
        launch.setY(launch.getY() + num("bank", "lift", BANK_LIFT));
        if (finite(launch)) caster.setVelocity(launch);

        int immune = integer("bank", "fall-immune-seconds", BANK_FALL_IMMUNE_SECONDS);
        fallImmune.put(id, System.currentTimeMillis() + immune * 1000L);

        safeVfx(() -> {
            HexShapes.burst(caster.getLocation(), HexPalette.HASTA, 18, 0.45, 0.12, VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_BREEZE_SHOOT, 0.9f, 1.2f);
        });
        caster.sendMessage(Glyphs.statusLine("Bank", HexColors.HASTA,
                Component.text(String.format("spent %.1f b/s", storedBps), NamedTextColor.GRAY)));
    }

    /** @return whether every component is real, so a bad value never reaches setVelocity. */
    private static boolean finite(Vector v) {
        return Double.isFinite(v.getX()) && Double.isFinite(v.getY()) && Double.isFinite(v.getZ());
    }

    private void clearBank(UUID id) {
        banked.remove(id);
        bankedUntil.remove(id);
    }

    // ==============================================================================================
    //  Harpoon
    // ==============================================================================================

    private void castHarpoon(Player caster) {
        if (!featureOn("harpoon")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "harpoon")) {
            AbilityFeedback.denyCooldown(caster, "Harpoon", "harpoon",
                    cooldowns.remainingSeconds(caster, "harpoon"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        HastaHarpoonSession live = harpoons.get(caster.getUniqueId());
        if (live != null && live.isActive()) return;

        cooldowns.start(caster, "harpoon", cooldownMs("harpoon", HARPOON_COOLDOWN_MS));

        harpoons.put(caster.getUniqueId(), new HastaHarpoonSession(plugin, caster,
                num("harpoon", "range", HARPOON_RANGE),
                num("harpoon", "hook-speed", HARPOON_SPEED),
                num("harpoon", "stop-distance", HARPOON_STOP_DISTANCE),
                integer("harpoon", "pull-ticks", HARPOON_PULL_TICKS),
                num("harpoon", "pull-speed", HARPOON_PULL_SPEED),
                e -> isEnemy(caster, e),
                (victim, distance) -> onHarpoonHook(victim),
                (victim, closed) -> onHarpoonArrive(caster, victim),
                where -> onHarpoonMiss(caster, where)));

        safeVfx(() -> AbilitySounds.note(caster.getLocation(), Sound.ITEM_TRIDENT_THROW,
                0.8f, 1.3f));
    }

    private void onHarpoonHook(LivingEntity victim) {
        // Dismounted before the drag. Reeling a rider while they are still seated drags the saddle
        // and the passenger apart on the client.
        if (victim.getVehicle() != null) victim.leaveVehicle();
        safeVfx(() -> AbilitySounds.note(victim.getLocation(), Sound.BLOCK_CHAIN_HIT, 1.0f, 0.7f));
    }

    private void onHarpoonArrive(Player caster, LivingEntity victim) {
        harpoons.remove(caster.getUniqueId());
        victim.setNoDamageTicks(0);
        victim.damage(num("harpoon", "damage", HARPOON_DAMAGE), caster);

        safeVfx(() -> AbilitySounds.note(victim.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT,
                1.0f, 0.9f));
        caster.sendMessage(Glyphs.statusLine("Harpoon", HexColors.HASTA,
                Component.text("landed", NamedTextColor.GRAY)));
    }

    private void onHarpoonMiss(Player caster, Location where) {
        harpoons.remove(caster.getUniqueId());

        // Half the cooldown back. A hook is a committed, aimed throw, and paying the full
        // twenty-five seconds for clipping a doorframe is what stops people using it at all.
        double refund = num("harpoon", "miss-refund", HARPOON_MISS_REFUND);
        if (cooldowns != null && refund > 0) cooldowns.reduce(caster, "harpoon", refund);

        safeVfx(() -> AbilitySounds.note(where, Sound.BLOCK_ANVIL_LAND, 0.4f, 1.8f));
        caster.sendMessage(deny("it found nothing"));
    }

    // ==============================================================================================
    //  Skewer
    // ==============================================================================================

    /**
     * Everything in a line, at a spear's reach.
     *
     * <p>Resolved in a single tick, so it needs no session: there is no window, nothing to
     * interrupt and nothing to clean up. The flourish is cosmetic and may be dropped under budget
     * without costing the hit.
     *
     * <p><b>Stops at terrain.</b> A thrust that passed through a wall to hit the three people
     * behind it would make cover meaningless, which is the same reason the Harpoon stops at blocks.
     */
    private void castSkewer(Player caster) {
        if (!featureOn("skewer")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "skewer")) {
            AbilityFeedback.denyCooldown(caster, "Skewer", "skewer",
                    cooldowns.remainingSeconds(caster, "skewer"));
            return;
        }

        double range = num("skewer", "range", SKEWER_RANGE);
        double radius = num("skewer", "radius", SKEWER_RADIUS);
        int maxTargets = integer("skewer", "max-targets", SKEWER_MAX_TARGETS);

        Location eye = caster.getEyeLocation();
        Vector direction = eye.getDirection();
        if (direction.lengthSquared() < 1.0E-6) return;
        direction = direction.normalize();

        List<LivingEntity> hit = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        Location cursor = eye.clone();
        Location tip = eye.clone();

        double stepped = 0;
        while (stepped < range && hit.size() < maxTargets) {
            cursor.add(direction.clone().multiply(0.5));
            stepped += 0.5;
            if (cursor.getWorld() == null) break;
            if (!cursor.getBlock().isPassable()) break;
            tip = cursor.clone();

            for (Entity nearby : cursor.getWorld()
                    .getNearbyEntities(cursor, radius, radius, radius)) {
                if (hit.size() >= maxTargets) break;
                if (!(nearby instanceof LivingEntity living)) continue;
                if (!isEnemy(caster, nearby)) continue;
                // Each target once, however many half-steps pass through their hitbox.
                if (!seen.add(nearby.getUniqueId())) continue;
                hit.add(living);
            }
        }

        cooldowns.start(caster, "skewer", cooldownMs("skewer", SKEWER_COOLDOWN_MS));

        double damage = num("skewer", "damage", SKEWER_DAMAGE);
        for (LivingEntity victim : hit) {
            victim.setNoDamageTicks(0);
            victim.damage(damage, caster);
        }

        final Location end = tip;
        final int struck = hit.size();
        safeVfx(() -> {
            HexShapes.line(eye, end, 12, HexPalette.HASTA, 0.8f, VfxLevel.MAJOR);
            HexShapes.burst(end, HexPalette.HASTA, 10, 0.3, 0.05, VfxLevel.CAST);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.0f, 0.7f);
            if (struck > 0) {
                AbilitySounds.note(end, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 0.8f);
            }
        });
        caster.sendMessage(Glyphs.statusLine("Skewer", HexColors.HASTA,
                Component.text(struck == 0 ? "through empty air" : "ran through " + struck,
                        NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  The Bank release's fall immunity
    // ==============================================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!hexOn()) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;

        Long until = fallImmune.get(player.getUniqueId());
        if (until != null && System.currentTimeMillis() <= until) {
            event.setCancelled(true);
        }
    }

    // ==============================================================================================
    //  Sweep: speed watching and the curse
    // ==============================================================================================

    /**
     * One task at one tick, over the holders only.
     *
     * <p>Still per-tick rather than on the shared twenty-tick passive task, because the sampler has
     * to be fed every tick to mean anything and the curse reads it. It does nothing at all for
     * anyone not holding the spear.
     */
    private void startSweep() {
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            prune(now);

            for (Player player : Bukkit.getOnlinePlayers()) {
                try {
                    UUID id = player.getUniqueId();
                    boolean holding = hexOn() && holdsHex(player)
                            && player.getGameMode() != GameMode.SPECTATOR;

                    if (!holding) {
                        SpeedSampler.unwatch(id);
                        clearInertia(player);
                        continue;
                    }
                    SpeedSampler.watch(id);
                    checkInertia(player, now);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Hasta sweep failed for " + player.getName(), e);
                }
            }
        }, 1L, 1L);
    }

    private void prune(long now) {
        fallImmune.entrySet().removeIf(e -> e.getValue() < now);
        harpoons.entrySet().removeIf(e -> !e.getValue().isActive());
        // A lapsed store is dropped here too, so the action bar stops advertising it even if the
        // holder never presses the key again.
        for (UUID id : new ArrayList<>(bankedUntil.keySet())) {
            Long until = bankedUntil.get(id);
            if (until != null && until < now) clearBank(id);
        }
    }

    /**
     * Inertia: the lance was never meant to be held still.
     *
     * <p>Measured from the sampler, so sitting motionless in a stationary vehicle counts as
     * standing still. Being <i>carried</i> by something moving does not.
     */
    private void checkInertia(Player player, long now) {
        if (!featureOn("inertia")) {
            clearInertia(player);
            return;
        }

        UUID id = player.getUniqueId();
        double bps = SpeedSampler.blocksPerSecond(player);
        double threshold = num("inertia", "still-bps", INERTIA_STILL_BPS);

        if (bps >= threshold) {
            lastMoving.put(id, now);
            clearInertia(player);
            return;
        }

        Long since = lastMoving.get(id);
        if (since == null) {
            // First pass for this holder: there is no span to measure yet, so the clock starts now.
            lastMoving.put(id, now);
            return;
        }

        long needed = (long) (num("inertia", "still-seconds", INERTIA_STILL_SECONDS) * 1000L);
        if (now - since < needed) return;

        double penalty = num("inertia", "armor-penalty", INERTIA_ARMOUR_PENALTY);
        if (Modifiers.add(player, Attribute.ARMOR, INERTIA_KEY, -Math.abs(penalty))
                && inertiaApplied.add(id)) {
            player.sendMessage(Glyphs.statusLine("Inertia", NamedTextColor.RED,
                    Component.text("standing still has cost you your guard",
                            NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.ITEM_ARMOR_EQUIP_CHAIN, 0.6f, 0.6f));
        } else {
            inertiaApplied.add(id);
        }
    }

    private void clearInertia(Player player) {
        if (!inertiaApplied.remove(player.getUniqueId())) return;
        Modifiers.clear(player, Attribute.ARMOR, INERTIA_KEY);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        endSessions(id);
        clearBank(id);
        fallImmune.remove(id);
        clearInertia(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // The sampler's window is meaningless across a world change, and it says so itself. The
        // banked figure came out of that window, so it goes with it.
        SpeedSampler.forget(id);
        endSessions(id);
        clearBank(id);
    }

    private void endSessions(UUID id) {
        HastaHarpoonSession harpoon = harpoons.remove(id);
        if (harpoon != null) harpoon.stop();
    }

    private void forget(Player player) {
        UUID id = player.getUniqueId();
        endSessions(id);
        SpeedSampler.forget(id);
        clearBank(id);
        fallImmune.remove(id);
        lastMoving.remove(id);
        lastSneak.remove(id);
        clearInertia(player);
    }

    /** Full teardown: every session stopped, every modifier off. */
    public void shutdown() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }

        for (HastaHarpoonSession harpoon : new ArrayList<>(harpoons.values())) harpoon.stop();
        harpoons.clear();

        for (UUID id : new ArrayList<>(inertiaApplied)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) Modifiers.clear(player, Attribute.ARMOR, INERTIA_KEY);
        }
        inertiaApplied.clear();

        banked.clear();
        bankedUntil.clear();
        fallImmune.clear();
        lastMoving.clear();
        lastSneak.clear();
    }
}
