package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.event.HexAbilityCastEvent;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Warden;
import org.bukkit.entity.WindCharge;
import org.bukkit.entity.Wither;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.Duration;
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
 * Augurium, "The Omen": you do not out-trade people, you tell them what is about to happen.
 *
 * <p>Three moves, and two of them are announcements. <b>Shadow Daggers</b> is the only one that
 * deals damage, and it exists so the hex can open a fight rather than only react to one. Even that
 * one is conditional: the blades home, and the damage is paid for landing <b>all</b> of a throw on
 * one target, through armour, once. <b>Hubris</b> and <b>Doom</b> both put a public, labelled mark
 * on their target: they see a glyph over their head, a title, and a countdown.
 *
 * <p><b>The marks are loud on purpose, and that is the design rather than a concession.</b> Hubris
 * is a conditional that never fires if the target stops casting and stops eating apples, so hiding
 * the condition would delete the counterplay. Doom cannot be played around at all, which is exactly
 * why its target must know: the only answer is to keep the caster alive, and nobody does that by
 * accident.
 *
 * <p><b>Ill Omen</b> ties the three together: anything the holder has slowed, blinded or marked
 * takes more from everyone, so the hex plays as setup for whoever else is in the fight. The curse,
 * <b>Windless Fate</b>, is the cost: carry The Omen and the wind will not move you.
 */
public class AuguriumHexListener implements Listener {

    /** Marks a sword the Augurium hex has been forged onto. */
    public static final NamespacedKey hasAuguriumHexKey =
            new NamespacedKey("hexed", "has_augurium_hex");

    /**
     * Haruspex's stored-omen counters, kept <b>only</b> so they can be wiped.
     *
     * <p>Haruspex is gone and nothing writes these any more, but a blade forged before the rework
     * still carries them in its item data, where they would show in the lore as charges that can
     * never be released. {@link #scrubHaruspex} clears them off any weapon it sees. These keys
     * exist to be removed, not read.
     */
    private static final NamespacedKey legacyOmenCharges =
            new NamespacedKey("hexed", "augurium_omen_charges");
    private static final NamespacedKey legacyOmenLevel =
            new NamespacedKey("hexed", "augurium_omen_level");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long SHADOW_DAGGERS_COOLDOWN_MS = 30_000;
    public static final long HUBRIS_COOLDOWN_MS = 40_000;
    public static final long DOOM_COOLDOWN_MS = 300_000;

    // --- Shadow Daggers ---
    private static final int DAGGER_COUNT = 3;
    private static final double DAGGER_SPREAD_DEGREES = 12.0;
    private static final double DAGGER_SPEED = 1.8;
    private static final double DAGGER_RANGE = 24.0;
    private static final double DAGGER_HITBOX = 0.4;
    /**
     * Per dagger, and <b>zero by design</b>: a blade that lands on its own slows and blinds, and
     * that is all. The ability's damage is {@link #DAGGER_VOLLEY_TRUE_DAMAGE}, paid once for landing
     * the whole throw on one target. Raise this to give partial volleys a bite again.
     */
    private static final double DAGGER_DAMAGE = 0.0;
    /**
     * What all three blades in one target are worth: <b>2.5 hearts</b> that armour, resistance,
     * absorption and shields cannot reduce.
     *
     * <p>The same figure the tooltip has shown since the hex was written, and a far heavier hit than
     * it was. The 5.0 it replaced was ordinary damage, so netherite and Protection IV divided it by
     * about five before it landed; this amount lands whole. That is what pays for the cooldown
     * doubling, and it is the only damage the ability has.
     */
    private static final double DAGGER_VOLLEY_TRUE_DAMAGE = 5.0;
    /** How far around <b>a dagger</b> it hunts, not around the caster. */
    private static final double DAGGER_HOMING_RADIUS = 10.0;
    /** Off the dagger's own heading. Aiming 60 degrees wide still costs you the volley. */
    private static final double DAGGER_HOMING_LOCK_DEGREES = 45.0;
    /** 25 degrees a tick at 1.8 blocks a tick is a 4.1 block turn radius. */
    private static final double DAGGER_HOMING_TURN_DEGREES = 25.0;
    private static final int DAGGER_SLOW_TICKS = 60;
    private static final int DAGGER_BLIND_TICKS = 40;

    // --- Hubris ---
    private static final double TARGET_RANGE = 24.0;
    private static final int HUBRIS_SECONDS = 20;
    private static final double HUBRIS_BACKFIRE = 6.0;

    // --- Doom ---
    private static final int DOOM_SECONDS = 60;
    private static final long DOOM_DOUBLE_CLICK_MS = 350;
    private static final double DOOM_TETHER_RANGE = 32.0;
    private static final List<String> DOOM_EXCLUDED_CAUSES =
            List.of("KILL", "SUICIDE", "WORLD_BORDER");

    // --- Ill Omen ---
    private static final double ILL_OMEN_BONUS = 0.10;

    private static final long CURSE_MESSAGE_COOLDOWN_MS = 2_000;
    private static final long CLICK_DEBOUNCE_MS = 120;
    /** Swings this soon after a block-break swing are mining, not a deliberate click. */
    private static final long MINING_GRACE_MS = 300;

    private static AuguriumHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Live prophecies, Hubris and Doom together. One list, scanned by caster or by target. */
    private final List<AuguriumOmenSession> omens = new ArrayList<>();
    /** Daggers in flight, so a reload or a stop can clear their displays. */
    private final List<AuguriumDagger> daggers = new ArrayList<>();
    /** Who has afflicted whom, for Ill Omen. */
    private final AuguriumAfflictions afflictions = new AuguriumAfflictions();

    private final Map<UUID, Long> lastClick = new HashMap<>();
    private final Map<UUID, Long> clickDebounce = new HashMap<>();
    private final Map<UUID, Long> lastMining = new HashMap<>();
    private final Map<UUID, Long> lastCurseMessage = new HashMap<>();
    /** Weapons already scrubbed of Haruspex data this session, so the sweep does it once. */
    private final Set<UUID> scrubbed = new HashSet<>();

    private BukkitTask sweepTask;

    public AuguriumHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startSweep();
    }

    public static AuguriumHexListener getInstance() {
        return instance;
    }

    public static boolean isAuguriumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasAuguriumHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isAuguriumHexed(player.getInventory().getItemInMainHand());
    }

    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isAuguriumHexed(item)) return true;
        }
        return isAuguriumHexed(player.getInventory().getItemInOffHand());
    }

    /** @return the carried blade wherever it is, for the curse and the Haruspex scrub. */
    private static ItemStack carriedWeapon(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (isAuguriumHexed(main)) return main;
        ItemStack off = player.getInventory().getItemInOffHand();
        if (isAuguriumHexed(off)) return off;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isAuguriumHexed(item)) return item;
        }
        return null;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("augurium");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("augurium")) return false;
        return cfg.flag("augurium", ability, "enabled", true);
    }

    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("augurium", ability, key, def);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("augurium", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("augurium", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("augurium", ability, def);
    }

    private List<String> stringList(String ability, String key, List<String> def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        List<String> configured = cfg.stringList("augurium", ability, key, def);
        return configured == null || configured.isEmpty() ? def : configured;
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Omen", HexColors.AUGURIUM,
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
            plugin.getLogger().warning("Augurium VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Augurium feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Action bar
    // ==============================================================================================

    /**
     * The holder's own line: which prophecies they have out, and on whom.
     *
     * <p>Not a meter. Two marks, each either live or not, is a pair of facts rather than a quantity.
     * Carries no font, so it rides the slot line.
     */
    public Component buildOmenIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        Component line = Component.empty();
        for (AuguriumOmen omen : AuguriumOmen.values()) {
            AuguriumOmenSession live = mineOf(player.getUniqueId(), omen);
            if (live == null) continue;
            String name = targetNameOf(live.targetId());
            Component part = Component.text(
                    omen.glyph() + " " + live.remainingSeconds() + "s" + (name == null ? "" : " " + name),
                    omen.colour());
            line = line.equals(Component.empty()) ? part
                    : line.append(Component.text("  ")).append(part);
        }
        return line;
    }

    /**
     * The <b>target's</b> line: that they are marked, and for how much longer.
     *
     * <p>Appended to whatever bar they already have by {@code HexCooldownDisplay}, which is the only
     * action-bar writer in the plugin. Augurium deliberately does not send the bar itself: a second
     * writer would race the first and the two would flicker against each other. A marked player who
     * holds no hex of their own gets this line alone, which is the one case where the display sends
     * anything to a non-holder.
     *
     * <p>Public and empty for the unmarked, so the display can call it for every player.
     */
    public Component buildMarkIndicator(Player player) {
        if (player == null || !hexOn()) return Component.empty();

        Component line = Component.empty();
        for (AuguriumOmenSession live : omens) {
            if (!live.isActive() || !live.targetId().equals(player.getUniqueId())) continue;
            Component part = Component.text(
                    live.omen().glyph() + " " + live.omen().displayName() + " "
                            + live.remainingSeconds() + "s",
                    live.omen().colour());
            line = line.equals(Component.empty()) ? part
                    : line.append(Component.text("  ")).append(part);
        }
        return line;
    }

    private String targetNameOf(UUID id) {
        Entity entity = Bukkit.getEntity(id);
        if (entity == null) return null;
        return entity instanceof Player p ? p.getName() : entity.getType().name().toLowerCase(Locale.ROOT);
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> throws the daggers, <b>sneak + F</b> reads Hubris. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("hubris", player, () -> castHubris(player));
        } else {
            guarded("shadow_daggers", player, () -> castDaggers(player));
        }
    }

    /**
     * <b>Sneak + two left clicks</b> reads Doom.
     *
     * <p>Counted from {@link PlayerAnimationEvent} rather than {@link PlayerInteractEvent}, because
     * a left click lands as three different interact actions depending on what is in front of it,
     * and an attack on an entity produces none of them. The swing is the one signal every left
     * click shares, so air, blocks and entity hits all count, which is what the gesture needs.
     *
     * <p><b>{@code ARM_SWING} already means the main hand.</b> There is no {@code getHand()} on this
     * event; the type carries it, since {@code PlayerAnimationType} has exactly {@code ARM_SWING}
     * and {@code OFF_ARM_SWING}.
     *
     * <p><b>Mining is filtered out, and it has to be.</b> Breaking a block sends a swing every tick,
     * so a sneaking player digging while looking at something would read as a deliberate double
     * click and spend a five minute cooldown on a cast they never made. {@link BlockDamageEvent}
     * timestamps the dig, and swings within {@link #MINING_GRACE_MS} of one are ignored. Item use
     * and block placing send no swing at all and need no filter.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;
        if (!player.isSneaking()) return;
        if (!featureOn("doom")) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();

        if (now - lastMining.getOrDefault(id, 0L) < MINING_GRACE_MS) return;
        // A third click must not re-trigger off the second.
        if (now - clickDebounce.getOrDefault(id, 0L) < CLICK_DEBOUNCE_MS) return;
        clickDebounce.put(id, now);

        long window = (long) num("doom", "double-click-ms", DOOM_DOUBLE_CLICK_MS);
        Long previous = lastClick.get(id);
        if (previous == null || now - previous > window) {
            lastClick.put(id, now);
            return;
        }
        lastClick.remove(id);
        guarded("doom", player, () -> castDoom(player));
    }

    /** Timestamps a dig, so {@link #onSwing} can tell mining from a deliberate click. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDamage(BlockDamageEvent event) {
        lastMining.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    // ==============================================================================================
    //  Shadow Daggers
    // ==============================================================================================

    /**
     * A fan of homing blades, and the hex's only direct damage.
     *
     * <p>Each dagger is its own session with its own task, and they share one {@link AuguriumVolley}
     * so that each reports its hit into the same tally. <b>Landing every blade of one throw on one
     * target is the ability</b>: a blade on its own only slows and blinds, and the damage is a single
     * armour-ignoring payoff for the full throw.
     *
     * <p><b>Why the old one-dagger-per-target cap is gone.</b> It existed to stop a point-blank fan
     * stacking three lots of damage on one person. There is no per-dagger damage left to stack, and
     * the payoff lands once however many blades arrive, so the cap now has nothing to cap and would
     * make the condition impossible to meet.
     */
    private void castDaggers(Player caster) {
        if (!featureOn("shadow_daggers")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "shadow_daggers")) {
            AbilityFeedback.denyCooldown(caster, "Shadow Daggers", "shadow_daggers",
                    cooldowns.remainingSeconds(caster, "shadow_daggers"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        cooldowns.start(caster, "shadow_daggers",
                cooldownMs("shadow_daggers", SHADOW_DAGGERS_COOLDOWN_MS));

        int count = Math.max(1, integer("shadow_daggers", "dagger-count", DAGGER_COUNT));
        double spread = num("shadow_daggers", "spread-degrees", DAGGER_SPREAD_DEGREES);
        double speed = num("shadow_daggers", "speed", DAGGER_SPEED);
        double range = num("shadow_daggers", "range", DAGGER_RANGE);
        double hitbox = num("shadow_daggers", "hitbox", DAGGER_HITBOX);

        // Read per cast like every other number here, so /hexreload retunes the chase mid-session.
        AuguriumDagger.Homing homing = new AuguriumDagger.Homing(
                flag("shadow_daggers", "homing.enabled", true),
                num("shadow_daggers", "homing.radius", DAGGER_HOMING_RADIUS),
                num("shadow_daggers", "homing.lock-degrees", DAGGER_HOMING_LOCK_DEGREES),
                num("shadow_daggers", "homing.turn-degrees", DAGGER_HOMING_TURN_DEGREES));

        Vector aim = caster.getEyeLocation().getDirection();
        if (aim.lengthSquared() < 1.0E-6) aim = new Vector(0, 0, 1);

        // Shared by the whole throw: a tally per target, not a set of targets already hit, because
        // the question is now how many blades reached someone rather than whether any did.
        AuguriumVolley volley = new AuguriumVolley(count);

        for (int i = 0; i < count; i++) {
            // Centred on the look direction: with three daggers that is one straight ahead and one
            // either side, rather than the whole fan sitting off to one side of the crosshair. Each
            // blade then hunts from where it is, and the first to lock on sets the focus the rest
            // prefer, so a bystander standing a block from the target cannot take one blade and
            // void the whole throw.
            double offset = (i - (count - 1) / 2.0) * spread;
            Vector direction = rotateHorizontally(aim, offset);
            daggers.add(new AuguriumDagger(plugin, caster, direction, speed, range, hitbox,
                    Material.NETHERITE_SWORD,
                    e -> isEnemy(caster, e),
                    homing,
                    volley,
                    (struck, where) -> onDaggerHit(caster, struck, where, volley),
                    () -> daggers.removeIf(d -> !d.isActive())));
        }

        safeVfx(() -> AbilitySounds.note(caster.getLocation(), Sound.ENTITY_PHANTOM_FLAP,
                0.7f, 1.6f));
    }

    /** @return the aim turned {@code degrees} around the vertical axis, so the fan stays level. */
    private static Vector rotateHorizontally(Vector aim, double degrees) {
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double x = aim.getX() * cos - aim.getZ() * sin;
        double z = aim.getX() * sin + aim.getZ() * cos;
        return new Vector(x, aim.getY(), z).normalize();
    }

    private void onDaggerHit(Player caster, LivingEntity struck, Location where,
                             AuguriumVolley volley) {
        try {
            int landed = volley.record(struck.getUniqueId());
            int slowTicks = integer("shadow_daggers", "slow-ticks", DAGGER_SLOW_TICKS);
            int blindTicks = integer("shadow_daggers", "blind-ticks", DAGGER_BLIND_TICKS);

            // Zero by default, and then not dealt AT ALL rather than dealt as nothing: three
            // attributed hits of 0.0 would shove the target three times and flash them red three
            // times for damage that never arrived.
            double perDagger = num("shadow_daggers", "damage", DAGGER_DAMAGE);
            if (perDagger > 0) {
                struck.setNoDamageTicks(0);
                struck.damage(perDagger, caster);
            }
            struck.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slowTicks, 1,
                    true, true, true));
            struck.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, blindTicks, 0,
                    true, true, true));

            // Ill Omen reads THIS, not the potion effects: Slowness and Blindness come from a dozen
            // other places, and the passive is defined as "foes YOU have slowed".
            afflictions.mark(struck.getUniqueId(), caster.getUniqueId(),
                    Math.max(slowTicks, blindTicks) * 50L);

            safeVfx(() -> {
                where.getWorld().spawnParticle(Particle.SQUID_INK, where, 10, 0.2, 0.2, 0.2, 0.02);
                AbilitySounds.note(where, Sound.BLOCK_GLASS_BREAK, 0.7f, 1.8f);
            });

            if (volley.isComplete(landed)) payVolley(caster, struck, where);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Augurium dagger hit failed for " + caster.getName(), e);
        }
    }

    /**
     * Every blade of one throw reached one target, which is the wound they were all for.
     *
     * <p><b>Through armour, by writing health rather than by zeroing an event.</b>
     * {@link Combat#trueDamage} is the plugin's one armour-ignoring path and the attributed
     * zero-damage hit inside it is what credits a kill to the caster. The {@code DamageModifier}
     * route is deprecated in this Paper version and throws, so a caller that zeroed the reduction
     * modifiers would quietly land the raw amount with armour still applied.
     *
     * <p><b>Ill Omen does not amplify this</b>, and nor does anything else that reads
     * {@code EntityDamageEvent}: writing health directly fires no event for a listener to catch.
     * Hubris' backfire has always worked the same way. Speculum can still reflect it, because
     * {@code Combat.trueDamage} offers every amount to {@code HexDamage.tryReflect} first.
     */
    private void payVolley(Player caster, LivingEntity struck, Location where) {
        if (!flag("shadow_daggers", "full-volley.enabled", true)) return;
        double amount = num("shadow_daggers", "full-volley.true-damage",
                DAGGER_VOLLEY_TRUE_DAMAGE);
        if (amount <= 0) return;

        Combat.trueDamage(struck, amount, caster);

        safeVfx(() -> {
            where.getWorld().spawnParticle(Particle.CRIT, where, 18, 0.3, 0.3, 0.3, 0.25);
            AbilitySounds.note(where, Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.9f, 0.7f);
            // To the caster alone, because the condition is the one thing about this ability that is
            // hard to read from the outside: three blades landing sounds like one blade landing.
            AbilitySounds.note(caster, Sound.ENTITY_ARROW_HIT_PLAYER, 0.8f, 1.2f);
        });
    }

    // ==============================================================================================
    //  Hubris
    // ==============================================================================================

    /**
     * Marks a foe: their next ability or golden apple turns on them.
     *
     * <p>One target at a time per caster. Re-casting moves the mark rather than adding a second,
     * which is the whole simplification of the rework: the old hex was about managing a hand of
     * three prophecies, and this one is about choosing which single foe is about to regret acting.
     */
    private void castHubris(Player caster) {
        castOmen(caster, AuguriumOmen.HUBRIS, HUBRIS_COOLDOWN_MS, HUBRIS_SECONDS, false);
    }

    /** Hubris, triggered by the target using their own kit. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onHexCast(HexAbilityCastEvent event) {
        if (!hexOn() || !featureOn("hubris")) return;
        Player caster = event.getPlayer();
        if (caster == null) return;
        AuguriumOmenSession omen = omenOn(caster.getUniqueId(), AuguriumOmen.HUBRIS);
        if (omen == null) return;
        guarded("hubris-trigger", caster, () -> fireHubris(omen, caster));
    }

    /** Hubris, triggered by a golden apple. Fires on the finish, not on the first bite. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (!hexOn() || !featureOn("hubris")) return;
        Material type = event.getItem().getType();
        if (type != Material.GOLDEN_APPLE && type != Material.ENCHANTED_GOLDEN_APPLE) return;

        Player eater = event.getPlayer();
        AuguriumOmenSession omen = omenOn(eater.getUniqueId(), AuguriumOmen.HUBRIS);
        if (omen == null) return;
        guarded("hubris-trigger", eater, () -> fireHubris(omen, eater));
    }

    private void fireHubris(AuguriumOmenSession omen, Player target) {
        omen.consume();
        omens.remove(omen);
        Player caster = Bukkit.getPlayer(omen.casterId());

        double damage = num("hubris", "backfire-damage", HUBRIS_BACKFIRE);
        // True damage with the caster as the source, so credit, death messages and Trust all read
        // the way they would for a direct hit.
        Combat.trueDamage(target, damage, caster);

        safeVfx(() -> {
            HexShapes.burst(target.getEyeLocation(), HexPalette.AUGURIUM, 24, 0.5, 0.08,
                    VfxLevel.MAJOR);
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_WITCH_CELEBRATE, 0.9f, 0.8f);
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.0f, 0.6f);
        });
        target.showTitle(Title.title(
                Component.text("HUBRIS", AuguriumOmen.HUBRIS.colour(), TextDecoration.BOLD),
                Component.text("it had already seen you do that", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1200),
                        Duration.ofMillis(300))));
        if (caster != null) {
            caster.sendMessage(Glyphs.statusLine("Hubris", HexColors.AUGURIUM,
                    Component.text("came true on " + target.getName(), NamedTextColor.GRAY)));
        }
    }

    // ==============================================================================================
    //  Doom
    // ==============================================================================================

    /** Binds a foe's fate to the caster's: if the caster falls, so do they. */
    private void castDoom(Player caster) {
        castOmen(caster, AuguriumOmen.DOOM, DOOM_COOLDOWN_MS, DOOM_SECONDS, true);
    }

    /**
     * Places either prophecy.
     *
     * <p>Shared because everything except the target filter is identical: find who you are looking
     * at, replace your own previous mark of that kind, start the cooldown, spawn the session, and
     * tell both parties loudly. Only Doom allows a non-player target, and only Doom excludes bosses.
     */
    private void castOmen(Player caster, AuguriumOmen omen, long defaultCooldown,
                          int defaultSeconds, boolean allowMobs) {
        String key = omen.id();
        if (!featureOn(key)) return;
        if (cooldowns != null && cooldowns.isActive(caster, key)) {
            AbilityFeedback.denyCooldown(caster, omen.displayName(), key,
                    cooldowns.remainingSeconds(caster, key));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        double range = num(key, "target-range", TARGET_RANGE);
        boolean bossImmune = flag(key, "boss-immune", true);
        LivingEntity hit = LookUtil.rayEntity(caster, range, 1.0, e -> {
            if (!isEnemy(caster, e)) return false;
            if (!allowMobs && !(e instanceof Player)) return false;
            return !(allowMobs && bossImmune && isBoss(e));
        });
        if (hit == null) {
            caster.sendMessage(deny("nobody to read"));
            safeVfx(() -> AbilitySounds.playDeny(caster, key));
            return;   // no cooldown started
        }

        // One of each kind per caster: a new reading moves the old mark rather than stacking.
        AuguriumOmenSession previous = mineOf(caster.getUniqueId(), omen);
        if (previous != null) {
            previous.stop();
            omens.remove(previous);
        }

        cooldowns.start(caster, key, cooldownMs(key, defaultCooldown));

        int ticks = (int) (num(key, "duration-seconds", defaultSeconds) * 20);
        AuguriumOmenSession session = new AuguriumOmenSession(plugin, omen, caster, hit, ticks);
        omens.add(session);

        safeVfx(() -> {
            HexShapes.burst(hit.getEyeLocation().add(0, 0.7, 0), HexPalette.AUGURIUM, 18, 0.35,
                    0.04, VfxLevel.CAST);
            HexShapes.beam(caster.getEyeLocation(), hit.getEyeLocation(), HexPalette.AUGURIUM,
                    VfxLevel.CAST);
        });

        caster.sendMessage(Glyphs.statusLine(omen.displayName(), HexColors.AUGURIUM,
                Component.text("read over " + describe(hit), NamedTextColor.GRAY)));
        alertTarget(omen, caster, hit, ticks / 20);
    }

    /**
     * Tells the target, loudly.
     *
     * <p>A title, a sound and a message, on top of the glyph over their head and the countdown on
     * their bar. Four channels for one fact, which is not redundancy here: a player mid-fight reads
     * none of them reliably, and the mark existing without being noticed is the failure mode the
     * old hex actually had.
     */
    private void alertTarget(AuguriumOmen omen, Player caster, LivingEntity target, int seconds) {
        if (!(target instanceof Player player)) return;

        if (flag(omen.id(), "alert-title", true)) {
            Component heading = omen == AuguriumOmen.DOOM
                    ? Component.text("DOOMED", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                    : Component.text("HUBRIS", omen.colour(), TextDecoration.BOLD);
            Component sub = omen == AuguriumOmen.DOOM
                    ? Component.text("If they fall, you fall with them. " + seconds + "s",
                            NamedTextColor.GRAY)
                    : Component.text("Your next ability or golden apple will turn on you",
                            NamedTextColor.GRAY);
            player.showTitle(Title.title(heading, sub, Title.Times.times(
                    Duration.ofMillis(200), Duration.ofMillis(1600), Duration.ofMillis(400))));
        }

        safeVfx(() -> {
            if (omen == AuguriumOmen.DOOM) {
                // A toll, not a sting: pitched as low as the API allows so it reads as final.
                AbilitySounds.note(player, Sound.BLOCK_BELL_USE, 1.0f, 0.5f);
                AbilitySounds.note(player, Sound.ENTITY_WITHER_SPAWN, 0.35f, 0.6f);
            } else {
                AbilitySounds.note(player, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.35f, 1.0f);
                AbilitySounds.note(player, Sound.BLOCK_BELL_RESONATE, 0.8f, 1.4f);
            }
        });

        player.sendMessage(Glyphs.statusLine(omen.displayName(), omen.colour(),
                Component.text("set off by " + omen.triggerText(), NamedTextColor.GRAY)));
    }

    private static boolean isBoss(Entity entity) {
        return entity instanceof EnderDragon || entity instanceof Wither
                || entity instanceof Warden;
    }

    private static String describe(LivingEntity entity) {
        return entity instanceof Player p ? p.getName()
                : entity.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /**
     * The caster's death collects every Doom they have out.
     *
     * <p><b>Excluded causes matter more than they look.</b> A Doom that fired on {@code /kill} would
     * make the ability a one-sided execution for anyone with command access, and one that fired on
     * the world border or a {@code SUICIDE} would reward a caster for throwing themselves away. Void
     * deaths are not excluded by default, because falling into the void is a thing an opponent can
     * do to you.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player dead = event.getEntity();
        UUID deadId = dead.getUniqueId();

        // Marks ON the dead player end with them, whichever kind.
        dropOmensInvolving(deadId, false);
        afflictions.forget(deadId);
        // So does a Hubris THEY cast: it would otherwise sit on a live target waiting to backfire
        // on behalf of a corpse, and Combat.trueDamage wants a source that still exists.
        for (AuguriumOmenSession live : new ArrayList<>(omens)) {
            if (live.omen() == AuguriumOmen.HUBRIS && live.casterId().equals(deadId)) {
                live.stop();
                omens.remove(live);
            }
        }

        if (!hexOn() || !featureOn("doom")) {
            dropOmensInvolving(deadId, true);
            return;
        }

        List<AuguriumOmenSession> mine = new ArrayList<>();
        for (AuguriumOmenSession live : omens) {
            if (live.isActive() && live.omen() == AuguriumOmen.DOOM
                    && live.casterId().equals(deadId)) {
                mine.add(live);
            }
        }
        if (mine.isEmpty()) return;

        if (excludedDeath(dead)) {
            for (AuguriumOmenSession live : mine) {
                live.stop();
                omens.remove(live);
            }
            dead.sendMessage(deny("that death collects nothing"));
            return;
        }

        for (AuguriumOmenSession live : mine) {
            try {
                collectDoom(dead, live);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                        "Augurium Doom collection failed for " + dead.getName(), e);
            }
            live.stop();
            omens.remove(live);
        }
    }

    /** @return whether this death is one the config says Doom ignores. */
    private boolean excludedDeath(Player dead) {
        EntityDamageEvent last = dead.getLastDamageCause();
        String cause = last == null ? "UNKNOWN" : last.getCause().name();
        for (String excluded : stringList("doom", "excluded-death-causes", DOOM_EXCLUDED_CAUSES)) {
            if (excluded != null && excluded.trim().equalsIgnoreCase(cause)) return true;
        }
        return false;
    }

    /**
     * Drags the marked target down with the caster.
     *
     * <p>Online, it is dealt as damage <b>from the caster</b> rather than as a health write, so the
     * kill is credited to them, the death message reads correctly, and a totem of undying still gets
     * its chance. {@code ignore-totems: true} switches to the health write, which no totem can
     * answer; off by default, because a totem is the one counterplay an unavoidable ability should
     * still respect.
     *
     * <p>Offline, the kill is owed rather than lost: see {@link AuguriumPendingDoom}.
     */
    private void collectDoom(Player caster, AuguriumOmenSession doom) {
        Entity entity = Bukkit.getEntity(doom.targetId());

        if (!(entity instanceof LivingEntity target) || target.isDead()) {
            // Not here. If they are a player who logged out while marked, their ticket is already
            // written, and this records the death that redeems it.
            AuguriumPendingDoom.writeCasterDeath(caster);
            caster.sendMessage(deny("your doom waits for them"));
            return;
        }

        if (flag("doom", "ignore-totems", false)) {
            target.setHealth(0.0);
        } else {
            // Any distance and any world: the bond is not a range.
            target.damage(Double.MAX_VALUE, caster);
        }

        safeVfx(() -> {
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.0f, 0.7f);
            HexShapes.burst(target.getEyeLocation(), HexPalette.AUGURIUM, 30, 0.6, 0.1,
                    VfxLevel.MAJOR);
        });
        if (flag("doom", "broadcast-death", true)) {
            announceDoom(caster, target);
        }
    }

    /**
     * Tells the neighbourhood, within 64 blocks of either party.
     *
     * <p>Not a server-wide broadcast: a kill nobody saw is not news, and the two parties can be in
     * different worlds, so "nearby" has to mean nearby to <i>either</i> of them.
     */
    private void announceDoom(Player caster, LivingEntity target) {
        Component line = Component.text(describe(target), NamedTextColor.DARK_RED)
                .append(Component.text(" was dragged down with ", NamedTextColor.GRAY))
                .append(Component.text(caster.getName(), NamedTextColor.DARK_RED))
                .append(Component.text(".", NamedTextColor.GRAY));

        Set<UUID> told = new HashSet<>();
        for (Location anchor : List.of(caster.getLocation(), target.getLocation())) {
            if (anchor.getWorld() == null) continue;
            for (Player nearby : anchor.getWorld().getPlayers()) {
                if (!told.add(nearby.getUniqueId())) continue;
                try {
                    if (nearby.getLocation().distanceSquared(anchor) <= 64 * 64) {
                        nearby.sendMessage(line);
                    } else {
                        told.remove(nearby.getUniqueId());   // may still be near the other anchor
                    }
                } catch (IllegalArgumentException ignored) {
                    told.remove(nearby.getUniqueId());       // different world
                }
            }
        }
    }

    /** A doomed target who died first ends the bond; the cooldown is still spent. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onMobDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        afflictions.forget(id);
        dropOmensInvolving(id, false);
    }

    /** Collects a doom owed to a caster who died while this player was away. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!AuguriumPendingDoom.hasTicket(player)) return;
        // One tick later: a kill inside the join event itself fights the client's spawn sequence.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            try {
                UUID casterId = AuguriumPendingDoom.collect(player);
                if (casterId == null) return;
                if (!hexOn() || !featureOn("doom")) return;

                Player caster = Bukkit.getPlayer(casterId);
                if (flag("doom", "ignore-totems", false) || caster == null) {
                    player.setHealth(0.0);
                } else {
                    player.damage(Double.MAX_VALUE, caster);
                }
                player.showTitle(Title.title(
                        Component.text("DOOMED", NamedTextColor.DARK_RED, TextDecoration.BOLD),
                        Component.text("it was waiting for you", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1600),
                                Duration.ofMillis(400))));
                safeVfx(() -> AbilitySounds.note(player.getLocation(),
                        Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.0f, 0.7f));
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                        "Augurium pending doom failed for " + player.getName(), e);
            }
        });
    }

    // ==============================================================================================
    //  Ill Omen
    // ==============================================================================================

    /**
     * Whoever the holder has marked takes more from everyone.
     *
     * <p><b>Applied once, and never stacked.</b> A target under the holder's daggers and their Doom
     * is afflicted twice over and still takes exactly the configured bonus, and two Omen holders
     * marking the same player do not add up either. The passive is a flat tax on being marked, not a
     * stacking debuff, which is what keeps it readable from the other side.
     *
     * <p><b>From all sources</b>, which is the point: the bonus is setup for whoever else is in the
     * fight, and it applies to an ally's sword and to fall damage alike.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent event) {
        if (!hexOn() || !featureOn("ill_omen")) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        try {
            UUID victimId = victim.getUniqueId();
            double bonus = num("ill_omen", "damage-taken-bonus", ILL_OMEN_BONUS);
            if (bonus <= 0) return;

            for (Player holder : Bukkit.getOnlinePlayers()) {
                if (holder.getUniqueId().equals(victimId)) continue;
                // Only while the Omen is in hand, and borrowable through a pact. A borrower has no
                // Augurium abilities, so in practice this does nothing for them: see
                // docs/VINCULUM_PASSIVE_TABLE.md.
                if (!PassiveShare.or(holdsHex(holder), holder, "augurium")) continue;
                // Trust: no bonus on someone this holder is not allowed to harm.
                if (!isEnemy(holder, victim)) continue;
                if (!afflictedByHolder(victimId, holder.getUniqueId())) continue;

                event.setDamage(event.getDamage() * (1.0 + bonus));
                return;   // once only, whoever else has also marked them
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Augurium Ill Omen failed", e);
        }
    }

    /** @return whether this holder has slowed, blinded or marked this target. */
    private boolean afflictedByHolder(UUID targetId, UUID holderId) {
        if (afflictions.afflictedBy(targetId, holderId)) return true;
        for (AuguriumOmenSession live : omens) {
            if (live.isActive() && live.casterId().equals(holderId)
                    && live.targetId().equals(targetId)) {
                return true;
            }
        }
        return false;
    }

    // ==============================================================================================
    //  Windless Fate
    // ==============================================================================================

    /**
     * The curse: carry The Omen and the wind will not move you.
     *
     * <p><b>Both hands are checked, not just the main one.</b> A wind charge is thrown with a right
     * click from either hand, and a curse that only looked at the main hand would be bypassed by
     * moving the stack across, which is one keypress.
     *
     * <p>Using one is blocked; holding, picking up and trading them is not. Other people's wind
     * charges still work on the carrier, and so does the mace's Wind Burst, which is an enchantment
     * rather than a charge and never passes through here.
     */
    @EventHandler(ignoreCancelled = false)
    public void onWindChargeUse(PlayerInteractEvent event) {
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        if (!hexOn() || !featureOn("windless_fate")) return;
        if (!carriesHex(player)) return;

        ItemStack used = event.getItem();
        if (used == null || used.getType() != Material.WIND_CHARGE) return;

        event.setCancelled(true);
        tellWindless(player);
    }

    /**
     * The safety net, for anything that launches a charge without an interact.
     *
     * <p>Only the carrier's own charge: a dispenser's and another player's are untouched, which is
     * what keeps the curse a cost to its bearer rather than an aura that disarms the room.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWindChargeLaunch(ProjectileLaunchEvent event) {
        if (!hexOn() || !featureOn("windless_fate")) return;
        if (!(event.getEntity() instanceof WindCharge charge)) return;
        if (!(charge.getShooter() instanceof Player shooter)) return;
        if (!carriesHex(shooter)) return;

        event.setCancelled(true);
        tellWindless(shooter);
    }

    /** Debounced, because a blocked click is easy to repeat and the message is not news twice. */
    private void tellWindless(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - lastCurseMessage.getOrDefault(id, 0L) < CURSE_MESSAGE_COOLDOWN_MS) return;
        lastCurseMessage.put(id, now);

        player.sendActionBar(Component.text("Fate will not let the wind carry you.",
                NamedTextColor.DARK_PURPLE));
        safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_HIT, 0.8f, 0.6f));
    }

    // ==============================================================================================
    //  Lookups
    // ==============================================================================================

    /** @return the live omen of this kind cast BY this player, or {@code null}. */
    private AuguriumOmenSession mineOf(UUID casterId, AuguriumOmen omen) {
        for (AuguriumOmenSession live : omens) {
            if (live.isActive() && live.omen() == omen && live.casterId().equals(casterId)) {
                return live;
            }
        }
        return null;
    }

    /** @return the live omen of this kind ON this player, or {@code null}. */
    private AuguriumOmenSession omenOn(UUID targetId, AuguriumOmen omen) {
        for (AuguriumOmenSession live : omens) {
            if (live.isActive() && live.omen() == omen && live.targetId().equals(targetId)) {
                return live;
            }
        }
        return null;
    }

    // ==============================================================================================
    //  Sweep: expiry, the drip, and the Haruspex scrub
    // ==============================================================================================

    private void startSweep() {
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                afflictions.prune();
                daggers.removeIf(d -> !d.isActive());

                for (AuguriumOmenSession live : new ArrayList<>(omens)) {
                    if (live.isActive()) {
                        if (live.omen() == AuguriumOmen.DOOM) drawTether(live);
                        continue;
                    }
                    expire(live);
                }

                drip();

                for (Player player : Bukkit.getOnlinePlayers()) {
                    scrubHaruspex(player);
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Augurium sweep failed", e);
            }
        }, 20L, 20L);
    }

    /**
     * An omen that ran out.
     *
     * <p><b>No penalty either way.</b> Self-Fulfilling charged the caster a heart for a prophecy
     * that never came true, which meant the hex punished you for your opponent playing well. Hubris
     * expiring unused is the target having successfully not acted, and that is their reward, not the
     * caster's fine.
     */
    private void expire(AuguriumOmenSession omen) {
        omens.remove(omen);
        omen.stop();
        if (omen.hasTriggered()) return;

        Player caster = Bukkit.getPlayer(omen.casterId());
        Entity target = Bukkit.getEntity(omen.targetId());
        Component fade = Component.text("The omen fades.", NamedTextColor.DARK_GRAY);
        if (caster != null) caster.sendActionBar(fade);
        if (target instanceof Player player) player.sendActionBar(fade);
    }

    /** The dark tether, drawn only when the two are close enough for it to mean anything. */
    private void drawTether(AuguriumOmenSession doom) {
        Player caster = Bukkit.getPlayer(doom.casterId());
        Entity target = Bukkit.getEntity(doom.targetId());
        if (caster == null || !(target instanceof LivingEntity living)) return;
        if (caster.getWorld() == null || !caster.getWorld().equals(living.getWorld())) return;
        try {
            if (caster.getLocation().distanceSquared(living.getLocation())
                    > DOOM_TETHER_RANGE * DOOM_TETHER_RANGE) {
                return;
            }
            safeVfx(() -> HexShapes.line(caster.getEyeLocation(), living.getEyeLocation(), 8,
                    HexPalette.AUGURIUM, 0.6f, VfxLevel.AMBIENT));
        } catch (IllegalArgumentException ignored) {
            // Worlds diverged between the check and the draw.
        }
    }

    /**
     * The dark drip over anyone currently afflicted.
     *
     * <p>Public rather than private to the holder, and deliberately so: Ill Omen is a bonus for
     * everyone, so everyone needs to see who it is on. This is the one cue in the hex that is for
     * the holder's allies rather than for the holder or the target.
     */
    private void drip() {
        for (UUID id : afflictions.targets()) {
            Entity entity = Bukkit.getEntity(id);
            if (!(entity instanceof LivingEntity living) || living.isDead()) continue;
            safeVfx(() -> living.getWorld().spawnParticle(Particle.DUST,
                    living.getEyeLocation().add(0, 0.2, 0), 3, 0.25, 0.3, 0.25, 0.0,
                    new Particle.DustOptions(Color.fromRGB(80, 30, 120), 0.8f)));
        }
    }

    /**
     * Wipes Haruspex's stored charges off a blade forged before the rework.
     *
     * <p>They are not handed back. Haruspex stored omen effects to be released later, and there is
     * nothing left to release them with: a count that can never be spent, shown in the lore, is
     * worse than no count at all. Done once per weapon per session, which is what the
     * {@link #scrubbed} set is for.
     */
    private void scrubHaruspex(Player player) {
        ItemStack weapon = carriedWeapon(player);
        if (weapon == null) return;
        try {
            var meta = weapon.getItemMeta();
            if (meta == null) return;
            var pdc = meta.getPersistentDataContainer();
            if (!pdc.has(legacyOmenCharges, PersistentDataType.INTEGER)
                    && !pdc.has(legacyOmenLevel, PersistentDataType.INTEGER)) {
                return;
            }
            pdc.remove(legacyOmenCharges);
            pdc.remove(legacyOmenLevel);
            weapon.setItemMeta(meta);
            scrubbed.add(player.getUniqueId());
        } catch (Exception ignored) {
            // A blade that will not be rewritten keeps a dead counter. Harmless.
        }
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        // A doomed player leaving writes their claim ticket BEFORE the omen is dropped: this is the
        // anti-dodge, and it only works while they are still writable.
        AuguriumOmenSession doom = omenOn(id, AuguriumOmen.DOOM);
        if (doom != null && doom.isActive()) {
            AuguriumPendingDoom.writeTicket(player, doom.casterId(), doom.expiresAt());
        }

        // A caster leaving ends their own dooms with no kill, which is the stated rule: the bond
        // needs them present to collect.
        dropOmensInvolving(id, true);
        dropOmensInvolving(id, false);
        afflictions.forget(id);
        afflictions.forgetCaster(id);
        lastClick.remove(id);
        clickDebounce.remove(id);
        lastMining.remove(id);
        lastCurseMessage.remove(id);
        scrubbed.remove(id);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // Doom crosses worlds on purpose, so nothing is dropped here. The session respawns its own
        // display in the new world on its next tick.
    }

    /**
     * Ends the omens this player is on either side of.
     *
     * @param asCaster true to drop the ones they cast, false to drop the ones cast on them
     */
    private void dropOmensInvolving(UUID id, boolean asCaster) {
        for (AuguriumOmenSession live : new ArrayList<>(omens)) {
            UUID side = asCaster ? live.casterId() : live.targetId();
            if (!side.equals(id)) continue;
            live.stop();
            omens.remove(live);
        }
    }

    /** Full teardown: every mark removed, every dagger despawned, every task cancelled. */
    public void shutdown() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
        for (AuguriumOmenSession live : new ArrayList<>(omens)) {
            live.stop();
        }
        omens.clear();
        for (AuguriumDagger dagger : new ArrayList<>(daggers)) {
            dagger.stop();
        }
        daggers.clear();
        afflictions.clear();
        lastClick.clear();
        clickDebounce.clear();
        lastMining.clear();
        lastCurseMessage.clear();
        scrubbed.clear();
        // Pending dooms are NOT cleared: they are meant to outlive a restart, and are the whole
        // reason a doomed player cannot dodge by quitting.
    }
}
