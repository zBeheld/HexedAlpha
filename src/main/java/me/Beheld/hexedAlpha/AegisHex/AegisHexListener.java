package me.Beheld.hexedAlpha.AegisHex;

import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Modifiers;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.text.MeterBar;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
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
 * Aegis, "The Bulwark": the first non-weapon hex, and the first that can be held alongside another.
 *
 * <p>It lives in the off hand next to whatever you are swinging, so a player can carry Aegis and a
 * sword hex at once. {@code Hex.holds} is overridden to accept either hand, and the shared display
 * and aura code was taught to handle a player wielding two hexes rather than one.
 *
 * <p><b>Every active requires the shield to be raised.</b> Bulwark is earned only from damage the
 * shield actually stopped, so the resource and the abilities are both paid for by the same act.
 *
 * <p>The curse is the price of carrying a wall: twenty percent off everything you hit with.
 */
public class AegisHexListener implements Listener {

    /** Marks a shield the Aegis hex has been forged onto. */
    public static final NamespacedKey hasAegisHexKey = new NamespacedKey("hexed", "has_aegis_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long PLANT_COOLDOWN_MS = 60_000;
    public static final long RELEASE_COOLDOWN_MS = 20_000;
    public static final long TAUNT_COOLDOWN_MS = 45_000;

    // --- Bulwark (the resource) ---
    private static final int BULWARK_MAX = 100;
    private static final double BULWARK_PER_HP = 5.0;
    private static final double BULWARK_DECAY_PER_SECOND = 2.0;
    private static final int BULWARK_DECAY_IDLE_SECONDS = 10;
    private static final TextColor BULWARK_BAR_COLOR = TextColor.color(0xC8D1DA);

    // --- Plant ---
    private static final int PLANT_SECONDS = 10;
    private static final double PLANT_HEALTH = 40.0;
    private static final double PLANT_DISTANCE = 2.0;
    private static final double PLANT_PROJECTILE_COST = 4.0;
    private static final double PLANT_MELEE_COST = 5.0;

    // --- Release ---
    private static final int RELEASE_MIN_ENERGY = 30;
    private static final double RELEASE_PER_ENERGY = 0.15;
    private static final double RELEASE_MAX_DAMAGE = 15.0;
    private static final double RELEASE_RANGE = 6.0;
    private static final double RELEASE_CONE_DEGREES = 60.0;
    private static final double RELEASE_KNOCKBACK = 1.2;

    // --- Taunt ---
    private static final int TAUNT_SECONDS = 5;
    private static final double TAUNT_RADIUS = 12.0;
    private static final double TAUNT_PLAYER_RADIUS = 8.0;
    private static final double TAUNT_DAMAGE_REDUCTION = 0.30;

    // --- Passives ---
    private static final double BLOCK_KNOCKBACK_RESISTANCE = 1.0;
    private static final double COVER_RADIUS = 3.0;
    private static final double COVER_REDUCTION = 0.30;

    // --- Shieldwall ---
    private static final int SHIELDWALL_DISABLE_TICKS = 40;

    // --- Burdened (curse) ---
    private static final double BURDENED_MELEE_PENALTY = 0.20;

    private static final NamespacedKey BLOCK_KB_KEY =
            new NamespacedKey("hexedalpha", "aegis_block_knockback");

    private static final long DOUBLE_SNEAK_MS = 400;

    private static AegisHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Bulwark energy. In memory: it is a combat resource, and a fight does not survive a relog. */
    private final Map<UUID, Double> bulwark = new HashMap<>();
    /** When each holder last stopped something with the shield, for the decay clock. */
    private final Map<UUID, Long> lastBlocked = new HashMap<>();
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Live walls, at most one per holder. */
    private final Map<UUID, AegisBarrierSession> walls = new HashMap<>();
    /** Taunted players, and when the taunt lapses. Keyed by the TAUNTED player. */
    private final Map<UUID, Long> taunted = new HashMap<>();
    /** Who taunted them, which is the one player they can still hit at full strength. */
    private final Map<UUID, UUID> taunters = new HashMap<>();
    /** Holders carrying the blocking knockback modifier, so it comes off exactly once. */
    private final Set<UUID> blockKbApplied = new HashSet<>();

    private BukkitTask sweepTask;

    public AegisHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startSweep();
    }

    public static AegisHexListener getInstance() {
        return instance;
    }

    public static boolean isAegisHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasAegisHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * @return the Aegis shield the player is holding in either hand, or {@code null}.
     *
     * <p>Off hand is checked first, because that is where a shield belongs and where it will be
     * nine times out of ten.
     */
    public static ItemStack heldShield(Player player) {
        ItemStack off = player.getInventory().getItemInOffHand();
        if (isAegisHexed(off)) return off;
        ItemStack main = player.getInventory().getItemInMainHand();
        return isAegisHexed(main) ? main : null;
    }

    /** @return whether the player is holding Aegis in either hand. The basis of {@code Hex.holds}. */
    public static boolean holdsAegis(Player player) {
        return player != null && heldShield(player) != null;
    }

    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isAegisHexed(item)) return true;
        }
        return isAegisHexed(player.getInventory().getItemInOffHand());
    }

    /**
     * @return whether Aegis is allowed to act for this player right now.
     *
     * <p>{@code allow-with-other-hex} exists because Aegis shares its gestures with whatever hex is
     * in the main hand: both listeners see the same F press. Setting it to false makes Aegis inert
     * while another hex is held, which removes the overlap entirely at the cost of the combination.
     */
    private boolean aegisActive(Player player) {
        if (!holdsAegis(player)) return false;
        if (player.getGameMode() == GameMode.SPECTATOR) return false;
        HexConfig cfg = HexConfig.get();
        boolean allowWithOther = cfg == null
                || cfg.flag("aegis", "holding", "allow-with-other-hex", true);
        if (allowWithOther) return true;
        return !holdsAnotherHex(player);
    }

    /** @return whether the player's MAIN hand holds a different hex's weapon. */
    private boolean holdsAnotherHex(Player player) {
        try {
            var registry = me.Beheld.hexedAlpha.HexedAlpha.getInstance().getHexRegistry();
            if (registry == null) return false;
            ItemStack main = player.getInventory().getItemInMainHand();
            for (var hex : registry.all()) {
                if (hex.id().equals("aegis")) continue;
                if (hex.isHexedWeapon(main)) return true;
            }
        } catch (Exception ignored) {
            // Registry unavailable: assume no other hex, which keeps Aegis working.
        }
        return false;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("aegis");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("aegis")) return false;
        return cfg.flag("aegis", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("aegis", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("aegis", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("aegis", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Bulwark", HexColors.AEGIS,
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
            plugin.getLogger().warning("Aegis VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aegis feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Bulwark
    // ==============================================================================================

    private int bulwarkMax() {
        return Math.max(1, integer("bulwark", "max", BULWARK_MAX));
    }

    private double bulwarkOf(UUID id) {
        return Math.max(0, Math.min(bulwarkMax(), bulwark.getOrDefault(id, 0.0)));
    }

    /** The Bulwark meter. One tinted glyph, so nothing may ever be appended to it. */
    public Component buildBulwarkBar(Player player) {
        if (player == null || !holdsAegis(player) || !hexOn() || !featureOn("bulwark")) {
            return Component.empty();
        }
        return MeterBar.build("aegis", "bulwark", bulwarkOf(player.getUniqueId()), bulwarkMax(),
                BULWARK_BAR_COLOR, MeterBar.DEFAULT_FONT);
    }

    /**
     * The numeric reading and the wall's remaining strength, on the slot line.
     *
     * <p>Release has a minimum cost, so a holder needs the number to know whether they can afford
     * it. A filled bar cannot answer that.
     */
    public Component buildBulwarkCount(Player player) {
        if (player == null || !holdsAegis(player) || !hexOn()) return Component.empty();

        Component line = Component.text((int) bulwarkOf(player.getUniqueId()) + "/" + bulwarkMax(),
                HexColors.AEGIS);

        AegisBarrierSession wall = walls.get(player.getUniqueId());
        if (wall != null && wall.isActive()) {
            line = line.append(Component.text(
                    String.format("  WALL %d%%", Math.round(wall.healthFraction() * 100)),
                    NamedTextColor.GRAY));
        }
        if (taunted.containsKey(player.getUniqueId())) {
            line = line.append(Component.text("  TAUNTED", NamedTextColor.RED));
        }
        return line;
    }

    /**
     * Bulwark is earned only from damage the shield actually stopped.
     *
     * <p>Measured in two layers, because how a blocked hit is reported has changed across versions.
     * The {@code BLOCKING} damage modifier is the precise answer when the server offers it on this
     * event, and it is only read here on genuine incoming damage, never on a synthesised one. When
     * it is unavailable the difference between the original and the final damage is used instead,
     * gated on the player genuinely blocking, which gets the same number by subtraction.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlocked(EntityDamageEvent event) {
        if (!hexOn() || !featureOn("bulwark")) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!aegisActive(player)) return;

        double blocked = 0.0;
        try {
            if (event.isApplicable(EntityDamageEvent.DamageModifier.BLOCKING)) {
                blocked = Math.abs(event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING));
            }
        } catch (Exception ignored) {
            // The modifier is not available on this event. Fall through to the subtraction.
        }
        if (blocked <= 0.0 && player.isBlocking()) {
            blocked = Math.max(0.0, event.getDamage() - event.getFinalDamage());
        }
        if (blocked <= 0.0) return;

        UUID id = player.getUniqueId();
        double gain = blocked * num("bulwark", "per-hp-blocked", BULWARK_PER_HP);
        bulwark.put(id, Math.min(bulwarkMax(), bulwarkOf(id) + gain));
        lastBlocked.put(id, System.currentTimeMillis());

        safeVfx(() -> {
            HexShapes.burst(player.getEyeLocation(), HexPalette.AEGIS, 6, 0.3, 0.02,
                    VfxLevel.AMBIENT);
            AbilitySounds.note(player, Sound.ITEM_SHIELD_BLOCK, 0.5f, 1.3f);
        });
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>Blocking + F</b> plants the wall, <b>blocking + sneak + F</b> releases the charge. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!aegisActive(player) || !hexOn()) return;
        // The shield has to be up. That is the whole input contract, and it is also what makes
        // Bulwark and the abilities paid for by the same act.
        if (!player.isBlocking()) return;

        event.setCancelled(true);
        if (player.isSneaking()) {
            guarded("release", player, () -> castRelease(player));
        } else {
            guarded("plant", player, () -> castPlant(player));
        }
    }

    /** <b>Blocking + double sneak</b> taunts. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!aegisActive(player) || !hexOn()) return;
        if (!player.isBlocking()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("taunt", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("taunt", player, () -> castTaunt(player));
    }

    // ==============================================================================================
    //  Plant
    // ==============================================================================================

    private void castPlant(Player caster) {
        if (!featureOn("plant")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "plant")) {
            AbilityFeedback.denyCooldown(caster, "Plant", "plant",
                    cooldowns.remainingSeconds(caster, "plant"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        AegisBarrierSession live = walls.get(caster.getUniqueId());
        if (live != null && live.isActive()) {
            caster.sendMessage(deny("a wall is already standing"));
            return;
        }

        AegisBarrierSession wall = new AegisBarrierSession(plugin, caster,
                num("plant", "barrier-health", PLANT_HEALTH),
                num("plant", "melee-cost", PLANT_MELEE_COST),
                (int) (num("plant", "duration-seconds", PLANT_SECONDS) * 20),
                num("plant", "distance", PLANT_DISTANCE),
                plateMaterial());

        if (!wall.placedAny()) {
            // Nothing could be placed: no air in front, or the region refused every position.
            // Ended and refunded rather than charging a minute for a wall that is not there.
            wall.stop();
            caster.sendMessage(deny("nowhere to set it"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "plant"));
            return;
        }

        cooldowns.start(caster, "plant", cooldownMs("plant", PLANT_COOLDOWN_MS));
        walls.put(caster.getUniqueId(), wall);

        safeVfx(() -> {
            HexShapes.burst(caster.getLocation(), HexPalette.AEGIS, 18, 0.5, 0.04, VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.8f, 1.1f);
        });
        caster.sendMessage(Glyphs.statusLine("Plant", HexColors.AEGIS,
                Component.text("set", NamedTextColor.GRAY)));
    }

    private Material plateMaterial() {
        HexConfig cfg = HexConfig.get();
        String raw = cfg == null ? null : cfg.string("aegis", "plant", "plate-material", null);
        if (raw != null && !raw.isBlank()) {
            Material parsed = Material.matchMaterial(raw.trim());
            if (parsed != null && parsed.isBlock()) return parsed;
        }
        return HexPalette.AEGIS.edgeMaterial();
    }

    /** A projectile that lands on the wall is paid for out of the wall. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onProjectileHit(ProjectileHitEvent event) {
        if (!hexOn() || !featureOn("plant")) return;
        if (event.getHitBlock() == null) return;
        if (walls.isEmpty()) return;

        for (AegisBarrierSession wall : new ArrayList<>(walls.values())) {
            if (!wall.isActive() || !wall.owns(event.getHitBlock())) continue;
            boolean broke = wall.absorb(num("plant", "projectile-cost", PLANT_PROJECTILE_COST));
            Projectile projectile = event.getEntity();
            final Location at = projectile.getLocation();
            safeVfx(() -> {
                HexShapes.burst(at, HexPalette.AEGIS, 8, 0.25, 0.03, VfxLevel.CAST);
                AbilitySounds.note(at, Sound.ITEM_SHIELD_BLOCK, 0.7f, 1.5f);
            });
            if (broke) announceWallBroken(wall.ownerId());
            return;
        }
    }

    private void announceWallBroken(UUID ownerId) {
        walls.remove(ownerId);
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner == null) return;
        owner.sendMessage(Glyphs.statusLine("Plant", HexColors.AEGIS,
                Component.text("the wall is spent", NamedTextColor.GRAY)));
        safeVfx(() -> AbilitySounds.note(owner, Sound.BLOCK_ANVIL_DESTROY, 0.7f, 1.3f));
    }

    // ==============================================================================================
    //  Release
    // ==============================================================================================

    private void castRelease(Player caster) {
        if (!featureOn("release")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "release")) {
            AbilityFeedback.denyCooldown(caster, "Release", "release",
                    cooldowns.remainingSeconds(caster, "release"));
            return;
        }

        UUID id = caster.getUniqueId();
        double energy = bulwarkOf(id);
        int minimum = integer("release", "min-energy", RELEASE_MIN_ENERGY);
        if (energy < minimum) {
            caster.sendMessage(deny("not enough braced up (" + (int) energy + "/" + minimum + ")"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "release"));
            return;   // no cooldown started
        }

        cooldowns.start(caster, "release", cooldownMs("release", RELEASE_COOLDOWN_MS));
        bulwark.put(id, 0.0);

        double damage = Math.min(num("release", "max-damage", RELEASE_MAX_DAMAGE),
                energy * num("release", "per-energy", RELEASE_PER_ENERGY));
        double range = num("release", "range", RELEASE_RANGE);
        double halfAngle = Math.toRadians(num("release", "cone-degrees", RELEASE_CONE_DEGREES) / 2.0);
        double knockback = num("release", "knockback", RELEASE_KNOCKBACK);

        Location eye = caster.getEyeLocation();
        Vector facing = eye.getDirection();
        int struck = 0;

        for (Entity nearby : caster.getNearbyEntities(range, range, range)) {
            if (!isEnemy(caster, nearby)) continue;
            if (VfxSession.isTagged(nearby)) continue;

            Vector toward = nearby.getLocation().add(0, 0.5, 0).toVector()
                    .subtract(eye.toVector());
            if (toward.lengthSquared() < 1.0E-6) continue;
            if (toward.length() > range) continue;
            // A cone, not a sphere: the shield faces one way, and so does what comes off it.
            if (facing.angle(toward) > halfAngle) continue;

            LivingEntity victim = (LivingEntity) nearby;
            victim.damage(damage, caster);
            Vector push = toward.clone().normalize().multiply(knockback);
            push.setY(Math.max(0.3, push.getY()));
            victim.setVelocity(push);
            struck++;
        }

        final int hit = struck;
        final double shown = damage;
        safeVfx(() -> {
            HexShapes.cone(eye, range * Math.tan(halfAngle), range, 40, HexPalette.AEGIS,
                    1.2f);
            AbilitySounds.note(caster.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 0.6f);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK,
                    0.9f, 0.8f);
        });
        caster.sendMessage(Glyphs.statusLine("Release", HexColors.AEGIS,
                Component.text(String.format("%.1f to %d", shown, hit), NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Taunt
    // ==============================================================================================

    private void castTaunt(Player caster) {
        if (!featureOn("taunt")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "taunt")) {
            AbilityFeedback.denyCooldown(caster, "Taunt", "taunt",
                    cooldowns.remainingSeconds(caster, "taunt"));
            return;
        }

        cooldowns.start(caster, "taunt", cooldownMs("taunt", TAUNT_COOLDOWN_MS));

        double mobRadius = num("taunt", "radius", TAUNT_RADIUS);
        double playerRadius = num("taunt", "player-radius", TAUNT_PLAYER_RADIUS);
        long until = System.currentTimeMillis()
                + (long) (num("taunt", "duration-seconds", TAUNT_SECONDS) * 1000L);

        int mobs = 0;
        int players = 0;
        double reach = Math.max(mobRadius, playerRadius);

        for (Entity nearby : caster.getNearbyEntities(reach, reach, reach)) {
            try {
                if (nearby instanceof Player other) {
                    if (!isEnemy(caster, other)) continue;
                    if (other.getLocation().distance(caster.getLocation()) > playerRadius) continue;
                    taunted.put(other.getUniqueId(), until);
                    taunters.put(other.getUniqueId(), caster.getUniqueId());
                    other.sendMessage(Glyphs.statusLine("Taunted", HexColors.AEGIS,
                            Component.text("you can barely hit anyone but " + caster.getName(),
                                    NamedTextColor.GRAY)));
                    players++;
                    continue;
                }

                // Hostiles and anything another hex summoned. A summoned helper is tagged, so it
                // can be pulled off its owner without this needing to know which hex made it.
                if (!(nearby instanceof Mob mob)) continue;
                if (!(mob instanceof Monster) && !VfxSession.isTagged(mob)) continue;
                if (mob.getLocation().distance(caster.getLocation()) > mobRadius) continue;
                mob.setTarget(caster);
                mobs++;
            } catch (Exception ignored) {
                // One uncooperative entity never stops the sweep.
            }
        }

        final int mobCount = mobs;
        final int playerCount = players;
        safeVfx(() -> {
            // shockwave, not expandingRings: that helper draws ONE frame and relies on the
            // caller's own task to animate it, so calling it once renders a single static ring.
            HexShapes.shockwave(caster.getLocation().add(0, 0.2, 0), mobRadius, 12,
                    HexPalette.AEGIS, VfxLevel.MAJOR, caster.getUniqueId());
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.0f, 0.8f);
        });
        caster.sendMessage(Glyphs.statusLine("Taunt", HexColors.AEGIS,
                Component.text(mobCount + " drawn, " + playerCount + " marked",
                        NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Damage: Taunt, Burdened and the cover passive
    // ==============================================================================================

    /**
     * Outgoing damage, all in one handler.
     *
     * <p>{@code setDamage(double)} rather than a {@code DamageModifier}: these hits include ability
     * damage, and the modifier map is only meaningful on genuine vanilla melee.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageDealt(EntityDamageByEntityEvent event) {
        if (!hexOn()) return;
        if (!(event.getDamager() instanceof Player attacker)) return;

        try {
            double damage = event.getDamage();

            // Taunted: everything except the taunter hits soft.
            Long until = taunted.get(attacker.getUniqueId());
            if (until != null && featureOn("taunt")) {
                if (System.currentTimeMillis() > until) {
                    taunted.remove(attacker.getUniqueId());
                    taunters.remove(attacker.getUniqueId());
                } else {
                    UUID taunter = taunters.get(attacker.getUniqueId());
                    boolean hittingTaunter = taunter != null
                            && taunter.equals(event.getEntity().getUniqueId());
                    if (!hittingTaunter) {
                        damage *= 1.0 - num("taunt", "damage-reduction", TAUNT_DAMAGE_REDUCTION);
                    }
                }
            }

            // Burdened: carrying a wall costs you on the swing. Carried, not held, so stowing the
            // shield in a backpack slot does not dodge the curse.
            if (featureOn("burdened") && carriesHex(attacker) && isMelee(event.getCause())) {
                damage *= 1.0 - num("burdened", "melee-penalty", BURDENED_MELEE_PENALTY);
            }

            event.setDamage(damage);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aegis outgoing damage failed for " + attacker.getName(), e);
        }
    }

    /**
     * The cover passive: anyone standing behind a raised Aegis takes less from arrows.
     *
     * <p>"Behind" is a dot product against the holder's facing, so it is genuinely the sheltered
     * side rather than merely nearby. Checked against every Aegis holder in range of the victim,
     * which is a short list by construction.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileDamage(EntityDamageByEntityEvent event) {
        if (!hexOn() || !featureOn("cover")) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!(event.getDamager() instanceof Projectile)) return;

        try {
            double radius = num("cover", "radius", COVER_RADIUS);
            for (Entity nearby : victim.getNearbyEntities(radius, radius, radius)) {
                if (!(nearby instanceof Player shieldBearer)) continue;
                // aegisActive itself is NOT widened: it gates Plant, Release and Taunt as
                // well. Only this passive call site is, and the raised shield is the item
                // condition, which is never faked for a borrower.
                if (!PassiveShare.or(aegisActive(shieldBearer), shieldBearer, "aegis")
                        || !shieldBearer.isBlocking()) {
                    continue;
                }
                // Allies only. Trust answers who counts as one, so an enemy's shield never covers
                // you, which would otherwise be a free reduction for standing near them.
                if (isEnemy(shieldBearer, victim)) continue;

                Vector toVictim = victim.getLocation().toVector()
                        .subtract(shieldBearer.getLocation().toVector());
                if (toVictim.lengthSquared() < 1.0E-6) continue;
                Vector facing = shieldBearer.getEyeLocation().getDirection();
                // Negative dot means the victim is on the far side from where the bearer looks.
                if (facing.dot(toVictim.normalize()) >= 0) continue;

                event.setDamage(event.getDamage()
                        * (1.0 - num("cover", "reduction", COVER_REDUCTION)));
                final Location at = victim.getEyeLocation();
                safeVfx(() -> HexShapes.burst(at, HexPalette.AEGIS, 5, 0.25, 0.02,
                        VfxLevel.AMBIENT));
                return;
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Aegis cover passive failed for " + victim.getName(), e);
        }
    }

    private static boolean isMelee(EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
    }

    /** The shield never wears out. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemDamage(PlayerItemDamageEvent event) {
        if (!hexOn() || !featureOn("durability")) return;
        if (!isAegisHexed(event.getItem())) return;
        event.setCancelled(true);
    }

    /**
     * Shieldwall: an axe hit puts the shield down for two seconds instead of five.
     *
     * <p>Paper reports the disable as its own event with a settable cooldown, which is the only
     * clean way to shorten it: clearing the item cooldown afterwards would fight the client's own
     * prediction and flicker.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShieldDisable(PlayerShieldDisableEvent event) {
        if (!hexOn() || !featureOn("shieldwall")) return;
        Player player = event.getPlayer();
        if (!holdsAegis(player)) return;
        int ticks = integer("shieldwall", "disable-ticks", SHIELDWALL_DISABLE_TICKS);
        if (ticks < event.getCooldown()) event.setCooldown(ticks);
    }

    // ==============================================================================================
    //  Sweep: decay, the blocking modifier and expiry
    // ==============================================================================================

    private void startSweep() {
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            prune(now);

            for (Player player : Bukkit.getOnlinePlayers()) {
                try {
                    if (!hexOn() || !PassiveShare.or(aegisActive(player), player, "aegis")) {
                        clearBlockKb(player);
                        continue;
                    }
                    applyBlockingPassive(player);
                    decay(player, now);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Aegis sweep failed for " + player.getName(), e);
                }
            }
        }, 10L, 10L);
    }

    private void prune(long now) {
        taunted.entrySet().removeIf(e -> e.getValue() < now);
        taunters.keySet().removeIf(id -> !taunted.containsKey(id));
        walls.entrySet().removeIf(e -> {
            if (e.getValue().isActive()) return false;
            e.getValue().stop();
            return true;
        });
    }

    /** +1 knockback resistance, but only while the shield is actually up. */
    private void applyBlockingPassive(Player player) {
        if (!featureOn("bracing")) {
            clearBlockKb(player);
            return;
        }
        if (player.isBlocking()) {
            Modifiers.add(player, Attribute.KNOCKBACK_RESISTANCE, BLOCK_KB_KEY,
                    num("bracing", "knockback-resistance", BLOCK_KNOCKBACK_RESISTANCE));
            blockKbApplied.add(player.getUniqueId());
        } else {
            clearBlockKb(player);
        }
    }

    private void clearBlockKb(Player player) {
        if (!blockKbApplied.remove(player.getUniqueId())) return;
        Modifiers.clear(player, Attribute.KNOCKBACK_RESISTANCE, BLOCK_KB_KEY);
    }

    /** Bulwark bleeds away once the holder has stopped blocking anything for long enough. */
    private void decay(Player player, long now) {
        if (!featureOn("bulwark")) return;
        UUID id = player.getUniqueId();
        double energy = bulwarkOf(id);
        if (energy <= 0) return;

        long idle = now - lastBlocked.getOrDefault(id, 0L);
        long grace = (long) (num("bulwark", "decay-idle-seconds", BULWARK_DECAY_IDLE_SECONDS)
                * 1000L);
        if (idle < grace) return;

        // The sweep runs every ten ticks, so half a second of decay per pass.
        double perSecond = num("bulwark", "decay-per-second", BULWARK_DECAY_PER_SECOND);
        bulwark.put(id, Math.max(0.0, energy - perSecond * 0.5));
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
        AegisBarrierSession wall = walls.remove(id);
        if (wall != null) wall.stop();
        bulwark.remove(id);
        taunted.remove(id);
        taunters.remove(id);
        clearBlockKb(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // A wall cannot follow its owner, and leaving it standing in an empty world is litter.
        AegisBarrierSession wall = walls.remove(event.getPlayer().getUniqueId());
        if (wall != null) wall.stop();
    }

    private void forget(Player player) {
        UUID id = player.getUniqueId();
        AegisBarrierSession wall = walls.remove(id);
        if (wall != null) wall.stop();
        bulwark.remove(id);
        lastBlocked.remove(id);
        lastSneak.remove(id);
        taunted.remove(id);
        taunters.remove(id);
        clearBlockKb(player);
    }

    /** Full teardown: every wall reverted, every modifier off. */
    public void shutdown() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
        for (AegisBarrierSession wall : new ArrayList<>(walls.values())) {
            wall.stop();
        }
        walls.clear();

        for (UUID id : new ArrayList<>(blockKbApplied)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                Modifiers.clear(player, Attribute.KNOCKBACK_RESISTANCE, BLOCK_KB_KEY);
            }
        }
        blockKbApplied.clear();

        bulwark.clear();
        lastBlocked.clear();
        taunted.clear();
        taunters.clear();
    }
}
