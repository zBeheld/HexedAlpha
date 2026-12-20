package me.Beheld.hexedAlpha.AltumHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Messages;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import org.bukkit.util.RayTraceResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Altum Hex: a support kit built around water, healing and cleansing.
 *
 * <p>Three cast abilities — <b>Rising Tide</b> (an instant heal-and-blind burst), <b>Lifeline</b> (a
 * damage-sharing tether to one ally) and <b>Typhoon</b> (a vortex that drags foes in) — plus a
 * shift-gesture utility, <b>Quickening</b>, that acts as bone meal on nearby crops.
 * Passives keep the holder alive around water; the <b>Parched</b> curse punishes staying away from it.
 *
 * <p>Two rules run through the whole file, and both exist because this code cannot be tested here:
 * every feature has its own {@code enabled} flag so a broken one can be switched off with
 * {@code /hexreload} and no rebuild, and every ability body is wrapped so an exception is logged at
 * WARNING with the ability and player rather than escaping into an event handler and breaking
 * whatever else was listening.
 */
public class AltumHexListener implements Listener {

    /** Marks a weapon that has absorbed the Altum Hex. */
    public static final NamespacedKey hasAltumHexKey =
            new NamespacedKey("hexed", "hasaltumhex");

    private static AltumHexListener instance;

    // --- Shared passive scan ---------------------------------------------------------------------
    /** One task drives every passive. Effects are refreshed longer than this so they never flicker. */
    private static final int PASSIVE_INTERVAL_TICKS = 40;
    private static final int PASSIVE_EFFECT_DURATION_TICKS = 60;

    // --- Cast abilities: code defaults, all overridable in config.yml ------------------------------
    public static final long RISING_TIDE_COOLDOWN_MS = 60_000;
    private static final int RISING_TIDE_DURATION_TICKS = 10 * 20;
    private static final double RISING_TIDE_RADIUS = 20.0;

    public static final long LIFELINE_COOLDOWN_MS = 60_000;
    private static final int LIFELINE_DURATION_TICKS = 12 * 20;
    private static final long LIFELINE_DRAW_INTERVAL_TICKS = 4L;
    /** Every 5th draw (= 20 ticks) heals the ally and re-checks the break conditions. */
    private static final int LIFELINE_PULSE_EVERY = 5;

    public static final long TYPHOON_COOLDOWN_MS = 60_000;

    /** Sneak presses needed, and the window they must land in, to fire Quickening. */
    private static final int QUICKENING_SHIFT_COUNT = 3;
    private static final long QUICKENING_SHIFT_WINDOW_MS = 2_000;
    /** Blocks above and below the caster the crop scan reaches. See {@link #findGrowable}. */
    private static final int QUICKENING_VERTICAL_REACH = 2;

    /** The blocks Quickening fertilises when the config supplies no list of its own. */
    private static final List<String> DEFAULT_QUICKENING_MATERIALS = List.of(
            "WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "NETHER_WART", "SWEET_BERRY_BUSH", "COCOA");

    /** What Typhoon tears off an entity it drags in, when the config supplies no list. */
    private static final List<String> DEFAULT_TYPHOON_STRIPS = List.of("STRENGTH");

    private final JavaPlugin plugin;

    private final Map<UUID, TyphoonSession> typhoons = new HashMap<>();
    private final Map<UUID, LifelineSession> lifelines = new HashMap<>();
    /**
     * Victims recently spiked by a Typhoon, whose fall damage is suppressed.
     *
     * <p>Only ever modified per victim — added on spike, removed on landing or when the grace
     * lapses — and never bulk-cleared, so a victim stays immune until they actually land even after
     * the vortex that threw them is long gone.
     */
    private final Set<UUID> typhoonFallImmune = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Reverse index ally -> caster, so the damage handler is a lookup and not a scan. */
    private final Map<UUID, UUID> tetheredAllies = new HashMap<>();
    /**
     * Casters currently mid-redirect. Without this, two players tethered to each other would bounce
     * one hit between them until the stack overflowed.
     */
    private final Set<UUID> redirecting = new HashSet<>();

    /** Ticks each hex carrier has spent dry, for the Parched curse. */
    private final Map<UUID, Integer> dryTicks = new HashMap<>();
    /**
     * The Parched stage this plugin has actually applied to each player: 0 none, 1 first threshold,
     * 2 second. Kept so the cure removes only what the curse itself put on — blanket-stripping
     * WEAKNESS would eat a splash potion or another hex's debuff and read as a cross-feature bug.
     */
    private final Map<UUID, Integer> parchedStage = new HashMap<>();
    /** Quickening's sneak gesture: {@code {presses, epochMillisOfLastPress}}. */
    private final Map<UUID, long[]> sneakGesture = new HashMap<>();

    private BukkitTask passiveTask;

    /** Typhoon's parsed strip set, rebuilt only when the configured list actually changes. */
    private List<String> typhoonStripRaw;
    private Set<PotionEffectType> typhoonStripCache = Collections.emptySet();

    /** Quickening's parsed material set, cached the same way. */
    private List<String> quickeningRaw;
    private Set<Material> quickeningCache = Collections.emptySet();

    public AltumHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        registerInvokers();
        startPassiveTask();
    }

    public static AltumHexListener getInstance() {
        return instance;
    }

    /** Window for Typhoon's sneak + left click double-tap, in milliseconds. */
    private static final long DOUBLE_CLICK_MS = 400L;
    /** When each player last sneak-left-clicked, for the double-tap. */
    private final Map<UUID, Long> lastLeftClick = new HashMap<>();

    /** True if the given item is Rising Tide (the Altum-hexed weapon). */
    public static boolean isAltumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasAltumHexKey, PersistentDataType.BOOLEAN);
    }

    // ==============================================================================================
    //  Shared helpers
    // ==============================================================================================

    /**
     * The ally test every ability in this hex uses — the caster's own {@code /hextrust} list.
     *
     * <p>This deliberately does <b>not</b> go through {@code Trust.canHarm}. That method answers "is
     * friendly fire disabled?" and short-circuits to {@code true} whenever the {@code trust-system}
     * general flag is off — which it is by default and on this server — so {@code !canHarm} was
     * false for everyone and no player could ever be an ally. That was the bug behind Altum's
     * abilities never finding a target.
     *
     * <p>One-directional: trusting someone lets you heal them whether or not they trust you back.
     * Nothing in this hex may call {@code canHarm}; every ally question comes through here.
     */
    boolean isAlly(Player caster, Player other) {
        if (caster == null || other == null) return false;
        if (caster.equals(other)) return false;                       // self is handled separately
        if (!caster.getWorld().equals(other.getWorld())) return false;
        Trust trust = Trust.get();
        return trust != null && trust.trusts(caster, other);
    }

    /**
     * The opposite of {@link #isAlly}: anyone not on the caster's trust list.
     *
     * <p><b>This is a wide net.</b> It is not "someone you are fighting" — it is everyone who is not
     * explicitly trusted, which on a 20-block radius includes bystanders who wander through. That is
     * the deliberate consequence of trust being the only team model this plugin has.
     */
    boolean isEnemy(Player caster, Player other) {
        if (caster == null || other == null) return false;
        if (caster.equals(other)) return false;
        if (!caster.getWorld().equals(other.getWorld())) return false;
        Trust trust = Trust.get();
        return trust == null || !trust.trusts(caster, other);
    }

    /** Config flag lookup for the session classes. */
    boolean cfgFlagPublic(String ability, String key, boolean def) {
        return cfgFlag(ability, key, def);
    }

    /**
     * Heals a player through a cancellable {@link EntityRegainHealthEvent}.
     *
     * <p>Going through the event rather than calling {@code setHealth} directly is what lets other
     * plugins — and Ice's Preserved curse — see and veto the heal. A support hex that healed past
     * every other plugin's rules would quietly break them.
     */
    void heal(Player player, double amount) {
        if (player == null || amount <= 0 || player.isDead() || !player.isOnline()) return;

        EntityRegainHealthEvent event = new EntityRegainHealthEvent(
                player, amount, EntityRegainHealthEvent.RegainReason.CUSTOM);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;

        AttributeInstance maxAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double max = maxAttr == null ? 20.0 : maxAttr.getValue();
        player.setHealth(Math.min(player.getHealth() + event.getAmount(), max));
    }

    /** @return the online player with this id, or {@code null}. Sessions hold ids, never references. */
    Player onlinePlayer(UUID id) {
        Player player = Bukkit.getPlayer(id);
        return player != null && player.isOnline() ? player : null;
    }

    // Config reads. Every ability calls these at play time, never at construction, so /hexreload
    // reaches abilities that are already running.

    double cfgNumber(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("altum", ability, key, def);
    }

    int cfgInteger(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("altum", ability, key, def);
    }

    String cfgString(String ability, String key, String def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.string("altum", ability, key, def);
    }

    private boolean cfgFlag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("altum", ability, key, def);
    }

    /** @return whether the hex as a whole and this specific feature are both switched on. */
    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null || !cfg.isEnabled("altum")) return false;
        return cfg.flag("altum", ability, "enabled", true);
    }

    /**
     * Runs an ability body so a fault is loud in the log and silent in game.
     *
     * <p>None of this could be tested before shipping, so the assumption is that something here will
     * throw on a live server. When it does, the log names the ability and the player, and the event
     * handler that called it carries on — one broken ability must not take the rest of the plugin
     * (or another plugin's listener further down the chain) with it.
     */
    private void guarded(String ability, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!me.Beheld.hexedAlpha.core.AbilityGate.allowed(player, ability)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Altum ability '" + ability + "' failed for " + player.getName(), e);
        }
    }

    /** Cosmetics guard, shared with {@link TyphoonSession}. */
    void safeVfxPublic(Runnable vfx) {
        safeVfx(vfx);
    }

    /** Cosmetics only: a particle-data fault must never abort the gameplay around it. */
    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Altum VFX error (ignored): " + e.getMessage());
        }
    }

    private void sendRegionDenied(Player player) {
        Messages m = Messages.get();
        player.sendMessage(m != null
                ? m.msg("region-no-build", "<red>You cannot use that here.</red>")
                : Component.text("You cannot use that here.", NamedTextColor.RED));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private static boolean holdsAltumHex(Player player) {
        return isAltumHexed(player.getInventory().getItemInMainHand());
    }

    /**
     * @return whether this player has Altum's <b>passives</b>, which includes a Vinculum partner
     * borrowing them
     *
     * <p>Separate from {@link #holdsAltumHex} so that the Parched curse and every cast keep asking
     * the stricter question. A borrower gets the sustain, not the thirst.
     */
    private static boolean passivesActive(Player player) {
        return PassiveShare.or(holdsAltumHex(player), player, "altum");
    }

    // ==============================================================================================
    //  Block placement: the raw consumable can't be placed
    // ==============================================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (AltumHexItem.isAltumHex(event.getItemInHand())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Altum Hex cannot be placed. Use it in an anvil with a weapon.",
                    NamedTextColor.RED));
        }
    }

    // ==============================================================================================
    //  Passive: projectile resistance
    // ==============================================================================================

    /**
     * Turns projectiles aside while the hex is in the main hand.
     *
     * <p>{@code projectile-reduction} is the share of damage removed: {@code 1.0} cancels the hit
     * outright (the long-standing behaviour, and the shipped default), {@code 0.5} halves it. It is a
     * config number rather than a boolean because full immunity alongside the new sustain passives
     * may well be too much, and finding that out needs a dial, not a rebuild.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!(event.getDamager() instanceof Projectile)) return;
        // Blacklistable: at the shipped 1.0 reduction this is flat immunity to bows, and handing a
        // second copy of it to every bonded partner is the single biggest thing in the share table.
        if (!PassiveShare.orUnlessBlacklisted(holdsAltumHex(player), player, "altum",
                "projectile")) {
            return;
        }
        if (!featureOn("passives")) return;

        double reduction = Math.max(0.0, Math.min(1.0, cfgNumber("passives", "projectile-reduction", 1.0)));
        if (reduction <= 0.0) return;

        if (reduction >= 1.0) {
            event.setCancelled(true);
        } else {
            event.setDamage(event.getDamage() * (1.0 - reduction));
        }

        World world = player.getWorld();
        Location loc = player.getLocation().add(0, 1, 0);
        safeVfx(() -> {
            world.spawnParticle(Particle.SPLASH, loc, 12, 0.4, 0.6, 0.4, 0.1);
            world.spawnParticle(Particle.DRIPPING_WATER, loc, 6, 0.4, 0.6, 0.4, 0.0);
            AbilitySounds.note(loc, Sound.ENTITY_GENERIC_SPLASH, 0.7f, 1.3f);
        });
    }

    // ==============================================================================================
    //  Passive: Drowned Lung — the holder cannot drown
    // ==============================================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrowningDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.DROWNING) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!passivesActive(player)) return;
        if (!featureOn("passives") || !cfgFlag("passives", "drowned-lung", true)) return;
        event.setCancelled(true);
    }

    // ==============================================================================================
    //  The one shared passive task
    // ==============================================================================================

    /**
     * A single repeating scan behind every passive: Aqua Regen, Tidal Mending, Drowned Lung and the
     * Parched curse.
     *
     * <p>One task rather than four. Four would mean four things to cancel on shutdown and four
     * chances to leak one, for no benefit — they all want the same cadence and the same player scan.
     */
    private void startPassiveTask() {
        passiveTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            HexConfig cfg = HexConfig.get();
            if (cfg == null || !cfg.isEnabled("altum")) return;

            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    // Water cures FIRST, and for everyone — not only for players still holding the
                    // weapon. Sheathing the blade stops the thirst deepening but does not lift what
                    // is already applied; stepping into water always does, so the cure is never out
                    // of reach even after the weapon has been put away.
                    UUID id = player.getUniqueId();
                    boolean afflicted = dryTicks.containsKey(id) || parchedStage.getOrDefault(id, 0) > 0;
                    if (afflicted && isTouchingWater(player)) {
                        clearParched(player);
                    }

                    // Two different questions, and they have to stay different. The passives
                    // go to borrowers; the curse below does not.
                    boolean holds = holdsAltumHex(player);
                    if (passivesActive(player) && featureOn("passives")) {
                        applyAquaRegen(player);
                        applyDrownedLung(player);
                        applyTidalMending(player);
                    }
                    // The dry timer runs only while the blade is actually in hand. Holding it is what
                    // the curse costs, so putting it away stops the clock — the same grip the
                    // passives are paid out for.
                    if (holds) {
                        tickParched(player);
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Altum passive pass failed for " + player.getName(), e);
                }
            }
        }, PASSIVE_INTERVAL_TICKS, PASSIVE_INTERVAL_TICKS);
    }

    /** Regeneration while the holder stands in water. */
    private void applyAquaRegen(Player player) {
        if (!player.isInWater()) return;
        int amplifier = cfgInteger("passives", "aqua-regen-amplifier", 0);
        int duration = cfgInteger("passives", "aqua-regen-duration-ticks", PASSIVE_EFFECT_DURATION_TICKS);
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.REGENERATION, duration, amplifier, true, false, true));
    }

    /** Permanent water breathing while the hex is held. */
    private void applyDrownedLung(Player player) {
        if (!cfgFlag("passives", "drowned-lung", true)) return;
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.WATER_BREATHING, PASSIVE_EFFECT_DURATION_TICKS, 0, true, false, false));
    }

    /** A slow trickle of Regeneration to every ally standing near the holder. */
    private void applyTidalMending(Player player) {
        double radius = cfgNumber("passives", "tidal-mending-radius", 8.0);
        if (radius <= 0) return;

        for (Entity entity : player.getWorld().getNearbyEntities(player.getLocation(), radius, radius, radius)) {
            if (!(entity instanceof Player other)) continue;
            if (!isAlly(player, other)) continue;    // covers self and other worlds
            other.addPotionEffect(new PotionEffect(
                    PotionEffectType.REGENERATION, PASSIVE_EFFECT_DURATION_TICKS, 0, true, false, true));
        }
    }

    // ==============================================================================================
    //  Curse: Parched
    // ==============================================================================================

    /**
     * Away from water, the carrier weakens — first Weakness, then Weakness II with Mining Fatigue.
     *
     * <p>Touching water at any point resets the timer outright rather than draining it, so the cure
     * is instant and obvious. A curse the player cannot work out the rule for is just an annoyance.
     */
    private void tickParched(Player player) {
        UUID id = player.getUniqueId();
        if (!featureOn("parched")) {
            // Switched off mid-session: lift what is already applied rather than stranding it.
            if (parchedStage.getOrDefault(id, 0) > 0) clearParched(player);
            dryTicks.remove(id);
            return;
        }
        if (isTouchingWater(player)) return;   // the shared pass above has already cured them

        int dry = dryTicks.getOrDefault(id, 0) + PASSIVE_INTERVAL_TICKS;
        dryTicks.put(id, dry);

        int stage1 = cfgInteger("parched", "weakness-1-seconds", 60) * 20;
        int stage2 = cfgInteger("parched", "weakness-2-seconds", 120) * 20;
        int stage = dry >= stage2 ? 2 : dry >= stage1 ? 1 : 0;
        if (stage == 0) return;

        // Refreshed every pass so the effect never lapses between scans...
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.WEAKNESS, 100, stage - 1, true, false, true));
        if (stage >= 2) {
            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.MINING_FATIGUE, 100, 0, true, false, true));
        }

        // ...but the cue fires only on the transition. A rasp every 40 ticks would be unbearable.
        int previous = parchedStage.getOrDefault(id, 0);
        if (stage == previous) return;
        parchedStage.put(id, stage);

        float volume = stage >= 2 ? 0.9f : 0.7f;
        AbilitySounds.note(player, Sound.ENTITY_GENERIC_DRINK, volume, stage >= 2 ? 0.4f : 0.5f);
        AbilitySounds.note(player, Sound.BLOCK_FIRE_EXTINGUISH, stage >= 2 ? 0.6f : 0.4f,
                stage >= 2 ? 0.5f : 0.6f);
        player.sendMessage(Glyphs.statusLine("Parched", HexColors.ALTUM, Component.text(
                stage >= 2 ? "the thirst bites deep — find water" : "your throat dries — find water",
                NamedTextColor.GRAY)));
    }

    /**
     * Lifts the curse: resets the dry timer and removes only the effects Parched itself applied.
     *
     * <p>If the player also has Weakness from a potion or another hex, that effect is removed here
     * too and its own source is left to reapply it — Bukkit has no way to strip one contributor to
     * an effect. Accepted rather than worked around, but noted so the shortened potion is recognised
     * as this and not as a new bug.
     */
    private void clearParched(Player player) {
        UUID id = player.getUniqueId();
        dryTicks.remove(id);
        Integer stage = parchedStage.remove(id);
        if (stage == null || stage == 0) return;

        player.removePotionEffect(PotionEffectType.WEAKNESS);
        if (stage >= 2) player.removePotionEffect(PotionEffectType.MINING_FATIGUE);

        AbilitySounds.note(player, Sound.ITEM_BUCKET_FILL, 0.8f, 1.2f);
        AbilitySounds.note(player, Sound.AMBIENT_UNDERWATER_ENTER, 0.5f, 1.4f);
        player.sendMessage(Glyphs.statusLine("Parched", HexColors.ALTUM,
                Component.text("the water eases it", NamedTextColor.GRAY)));
    }

    /**
     * @return whether the player counts as wet. Generous on purpose: the cure has to be obvious, so
     *         swimming, standing in a waterlogged block, and standing out in rain all qualify.
     */
    private static boolean isTouchingWater(Player player) {
        if (player.isInWater()) return true;               // covers waterlogged blocks too
        if (player.isInRain()) return true;
        return player.getLocation().getBlock().getType() == Material.WATER;
    }

    /**
     * The Parched readout for the action bar.
     *
     * <p>Returned to {@code HexCooldownDisplay} rather than sent with {@code sendActionBar} here:
     * the display rewrites that line every tick, so anything this class sent directly would be
     * overwritten within a tick and the player would see nothing but a flicker.
     *
     * @return {@link Component#empty()} unless the carrier is dry past the first threshold.
     */
    public Component buildParchedIndicator(Player player) {
        if (player == null) return Component.empty();
        if (!featureOn("parched")) return Component.empty();
        // Driven by the applied stage rather than by re-deriving it from the timer, so the bar and
        // the effect can never disagree about which stage the player is on.
        int stage = parchedStage.getOrDefault(player.getUniqueId(), 0);
        if (stage <= 0) return Component.empty();

        String label = stage >= 2 ? "Parched II" : "Parched";
        return Component.text("◆ ", HexColors.ALTUM).append(Glyphs.name(label, HexColors.ALTUM));
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /**
     * Sneak + <b>double</b> left click casts Typhoon.
     *
     * <p>A single sneak-left-click is deliberately unassigned. Typhoon used to fire on one, which is
     * easy to trigger by accident while mining or fighting; requiring two makes it intentional.
     *
     * <p>Timing mirrors {@code SpeedHexListener}'s dash window rather than introducing a second
     * scheme: the first click is remembered, and a second inside {@link #DOUBLE_CLICK_MS} casts.
     */
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return; // ignore the off-hand duplicate event
        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_AIR && action != Action.LEFT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (!player.isSneaking()) return;
        if (!holdsAltumHex(player)) return;

        UUID id = player.getUniqueId();
        long window = (long) cfgNumber("typhoon", "double-click-ms", DOUBLE_CLICK_MS);
        long now = System.currentTimeMillis();

        if (now - lastLeftClick.getOrDefault(id, 0L) > window) {
            lastLeftClick.put(id, now);   // first click; wait for the second
            return;
        }
        lastLeftClick.remove(id);         // consume the double-click
        guarded("typhoon", player, () -> castTyphoon(player));
    }

    /**
     * The offhand key drives both of the hex's swap abilities: <b>F</b> tethers to an ally
     * (Lifeline), <b>sneak + F</b> floods the ground (Rising Tide).
     *
     * <p>The swap is cancelled for any holder either way, so the weapon simply has no offhand swap
     * rather than one that works only sometimes.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsAltumHex(player)) return;
        event.setCancelled(true);

        if (player.isSneaking()) {
            guarded("rising_tide", player, () -> castRisingTide(player));
        } else {
            guarded("lifeline", player, () -> castLifeline(player));
        }
    }

    // ==============================================================================================
    //  Rising Tide
    // ==============================================================================================

    /**
     * A burst, not a zone: heal yourself, mend your allies, blind your foes.
     *
     * <p>This replaced a persistent 20-block healing pool with a ramp, a shoreline ring and block
     * display geometry. All of it is gone — no session object, no repeating task, no displays, and
     * nothing to tear down on quit, death or disable. Everything below happens in this one pass.
     *
     * <p>The one consequence worth knowing: it no longer rewards holding ground, which was the old
     * version's entire point. What is left is simpler and far cheaper, but the cooldown was priced
     * for the zone.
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
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("rising_tide",
                (borrower, scale) -> {
                    castRisingTide(borrower, true);
                    return true;
                });
    }

    private void castRisingTide(Player caster) {
        castRisingTide(caster, false);
    }

    private void castRisingTide(Player caster, boolean borrowed) {
        if (!featureOn("rising_tide")) {
            caster.sendMessage(Component.text("Rising Tide is disabled.", NamedTextColor.RED));
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (!borrowed && cooldowns.isActive(caster, "rising_tide")) {
            AbilityFeedback.denyCooldown(caster, "Rising Tide", "rising_tide",
                    cooldowns.remainingSeconds(caster, "rising_tide"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            sendRegionDenied(caster);
            return;                                   // no cooldown spent on a refused cast
        }

        double radius = cfgNumber("rising_tide", "radius", 12.0);
        double radiusSq = radius * radius;

        // Self first and outside both helpers: isAlly returns false for self (Lifeline and Tidal
        // Mending both depend on that), and isEnemy does too.
        heal(caster, cfgNumber("rising_tide", "self-heal", 6.0));

        int regenAmp = cfgInteger("rising_tide", "ally-regen-amplifier", 1);
        int regenTicks = (int) (cfgNumber("rising_tide", "ally-regen-seconds", 8) * 20);
        int blindTicks = (int) (cfgNumber("rising_tide", "enemy-blind-seconds", 5) * 20);

        int mended = 0;
        int blinded = 0;
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (other.getLocation().distanceSquared(caster.getLocation()) > radiusSq) continue;

            if (isAlly(caster, other)) {
                other.addPotionEffect(new PotionEffect(
                        PotionEffectType.REGENERATION, regenTicks, regenAmp, false, false, true));
                mended++;
                safeVfx(() -> HexShapes.helix(other.getLocation(), 0.5, 2.0, 12, 2.0,
                        HexPalette.ALTUM, 0.8f));
                other.sendMessage(Glyphs.statusLine("Rising Tide", HexColors.ALTUM,
                        Component.text("mended by " + caster.getName(), NamedTextColor.GRAY)));
            } else if (isEnemy(caster, other)) {
                // Creative and spectator are watching, not fighting.
                if (other.getGameMode() == GameMode.CREATIVE
                        || other.getGameMode() == GameMode.SPECTATOR) continue;
                other.addPotionEffect(new PotionEffect(
                        PotionEffectType.BLINDNESS, blindTicks, 0, false, false, true));
                blinded++;
                safeVfx(() -> AbilitySounds.note(other.getLocation(),
                        Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.5f, 1.5f));
            }
        }

        if (!borrowed) cooldowns.start(caster, "rising_tide",
                HexConfig.get() == null ? RISING_TIDE_COOLDOWN_MS
                        : HexConfig.get().cooldownMs("altum", "rising_tide", RISING_TIDE_COOLDOWN_MS));

        caster.sendMessage(Glyphs.statusLine("Rising Tide", HexColors.ALTUM,
                Component.text(mended + " mended, " + blinded + " blinded", NamedTextColor.GRAY)));

        Location at = caster.getLocation();
        safeVfx(() -> {
            // A ONE-SHOT outward pulse showing the reach — deliberately not a persistent boundary.
            // If it still reads as a ring in play, cast-pulse turns it off without a rebuild.
            if (cfgFlag("rising_tide", "cast-pulse", true)) {
                HexShapes.expandingRings(at, radius, 4, 3, HexPalette.ALTUM);
            }
            AbilitySounds.note(at, Sound.ITEM_BUCKET_EMPTY, 1.0f, 0.8f);
            AbilitySounds.note(at, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.4f);
        });
    }

    // ==============================================================================================
    //  Typhoon
    // ==============================================================================================

    /**
     * Places a vortex where the caster is aiming, up to {@link TyphoonSession#RANGE} blocks away.
     *
     * <p>Restored from the pre-healer kit, with one addition: being dragged in strips the configured
     * effects — Strength by default. See {@link TyphoonSession} on why it is a rebuild rather than a
     * recovery, and why the funnel is particles rather than the old display rings.
     */
    private void castTyphoon(Player caster) {
        if (!featureOn("typhoon")) {
            caster.sendMessage(Component.text("Typhoon is disabled.", NamedTextColor.RED));
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(caster, "typhoon")) {
            AbilityFeedback.denyCooldown(caster, "Typhoon", "typhoon",
                    cooldowns.remainingSeconds(caster, "typhoon"));
            return;
        }
        if (typhoons.containsKey(caster.getUniqueId())) {
            caster.sendMessage(Component.text("Your vortex is already turning.", NamedTextColor.RED));
            return;
        }

        double range = cfgNumber("typhoon", "range", TyphoonSession.RANGE);
        Location centre = aimedGround(caster, range);
        if (!regionAllows(centre)) {
            sendRegionDenied(caster);
            return;                                   // no cooldown spent on a refused cast
        }

        UUID casterId = caster.getUniqueId();
        TyphoonSession session = new TyphoonSession(this, casterId, centre);
        typhoons.put(casterId, session);
        // The consumer form hands the task its own handle. Assigning it from the return value
        // instead lost a race: the timer starts at delay 0, so the first tick could run — and end
        // the session — before setTask had been called, and that end() would cancel nothing.
        Bukkit.getScheduler().runTaskTimer(plugin, handle -> {
            session.setTask(handle);
            try {
                if (session.isExpired()) {
                    session.end();
                    return;
                }
                session.tick();
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Altum ability 'typhoon' tick failed", e);
                session.end();
            }
        }, 0L, 1L);

        cooldowns.start(caster, "typhoon",
                HexConfig.get() == null ? TYPHOON_COOLDOWN_MS
                        : HexConfig.get().cooldownMs("altum", "typhoon", TYPHOON_COOLDOWN_MS));

        caster.sendMessage(Glyphs.statusLine("Typhoon", HexColors.ALTUM,
                Component.text("the water turns", NamedTextColor.GRAY)));
        safeVfx(() -> {
            AbilitySounds.note(centre, Sound.ITEM_TRIDENT_RIPTIDE_1, 1.0f, 0.49f);
            AbilitySounds.note(caster.getLocation(), Sound.ITEM_BUCKET_EMPTY, 1.0f, 0.6f);
        });
    }

    /**
     * @return the ground point the caster is aiming at, or the end of their reach if they are aiming
     *         at open sky. The vortex is a placed thing, so it has to land somewhere definite.
     */
    private Location aimedGround(Player caster, double range) {
        Location eye = caster.getEyeLocation();
        RayTraceResult hit = caster.getWorld().rayTraceBlocks(
                eye, eye.getDirection(), range, FluidCollisionMode.NEVER, true);
        Location at = hit != null && hit.getHitPosition() != null
                ? hit.getHitPosition().toLocation(caster.getWorld())
                : eye.clone().add(eye.getDirection().normalize().multiply(range));

        // Drop to the surface so the funnel does not hang in the air over a cliff edge.
        Location ground = at.clone();
        for (int i = 0; i < 8 && ground.getBlock().isPassable(); i++) {
            ground.add(0, -1, 0);
        }
        return ground.add(0, 1, 0);
    }

    /**
     * External teardown: quit, death, disable. Delegates to {@code end()}, which removes the map
     * entry itself via {@link #forgetTyphoon} — and returns early if already ended, so this cannot
     * recurse.
     */
    private void endTyphoon(UUID casterId) {
        TyphoonSession session = typhoons.get(casterId);
        if (session != null) {
            session.end();
        } else {
            typhoons.remove(casterId);   // defensive: an entry with no session would block all casts
        }
    }

    /**
     * Drops a finished Typhoon from the registry. Called by the session itself.
     *
     * <p>This exists because the session cancels its own {@code BukkitTask} from inside the task
     * body, so the scheduled runnable never runs again and its {@code isExpired()} branch — the only
     * thing that used to call {@code endTyphoon} on a natural end — was unreachable. The entry stayed
     * in the map forever and every later cast was refused with "your vortex is already turning".
     *
     * <p>Must never call {@code end()}: that is what would recurse.
     */
    void forgetTyphoon(UUID casterId) {
        typhoons.remove(casterId);
    }

    /** The whirlpool ring models, from config. See {@link TyphoonSession} on the pack dependency. */
    List<String> typhoonRingModels(List<String> def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.stringList("altum", "typhoon", "ring-models", def);
    }

    /** Schedules a delayed task for {@link TyphoonSession}, which holds no plugin reference. */
    void runLater(Runnable body, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, body, delayTicks);
    }

    /** Marks a spiked victim so their landing does not chip them. Called from the session. */
    void suppressFallDamage(UUID victimId) {
        if (TyphoonSession.FALL_DAMAGE) return;
        typhoonFallImmune.add(victimId);
        // A backstop: landing normally clears the flag, but a victim who never lands (a void fall, a
        // teleport) would otherwise carry it forever.
        Bukkit.getScheduler().runTaskLater(plugin,
                () -> typhoonFallImmune.remove(victimId), TyphoonSession.FALL_GRACE_TICKS);
    }

    /**
     * Suppresses the fall damage from a Typhoon spike.
     *
     * <p>Only FALL is cancelled, and the flag survives the event so an unrelated bump taken during
     * the grace window cannot consume it. It lapses on its own timer instead.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTyphoonFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        // contains(), not remove(): consuming the flag on the first fall event meant a small bump
        // taken just before the spike ate the immunity, and the real landing then hurt. The 200-tick
        // scheduled removal in suppressFallDamage is the only thing that clears it.
        if (!typhoonFallImmune.contains(victim.getUniqueId())) return;
        event.setCancelled(true);
    }

    /**
     * Armour-ignoring damage credited to the caster, for Typhoon's chip and spike.
     *
     * <p>The 0-damage attributed hit first is what gives the caster kill credit and the victim their
     * hurt flash and knockback; the real amount then lands via setHealth so armour cannot reduce it.
     */
    void trueDamage(LivingEntity victim, double amount, Player caster) {
        Combat.trueDamage(victim, amount, caster);
    }

    /**
     * What Typhoon strips from an entity it drags in, parsed from config and cached.
     *
     * <p>Rebuilt only when the configured list differs from the one last parsed. Unknown names are
     * skipped with a WARNING naming the bad entry.
     */
    Set<PotionEffectType> typhoonStrips() {
        HexConfig cfg = HexConfig.get();
        List<String> raw = cfg == null ? DEFAULT_TYPHOON_STRIPS
                : cfg.stringList("altum", "typhoon", "strips-effects", DEFAULT_TYPHOON_STRIPS);

        if (raw.equals(typhoonStripRaw)) return typhoonStripCache;

        Set<PotionEffectType> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            PotionEffectType type = Registry.EFFECT.get(
                    NamespacedKey.minecraft(name.trim().toLowerCase(java.util.Locale.ROOT)));
            if (type == null) {
                plugin.getLogger().warning("Altum Typhoon: unknown potion effect '" + name
                        + "' in strips-effects — skipped.");
                continue;
            }
            parsed.add(type);
        }

        typhoonStripRaw = List.copyOf(raw);
        typhoonStripCache = Set.copyOf(parsed);
        return typhoonStripCache;
    }

    // ==============================================================================================
    //  Lifeline
    // ==============================================================================================

    private void castLifeline(Player caster) {
        if (!featureOn("lifeline")) {
            caster.sendMessage(Component.text("Lifeline is disabled.", NamedTextColor.RED));
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(caster, "lifeline")) {
            AbilityFeedback.denyCooldown(caster, "Lifeline", "lifeline",
                    cooldowns.remainingSeconds(caster, "lifeline"));
            return;
        }

        if (lifelines.containsKey(caster.getUniqueId())) {
            caster.sendMessage(Component.text("You are already tethered.", NamedTextColor.RED));
            return;
        }

        TetherSearch search = findTetherTarget(caster);
        Player ally = search.target();
        if (ally == null) {
            // No cooldown here, deliberately: burning 60 seconds on a mis-aim reads as a bug, not as
            // a cost, and the player has no way to tell the two apart.
            //
            // Each failure names its own cause. "No ally in your sights" gave the player nothing to
            // act on — they could not tell an empty field from an untrusted neighbour from bad aim.
            if (search.playersInRange() == 0) {
                caster.sendMessage(Component.text(
                        "No one is close enough to tether to.", NamedTextColor.RED));
            } else if (search.trustedInRange() == 0) {
                caster.sendMessage(Component.text(
                        "No one nearby is on your trust list. Add them with ", NamedTextColor.RED)
                        .append(Component.text("/hextrust add <name>", NamedTextColor.YELLOW)));
            } else {
                caster.sendMessage(Component.text(
                        "Look at the ally you want to tether to.", NamedTextColor.RED));
            }
            // Logged because this cannot be debugged on the server any other way.
            plugin.getLogger().info("Altum Lifeline: " + caster.getName() + " found no target ("
                    + search.playersInRange() + " player(s) in range, "
                    + search.trustedInRange() + " trusted).");
            return;
        }

        int duration = HexConfig.get() == null ? LIFELINE_DURATION_TICKS
                : HexConfig.get().ticksFromSeconds("altum", "lifeline", "duration-seconds",
                        LIFELINE_DURATION_TICKS);

        LifelineSession session = new LifelineSession(caster.getUniqueId(), ally.getUniqueId(), duration);
        UUID casterId = caster.getUniqueId();
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            private int pulses;

            @Override
            public void run() {
                try {
                    session.advance((int) LIFELINE_DRAW_INTERVAL_TICKS);
                    boolean pulse = (pulses++ % LIFELINE_PULSE_EVERY) == 0;
                    tickLifeline(casterId, session, pulse);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Altum ability 'lifeline' tick failed", e);
                    breakLifeline(casterId, "The tether unravels.");
                }
            }
        }, 0L, LIFELINE_DRAW_INTERVAL_TICKS);
        session.setTask(task);

        lifelines.put(casterId, session);
        tetheredAllies.put(ally.getUniqueId(), casterId);

        cooldowns.start(caster, "lifeline",
                HexConfig.get() == null ? LIFELINE_COOLDOWN_MS
                        : HexConfig.get().cooldownMs("altum", "lifeline", LIFELINE_COOLDOWN_MS));

        caster.sendMessage(Glyphs.statusLine("Lifeline", HexColors.ALTUM,
                Component.text("tethered to " + ally.getName(), NamedTextColor.GRAY)));
        ally.sendMessage(Glyphs.statusLine("Lifeline", HexColors.ALTUM,
                Component.text(caster.getName() + " shields you", NamedTextColor.GRAY)));
        safeVfx(() -> AbilitySounds.note(caster.getLocation(), Sound.BLOCK_CONDUIT_ACTIVATE, 0.7f, 1.4f));
    }

    /**
     * The outcome of a tether search, carrying enough to explain a failure.
     *
     * @param target         the chosen ally, or {@code null}
     * @param playersInRange other players within range, trusted or not
     * @param trustedInRange how many of those are on the caster's trust list
     */
    private record TetherSearch(Player target, int playersInRange, int trustedInRange) {}

    /**
     * @return the ally nearest the caster's crosshair within range, with counts explaining a miss.
     *
     * <p>Chosen by smallest angle to the look direction rather than by distance, so aiming at a
     * distant ally beats a closer one standing off to the side — which is what the player intended.
     */
    private TetherSearch findTetherTarget(Player caster) {
        double range = cfgNumber("lifeline", "target-range", 12.0);
        double rangeSq = range * range;
        Vector look = caster.getLocation().getDirection().normalize();
        Location eye = caster.getEyeLocation();

        Player best = null;
        double bestAngle = Double.MAX_VALUE;
        int inRange = 0;
        int trusted = 0;

        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (other.getLocation().distanceSquared(caster.getLocation()) > rangeSq) continue;
            inRange++;
            if (!isAlly(caster, other)) continue;
            trusted++;

            Vector toOther = other.getEyeLocation().toVector().subtract(eye.toVector());
            if (toOther.lengthSquared() < 1.0E-6) continue;
            double angle = look.angle(toOther.normalize());
            if (angle > Math.PI / 2) continue;                 // behind the caster: never intended
            if (angle < bestAngle) {
                bestAngle = angle;
                best = other;
            }
        }
        return new TetherSearch(best, inRange, trusted);
    }

    private void tickLifeline(UUID casterId, LifelineSession session, boolean pulse) {
        Player caster = onlinePlayer(casterId);
        Player ally = onlinePlayer(session.allyId);

        if (caster == null || ally == null) {
            breakLifeline(casterId, "The tether snaps.");
            return;
        }
        if (session.isExpired()) {
            breakLifeline(casterId, "The tether fades.");
            return;
        }
        if (!caster.getWorld().equals(ally.getWorld())) {
            breakLifeline(casterId, "The tether cannot cross worlds.");
            return;
        }
        if (!isAlly(caster, ally)) {
            breakLifeline(casterId, "The tether rejects a stranger.");
            return;
        }

        double breakRange = cfgNumber("lifeline", "break-range", 20.0);
        if (caster.getLocation().distance(ally.getLocation()) > breakRange) {
            breakLifeline(casterId, "The tether stretches too far.");
            return;
        }

        safeVfx(() -> HexShapes.line(caster.getEyeLocation(), ally.getEyeLocation(), 16,
                HexPalette.ALTUM, 0.6f));

        if (pulse) {
            heal(ally, cfgNumber("lifeline", "tether-heal", 0.5));
        }
    }

    /**
     * Redirects a share of the tethered ally's damage onto the caster.
     *
     * <p>The caster takes it through plain {@link Player#damage(double)}, so their own armour and
     * enchantments apply. That is the honest reading of "you take it instead" — a healer in good gear
     * should shrug off what would have hurt a naked ally.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTetheredDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player ally)) return;

        UUID casterId = tetheredAllies.get(ally.getUniqueId());
        if (casterId == null) return;
        if (!featureOn("lifeline")) return;

        LifelineSession session = lifelines.get(casterId);
        if (session == null || session.hasEnded()) return;

        Player caster = onlinePlayer(casterId);
        if (caster == null) {
            breakLifeline(casterId, "The tether snaps.");
            return;
        }
        // A tethered caster who is themselves someone's tethered ally would otherwise bounce the
        // same hit back and forth until the stack gave out.
        if (redirecting.contains(casterId)) return;

        try {
            double share = Math.max(0.0, Math.min(1.0, cfgNumber("lifeline", "redirect-fraction", 0.35)));
            if (share <= 0.0) return;

            double original = event.getDamage();
            double redirected = original * share;
            double minHealth = cfgNumber("lifeline", "min-health", 4.0);

            // Snap the tether rather than let it kill the person holding it. A healer dying to their
            // own ability, with no warning, is the worst outcome this hex could produce.
            if (caster.getHealth() - redirected <= minHealth) {
                breakLifeline(casterId, "The tether snaps before it drags you under.");
                safeVfx(() -> AbilitySounds.note(caster.getLocation(), Sound.ITEM_TRIDENT_RETURN, 0.9f, 0.5f));
                return;
            }

            event.setDamage(original * (1.0 - share));
            redirecting.add(casterId);
            try {
                caster.damage(redirected);
            } finally {
                redirecting.remove(casterId);
            }
            safeVfx(() -> HexShapes.line(ally.getEyeLocation(), caster.getEyeLocation(), 12,
                    HexPalette.ALTUM, 0.9f));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Altum ability 'lifeline' redirect failed for " + caster.getName(), e);
        }
    }

    private void breakLifeline(UUID casterId, String reason) {
        LifelineSession session = lifelines.remove(casterId);
        if (session == null) return;
        session.end();
        tetheredAllies.remove(session.allyId);
        redirecting.remove(casterId);

        Component message = Component.text(reason, NamedTextColor.GRAY);
        Player caster = onlinePlayer(casterId);
        Player ally = onlinePlayer(session.allyId);
        if (caster != null) {
            caster.sendMessage(message);
            safeVfx(() -> AbilitySounds.note(caster.getLocation(), Sound.ENTITY_GUARDIAN_ATTACK, 0.6f, 1.4f));
        }
        if (ally != null) {
            ally.sendMessage(message);
            safeVfx(() -> AbilitySounds.note(ally.getLocation(), Sound.ENTITY_GUARDIAN_ATTACK, 0.6f, 1.4f));
        }
    }

    // ==============================================================================================
    //  Quickening — a sneak gesture that acts as bone meal
    // ==============================================================================================

    /**
     * Crouch repeatedly near crops or saplings to force their growth, exactly as bone meal would.
     *
     * <p><b>Presses are counted before anything is scanned.</b> Crouching is ordinary movement and
     * this handler fires on every press of it, so the block scan waits until the full gesture has
     * landed — one scan per three crouches rather than one per crouch. Doing it the other way round
     * meant several hundred block lookups every time a hex holder ducked.
     *
     * <p>A completed gesture with nothing growable nearby ends silently, and that is the one
     * deliberate exception to this hex's no-silent-failure rule: three crouches in open ground is
     * indistinguishable from a player simply moving, so a message there would be pure noise. Once
     * there <i>are</i> crops in range, every outcome is reported.
     */
    @EventHandler
    public void onToggleSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;              // the press, not the release
        Player player = event.getPlayer();
        if (!holdsAltumHex(player)) return;
        if (!featureOn("quickening")) return;

        guarded("quickening", player, () -> {
            int needed = Math.max(1, cfgInteger("quickening", "shift-count", QUICKENING_SHIFT_COUNT));
            long window = (long) (cfgNumber("quickening", "shift-window-seconds",
                    QUICKENING_SHIFT_WINDOW_MS / 1000.0) * 1000.0);

            UUID id = player.getUniqueId();
            long now = System.currentTimeMillis();
            long[] gesture = sneakGesture.get(id);
            long presses = (gesture == null || now - gesture[1] > window) ? 1 : gesture[0] + 1;
            sneakGesture.put(id, new long[]{presses, now});

            if (presses < needed) return;
            sneakGesture.remove(id);

            List<Block> growable = findGrowable(player, cfgNumber("quickening", "radius", 5.0));
            if (growable.isEmpty()) return;           // see the class note: deliberately silent
            fireQuickening(player, growable);
        });
    }

    /**
     * Fertilises up to {@code blocks-per-pass} blocks.
     *
     * <p><b>No cooldown.</b> This is a farming gesture, not a combat ability: {@code blocks-per-pass}
     * is the only throttle it needs, and it is the same throttle bone meal has. It holds no
     * {@code CooldownManager} entry, no action-bar slot and no deny cue.
     */
    private void fireQuickening(Player player, List<Block> growable) {
        int perPass = Math.max(1, cfgInteger("quickening", "blocks-per-pass", 3));
        Collections.shuffle(growable);

        int grown = 0;
        int refused = 0;
        for (Block block : growable) {
            if (grown >= perPass) break;
            // A real world modification, so the region gets asked first. Counted rather than
            // reported per block: a farm straddling a claim edge would otherwise spam one refusal
            // per block, so the count becomes a single message below.
            if (!regionAllows(block.getLocation())) {
                refused++;
                continue;
            }
            if (!applyGrowth(block)) continue;
            grown++;
            final Location at = block.getLocation().add(0.5, 0.5, 0.5);
            safeVfx(() -> at.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, 6, 0.3, 0.3, 0.3, 0.0));
        }

        int beasts = mendNearbyAnimals(player);

        if (grown == 0) {
            // Every outcome from here is reported: the player crouched next to crops, so they meant
            // it, and "nothing happened" without a reason is exactly what reads as a broken ability.
            if (refused > 0) {
                sendRegionDenied(player);
            } else if (beasts == 0) {
                player.sendMessage(Component.text(
                        "Nothing here answers the water.", NamedTextColor.GRAY));
            }
            if (beasts == 0) return;
        }

        player.sendMessage(Glyphs.statusLine("Quickening", HexColors.ALTUM,
                Component.text(grown + " quickened", NamedTextColor.GRAY)));
        safeVfx(() -> AbilitySounds.note(player.getLocation(), Sound.ITEM_BONE_MEAL_USE, 0.8f, 1.0f));
    }

    /**
     * Grows one block the way bone meal would.
     *
     * <p>{@link Block#applyBoneMeal(BlockFace)} runs vanilla's own fertilise logic, which means it
     * fires the same {@code BlockFertilizeEvent} and {@code StructureGrowEvent} a real bone meal
     * would — so claim plugins that hook those still get their veto, including on the blocks a
     * sapling's tree would occupy beyond the one this method was handed.
     *
     * <p>Falls back to nudging the {@link Ageable} age by one where bone meal does nothing, so a
     * crop type vanilla refuses to fertilise still creeps forward.
     */
    private boolean applyGrowth(Block block) {
        if (block.applyBoneMeal(BlockFace.UP)) return true;

        // The fallback is what actually grows nether wart: vanilla bone meal does nothing to it, so
        // applyBoneMeal returns false and the age nudge below is the only path that works.
        //
        // Age ranges differ per block — wheat runs 0-7, nether wart 0-3, cocoa 0-2 — so the maximum
        // is always read from the data rather than hardcoded. Nether wart has no dedicated block-data
        // interface in this API version (there is no org.bukkit.block.data.type.NetherWart), which is
        // precisely why the plain Ageable branch covers it.
        if (block.getBlockData() instanceof Ageable ageable
                && ageable.getAge() < ageable.getMaximumAge()) {
            ageable.setAge(ageable.getAge() + 1);
            block.setBlockData(ageable);
            return true;
        }
        return false;
    }

    /**
     * @return the growable crop and sapling blocks within radius of the player.
     *
     * <p>The vertical reach is capped at {@link #QUICKENING_VERTICAL_REACH} rather than following the
     * horizontal radius. Crops grow on a surface the player is standing on, so the extra layers find
     * nothing while multiplying the cost of the scan several times over.
     */
    private List<Block> findGrowable(Player player, double radius) {
        List<Block> found = new ArrayList<>();
        int r = (int) Math.ceil(radius);
        int ry = QUICKENING_VERTICAL_REACH;
        Location base = player.getLocation();
        World world = base.getWorld();

        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -ry; dy <= ry; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    Block block = world.getBlockAt(base.getBlockX() + dx, base.getBlockY() + dy,
                            base.getBlockZ() + dz);
                    if (!isGrowable(block)) continue;
                    found.add(block);
                }
            }
        }
        return found;
    }

    private boolean isGrowable(Block block) {
        if (!quickeningMaterials().contains(block.getType())) return false;
        // A fully grown crop is not a candidate. Anything without an age (a sapling, if one is added
        // to the list) always is, since bone meal decides for itself whether it can act.
        if (block.getBlockData() instanceof Ageable ageable) {
            return ageable.getAge() < ageable.getMaximumAge();
        }
        return true;
    }

    /**
     * Quickening's eligible blocks, parsed from config and cached.
     *
     * <p>Rebuilt only when the configured list differs from the one last parsed, so a reload is
     * picked up without re-parsing on every gesture. Unknown names are skipped with a WARNING naming
     * the bad entry.
     */
    private Set<Material> quickeningMaterials() {
        HexConfig cfg = HexConfig.get();
        List<String> raw = cfg == null ? DEFAULT_QUICKENING_MATERIALS
                : cfg.stringList("altum", "quickening", "materials", DEFAULT_QUICKENING_MATERIALS);

        if (raw.equals(quickeningRaw)) return quickeningCache;

        Set<Material> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            Material material = Material.matchMaterial(name.trim().toUpperCase(java.util.Locale.ROOT));
            if (material == null || !material.isBlock()) {
                plugin.getLogger().warning("Altum Quickening: '" + name
                        + "' is not a block material — skipped.");
                continue;
            }
            parsed.add(material);
        }

        quickeningRaw = List.copyOf(raw);
        quickeningCache = Set.copyOf(parsed);
        return quickeningCache;
    }

    /** A thin trickle of Regeneration to nearby animals — cheap, thematic, and useful on a farm. */
    private int mendNearbyAnimals(Player player) {
        double radius = cfgNumber("quickening", "radius", 5.0);
        int mended = 0;
        for (Entity entity : player.getWorld().getNearbyEntities(player.getLocation(), radius, radius, radius)) {
            if (!(entity instanceof Animals animal)) continue;
            animal.addPotionEffect(new PotionEffect(
                    PotionEffectType.REGENERATION, 40, 0, true, false, true));
            mended++;
        }
        return mended;
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        clearPlayer(event.getPlayer().getUniqueId());
        HexedAlpha.getInstance().getCooldownManager().clearAll(event.getPlayer());
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        clearPlayer(event.getEntity().getUniqueId());
    }

    /** Tears down everything keyed to this player, whether they cast it or were its target. */
    private void clearPlayer(UUID id) {
        endTyphoon(id);
        breakLifeline(id, "The tether snaps.");

        // They may also have been on the receiving end of someone else's tether.
        UUID tetheredBy = tetheredAllies.get(id);
        if (tetheredBy != null) breakLifeline(tetheredBy, "The tether snaps.");

        dryTicks.remove(id);
        parchedStage.remove(id);
        sneakGesture.remove(id);
        redirecting.remove(id);
    }

    /** Ends every live session. Called from {@code AltumHex.onDisable()} on plugin shutdown. */
    public void shutdown() {
        for (UUID id : new ArrayList<>(typhoons.keySet())) {
            endTyphoon(id);
        }
        for (UUID id : new ArrayList<>(lifelines.keySet())) {
            breakLifeline(id, "The tether fades.");
        }
        typhoons.clear();
        typhoonFallImmune.clear();
        lifelines.clear();
        tetheredAllies.clear();
        redirecting.clear();
        dryTicks.clear();
        parchedStage.clear();
        sneakGesture.clear();
        if (passiveTask != null) {
            passiveTask.cancel();
            passiveTask = null;
        }
    }
}
