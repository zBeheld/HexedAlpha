package me.Beheld.hexedAlpha.SpeculumHex;

import me.Beheld.hexedAlpha.core.AbilityCastLog;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.HexDamage;
import me.Beheld.hexedAlpha.core.MimicContext;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.Visibility;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.Impact;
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
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Speculum, "Mirrorglass": reflection and imitation.
 *
 * <p>The only hex that reaches into the others. Reflect catches a blow and returns it, Mimic borrows
 * whatever a foe last cast, and Doppelganger sends out a copy of the holder while they slip away.
 * All three rest on the three shared services built for them: {@code AbilityCastLog},
 * {@code MimicContext} and {@code HexDamage}.
 *
 * <p><b>It installs a global reflector.</b> {@link HexDamage#setReflector} is a single static slot,
 * so this class takes it on construction and must give it back on disable, or a stale listener keeps
 * intercepting every ability's damage after the plugin has gone.
 */
public class SpeculumHexListener implements Listener {

    /** Marks a sword the Speculum hex has been forged onto. */
    public static final NamespacedKey hasSpeculumHexKey =
            new NamespacedKey("hexed", "has_speculum_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long REFLECT_COOLDOWN_MS = 40_000;
    public static final long MIMIC_COOLDOWN_MS = 90_000;
    public static final long DOPPELGANGER_COOLDOWN_MS = 75_000;

    // --- Reflect ---
    private static final int REFLECT_WINDOW_TICKS = 24;

    // --- Mimic ---
    private static final int MIMIC_MEMORY_SECONDS = 60;
    private static final double MIMIC_RANGE = 32.0;
    private static final double MIMIC_POWER_SCALE = 1.0;
    private static final int MIMIC_SCOPE_TICKS = 200;
    /** How long the action bar keeps saying what was mirrored. */
    private static final int MIMIC_SHOWN_SECONDS = 6;
    /**
     * Abilities an owner has forbidden.
     *
     * <p><b>A blacklist, where this used to be a whitelist.</b> The whitelist existed because only a
     * handful of abilities had invokers and the rest would have failed silently; now every ability
     * that can be cast for someone else offers one, and the registry itself is the list of what is
     * possible. Leaving a whitelist in place would mean every hex added later was quietly
     * un-mimicable until someone remembered this file.
     *
     * <p>Empty by default. An owner who wants one ability off limits names it here.
     */
    private static final List<String> MIMIC_BLACKLIST = List.of();

    // --- Doppelganger ---
    private static final int CLONE_SECONDS = 30;
    private static final int DOPPEL_INVIS_SECONDS = 3;
    private static final int SPAWN_TIMEOUT_TICKS = 40;
    private static final double DAMAGE_FRACTION = 0.6;
    private static final double AGGRO_RANGE = 24.0;
    private static final int MAX_CLONES = 5;

    // --- Echo Shards (passive) ---
    private static final int PROJECTILE_REFLECT_EVERY = 4;

    // --- Seven Years (curse) ---
    private static final double CRACK_THRESHOLD = 12.0;
    private static final int CRACK_LOCK_SECONDS = 20;

    private static final long DOUBLE_SNEAK_MS = 400;

    private static SpeculumHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Holders with an open parry window, and the tick it closes. */
    private final Map<UUID, Integer> reflectUntil = new HashMap<>();
    /** Holder -> the ability they currently have borrowed. */
    private final Map<UUID, String> borrowed = new HashMap<>();
    /** Holder -> when the borrowed ability lapses. */
    private final Map<UUID, Long> borrowedUntil = new HashMap<>();
    /** Holder -> how many projectiles have hit them, for Echo Shards. */
    private final Map<UUID, Integer> projectileCount = new HashMap<>();
    /** Holder -> their live mirror-clone. One each. */
    /** One cooldown refund per player per this many seconds. */
    public static final int REFUND_LOCKOUT_SECONDS = 300;

    private final Map<UUID, MirrorCloneSession> clones = new HashMap<>();
    /**
     * When each player last had a Doppelganger cooldown refunded.
     *
     * <p>A refund is an apology for a failure, and an apology that repeats without limit is an
     * exploit: anything that reliably stops the clone spawning would otherwise be a free cast every
     * time. One per {@code refund-lockout-seconds}, and the rest of the failures are logged.
     */
    private final Map<UUID, Long> lastRefund = new HashMap<>();
    /**
     * Why a clone left, keyed by its player name, written by the kick and quit handlers.
     *
     * <p>Those handlers see the reason; the session that has to tell the holder does not. The entry
     * is removed as soon as it is read, so this cannot accumulate.
     */
    private final Map<String, String> departureReason = new HashMap<>();
    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Holders whose mirror is currently cracked. */
    private final Map<UUID, Long> crackedUntil = new HashMap<>();

    private BukkitTask passiveTask;

    /** The Pocket Mirror, which is a command rather than a keypress but is this hex's all the same. */
    private final PocketMirror pocketMirror;

    public SpeculumHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        this.pocketMirror = new PocketMirror(plugin);
        plugin.getServer().getPluginManager().registerEvents(pocketMirror, plugin);
        installReflector();
        startPassiveTask();
    }

    /** @return the Pocket Mirror, for the two commands that drive it. */
    public PocketMirror pocketMirror() {
        return pocketMirror;
    }

    public static SpeculumHexListener getInstance() {
        return instance;
    }

    public static boolean isSpeculumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasSpeculumHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isSpeculumHexed(player.getInventory().getItemInMainHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("speculum");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("speculum")) return false;
        return cfg.flag("speculum", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("speculum", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("speculum", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("speculum", ability, def);
    }

    private boolean bool(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("speculum", ability, key, def);
    }

    private String string(String ability, String key, String def) {
        HexConfig cfg = HexConfig.get();
        String value = cfg == null ? def : cfg.string("speculum", ability, key, def);
        return value == null ? def : value;
    }

    /**
     * What happens when a clone's session ends, whichever way it ended.
     *
     * <p><b>The cooldown is started in exactly one place, {@code castDoppelganger}, and this is the
     * only thing allowed to take it back.</b> It does so under one condition: no body ever
     * appeared. A clone that arrived and was then kicked or killed is a clone the holder got, and it
     * costs the full cooldown however short its life was.
     *
     * <p>That distinction is the fix for a Doppelganger whose cooldown appeared to reset on every
     * cast. The refund used to cover any body that disappeared within forty ticks, and with VexBot
     * installed {@code body()} is a name lookup, so a bot removed just after spawning reads as
     * absent: the refund fired every time and hid the thing that was actually wrong.
     */
    private void finishClone(Player caster, UUID id, MirrorCloneSession ended) {
        clones.remove(id);
        try {
            String reason = takeDepartureReason(ended);
            if (ended.neverAppeared()) {
                if (refundDoppelganger(caster)) {
                    caster.sendMessage(Glyphs.statusLine("Doppelganger", HexColors.SPECULUM,
                            Component.text("your reflection never formed: " + reason
                                    + ". The cooldown was refunded.", NamedTextColor.GRAY)));
                } else {
                    // Refused by the lockout. Said plainly rather than silently keeping the
                    // cooldown, which would look like the same bug from the player's side.
                    caster.sendMessage(Glyphs.statusLine("Doppelganger", HexColors.SPECULUM,
                            Component.text("your reflection never formed: " + reason
                                    + ". The cooldown stands; this has happened before recently.",
                                    NamedTextColor.GRAY)));
                    plugin.getLogger().warning("Speculum 'doppelganger': a second failed spawn for "
                            + caster.getName() + " inside the refund lockout ("
                            + integer("doppelganger", "refund-lockout-seconds", REFUND_LOCKOUT_SECONDS)
                            + "s); the cooldown was kept. Reason: " + reason);
                }
                return;
            }
            if (ended.vanishedEarly()) {
                // It was there and then it was not. The cooldown stands, but the player is told
                // why, so a clone that lasted half a second does not look like a wasted cast with
                // no explanation.
                caster.sendMessage(Glyphs.statusLine("Doppelganger", HexColors.SPECULUM,
                        Component.text("your reflection shattered: " + reason,
                                NamedTextColor.GRAY)));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum clone teardown report failed", e);
        }
    }

    /**
     * @return whether the refund was granted
     *
     * <p>At most one per player per {@code refund-lockout-seconds}.
     */
    private boolean refundDoppelganger(Player caster) {
        if (cooldowns == null) return false;
        long window = Math.max(0, integer("doppelganger", "refund-lockout-seconds",
                REFUND_LOCKOUT_SECONDS)) * 1000L;
        long now = System.currentTimeMillis();
        Long last = lastRefund.get(caster.getUniqueId());
        if (last != null && now - last < window) return false;
        lastRefund.put(caster.getUniqueId(), now);
        cooldowns.clear(caster, "doppelganger");
        return true;
    }

    /** @return the recorded reason this clone left, consumed, or a plain fallback. */
    private String takeDepartureReason(MirrorCloneSession ended) {
        String name = ended.botName();
        String reason = name == null ? null : departureReason.remove(name);
        if (reason != null) return reason;
        if (ended.neverAppeared()) return "the provider never produced it";
        return "something removed it";
    }

    /** Ends this holder's clone, if they have one. The only way a clone is stopped from outside. */
    private void stopClone(UUID owner) {
        MirrorCloneSession session = clones.remove(owner);
        if (session != null) session.stop();
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Mirrorglass", HexColors.SPECULUM,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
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
            plugin.getLogger().warning("Speculum VFX error (ignored): " + e.getMessage());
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
                    "Speculum feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /**
     * <b>F</b> opens the parry, <b>sneak + F</b> sends out the clone.
     *
     * <p>Doppelganger moved here from the double sneak, and Mimic moved the other way, because Mimic
     * is now a single press that reaches for whoever is nearest: a gesture you want to be able to
     * make while running away, and the double sneak is the slower of the two inputs.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("doppelganger", player, () -> castDoppelganger(player));
        } else {
            guarded("reflect", player, () -> castReflect(player));
        }
    }

    /** Double sneak mirrors whatever the nearest foe last cast. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("mimic", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("mimic", player, () -> castMimic(player));
    }

    // ==============================================================================================
    //  Reflect
    // ==============================================================================================

    private void castReflect(Player caster) {
        if (!featureOn("reflect")) return;
        if (isCracked(caster)) {
            caster.sendMessage(deny("the mirror is cracked"));
            return;
        }
        if (cooldowns != null && cooldowns.isActive(caster, "reflect")) {
            AbilityFeedback.denyCooldown(caster, "Mirrorglass", "reflect",
                    cooldowns.remainingSeconds(caster, "reflect"));
            return;
        }

        int window = integer("reflect", "window-ticks", REFLECT_WINDOW_TICKS);
        if (cooldowns != null) {
            cooldowns.start(caster, "reflect", cooldownMs("reflect", REFLECT_COOLDOWN_MS));
        }
        reflectUntil.put(caster.getUniqueId(), Bukkit.getCurrentTick() + window);

        safeVfx(() -> {
            HexShapes.sphere(caster.getLocation().add(0, 1, 0), 1.0, 0, HexPalette.SPECULUM, 1.6f,
                    VfxLevel.CAST);
            AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.9f, 1.4f);
        });
        caster.sendMessage(Glyphs.statusLine("Reflect", HexColors.SPECULUM,
                Component.text("guard up for " + (window / 20.0) + "s", NamedTextColor.GRAY)));

        // A missed parry says so, so the holder learns the window's length.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Integer until = reflectUntil.get(caster.getUniqueId());
            if (until != null && Bukkit.getCurrentTick() >= until) {
                reflectUntil.remove(caster.getUniqueId());
                if (caster.isOnline()) {
                    safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_GLASS_BREAK, 0.4f, 0.7f));
                }
            }
        }, window + 1L);
    }

    private boolean parryOpen(UUID id) {
        Integer until = reflectUntil.get(id);
        if (until == null) return false;
        if (Bukkit.getCurrentTick() >= until) {
            reflectUntil.remove(id);
            return false;
        }
        return true;
    }

    /** Consumes the parry and reports it. The window closes on the first thing it catches. */
    private void consumeParry(Player holder, Location at) {
        reflectUntil.remove(holder.getUniqueId());
        safeVfx(() -> {
            HexShapes.burst(at, HexPalette.SPECULUM, 24, 0.45, 0.1, VfxLevel.MAJOR);
            AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.8f);
            AbilitySounds.note(at, Sound.BLOCK_GLASS_BREAK, 0.7f, 1.5f);
        });
        holder.sendMessage(Glyphs.statusLine("Reflect", HexColors.SPECULUM,
                Component.text("returned", NamedTextColor.GRAY)));
    }

    /**
     * Catches melee and projectiles.
     *
     * <p>Ability damage does not arrive here: it goes through {@link HexDamage}, because
     * {@code Combat.trueDamage} writes health directly and fires no cancellable event. The reflector
     * installed in {@link #installReflector} is that other half.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTakeHit(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getEntity() instanceof Player holder)) return;
            if (!hexOn()) return;

            // Echo Shards first: it is a passive and does not need the parry window.
            if (event.getDamager() instanceof Projectile projectile) {
                echoShard(holder, projectile);
            }

            if (!featureOn("reflect") || !parryOpen(holder.getUniqueId())) return;
            if (!holdsHex(holder)) return;

            double amount = event.getFinalDamage();
            if (event.getDamager() instanceof Projectile projectile) {
                Object shooter = projectile.getShooter();
                if (!(shooter instanceof LivingEntity origin)) return;

                event.setCancelled(true);
                consumeParry(holder, holder.getEyeLocation());
                copyProjectile(holder, projectile, origin);
                projectile.remove();
                return;
            }

            if (!(event.getDamager() instanceof LivingEntity attacker)) return;
            event.setCancelled(true);
            consumeParry(holder, holder.getEyeLocation());

            // Same final damage, as normal damage so armour applies, credited to the holder.
            attacker.setNoDamageTicks(0);
            attacker.damage(amount, holder);
            safeVfx(() -> Impact.at(attacker, holder, Impact.Size.LARGE, HexPalette.SPECULUM));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum 'reflect' failed", e);
        }
    }

    /** Fires a copy of a projectile back at whoever shot it. */
    private void copyProjectile(Player holder, Projectile original, LivingEntity origin) {
        try {
            Vector toward = origin.getEyeLocation().toVector()
                    .subtract(holder.getEyeLocation().toVector());
            if (toward.lengthSquared() < 1.0E-4) return;

            double speed = original.getVelocity().length();
            if (speed <= 0.05) speed = 1.5;

            Projectile copy = holder.launchProjectile(original.getClass(),
                    toward.normalize().multiply(speed));
            if (copy != null) copy.setShooter(holder);
        } catch (Exception ignored) {
            // Not every projectile type can be launched this way; failing to copy one is acceptable
            // and the original has already been cancelled.
        }
    }

    /**
     * Echo Shards: every Nth projectile is copied back automatically.
     *
     * <p>The original still lands. This is a passive nuisance for archers, not a second Reflect.
     */
    private void echoShard(Player holder, Projectile projectile) {
        if (!featureOn("passives")
                || !PassiveShare.or(holdsHex(holder), holder, "speculum")) {
            return;
        }
        int every = integer("passives", "projectile-reflect-every", PROJECTILE_REFLECT_EVERY);
        if (every <= 0) return;

        UUID id = holder.getUniqueId();
        int count = projectileCount.merge(id, 1, Integer::sum);
        if (count % every != 0) return;
        if (!(projectile.getShooter() instanceof LivingEntity origin)) return;

        copyProjectile(holder, projectile, origin);
        safeVfx(() -> AbilitySounds.note(holder, Sound.BLOCK_AMETHYST_BLOCK_HIT, 0.6f, 1.7f));
    }

    /** The {@link HexDamage} half of Reflect: another hex's ability damage. */
    private void installReflector() {
        HexDamage.setReflector((victim, source, amount, kind) -> {
            try {
                if (!(victim instanceof Player holder)) return false;
                if (!hexOn() || !featureOn("reflect")) return false;
                if (!holdsHex(holder) || !parryOpen(holder.getUniqueId())) return false;
                if (source.getUniqueId().equals(holder.getUniqueId())) return false;

                consumeParry(holder, holder.getEyeLocation());
                source.setNoDamageTicks(0);
                source.damage(amount, holder);
                safeVfx(() -> Impact.at(source, holder, Impact.Size.LARGE, HexPalette.SPECULUM));
                return true;   // consumed: the caller applies nothing
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Speculum ability reflect failed", e);
                return false;
            }
        });
    }

    // ==============================================================================================
    //  Mimic
    // ==============================================================================================

    /**
     * Mirrors whatever the nearest hex-wielding foe last cast, at once and at full power.
     *
     * <p><b>Three things went.</b> The capture step (sneak + hit), the thirty second window to spend
     * what was captured, and the 60% scaling. What is left is one press that reaches for the nearest
     * foe and does what they just did, which is both easier to explain and far easier to react to:
     * a Mirrorglass holder within 32 blocks of you is now a reason not to open with your best
     * ability.
     *
     * <p><b>The invoker registry is the list of what is possible</b>, and a blacklist is the list of
     * what an owner has forbidden. An ability with no invoker is skipped while looking for a target
     * rather than failing after one is chosen, so "no one to mirror" means exactly that.
     */
    private void castMimic(Player caster) {
        if (!featureOn("mimic")) return;
        if (isCracked(caster)) {
            caster.sendMessage(deny("the mirror is cracked"));
            return;
        }
        if (cooldowns != null && cooldowns.isActive(caster, "mimic")) {
            AbilityFeedback.denyCooldown(caster, "Mirrorglass", "mimic",
                    cooldowns.remainingSeconds(caster, "mimic"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        double range = num("mimic", "range", MIMIC_RANGE);
        long memory = integer("mimic", "memory-seconds", MIMIC_MEMORY_SECONDS) * 1000L;

        Player source = null;
        String key = null;
        double bestDistanceSq = Double.MAX_VALUE;
        // Same world only, and distanceSquared is safe because of it: Location#distance throws
        // across worlds, which is the trap the Vinculum rework documented at length.
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.getUniqueId().equals(caster.getUniqueId())) continue;
            if (!isEnemy(caster, other)) continue;
            double distanceSq = other.getLocation().distanceSquared(caster.getLocation());
            if (distanceSq > range * range || distanceSq >= bestDistanceSq) continue;
            if (!carriesAnyHex(other)) continue;

            AbilityCastLog.Cast last = AbilityCastLog.lastCast(other.getUniqueId(), memory);
            if (last == null) continue;
            if (blacklist().contains(last.abilityKey())) continue;
            // Skipped here rather than refused later, so "no one to mirror" is the whole truth.
            if (!AbilityCastLog.hasInvoker(last.abilityKey())) continue;

            bestDistanceSq = distanceSq;
            source = other;
            key = last.abilityKey();
        }

        if (source == null || key == null) {
            caster.sendMessage(deny("no one to mirror"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "mimic"));
            return;   // no cooldown started
        }

        double scale = num("mimic", "power-scale", MIMIC_POWER_SCALE);
        int scope = integer("mimic", "mimic-scope-ticks", MIMIC_SCOPE_TICKS);
        final String borrowedKey = key;
        final Player mirrored = source;

        boolean fired = false;
        try {
            final boolean[] ran = {false};
            MimicContext.run(caster, scale, scope,
                    () -> ran[0] = AbilityCastLog.invoke(borrowedKey, caster, scale));
            fired = ran[0];
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum mimicked cast failed", e);
        }

        if (!fired) {
            // The ability itself refused: a requirement the borrower does not meet, or no target.
            // No cooldown, because nothing happened.
            caster.sendMessage(deny("the reflection would not hold"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "mimic"));
            return;
        }

        if (cooldowns != null) {
            cooldowns.start(caster, "mimic", cooldownMs("mimic", MIMIC_COOLDOWN_MS));
        }
        UUID id = caster.getUniqueId();
        borrowed.put(id, borrowedKey);
        borrowedUntil.put(id, System.currentTimeMillis()
                + integer("mimic", "shown-seconds", MIMIC_SHOWN_SECONDS) * 1000L);

        safeVfx(() -> {
            HexShapes.beam(mirrored.getEyeLocation(), caster.getEyeLocation(), HexPalette.SPECULUM,
                    VfxLevel.MAJOR);
            AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.9f, 1.1f);
            AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 0.9f);
        });
        caster.sendMessage(Glyphs.statusLine("Mimic", HexColors.SPECULUM,
                Component.text("mirrored " + prettyKey(borrowedKey) + " from "
                        + mirrored.getName(), NamedTextColor.GRAY)));
    }

    /** @return whether this player has a hex on them at all, held or carried. */
    private static boolean carriesAnyHex(Player player) {
        try {
            me.Beheld.hexedAlpha.core.HexRegistry registry =
                    me.Beheld.hexedAlpha.HexedAlpha.getInstance() == null
                            ? null
                            : me.Beheld.hexedAlpha.HexedAlpha.getInstance().getHexRegistry();
            if (registry == null) return true;   // cannot tell: let the cast record decide
            if (!registry.heldAll(player).isEmpty()) return true;
            for (ItemStack item : player.getInventory().getContents()) {
                if (item != null && registry.hexFor(item) != null) return true;
            }
            return false;
        } catch (Exception ignored) {
            return true;
        }
    }

    /**
     * @return the abilities an owner has forbidden
     *
     * <p>{@code stringList} treats an empty list as unset, which is exactly right here: the shipped
     * default is empty, so "unset" and "forbid nothing" are the same answer.
     */
    private List<String> blacklist() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return MIMIC_BLACKLIST;
        List<String> configured =
                cfg.stringList("speculum", "mimic", "blacklist", MIMIC_BLACKLIST);
        return configured == null ? MIMIC_BLACKLIST : configured;
    }

    private void clearBorrowed(UUID id) {
        borrowed.remove(id);
        borrowedUntil.remove(id);
    }

    private static String prettyKey(String key) {
        String[] parts = key.toLowerCase(Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.toString();
    }

    /** The action-bar readout: what is borrowed, in the original hex's colour, with a countdown. */
    public Component buildMimicIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        UUID id = player.getUniqueId();
        if (isCracked(player)) {
            HexConfig cfg = HexConfig.get();
            String symbol = cfg == null ? "✕"
                    : cfg.string("speculum", "seven_years", "symbol", "✕");
            return Component.text(symbol + " ", NamedTextColor.RED)
                    .append(Glyphs.name("Cracked", NamedTextColor.RED));
        }

        // What was mirrored, in the ORIGINAL hex's accent colour, for a few seconds after the cast.
        // There is nothing being held any more, so there is nothing to count down: this is a
        // readout, not a meter. It goes through the single action-bar writer like every other one.
        String key = borrowed.get(id);
        Long until = borrowedUntil.get(id);
        if (key == null || until == null) return Component.empty();
        if (System.currentTimeMillis() >= until) {
            clearBorrowed(id);
            return Component.empty();
        }

        TextColor accent = me.Beheld.hexedAlpha.core.AbilityCatalog.accent(key);
        if (accent == null) accent = HexColors.SPECULUM;
        return Component.text("Mirrored: " + prettyKey(key), accent);
    }

    // ==============================================================================================
    //  Doppelganger
    // ==============================================================================================

    /**
     * Sends out a mirror-self that fights for thirty seconds, and hides the holder for a moment.
     *
     * <p><b>It replaced a four second decoy.</b> The decoy was a mannequin that stood still and
     * absorbed one mob's attention; this is a clone wearing the holder's skin and gear that hunts
     * their enemies, scores kills credited to them, and cannot be told from a player at a glance.
     *
     * <p>Which body it gets is {@link MirrorCloneSession}'s problem. What is decided here is whether
     * it may exist at all: the cracked mirror, the cooldown, the region, and the server-wide cap.
     */
    private void castDoppelganger(Player caster) {
        if (!featureOn("doppelganger")) return;
        if (isCracked(caster)) {
            caster.sendMessage(deny("the mirror is cracked"));
            return;
        }
        if (cooldowns != null && cooldowns.isActive(caster, "doppelganger")) {
            AbilityFeedback.denyCooldown(caster, "Mirrorglass", "doppelganger",
                    cooldowns.remainingSeconds(caster, "doppelganger"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("no reflection here"));
            return;
        }

        UUID id = caster.getUniqueId();
        // One each. Pressing again replaces rather than stacks, which also means a clone that has
        // got itself stuck somewhere is recoverable.
        MirrorCloneSession existing = clones.remove(id);
        if (existing != null) existing.stop();

        int cap = integer("doppelganger", "max-clones", MAX_CLONES);
        if (MirrorClones.count() >= cap) {
            caster.sendMessage(deny("too many reflections in the world"));
            return;   // no cooldown: they could not have known
        }

        MirrorCloneSession.Settings settings = new MirrorCloneSession.Settings(
                Math.max(20, integer("doppelganger", "duration-seconds", CLONE_SECONDS) * 20),
                string("doppelganger", "bot-provider", "auto"),
                string("doppelganger", "vexbot-difficulty", "HARD"),
                string("doppelganger", "mirror-name-prefix", "Mirror_"),
                integer("doppelganger", "spawn-timeout-ticks", SPAWN_TIMEOUT_TICKS),
                num("doppelganger", "damage-fraction", DAMAGE_FRACTION),
                num("doppelganger", "aggro-range", AGGRO_RANGE),
                bool("doppelganger", "copy-skin", true));

        MirrorCloneSession session =
                new MirrorCloneSession(plugin, caster, settings,
                        ended -> finishClone(caster, id, ended));
        if (!session.start()) {
            caster.sendMessage(deny("the mirror is clouded"));
            return;   // no cooldown started: nothing came out of it
        }
        clones.put(id, session);

        if (cooldowns != null) {
            cooldowns.start(caster, "doppelganger",
                    cooldownMs("doppelganger", DOPPELGANGER_COOLDOWN_MS));
        }

        // The holder fades for a moment, which is what makes the clone a substitution rather than
        // an addition. A forced reveal outranks it and is honoured by Visibility.
        int invis = integer("doppelganger", "invis-seconds", DOPPEL_INVIS_SECONDS);
        if (invis > 0 && !Visibility.isForbidden(id)) {
            caster.addPotionEffect(new org.bukkit.potion.PotionEffect(
                    org.bukkit.potion.PotionEffectType.INVISIBILITY, invis * 20, 0,
                    true, false, false));
        }

        // Hostile mobs already locked onto the holder switch to the clone.
        try {
            for (Entity entity : caster.getWorld().getNearbyEntities(
                    caster.getLocation(), 24, 24, 24)) {
                if (!(entity instanceof Mob mob)) continue;
                if (!caster.equals(mob.getTarget())) continue;
                UUID cloneId = session.cloneId();
                Entity clone = cloneId == null ? null : Bukkit.getEntity(cloneId);
                if (clone instanceof LivingEntity living) mob.setTarget(living);
            }
        } catch (Exception ignored) {
            // Mob attention is a nicety, not the ability.
        }

        caster.sendMessage(Glyphs.statusLine("Doppelganger", HexColors.SPECULUM,
                Component.text("your reflection walks for "
                        + integer("doppelganger", "duration-seconds", CLONE_SECONDS) + "s",
                        NamedTextColor.GRAY)));
    }

    /**
     * Scales what a clone's blows land for.
     *
     * <p>HIGH rather than MONITOR because it changes the number, and after armour because the
     * fraction is of what the hit would actually have done: a clone at 0.6 should hurt six tenths as
     * much as the holder would, not six tenths of a raw figure nobody sees.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCloneDealsDamage(EntityDamageByEntityEvent event) {
        try {
            Entity damager = event.getDamager();
            Entity source = damager instanceof Projectile projectile
                    && projectile.getShooter() instanceof Entity shooter ? shooter : damager;
            if (!MirrorClones.isClone(source)) return;

            // A clone never harms its own side. This is the second of the two guarantees: the
            // session never CHOOSES such a target, and this cancels it if one happens anyway, by
            // splash, by sweep or by a mob pushing someone into the way.
            if (MirrorClones.related(source, event.getEntity())) {
                event.setCancelled(true);
                return;
            }
            UUID ownerId = MirrorClones.ownerOf(source);
            if (ownerId != null && event.getEntity() instanceof Player victim) {
                if (ownerId.equals(victim.getUniqueId())) {
                    event.setCancelled(true);
                    return;
                }
                Player owner = Bukkit.getPlayer(ownerId);
                Trust trust = Trust.get();
                if (owner != null && trust != null && !trust.canHarm(owner, victim)) {
                    event.setCancelled(true);
                    return;
                }
            }

            MirrorCloneSession session = sessionForClone(source);
            double fraction = session == null
                    ? num("doppelganger", "damage-fraction", DAMAGE_FRACTION)
                    : session.damageFraction();
            if (fraction >= 1.0 || fraction < 0) return;
            event.setDamage(event.getDamage() * fraction);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum clone damage scaling failed", e);
        }
    }

    /**
     * Anyone who hits the holder or their clone becomes the clone's business.
     *
     * <p>Separate from the scaling handler because it is about the other direction, and MONITOR
     * because it only observes.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCloneSideHit(EntityDamageByEntityEvent event) {
        try {
            Entity damager = event.getDamager();
            Entity source = damager instanceof Projectile projectile
                    && projectile.getShooter() instanceof Entity shooter ? shooter : damager;
            if (!(source instanceof Player attacker)) return;

            Entity victim = event.getEntity();
            MirrorCloneSession session = null;
            if (victim instanceof Player hurt) session = clones.get(hurt.getUniqueId());
            if (session == null) session = sessionForClone(victim);
            if (session != null && session.isActive()) session.noteProvoker(attacker);
        } catch (Exception ignored) {
        }
    }

    /**
     * A clone's kill is the holder's kill.
     *
     * <p>The death message, the statistic and the plugin's own kill hooks all have to agree, because
     * a player killed by a reflection who sees "slain by Mirror_a7" has been told the wrong thing
     * about who beat them.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeathByClone(PlayerDeathEvent event) {
        try {
            Player victim = event.getEntity();

            // The clone's own death: no drops, no XP, no message, and the body goes next tick.
            MirrorCloneSession own = sessionForClone(victim);
            if (own != null) {
                event.getDrops().clear();
                event.setDroppedExp(0);
                event.deathMessage(null);
                own.stop();
                return;
            }

            Player killer = victim.getKiller();
            if (killer == null || !MirrorClones.isClone(killer)) return;
            UUID ownerId = MirrorClones.ownerOf(killer);
            Player owner = ownerId == null ? null : Bukkit.getPlayer(ownerId);
            if (owner == null) return;

            event.deathMessage(Component.text(victim.getName() + " was slain by "
                    + owner.getName() + "'s reflection", NamedTextColor.GRAY));
            owner.incrementStatistic(org.bukkit.Statistic.PLAYER_KILLS);
            // The hooks other hexes hang on a kill read the killer from the event, which is the
            // clone, so the credit is announced here as well as counted.
            owner.sendMessage(Glyphs.statusLine("Doppelganger", HexColors.SPECULUM,
                    Component.text("your reflection killed " + victim.getName(),
                            NamedTextColor.GRAY)));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum clone kill credit failed", e);
        }
    }

    /**
     * A clone's arrival and departure are not news.
     *
     * <p>A VexBot clone is a real player as far as the server is concerned, so without this every
     * cast would announce a join and a quit to everyone online.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onCloneJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        if (isMirrorName(event.getPlayer().getName())) event.joinMessage(null);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCloneQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        if (isMirrorName(event.getPlayer().getName())) event.quitMessage(null);
    }

    /**
     * Why a clone left, in one line, when a clone leaves.
     *
     * <p><b>This exists because the first version of the Doppelganger lost its clone instantly and
     * said nothing at all.</b> A kick is the only departure that carries a reason, and the reason is
     * the whole diagnosis: {@code DUPLICATE_LOGIN} means something gave the bot an identity that was
     * already taken, {@code PLUGIN} names another plugin's doing, and a message from an anti-cheat
     * is the answer to "why does this only happen on my server".
     *
     * <p>MONITOR, and nothing is changed here: this only watches.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCloneKicked(org.bukkit.event.player.PlayerKickEvent event) {
        try {
            Player player = event.getPlayer();
            if (!MirrorClones.isClone(player) && !isMirrorName(player.getName())) return;
            String why = "kicked by " + event.getCause() + " (" + plain(event.reason()) + ")";
            departureReason.put(player.getName(), why);
            plugin.getLogger().warning("Mirror clone " + player.getName() + " was KICKED "
                    + sinceSpawn(player) + ": " + why);
        } catch (Exception ignored) {
            // A diagnostic may never be the thing that breaks a departure.
        }
    }

    /**
     * The same for a departure that was not a kick.
     *
     * <p>A kick fires this too, with {@code QuitReason.KICKED}, and that case is skipped: the kick
     * handler above has already said it with the cause and the message, and one event should not
     * produce two console lines.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCloneDeparted(PlayerQuitEvent event) {
        try {
            Player player = event.getPlayer();
            if (!MirrorClones.isClone(player) && !isMirrorName(player.getName())) return;
            if (event.getReason() == PlayerQuitEvent.QuitReason.KICKED) return;
            departureReason.put(player.getName(), "it left (" + event.getReason() + ")");
            plugin.getLogger().warning("Mirror clone " + player.getName() + " left "
                    + sinceSpawn(player) + " (" + event.getReason() + ")");
        } catch (Exception ignored) {
        }
    }

    /**
     * VexBot enabling after us: resolve the bridge and sweep then.
     *
     * <p>VexBot is a {@code softdepend} so this should not normally happen, but a plugin manager can
     * enable it at any time and the leftover sweep is worth nothing if it ran before VexBot existed.
     * {@link me.Beheld.hexedAlpha.core.bots.VexBotBridge#available()} deliberately does not cache a
     * "not installed", so there is no stale answer to clear here.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnabled(org.bukkit.event.server.PluginEnableEvent event) {
        try {
            if (!"VexBot".equalsIgnoreCase(event.getPlugin().getName())) return;
            if (!me.Beheld.hexedAlpha.core.bots.VexBotBridge.available()) return;
            plugin.getLogger().info("Speculum: VexBot is now available; "
                    + "Doppelganger will use it.");
            sweepLeftoverClones();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum VexBot enable hook failed", e);
        }
    }

    /** @return "N ticks after spawning", or a plainer phrase when the session is already gone. */
    private String sinceSpawn(Player clone) {
        MirrorCloneSession session = sessionForClone(clone);
        if (session == null) {
            for (MirrorCloneSession candidate : clones.values()) {
                if (clone.getName().equals(candidate.botName())) {
                    session = candidate;
                    break;
                }
            }
        }
        int ticks = session == null ? -1 : session.ticksSinceSpawn();
        return ticks < 0 ? "with no live session" : ticks + " ticks after spawning";
    }

    /**
     * @return a component as plain text, for a log line
     *
     * <p>{@code LinkageError} is caught as well as {@code Exception}: the plain-text serializer is
     * part of the Adventure stack the server ships rather than something this plugin bundles, and a
     * diagnostic must not be able to throw an {@code Error} out of a MONITOR handler on a server
     * where it is missing. The message is the nice-to-have; the cause is the diagnosis.
     */
    private String plain(Component text) {
        if (text == null) return "(no message)";
        try {
            return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(text);
        } catch (Exception | LinkageError e) {
            return "(message not readable: " + e.getClass().getSimpleName() + ")";
        }
    }

    /**
     * @return whether a name looks like one of ours
     *
     * <p>By name rather than by the register, because the join fires before the bot has been adopted
     * and the quit fires after it has been forgotten. The prefix is the only thing true at both
     * ends.
     */
    private boolean isMirrorName(String name) {
        if (name == null) return false;
        String prefix = string("doppelganger", "mirror-name-prefix", "Mirror_");
        return !prefix.isBlank() && name.startsWith(prefix);
    }

    /** @return the session whose clone this entity is, or {@code null}. */
    private MirrorCloneSession sessionForClone(Entity entity) {
        UUID ownerId = MirrorClones.ownerOf(entity);
        if (ownerId == null) return null;
        MirrorCloneSession session = clones.get(ownerId);
        return session != null && entity.getUniqueId().equals(session.cloneId()) ? session : null;
    }

    /**
     * Clears mirror bots left over from a previous run.
     *
     * <p>VexBot can persist its bots across a restart, so a crash during the ability would otherwise
     * leave a reflection standing in the world with nothing to end it.
     */
    public void sweepLeftoverClones() {
        try {
            if (!me.Beheld.hexedAlpha.core.bots.VexBotBridge.available()) return;
            String prefix = string("doppelganger", "mirror-name-prefix", "Mirror_");
            int cleared = 0;
            for (String name : me.Beheld.hexedAlpha.core.bots.VexBotBridge.listBots()) {
                if (name == null || prefix.isBlank() || !name.startsWith(prefix)) continue;
                if (me.Beheld.hexedAlpha.core.bots.VexBotBridge.despawn(name)) cleared++;
            }
            if (cleared > 0) {
                plugin.getLogger().info("Speculum: despawned " + cleared
                        + " mirror clone(s) left over from a previous run.");
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum leftover clone sweep failed", e);
        }
    }

    // ==============================================================================================
    //  Seven Years (curse)
    // ==============================================================================================

    /**
     * One big hit cracks the mirror.
     *
     * <p>Locks every Speculum ability and drops anything in flight, which is the drawback that makes
     * the rest of the hex fair: it is strong against a stream of small hits and brittle against one
     * large one.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBigHit(EntityDamageEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (!hexOn() || !featureOn("seven_years")) return;
            if (!holdsHex(player)) return;

            double threshold = num("seven_years", "crack-threshold", CRACK_THRESHOLD);
            if (event.getFinalDamage() < threshold) return;

            int lock = integer("seven_years", "crack-lock-seconds", CRACK_LOCK_SECONDS);
            UUID id = player.getUniqueId();
            crackedUntil.put(id, System.currentTimeMillis() + lock * 1000L);

            // Everything in flight is lost.
            reflectUntil.remove(id);
            clearBorrowed(id);

            if (cooldowns != null) {
                for (String key : new String[]{"reflect", "mimic", "doppelganger"}) {
                    int remaining = cooldowns.remainingSeconds(player, key);
                    if (remaining < lock) {
                        cooldowns.clear(player, key);
                        cooldowns.start(player, key, lock * 1000L);
                    }
                }
            }

            safeVfx(() -> {
                HexShapes.burst(player.getLocation().add(0, 1, 0), HexPalette.SPECULUM, 26, 0.5,
                        0.12, VfxLevel.MAJOR);
                AbilitySounds.note(player, Sound.BLOCK_GLASS_BREAK, 1.0f, 0.6f);
            });
            player.sendMessage(deny("the mirror cracks"));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum 'seven_years' failed", e);
        }
    }

    private boolean isCracked(Player player) {
        Long until = crackedUntil.get(player.getUniqueId());
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            crackedUntil.remove(player.getUniqueId());
            return false;
        }
        return true;
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    UUID id = player.getUniqueId();
                    // Let a lapsed borrow go, and tell the holder, so it is not a silent loss.
                    Long until = borrowedUntil.get(id);
                    if (until != null && System.currentTimeMillis() >= until) {
                        clearBorrowed(id);
                        player.sendMessage(deny("the reflection faded"));
                    }
                    isCracked(player);   // prunes
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Speculum passive pass failed for " + player.getName(), e);
                }
            }
        }, 20L, 20L);
            // The one thing a cast cannot see for itself: there is no event for "an item stopped
            // being in a container", so the mirror leaving the inventory is checked here.
            try {
                pocketMirror.sweep();
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Pocket Mirror sweep failed", e);
            }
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
        stopClone(id);
        reflectUntil.remove(id);
    }

    /** Everything keyed to one player. */
    public void clearPlayer(UUID id) {
        reflectUntil.remove(id);
        clearBorrowed(id);
        projectileCount.remove(id);
        lastSneak.remove(id);
        crackedUntil.remove(id);
        stopClone(id);
        MimicContext.clear(id);
        AbilityCastLog.clear(id);
    }

    /** Called from {@code SpeculumHex.onDisable()}. */
    public void shutdown() {
        try {
            pocketMirror.shutdown();
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }
            // The reflector is a single global slot: leaving ours installed would keep intercepting
            // every ability's damage after the plugin is gone.
            HexDamage.setReflector(null);

            for (MirrorCloneSession session : new ArrayList<>(clones.values())) {
                session.stop();
            }
            clones.clear();
            MirrorClones.forgetAll();
            reflectUntil.clear();
            borrowed.clear();
            borrowedUntil.clear();
            projectileCount.clear();
            lastSneak.clear();
            crackedUntil.clear();
            MimicContext.clearAll();
            AbilityCastLog.clearAll();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Speculum shutdown failed", e);
        }
    }
}
