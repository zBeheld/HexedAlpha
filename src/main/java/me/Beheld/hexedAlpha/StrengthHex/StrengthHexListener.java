package me.Beheld.hexedAlpha.StrengthHex;

import me.Beheld.hexedAlpha.AnvilListener;
import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.AbilityCatalog;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.PrivateVfx;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class StrengthHexListener implements Listener {

    /** The live listener instance. */
    private static StrengthHexListener instance;

    private final JavaPlugin plugin;
    private final HashMap<UUID, TrackingSession> activeTrackingSessions = new HashMap<>();
    private final HashMap<UUID, Integer> hitCounters = new HashMap<>();
    private final HashMap<UUID, Integer> armedHeavyBlow = new HashMap<>();
    private BukkitTask passiveStrengthTask;
    /** Players inside a Bloodied window -> the epoch-millis it ends. */
    private final Map<UUID, Long> bloodiedUntil = new HashMap<>();
    /** Their heartbeat tasks, so expiry and every cleanup path can cancel them. */
    private final Map<UUID, BukkitTask> bloodiedBeats = new HashMap<>();

    private static final int TRACKING_DURATION_TICKS = 60 * 20; // 60 seconds
    /**
     * Stamps every Stalker session so a scheduled expiry can tell whether the session it was
     * created for is still the one running. Without it, a session that ended early would still
     * have an expiry in flight, and that expiry would cut a later session short.
     */
    private long nextTrackingSessionId = 1L;
    private static final double TRACKING_RANGE = 200.0; // Stalker only reveals targets within this range
    /** The trail redraws this often; anything slower visibly lags behind the stalker's own turning. */
    private static final long STALKER_DRAW_INTERVAL_TICKS = 4L;
    /** Every Nth draw also runs the once-a-second work, preserving its original rate. */
    private static final int STALKER_FULL_UPDATE_EVERY = 5;
    /** Trail defaults, all overridable under {@code strength.strength_hex}. */
    private static final double STALKER_LINE_LENGTH = 8.0;
    private static final int STALKER_LINE_POINTS = 12;
    /** How far out from the eye the trail starts, so it does not spawn inside the stalker's view. */
    private static final double STALKER_LINE_START = 1.5;
    private static final float STALKER_LINE_SIZE = 0.8f;

    // Passives
    private static final int STRENGTH_AMPLIFIER = 1; // Strength II
    /** Efficiency X on held pickaxes, plus the Hero of the Village aura. */
    private TitanPassives titan;

    /** Default streak interval. Config-driven; see {@code passives.streak-interval}. */
    private static final int HIT_STREAK = 3;
    /** Flat extra damage on a streak hit, before Bloodied scaling. One heart. */
    private static final double STREAK_HIT_BONUS = 2.0;
    private static final double LETHAL_SAVE_MIN_HEALTH = 14.0; // must be at 7 hearts or higher

    // Bloodied: for a short window, every melee hit scales with how much health you are missing.
    public static final long BLOODIED_COOLDOWN_MS = 60_000; // 1 minute
    private static final int BLOODIED_DURATION_TICKS = 200; // 10s
    private static final double BLOODIED_MAX_BONUS = 0.8;   // +80% at zero health
    /** Heartbeat interval at full health, shortening toward {@link #BLOODIED_BEAT_MIN} at the brink. */
    private static final long BLOODIED_BEAT_MAX = 20L;
    private static final long BLOODIED_BEAT_MIN = 6L;


    // Heavy Blow
    public static final long HEAVY_BLOW_COOLDOWN_MS = 90_000; // 1m30s
    private static final int HEAVY_BLOW_ARM_TICKS = 10 * 20; // armed window: 10 seconds
    private static final int HEAVY_BLOW_HITS = 3; // number of hits the armed state lasts
    private static final double HEAVY_BLOW_EXECUTE_THRESHOLD = 2.0; // 1 heart or lower
    /** Default share of the target's armour reduction Heavy Blow bypasses. */
    private static final double HEAVY_BLOW_ARMOR_IGNORE = 0.45;
    /** Logged once, not per hit, if this API cannot write the ARMOR damage modifier. */
    private boolean warnedNoArmorModifier;

    public StrengthHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        this.titan = new TitanPassives(plugin);
        // Strips enchantments a crash left on players' pickaxes, BEFORE anything re-applies them.
        titan.sweepOnEnable(plugin.getServer());
        startPassiveStrength();
    }

    /** The active instance (set on construction), or null before the plugin enables. */
    public static StrengthHexListener getInstance() {
        return instance;
    }

    /**
     * Represents an active tracking session
     */
    private static class TrackingSession {
        final UUID trackerUUID;
        final UUID targetUUID;
        final BukkitTask task;
        /** Unique per session, so a stale expiry can be recognised and ignored. */
        final long id;
        boolean targetNotified = false;

        TrackingSession(UUID trackerUUID, UUID targetUUID, BukkitTask task, long id) {
            this.trackerUUID = trackerUUID;
            this.targetUUID = targetUUID;
            this.task = task;
            this.id = id;
        }
    }

    /** @return whether the sword is anywhere in this player's inventory, off-hand included. */
    public static boolean carriesStrengthHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isStrengthHexed(item)) return true;
        }
        return isStrengthHexed(player.getInventory().getItemInOffHand());
    }

    /** Reverses every carried passive for one player. Called from {@code StrengthHex.onDisable()}. */
    public void clearTitanPassives() {
        if (titan != null) titan.shutdown(plugin.getServer());
    }

    /**
     * @return whether this player has Strength's <b>passives</b>, a borrowed pact included
     *
     * <p>The main-hand form, for Strength II and the hit streak.
     */
    private static boolean passivesActive(Player player) {
        return PassiveShare.or(
                isStrengthHexed(player.getInventory().getItemInMainHand()), player, "strength");
    }

    /** @return the same for the carried passives, which ride the weapon rather than the hand. */
    private static boolean carriedPassivesActive(Player player) {
        return PassiveShare.or(carriesStrengthHex(player), player, "strength");
    }

    public static boolean isStrengthHexed(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta()
                .getPersistentDataContainer()
                .has(AnvilListener.hasHexKey, PersistentDataType.BOOLEAN);
    }

    // --- Passive: permanent Strength II while holding the hexed weapon ---

    private void startPassiveStrength() {
        passiveStrengthTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                // The carried passives ride the weapon, not the hand: mining needs a pickaxe there.
                // TitanPassives#tick applies or reverses from this one boolean, so a borrower whose
                // pact ends is undone by the same path a holder who sheathes the sword is.
                if (titan != null) titan.tick(player, carriedPassivesActive(player));

                if (passivesActive(player)) {
                    player.addPotionEffect(new PotionEffect(
                            PotionEffectType.STRENGTH, 60, STRENGTH_AMPLIFIER, false, false, true));
                }

                // The aura stays with the real weapon. It reads as "this player is holding the
                // sword", and on a borrower who is not, it would be a lie about what they have.
                if (isStrengthHexed(player.getInventory().getItemInMainHand())) {

                    // Subtle menacing aura so wielding the hex feels powerful. While Bloodied is up
                    // it swells with the missing health, so an opponent can read how dangerous the
                    // wielder is without ever seeing a health bar.
                    Location auraLoc = player.getLocation().add(0, 1, 0);
                    double missing = isBloodied(player.getUniqueId()) ? missingHealthFraction(player) : 0.0;
                    int dust = 4 + (int) (12 * missing);
                    double spread = 0.35 + 0.35 * missing;
                    player.getWorld().spawnParticle(Particle.DUST, auraLoc, dust, spread, 0.5, spread, 0.0,
                            new Particle.DustOptions(Color.RED, 1.0f));
                    player.getWorld().spawnParticle(Particle.ENCHANT, auraLoc, 4, 0.4, 0.6, 0.4, 0.4);
                }
            }
        }, 0L, 20L); // refresh every second so it persists while held
    }

    // --- The offhand key: Heavy Blow on F, Bloodied on sneak + F ---

    /**
     * The weapon's offhand key drives both of its cast abilities: <b>F</b> arms the next melee hits
     * (Heavy Blow), <b>sneak + F</b> opens the missing-health window (Bloodied).
     *
     * <p>The swap is cancelled for any strength-weapon holder either way, so the weapon simply has
     * no offhand swap rather than one that works only sometimes.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!isStrengthHexed(player.getInventory().getItemInMainHand())) return;

        // Consume the swap so the hands don't actually switch.
        event.setCancelled(true);

        // Hoisted above the branch so both abilities respect the hex toggle. It used to sit below
        // the "already armed" check, which meant a disabled hex still answered the key.
        if (!HexConfig.get().isEnabled("strength")) return;

        if (player.isSneaking()) {
            castBloodied(player);
            return;
        }

        UUID uuid = player.getUniqueId();
        if (armedHeavyBlow.containsKey(uuid)) {
            player.sendMessage(Component.text("Heavy Blow is already armed!", NamedTextColor.RED));
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "heavy_blow")) {
            AbilityFeedback.denyCooldown(player, "Heavy Blow", "heavy_blow", cooldowns.remainingSeconds(player, "heavy_blow"));
            return;
        }

        cooldowns.start(player, "heavy_blow", HexConfig.get().cooldownMs("strength", "heavy_blow", HEAVY_BLOW_COOLDOWN_MS));
        armedHeavyBlow.put(uuid, HEAVY_BLOW_HITS);

        player.sendMessage(Component.text(
                "Heavy Blow armed! Your next " + HEAVY_BLOW_HITS + " hits land heavy.",
                NamedTextColor.DARK_RED));
        AbilitySounds.note(player, Sound.BLOCK_ANVIL_LAND, 0.6f, 0.6f);
        AbilitySounds.note(player, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8f, 0.7f);
        player.getWorld().spawnParticle(Particle.CRIT,
                player.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.25);
        player.getWorld().spawnParticle(Particle.ENCHANT,
                player.getLocation().add(0, 1, 0), 40, 0.5, 1, 0.5, 0.6);
        spawnRing(player.getLocation(), Particle.SOUL, 1.2, 16, 0.02);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (armedHeavyBlow.remove(uuid) != null) {
                player.sendMessage(Component.text(
                        "Heavy Blow faded.", NamedTextColor.GRAY));
            }
        }, HEAVY_BLOW_ARM_TICKS);
    }

    // --- Offensive on-hit: Heavy Blow execution, the 3rd-hit bonus, and Bloodied's scaling ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    @SuppressWarnings("deprecation")
    public void onDealDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        // Widened for the hit streak, which is the passive here. Heavy Blow and Bloodied below are
        // reached only through armedHeavyBlow and bloodiedUntil, and both are written by their
        // casts, which a borrower cannot make. So neither is reachable for one.
        if (!passivesActive(player)) return;

        UUID uuid = player.getUniqueId();

        // Heavy Blow consumes one of its charges on this hit.
        Integer heavyBlowHits = armedHeavyBlow.get(uuid);
        if (heavyBlowHits != null) {
            boolean executed = target.getHealth() <= HEAVY_BLOW_EXECUTE_THRESHOLD;
            if (executed) {
                // Execute foes at 1 heart or lower.
                event.setDamage(1000.0);
                player.sendMessage(Component.text(
                        "Heavy Blow executes " + targetName(target) + "!",
                        NamedTextColor.DARK_RED, TextDecoration.BOLD));
                target.getWorld().strikeLightningEffect(target.getLocation());
                AbilitySounds.note(target.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 1.3f);
                target.getWorld().spawnParticle(Particle.EXPLOSION, target.getLocation().add(0, 1, 0), 2, 0.2, 0.3, 0.2, 0);
                target.getWorld().spawnParticle(Particle.SOUL, target.getLocation().add(0, 1, 0), 45, 0.5, 0.8, 0.5, 0.12);
            } else {
                // Otherwise bypass part of the victim's armour reduction.
                //
                // DamageModifier is deprecated and its setter is documented as throwing, but it works
                // on GENUINE vanilla melee events, which this is. Do NOT replace it with
                // Combat.trueDamage: that ignores armour entirely and would turn a partial pierce into
                // a total one, which is a far bigger buff than intended. (The Fireball breakage came
                // from using DamageModifier on a SYNTHESISED event, a different situation.)
                double pierce = HexConfig.get() == null ? HEAVY_BLOW_ARMOR_IGNORE
                        : HexConfig.get().number("strength", "heavy_blow", "armor-ignore",
                                HEAVY_BLOW_ARMOR_IGNORE);
                try {
                    if (event.isApplicable(EntityDamageEvent.DamageModifier.ARMOR)) {
                        double armor = event.getDamage(EntityDamageEvent.DamageModifier.ARMOR); // <= 0
                        event.setDamage(EntityDamageEvent.DamageModifier.ARMOR,
                                armor * (1.0 - pierce));
                    }
                } catch (UnsupportedOperationException | IllegalArgumentException unsupported) {
                    // Swallowed deliberately. This handler also owns the streak bonus, Bloodied
                    // scaling and charge consumption; letting this escape would silently disable all
                    // three. Logged once rather than on every hit.
                    if (!warnedNoArmorModifier) {
                        warnedNoArmorModifier = true;
                        plugin.getLogger().warning("[Strength] Heavy Blow armour pierce unavailable "
                                + "on this API version; the hit lands without it.");
                    }
                }
                player.sendMessage(Component.text(
                        "Heavy Blow smashes through armor!", NamedTextColor.DARK_RED));
                target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, target.getLocation().add(0, 1, 0), 4, 0.4, 0.3, 0.4, 0);
                target.getWorld().spawnParticle(Particle.EXPLOSION, target.getLocation().add(0, 1, 0), 1, 0, 0, 0, 0);
            }

            // Spend the charge; report what's left and clear it when exhausted.
            int remainingHits = heavyBlowHits - 1;
            if (remainingHits <= 0) {
                armedHeavyBlow.remove(uuid);
                player.sendMessage(Component.text("Heavy Blow spent.", NamedTextColor.GRAY));
            } else {
                armedHeavyBlow.put(uuid, remainingHits);
                player.sendMessage(Component.text(
                        "Heavy Blow hits remaining: " + remainingHits, NamedTextColor.GRAY));
            }

            AbilitySounds.note(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 1.0f, 0.7f);
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
            target.getWorld().spawnParticle(Particle.CRIT,
                    target.getLocation().add(0, 1, 0), 40, 0.5, 0.7, 0.5, 0.4);
            spawnRing(target.getLocation(), Particle.CRIT, 1.0, 16, 0.05);
            // Bloodied still scales the armor-piercing branch, but never the execute: that path sets
            // damage to a flat 1000, and multiplying it says nothing and confuses the logs.
            if (!executed) applyBloodied(player, target, event);
            return;
        }

        // The streak bonus. Read at play time so /hexreload retunes it mid-session.
        HexConfig streakCfg = HexConfig.get();
        int interval = streakCfg == null ? HIT_STREAK
                : Math.max(1, streakCfg.integer("strength", "passives", "streak-interval", HIT_STREAK));
        double bonus = streakCfg == null ? STREAK_HIT_BONUS
                : streakCfg.number("strength", "passives", "streak-bonus", STREAK_HIT_BONUS);

        int count = hitCounters.merge(uuid, 1, Integer::sum);
        if (count % interval == 0) {
            event.setDamage(event.getDamage() + bonus);
            Location hitLoc = target.getLocation().add(0, 1, 0);
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 0.7f);
            AbilitySounds.note(target.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.6f);
            target.getWorld().spawnParticle(Particle.CRIT, hitLoc, 30, 0.5, 0.6, 0.5, 0.35);
            target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, hitLoc, 3, 0.3, 0.3, 0.3, 0);
            target.getWorld().spawnParticle(Particle.SOUL, hitLoc, 12, 0.3, 0.4, 0.3, 0.05);
            HexShapes.ring(target.getLocation(), 1.0, 12, HexPalette.STRENGTH, 1.0f);
        }

        // Bloodied goes LAST, so it multiplies whatever the rest of the kit just produced —
        // "everything you do hits harder" — rather than being folded in before the flat bonus.
        applyBloodied(player, target, event);
    }

    /**
     * Scales this hit by how much health the attacker is missing, while their Bloodied window is
     * open. Computed at <b>hit time</b>, never at cast time: the whole drama of the ability is the
     * multiplier climbing as the fight goes badly, so it has to read current health on every swing.
     *
     * <p>Melee only. The enclosing handler already excludes projectiles — an arrow's damager is the
     * arrow, not the shooter — and the cause check here additionally excludes thorns, which would
     * otherwise let a Bloodied wielder scale damage they never swung for.
     */
    private void applyBloodied(Player player, LivingEntity target, EntityDamageByEntityEvent event) {
        if (!isBloodied(player.getUniqueId())) return;
        if (!HexConfig.get().isEnabled("strength")) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && event.getCause() != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        if (Trust.get() != null && !Trust.get().canHarm(player, target)) return;

        double maxBonus = HexConfig.get().number("strength", "bloodied", "max-bonus", BLOODIED_MAX_BONUS);
        double multiplier = 1.0 + maxBonus * missingHealthFraction(player);
        event.setDamage(event.getDamage() * multiplier);
    }

    /** @return 0.0 at full health, approaching 1.0 at the brink. */
    private static double missingHealthFraction(Player player) {
        AttributeInstance max = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = max == null ? 20.0 : max.getValue();
        if (maxHealth <= 0) return 0.0;
        return Math.max(0.0, Math.min(1.0, 1.0 - (player.getHealth() / maxHealth)));
    }

    /** @return whether this player's Bloodied window is still open, pruning it when it is not. */
    private boolean isBloodied(UUID uuid) {
        Long until = bloodiedUntil.get(uuid);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            endBloodied(uuid, true);
            return false;
        }
        return true;
    }

    /** Ends a window, cancelling its heartbeat. {@code cue} plays the closing beat. */
    private void endBloodied(UUID uuid, boolean cue) {
        bloodiedUntil.remove(uuid);
        BukkitTask beat = bloodiedBeats.remove(uuid);
        if (beat != null) beat.cancel();
        if (!cue) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            AbilitySounds.note(player, Sound.ENTITY_WARDEN_HEARTBEAT, 0.4f, 0.6f);
        }
    }

    /** Ends every live Stalker session (plugin disable). */
    public void clearAllTracking() {
        for (UUID trackerId : new java.util.ArrayList<>(activeTrackingSessions.keySet())) {
            stopTracking(trackerId, false);
        }
        activeTrackingSessions.clear();
    }

    /** Ends every live window (plugin disable). Called from {@link StrengthHex#onDisable()}. */
    public void clearAllBloodied() {
        for (UUID uuid : new java.util.ArrayList<>(bloodiedUntil.keySet())) {
            endBloodied(uuid, false);
        }
        bloodiedUntil.clear();
    }

    /**
     * The heartbeat that runs for the length of a Bloodied window, to the caster only. Its interval
     * shortens as their health falls — every second at full, roughly three times a second at the
     * brink — so the escalation is audible before it is visible.
     *
     * <p>Self-rescheduling rather than a fixed-rate timer, because the interval has to change as the
     * fight does; each beat books the next one at the interval their current health calls for.
     */
    private void startBloodiedHeartbeat(Player player, UUID uuid) {
        final BukkitTask[] holder = new BukkitTask[1];
        BukkitRunnable beat = new BukkitRunnable() {
            @Override
            public void run() {
                Player online = Bukkit.getPlayer(uuid);
                if (online == null || !online.isOnline() || online.isDead() || !isBloodied(uuid)) {
                    cancel();
                    bloodiedBeats.remove(uuid, holder[0]);
                    return;
                }
                // Derived per beat, so the rhythm tightens the moment they take damage.
                long interval = beatInterval(online);
                if (Bukkit.getCurrentTick() % interval == 0) {
                    AbilitySounds.note(online, Sound.ENTITY_WARDEN_HEARTBEAT, 0.5f, 1.0f);
                }
            }
        };
        holder[0] = beat.runTaskTimer(plugin, 1L, 1L);
        bloodiedBeats.put(uuid, holder[0]);
    }

    /** @return ticks between heartbeats: {@value #BLOODIED_BEAT_MAX} at full health, {@value #BLOODIED_BEAT_MIN} at the brink. */
    private static long beatInterval(Player player) {
        double missing = missingHealthFraction(player);
        return Math.max(BLOODIED_BEAT_MIN,
                Math.round(BLOODIED_BEAT_MAX - (BLOODIED_BEAT_MAX - BLOODIED_BEAT_MIN) * missing));
    }

    /** A death ends the window outright — a damage multiplier must never survive a respawn. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onStrengthDeath(PlayerDeathEvent event) {
        if (titan != null) titan.clearPlayer(event.getEntity().getUniqueId());
        UUID uuid = event.getEntity().getUniqueId();
        endBloodied(uuid, false);
        // Death also ends a Stalker session. This was never wired up; at the trail's 4-tick redraw a
        // leaked task now draws five times as often as it did on the old 20-tick timer.
        stopTracking(uuid, false);
    }

    // --- Defensive: a lethal blow leaves you at half a heart (only at 7+ hearts) ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTakeDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID) return;
        if (!isStrengthHexed(player.getInventory().getItemInMainHand())) return;

        double health = player.getHealth();
        if (health < LETHAL_SAVE_MIN_HEALTH) return;      // must be at 7 hearts or higher
        if (health - event.getFinalDamage() > 0) return;  // wouldn't be lethal

        // Survive the blow on half a heart. Self-limiting: won't fire again
        // until the wielder heals back above 7 hearts.
        event.setDamage(0.0);
        player.setHealth(1.0);

        Location saveLoc = player.getLocation().add(0, 1, 0);
        AbilitySounds.note(player.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1.4f);
        AbilitySounds.note(player.getLocation(), Sound.ENTITY_WARDEN_ROAR, 0.5f, 0.6f);
        player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, saveLoc, 60, 0.5, 1, 0.5, 0.35);
        player.getWorld().spawnParticle(Particle.SOUL, saveLoc, 40, 0.5, 1, 0.5, 0.1);
        spawnRing(player.getLocation(), Particle.SOUL, 1.5, 20, 0.05);
        player.sendMessage(Component.text(
                "The hex refuses your death!", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD));
    }

    private String targetName(LivingEntity target) {
        return target instanceof Player p ? p.getName() : target.getType().name().toLowerCase();
    }

    /** Spawns a ground-level ring of particles for shockwave-style pop. */
    private void spawnRing(Location center, Particle particle, double radius, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double angle = (2 * Math.PI * i) / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            center.getWorld().spawnParticle(particle, point, 1, 0, 0, 0, speed);
        }
    }

    /**
     * Opens a Bloodied window. Reached only from the sneak branch of {@link #onSwapHands}, which has
     * already verified the weapon, consumed the swap and checked the hex toggle.
     */
    private void castBloodied(Player player) {
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "bloodied")) {
            AbilityFeedback.denyCooldown(player, "Bloodied", "bloodied",
                    cooldowns.remainingSeconds(player, "bloodied"));
            return;
        }

        cooldowns.start(player, "bloodied",
                HexConfig.get().cooldownMs("strength", "bloodied", BLOODIED_COOLDOWN_MS));

        // Casting at full health wastes most of the window, and that is deliberate: choosing the
        // moment is the ability. No guard here — let the player learn the timing.
        UUID uuid = player.getUniqueId();
        int durationTicks = HexConfig.get()
                .ticksFromSeconds("strength", "bloodied", "duration-seconds", BLOODIED_DURATION_TICKS);
        endBloodied(uuid, false); // never stack two windows or leak a heartbeat
        bloodiedUntil.put(uuid, System.currentTimeMillis() + durationTicks * 50L);

        player.sendMessage(Component.text(
                "Bloodied! Your blows grow stronger as your health falls.",
                NamedTextColor.DARK_RED, TextDecoration.BOLD));
        AbilitySounds.note(player, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.7f);
        AbilitySounds.note(player, Sound.ENTITY_WARDEN_HEARTBEAT, 1.0f, 0.8f);

        // Cast tell: rings snapping outward plus a red shell, so opponents can see the window
        // open. The per-tick aura scales with missing health from here on.
        Location cast = player.getLocation();
        HexShapes.expandingRings(cast, 2.0, 0, 1, HexPalette.STRENGTH);
        HexShapes.sphere(cast.clone().add(0, 1, 0), 1.0, 20, HexPalette.STRENGTH, 1.2f);
        cast.getWorld().spawnParticle(Particle.DUST, cast.clone().add(0, 1, 0), 25, 0.5, 0.7, 0.5, 0.0,
                new Particle.DustOptions(Color.RED, 1.4f));

        startBloodiedHeartbeat(player, uuid);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        // Sneak + Left Click for tracking
        if (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) {
            Player player = event.getPlayer();
            if (!player.isSneaking()) return;

            ItemStack mainHand = player.getInventory().getItemInMainHand();
            if (!isStrengthHexed(mainHand)) return;

            // Stalker never checked the hex toggle, so disabling the strength hex left it castable.
            if (!HexConfig.get().isEnabled("strength")) return;

            // Stalker requires the victim's head in the off-hand.
            ItemStack offHand = player.getInventory().getItemInOffHand();
            UUID targetUUID = StrengthHexItem.getPlayerHeadOwner(offHand);

            if (targetUUID == null) {
                player.sendMessage(Component.text(
                        "Hold the victim's head in your off-hand to stalk them!",
                        NamedTextColor.RED
                ));
                return;
            }

            // Check this weapon still has Stalker charges left.
            int charges = StrengthHexItem.getStalkerCharges(mainHand);
            if (charges <= 0) {
                player.sendMessage(Component.text(
                        "The Stalker power of this weapon is spent.",
                        NamedTextColor.RED
                ));
                return;
            }

            // Validate the target before spending a charge.
            if (activeTrackingSessions.containsKey(player.getUniqueId())) {
                player.sendMessage(Component.text(
                        "You are already tracking someone!",
                        NamedTextColor.RED
                ));
                return;
            }

            if (targetUUID.equals(player.getUniqueId())) {
                player.sendMessage(Component.text(
                        "You cannot stalk yourself!",
                        NamedTextColor.RED
                ));
                return;
            }

            Player target = Bukkit.getPlayer(targetUUID);
            if (target == null) {
                player.sendMessage(Component.text(
                        "This player is not online!",
                        NamedTextColor.RED
                ));
                return;
            }

            // Range gate: deny (without spending a charge) if out of range.
            if (!target.getWorld().equals(player.getWorld())
                    || player.getLocation().distance(target.getLocation()) > TRACKING_RANGE) {
                player.sendMessage(Component.text(
                        "Your victim is out of range (must be within 200 blocks).",
                        NamedTextColor.RED
                ));
                return;
            }

            // Spend a charge and refresh the weapon's lore.
            int remaining = StrengthHexItem.consumeStalkerCharge(mainHand);
            player.getInventory().setItemInMainHand(mainHand);

            startTracking(player, targetUUID);

            player.sendMessage(Glyphs.statusLine(
                    AbilityCatalog.displayName("strength_hex"),
                    AbilityCatalog.accent("strength_hex"),
                    Glyphs.charges(remaining)));
        }
    }

    /**
     * Starts a Stalker session.
     *
     * <p>Stalker has <b>no cooldown</b>: what limits it is the weapon's charges and the rule that a
     * stalker may only run one session at a time. That rule is enforced here rather than only at the
     * call site, so it holds however this method is reached.
     */
    public void startTracking(Player tracker, UUID targetUUID) {
        UUID trackerUUID = tracker.getUniqueId();

        // One session per stalker. A second cast cannot start a parallel session, nor silently
        // replace the running one — the first must end on its own before another can begin.
        if (activeTrackingSessions.containsKey(trackerUUID)) {
            tracker.sendMessage(Component.text(
                    "You are already tracking someone!",
                    NamedTextColor.RED
            ));
            return;
        }

        // Get target player
        Player target = Bukkit.getPlayer(targetUUID);
        if (target == null) {
            tracker.sendMessage(Component.text(
                    "This player is not online!",
                    NamedTextColor.RED
            ));
            return;
        }

        // Don't allow tracking yourself
        if (trackerUUID.equals(targetUUID)) {
            tracker.sendMessage(Component.text(
                    "You cannot track yourself!",
                    NamedTextColor.RED
            ));
            return;
        }

        // Notify tracker
        tracker.sendMessage(Component.text(
                "You begin tracking ",
                NamedTextColor.DARK_PURPLE
        ).append(Component.text(
                target.getName(),
                NamedTextColor.RED,
                TextDecoration.BOLD
        )).append(Component.text(
                "...",
                NamedTextColor.DARK_PURPLE
        )));

        AbilitySounds.note(tracker, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 2.0f);

        // One task, not two: the trail needs a fast redraw, and a counter keeps the per-second
        // messaging at its original rate. A second timer would only double the teardown surface.
        final int[] draws = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            boolean fullUpdate = (draws[0]++ % STALKER_FULL_UPDATE_EVERY) == 0;
            updateTracking(trackerUUID, targetUUID, fullUpdate);
        }, 0L, STALKER_DRAW_INTERVAL_TICKS);

        // Store session
        long sessionId = nextTrackingSessionId++;
        activeTrackingSessions.put(trackerUUID, new TrackingSession(trackerUUID, targetUUID, task, sessionId));

        // Schedule the end of *this* session. It may already be over by then — the target quit, the
        // stalker died — and with no cooldown a new session can be running by the time this fires,
        // so it checks the id before stopping anything.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            TrackingSession live = activeTrackingSessions.get(trackerUUID);
            if (live != null && live.id == sessionId) {
                stopTracking(trackerUUID, true);
            }
        }, TRACKING_DURATION_TICKS);
    }

    /**
     * One pass of a live Stalker session.
     *
     * @param fullUpdate whether this pass also runs the once-a-second work — the action bar, the
     *                   proximity cue and the one-shot "being watched" exchange. The trail itself is
     *                   drawn on every pass.
     */
    private void updateTracking(UUID trackerUUID, UUID targetUUID, boolean fullUpdate) {
        Player tracker = Bukkit.getPlayer(trackerUUID);
        Player target = Bukkit.getPlayer(targetUUID);

        if (tracker == null || target == null) {
            stopTracking(trackerUUID, false);
            return;
        }

        // Calculate distance
        Location trackerLoc = tracker.getLocation();
        Location targetLoc = target.getLocation();
        double distance = trackerLoc.distance(targetLoc);

        // Another dimension: no trail is possible, so the message is the only signal there is.
        if (!trackerLoc.getWorld().equals(targetLoc.getWorld())) {
            if (fullUpdate) {
                tracker.sendActionBar(Component.text("Target is in another dimension", NamedTextColor.GRAY));
            }
            return;
        }

        // Range gate: beyond 200 blocks the trail stops and only the message remains.
        if (distance > TRACKING_RANGE) {
            if (fullUpdate) {
                tracker.sendActionBar(Component.text("Target is out of range", NamedTextColor.GRAY));
            }
            return;
        }

        // The trail — drawn every pass, and suppressed while the target is concealed.
        if (!concealedFromStalker(target)) {
            drawStalkerTrail(tracker, target);
        }

        if (!fullUpdate) return;

        // Distance only: the trail supersedes the old cardinal readout, but cannot express range.
        tracker.sendActionBar(Component.text("☠ ", NamedTextColor.DARK_PURPLE)
                .append(Component.text(String.format("%.0f blocks", distance), NamedTextColor.GRAY)));

        // Within range: cue the tracker and warn the target once per session.
        AbilitySounds.note(tracker, Sound.BLOCK_PORTAL_AMBIENT, 0.3f, 1.5f);

        TrackingSession session = activeTrackingSessions.get(trackerUUID);
        if (session != null && !session.targetNotified) {
            session.targetNotified = true;
            target.sendMessage(Component.text(
                    "You feel like you are being watched...",
                    NamedTextColor.GRAY,
                    TextDecoration.ITALIC
            ));
            AbilitySounds.note(target, Sound.ENTITY_WARDEN_AMBIENT, 0.5f, 0.5f);

            tracker.sendMessage(Component.text(
                    "You feel your victim nearby...",
                    NamedTextColor.DARK_PURPLE,
                    TextDecoration.ITALIC
            ));
        }
    }

    /**
     * Draws the private trail: a short stub from the stalker's eye, pointing at the target.
     *
     * <p>A <b>stub, not a beam</b> — deliberately. A line that terminated at the target's feet would
     * hand over exact coordinates and turn a hunt into a waypoint. The full 3D direction is used, so
     * a target above or below reads as an upward or downward tilt, which the old cardinal compass
     * could not express at all.
     *
     * <p>Config is read here, at draw time, so {@code /hexreload} applies mid-session.
     */
    private void drawStalkerTrail(Player tracker, Player target) {
        Vector direction = target.getLocation().toVector().subtract(tracker.getLocation().toVector());
        if (direction.lengthSquared() < 1.0E-6) return;
        direction.normalize();

        HexConfig cfg = HexConfig.get();
        double length = cfg == null ? STALKER_LINE_LENGTH
                : cfg.number("strength", "strength_hex", "line-length", STALKER_LINE_LENGTH);
        int points = cfg == null ? STALKER_LINE_POINTS
                : cfg.integer("strength", "strength_hex", "line-points", STALKER_LINE_POINTS);

        Location from = tracker.getEyeLocation().add(direction.clone().multiply(STALKER_LINE_START));
        PrivateVfx.line(tracker, from, direction, length, points, HexPalette.STRENGTH, STALKER_LINE_SIZE);
    }

    /**
     * @return whether the target has broken the trail.
     *
     * <p>These are the same concealments vanilla's locator bar honours. A particle trail has no
     * counterplay of its own, so without this Stalker is strictly one-sided; with it the ability is
     * a cat-and-mouse the target can actually play against. The distance readout is unaffected —
     * only the trail goes dark.
     */
    private boolean concealedFromStalker(Player target) {
        HexConfig cfg = HexConfig.get();
        if (cfg != null && !cfg.flag("strength", "strength_hex", "respect-concealment", true)) {
            return false;
        }
        if (target.isSneaking()) return true;
        if (target.hasPotionEffect(PotionEffectType.INVISIBILITY)) return true;

        ItemStack helmet = target.getInventory().getHelmet();
        if (helmet == null) return false;
        return switch (helmet.getType()) {
            case CARVED_PUMPKIN, PLAYER_HEAD, ZOMBIE_HEAD, SKELETON_SKULL,
                 WITHER_SKELETON_SKULL, CREEPER_HEAD, DRAGON_HEAD, PIGLIN_HEAD -> true;
            default -> false;
        };
    }

    /**
     * Stop tracking a player
     */
    public void stopTracking(UUID trackerUUID, boolean notify) {
        TrackingSession session = activeTrackingSessions.remove(trackerUUID);
        if (session != null) {
            session.task.cancel();
            if (notify) {
                Player tracker = Bukkit.getPlayer(trackerUUID);
                if (tracker != null) {
                    tracker.sendMessage(Component.text(
                            "Your tracking has ended.",
                            NamedTextColor.GRAY
                    ));
                    tracker.sendActionBar(Component.empty());
                }
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        hitCounters.remove(uuid);
        armedHeavyBlow.remove(uuid);
        endBloodied(uuid, false);
        stopTracking(uuid, false);
        // A leaked Efficiency X pickaxe is a permanent upgrade the player keeps forever.
        if (titan != null) titan.clearPlayer(uuid);

        // Stop any sessions tracking this player
        activeTrackingSessions.values().removeIf(session -> {
            if (session.targetUUID.equals(uuid)) {
                session.task.cancel();
                Player tracker = Bukkit.getPlayer(session.trackerUUID);
                if (tracker != null) {
                    tracker.sendMessage(Component.text(
                            "Your target has left the game.",
                            NamedTextColor.GRAY
                    ));
                    tracker.sendActionBar(Component.empty());
                }
                return true;
            }
            return false;
        });
    }
}
