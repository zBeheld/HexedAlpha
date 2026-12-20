package me.Beheld.hexedAlpha.SanguisHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Sanguis Hex ("Bloodletter"): a blade that banks the blood of other players and spends it.
 *
 * <p>One resource and two abilities. <b>Blood</b> is earned by landing melee hits — at full rate on
 * players, half off mobs — or by taking one from another Sanguis wielder, and never decays. <b>Blood Surge</b> spends the
 * whole bank on an armour-piercing burst; <b>Heal Channel</b> converts it to health while rooting the
 * caster in place.
 *
 * <p>The bank is public information past a threshold: the wielder is visibly marked, and at a full
 * bank they glow through walls. Carrying a large bank is meant to make you a target.
 */
public class SanguisHexListener implements Listener {

    /** Marks a weapon that has absorbed the Sanguis Hex. */
    public static final NamespacedKey hasSanguisHexKey =
            new NamespacedKey("hexed", "hassanguishex");

    /**
     * The retired Thin Blood max-health key.
     *
     * <p>The modifier is gone — max health is vanilla again — but the key stays so the enable sweep
     * can still strip it. Anyone who logged out while it was applied would otherwise keep nine hearts
     * permanently, with nothing left in the plugin able to remove it.
     */
    private static final NamespacedKey LEGACY_THIN_BLOOD_KEY = new NamespacedKey("hexed", "thin_blood");

    /** The scoreboard team that tints the full-bank glow. */
    private static final String MARK_TEAM = "sanguis_mark";

    private static SanguisHexListener instance;

    private static final int PASSIVE_INTERVAL_TICKS = 10;   // twice a second: the mark needs to breathe

    // --- Blood ----------------------------------------------------------------------------------------
    private static final double BLOOD_MAX = 100.0;
    private static final double BLOOD_PER_HIT = 10.0;       // 10 player hits from empty
    /** Half rate off mobs, so PvE fills the bank but PvP fills it twice as fast. */
    private static final double BLOOD_PER_HIT_MOB = 5.0;    // 20 mob hits from empty; half the player rate
    private static final int MARK_THRESHOLD = 40;

    // --- passives -------------------------------------------------------------------------------------
    private static final double LIFESTEAL_RATIO = 0.1667;
    private static final double CLOTTING_FLOOR = 1.0;
    private static final List<String> DEFAULT_CLOTTING_CAUSES = List.of("WITHER", "POISON", "MAGIC");

    /** SATIATED only now: golden apples are meant to work. CUSTOM must never appear here. */
    private static final List<String> DEFAULT_BLOCKED_REGEN = List.of("SATIATED");

    // --- Blood Surge ----------------------------------------------------------------------------------
    public static final long BLOOD_SURGE_COOLDOWN_MS = 16_000;
    private static final double SURGE_MIN_BLOOD = 10.0;
    private static final double SURGE_DAMAGE_MIN = 2.4;   // 1.2 hearts raw at min-blood
    private static final double SURGE_DAMAGE_MAX = 10.0;  // 5 hearts raw at a full bank
    private static final double SURGE_REACH_MIN = 3.2;
    private static final double SURGE_REACH_MAX = 5.0;
    private static final double SURGE_ARMOUR_PIERCE = 0.7;

    // --- Heal Channel ---------------------------------------------------------------------------------
    public static final long HEAL_CHANNEL_COOLDOWN_MS = 20_000;
    private static final double CHANNEL_BLOOD_PER_SECOND = 20.0;
    private static final double CHANNEL_HEARTS_PER_10_BLOOD = 1.2;
    private static final int CHANNEL_TICK_INTERVAL = 5;
    private static final double CHANNEL_MIN_BLOOD = 1.0;

    private static final Particle.DustOptions BLOOD_DUST =
            new Particle.DustOptions(Color.fromRGB(0x8B, 0x00, 0x00), 1.2f);

    private final JavaPlugin plugin;

    /**
     * The bank, per player.
     *
     * <p>Deliberately <b>not</b> cleared on quit: it survives a relog for as long as the server is
     * up. It is not written to disk, so a restart empties it — persisting it would need a storage
     * layer this hex does not otherwise have.
     */
    private final Map<UUID, Double> blood = new HashMap<>();

    /** Live channels: caster -> the state below. */
    private final Map<UUID, Channel> channels = new HashMap<>();
    /** Players currently glowing from a full bank, and the team they were in beforehand. */
    private final Set<UUID> glowing = new HashSet<>();
    private final Map<UUID, String> previousTeam = new HashMap<>();

    private List<String> blockedRegenRaw;
    private Set<EntityRegainHealthEvent.RegainReason> blockedRegenCache = Set.of();
    private List<String> clottingRaw;
    private Set<EntityDamageEvent.DamageCause> clottingCache = Set.of();

    /** One live Heal Channel. */
    private static final class Channel {
        int taskId = -1;
        /**
         * Set by the damage handler, consumed by the next channel tick.
         *
         * <p>A hit never breaks the channel — it costs one tick of healing while the Blood still
         * drains. That is the price of standing still, not a way to stop it.
         */
        boolean skipNextTick;
    }

    public SanguisHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        sweepLeakedState();
        startPassiveTask();
    }

    public static SanguisHexListener getInstance() {
        return instance;
    }

    public static boolean isSanguisHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasSanguisHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isSanguisHexed(player.getInventory().getItemInMainHand());
    }

    /** @return whether the blade is anywhere in this player's inventory. The curse follows the weapon. */
    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isSanguisHexed(item)) return true;
        }
        return isSanguisHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg != null && cfg.isEnabled("sanguis");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null || !cfg.isEnabled("sanguis")) return false;
        return cfg.flag("sanguis", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("sanguis", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("sanguis", ability, key, def);
    }

    private void guarded(String feature, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!me.Beheld.hexedAlpha.core.AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Sanguis feature '" + feature + "' failed for " + player.getName(), e);
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Sanguis VFX error (ignored): " + e.getMessage());
        }
    }

    // ==============================================================================================
    //  Blood
    // ==============================================================================================

    private double bloodOf(UUID id) {
        return blood.getOrDefault(id, 0.0);
    }

    private void addBlood(Player player, double amount) {
        setBlood(player, bloodOf(player.getUniqueId()) + amount);
    }

    private void setBlood(Player player, double amount) {
        double max = num("passives", "blood-max", BLOOD_MAX);
        double clamped = Math.max(0.0, Math.min(max, amount));
        if (clamped <= 0) {
            blood.remove(player.getUniqueId());
        } else {
            blood.put(player.getUniqueId(), clamped);
        }
        refreshBar(player);
    }

    private void refreshBar(Player player) {
        var display = HexedAlpha.getInstance().getCooldownDisplay();
        if (display != null) display.refresh(player);
    }

    /**
     * Melee: Blood from anything living, at half rate off mobs.
     *
     * <p>The <b>incoming</b> half of the bank is still PvP-only — see {@link #onMeleeTaken}, which
     * requires a Sanguis wielder as the attacker and so can never fire off a mob.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMeleeDealt(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        // Widened for the lifesteal, which is the passive. Blood GAIN below is not a passive and
        // keeps the strict check: a borrower who banked Blood would be filling a meter they cannot
        // read and cannot spend, and the brief is explicit that a partner's meter is never shared.
        boolean reallyHolds = holdsHex(player);
        if (!PassiveShare.or(reallyHolds, player, "sanguis")) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;
        if (victim.getUniqueId().equals(player.getUniqueId())) return;
        if (!hexOn()) return;

        guarded("melee", player, () -> {
            if (!featureOn("passives")) return;
            // Lifesteal on ALL living entities, passive mobs included.
            heal(player, event.getFinalDamage() * num("passives", "lifesteal-ratio", LIFESTEAL_RATIO));

            if (!reallyHolds) return;

            // Mobs bank at half rate. The bar fills in PvE, just half as fast, so the hex is no
            // longer inert against the world while PvP stays the quicker route to a full bank.
            addBlood(player, victim instanceof Player
                    ? num("passives", "blood-per-hit", BLOOD_PER_HIT)
                    : num("passives", "blood-per-hit-mob", BLOOD_PER_HIT_MOB));
        });
    }

    /** Taking a hit from another Sanguis wielder banks Blood too. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMeleeTaken(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!holdsHex(attacker)) return;   // only a Sanguis weapon feeds the victim's bank
        if (!hexOn() || !featureOn("passives")) return;
        if (!carriesHex(victim)) return;

        guarded("blood-taken", victim, () ->
                addBlood(victim, num("passives", "blood-per-hit", BLOOD_PER_HIT)));
    }

    // ==============================================================================================
    //  Healing, and the curse
    // ==============================================================================================

    private void heal(Player player, double amount) {
        if (amount <= 0 || player.isDead() || !player.isOnline()) return;
        EntityRegainHealthEvent event = new EntityRegainHealthEvent(
                player, amount, EntityRegainHealthEvent.RegainReason.CUSTOM);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;

        AttributeInstance maxAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double max = maxAttr == null ? 20.0 : maxAttr.getValue();
        player.setHealth(Math.min(player.getHealth() + event.getAmount(), max));
    }

    /**
     * The curse: natural regeneration is denied while the blade is carried.
     *
     * <p><b>CUSTOM is never blocked.</b> Sanguine Edge and Heal Channel both heal
     * through {@code RegainReason.CUSTOM}; blocking it would leave the hex unable to heal at all. It
     * is filtered out of the configured set defensively, so a config edit cannot cause it either.
     *
     * <p>{@code MAGIC_REGEN} is deliberately absent from the default list: golden apples work.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!hexOn() || !featureOn("curse")) return;
        if (!carriesHex(player)) return;
        if (!blockedRegenReasons().contains(event.getRegainReason())) return;

        // Cancelled SILENTLY. Natural regeneration fires roughly every two seconds at full hunger,
        // so any per-event feedback here — message, sound or action bar — becomes a constant stream
        // for a player simply standing still. The curse is stated on the item lore; that is where it
        // belongs.
        event.setCancelled(true);
    }

    private Set<EntityRegainHealthEvent.RegainReason> blockedRegenReasons() {
        HexConfig cfg = HexConfig.get();
        List<String> raw = cfg == null ? DEFAULT_BLOCKED_REGEN
                : cfg.stringList("sanguis", "curse", "blocked-regen-reasons", DEFAULT_BLOCKED_REGEN);
        if (raw.equals(blockedRegenRaw)) return blockedRegenCache;

        Set<EntityRegainHealthEvent.RegainReason> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            String key = name.trim().toUpperCase(Locale.ROOT);
            if (key.equals("CUSTOM")) {
                plugin.getLogger().warning("Sanguis curse: refusing to block CUSTOM regen — the hex "
                        + "heals through it, and blocking it would leave it unable to heal at all.");
                continue;
            }
            try {
                parsed.add(EntityRegainHealthEvent.RegainReason.valueOf(key));
            } catch (IllegalArgumentException unknown) {
                plugin.getLogger().warning("Sanguis curse: unknown regain reason '" + name + "' — skipped.");
            }
        }
        blockedRegenRaw = List.copyOf(raw);
        blockedRegenCache = Set.copyOf(parsed);
        return blockedRegenCache;
    }

    // ==============================================================================================
    //  Clotting
    // ==============================================================================================

    /**
     * Wither, poison and magic cannot take the wielder's last half heart.
     *
     * <p><b>TODO (unresolved):</b> the brief also names <i>Bleed</i> and <i>Rot</i>. The bleed-stack
     * system was deleted by this same revamp, so nothing in Sanguis is called Bleed any more, and no
     * Rot mechanic exists anywhere in this plugin. Neither is implemented; add their damage causes to
     * {@code clotting-causes} once it is clear what they refer to.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClotting(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!hexOn() || !featureOn("passives")) return;
        if (!PassiveShare.or(carriesHex(player), player, "sanguis")) return;
        if (!clottingCauses().contains(event.getCause())) return;

        try {
            double floor = num("passives", "clotting-floor", CLOTTING_FLOOR);
            double health = player.getHealth();
            if (health <= floor) {
                event.setCancelled(true);   // already at the floor: this cannot touch them at all
                return;
            }
            double survivable = health - floor;
            if (event.getFinalDamage() >= survivable) {
                // Reduced, not cancelled, so they still take everything down TO the floor.
                event.setDamage(Math.max(0.0, survivable));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Sanguis 'clotting' failed for " + player.getName(), e);
        }
    }

    private Set<EntityDamageEvent.DamageCause> clottingCauses() {
        HexConfig cfg = HexConfig.get();
        List<String> raw = cfg == null ? DEFAULT_CLOTTING_CAUSES
                : cfg.stringList("sanguis", "passives", "clotting-causes", DEFAULT_CLOTTING_CAUSES);
        if (raw.equals(clottingRaw)) return clottingCache;

        Set<EntityDamageEvent.DamageCause> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            try {
                parsed.add(EntityDamageEvent.DamageCause.valueOf(name.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException unknown) {
                plugin.getLogger().warning("Sanguis clotting: unknown damage cause '" + name + "' — skipped.");
            }
        }
        clottingRaw = List.copyOf(raw);
        clottingCache = Set.copyOf(parsed);
        return clottingCache;
    }

    // ==============================================================================================
    //  Iron Stomach
    // ==============================================================================================

    /** Foods whose penalties the blade shrugs off, and which fill the wielder completely. */
    private static final List<String> IRON_STOMACH_FOODS = List.of(
            "ROTTEN_FLESH", "SPIDER_EYE", "CHICKEN", "POISONOUS_POTATO", "PUFFERFISH");
    /** The effects those meals are allowed to inflict — none of them. */
    private static final List<String> IRON_STOMACH_EFFECTS = List.of("HUNGER", "POISON", "NAUSEA");

    private List<String> stomachFoodRaw;
    private Set<Material> stomachFoodCache = Set.of();
    private List<String> stomachEffectRaw;
    private Set<PotionEffectType> stomachEffectCache = Set.of();

    /**
     * Parses {@code iron-stomach.foods} once per distinct config value.
     *
     * <p>Cached against the raw list rather than rebuilt from a reload hook, matching
     * {@link #clottingCauses()}. The effect is the same — one parse per config load — but it cannot
     * desynchronise: there is no hook for a future {@code /hexreload} path to forget to call, and the
     * cache is correct even on a server that never reloads.
     */
    private Set<Material> stomachFoods() {
        List<String> raw = HexConfig.get() == null ? IRON_STOMACH_FOODS
                : HexConfig.get().stringList("sanguis", "iron-stomach", "foods", IRON_STOMACH_FOODS);
        if (raw.equals(stomachFoodRaw)) return stomachFoodCache;

        Set<Material> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            Material material = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
            if (material == null) {
                plugin.getLogger().warning(
                        "Sanguis iron stomach: unknown material '" + name + "' — skipped.");
                continue;
            }
            parsed.add(material);
        }
        stomachFoodRaw = List.copyOf(raw);
        stomachFoodCache = Set.copyOf(parsed);
        return stomachFoodCache;
    }

    /** Parses {@code iron-stomach.suppressed-effects}; see {@link #stomachFoods()} for the caching. */
    private Set<PotionEffectType> stomachEffects() {
        List<String> raw = HexConfig.get() == null ? IRON_STOMACH_EFFECTS
                : HexConfig.get().stringList("sanguis", "iron-stomach", "suppressed-effects", IRON_STOMACH_EFFECTS);
        if (raw.equals(stomachEffectRaw)) return stomachEffectCache;

        Set<PotionEffectType> parsed = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.isBlank()) continue;
            // Registry lookup, not the removed PotionEffectType.getByName(String). Keys are
            // lowercase in the registry, so the config's screaming case is folded down first.
            PotionEffectType type = Registry.EFFECT.get(
                    NamespacedKey.minecraft(name.trim().toLowerCase(Locale.ROOT)));
            if (type == null) {
                plugin.getLogger().warning(
                        "Sanguis iron stomach: unknown effect '" + name + "' — skipped.");
                continue;
            }
            parsed.add(type);
        }
        stomachEffectRaw = List.copyOf(raw);
        stomachEffectCache = Set.copyOf(parsed);
        return stomachEffectCache;
    }

    /**
     * Suppresses the penalties of rot and raw flesh.
     *
     * <p>Filtered on {@link EntityPotionEffectEvent.Cause#FOOD}, which is what keeps this from being a
     * blanket poison immunity: a poison splash taken in a fight carries {@code POTION_SPLASH}, not
     * {@code FOOD}, and passes through untouched. Without that filter the passive would quietly cancel
     * an enemy's brewing entirely, which is a far larger effect than the one being asked for.
     *
     * <p>{@code carries}, not {@code holds} — you cannot be holding the blade while you eat.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIronStomachEffect(EntityPotionEffectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!featureOn("iron-stomach")) return;
        if (!carriesHex(player)) return;
        if (event.getCause() != EntityPotionEffectEvent.Cause.FOOD) return;

        guarded("iron-stomach", player, () -> {
            PotionEffect incoming = event.getNewEffect();
            if (incoming == null) return;   // this is a removal, not an application
            if (!stomachEffects().contains(incoming.getType())) return;

            event.setCancelled(true);
            safeVfx(() -> AbilitySounds.note(player, Sound.ENTITY_PLAYER_BURP, 0.6f, 0.7f));
        });
    }

    /**
     * Fills the wielder completely off food that would normally barely register.
     *
     * <p>Vanilla applies the food and saturation values <b>after</b> {@link PlayerItemConsumeEvent}
     * returns, so neither can be set from inside the handler — anything written here is overwritten a
     * moment later. The fix is the same next-tick correction Ice's Preserved curse uses: let vanilla
     * finish, then set saturation on the following tick. {@code setSaturation} is clamped by vanilla to
     * the current food level, so passing the food level is the documented way to say "full" and needs
     * no manual clamping of its own.
     *
     * <p>Scoped to the configured foods, not every meal: a steak should still behave like a steak.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIronStomachEat(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (!featureOn("iron-stomach")) return;
        if (!carriesHex(player)) return;
        if (!stomachFoods().contains(event.getItem().getType())) return;

        guarded("iron-stomach", player, () -> Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                // Re-checked on the next tick: a player can log out, die, or drop the blade in the
                // gap, and none of those should still be rewarded.
                if (!player.isOnline() || player.isDead()) return;
                if (!featureOn("iron-stomach") || !carriesHex(player)) return;
                player.setSaturation(player.getFoodLevel());
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                        "Sanguis feature 'iron-stomach' failed for " + player.getName(), e);
            }
        }));
    }

    // ==============================================================================================
    //  The Mark
    // ==============================================================================================

    /**
     * The bank is public information past the threshold.
     *
     * <p>Particles from the threshold up, scaling with the bank, and a dark red through-wall glow at
     * a full one. Carrying a large bank is supposed to make the wielder a target.
     */
    private void tickMark(Player player) {
        UUID id = player.getUniqueId();
        double max = num("passives", "blood-max", BLOOD_MAX);
        double value = bloodOf(id);
        int threshold = integer("passives", "mark-threshold", MARK_THRESHOLD);

        if (!featureOn("passives") || value < threshold) {
            clearGlow(player);
            return;
        }

        // The glow is the binary "marked" signal and begins at the THRESHOLD, not the cap. Gated on
        // a full bank it was all but unreachable — 25 connected PvP hits, which a single Surge then
        // spends — so the feature looked absent. The particles below still carry the magnitude.
        applyGlow(player);

        // Count and size climb linearly from the threshold to the cap.
        double span = Math.max(1.0, max - threshold);
        double t = Math.max(0.0, Math.min(1.0, (value - threshold) / span));
        int count = 2 + (int) Math.round(t * 10);
        float size = (float) (0.8 + t * 0.9);

        Location at = player.getLocation().add(0, 1.0, 0);
        safeVfx(() -> at.getWorld().spawnParticle(Particle.DUST, at, count, 0.45, 0.7, 0.45, 0.0,
                new Particle.DustOptions(Color.fromRGB(0x8B, 0x00, 0x00), size)));
    }

    /**
     * Glows the player dark red through walls.
     *
     * <p>The previous team is captured and restored rather than cleared to null: another plugin may
     * own this player's team, and stamping over it would break whatever that plugin does with it.
     */
    private void applyGlow(Player player) {
        UUID id = player.getUniqueId();
        if (!glowing.add(id)) return;   // already marked

        player.setGlowing(true);
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team mark = board.getTeam(MARK_TEAM);
            if (mark == null) {
                mark = board.registerNewTeam(MARK_TEAM);
                mark.color(NamedTextColor.DARK_RED);
            }
            Team current = board.getEntryTeam(player.getName());
            if (current != null && !current.getName().equals(MARK_TEAM)) {
                previousTeam.put(id, current.getName());
            }
            mark.addEntry(player.getName());
        } catch (Exception e) {
            plugin.getLogger().warning("Sanguis mark team error (ignored): " + e.getMessage());
        }
    }

    /** Undoes the glow and puts the player back in whatever team they were in. Idempotent. */
    private void clearGlow(Player player) {
        UUID id = player.getUniqueId();
        if (!glowing.remove(id)) return;

        player.setGlowing(false);
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team mark = board.getTeam(MARK_TEAM);
            if (mark != null) mark.removeEntry(player.getName());

            String prior = previousTeam.remove(id);
            if (prior != null) {
                Team back = board.getTeam(prior);
                if (back != null) back.addEntry(player.getName());
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Sanguis mark team error (ignored): " + e.getMessage());
        }
    }

    /** Clears every glow. Called from {@code SanguisHex.onDisable()}. */
    public void clearAllMarks() {
        for (UUID id : new ArrayList<>(glowing)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                clearGlow(player);
            } else {
                glowing.remove(id);
                previousTeam.remove(id);
            }
        }
    }

    // ==============================================================================================
    //  The shared passive task
    // ==============================================================================================

    private void startPassiveTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!hexOn()) return;
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    if (carriesHex(player)) {
                        tickMark(player);
                    } else {
                        clearGlow(player);
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Sanguis passive pass failed for " + player.getName(), e);
                }
            }
        }, PASSIVE_INTERVAL_TICKS, PASSIVE_INTERVAL_TICKS);
    }

    /**
     * Crash recovery at enable.
     *
     * <p>Strips the retired Thin Blood max-health modifier, and clears any glow left on a player by a
     * hard kill. Both survive a restart with nothing else able to undo them.
     */
    private void sweepLeakedState() {
        int stripped = 0;
        try {
            for (Player player : Bukkit.getOnlinePlayers()) {
                AttributeInstance inst = player.getAttribute(Attribute.MAX_HEALTH);
                if (inst == null) continue;
                for (AttributeModifier modifier : new ArrayList<>(inst.getModifiers())) {
                    if (LEGACY_THIN_BLOOD_KEY.equals(modifier.getKey())) {
                        inst.removeModifier(modifier);
                        stripped++;
                    }
                }
            }
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team mark = board.getTeam(MARK_TEAM);
            if (mark != null) {
                for (String entry : new ArrayList<>(mark.getEntries())) {
                    mark.removeEntry(entry);
                    Player left = Bukkit.getPlayerExact(entry);
                    if (left != null) left.setGlowing(false);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Sanguis enable sweep failed: " + e.getMessage());
        }
        if (stripped > 0) {
            plugin.getLogger().info("Sanguis enable sweep: stripped " + stripped
                    + " leaked max-health modifier(s) from the retired Thin Blood curse.");
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /**
     * The offhand key drives everything.
     *
     * <p><b>F</b> surges, <b>sneak + F</b> channels. Mid-channel the same two keys mean stop
     * (sneak + F) and cash out into a Surge (F) — the bait-a-heal-then-burst read.
     */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;
        event.setCancelled(true);
        if (!hexOn()) return;

        if (channels.containsKey(player.getUniqueId())) {
            if (player.isSneaking()) {
                guarded("heal_channel", player, () -> stopChannel(player, "the flow closes"));
            } else {
                guarded("blood_surge", player, () -> surgeFromChannel(player));
            }
            return;
        }

        if (player.isSneaking()) {
            guarded("heal_channel", player, () -> startChannel(player));
        } else {
            guarded("blood_surge", player, () -> bloodSurge(player));
        }
    }

    // ==============================================================================================
    //  Blood Surge
    // ==============================================================================================

    private void bloodSurge(Player caster) {
        if (!featureOn("blood_surge")) {
            caster.sendMessage(Component.text("Blood Surge is disabled.", NamedTextColor.RED));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(caster, "blood_surge")) {
            AbilityFeedback.denyCooldown(caster, "Blood Surge", "blood_surge",
                    cooldowns.remainingSeconds(caster, "blood_surge"));
            return;
        }

        double bank = bloodOf(caster.getUniqueId());
        double minBlood = num("blood_surge", "min-blood", SURGE_MIN_BLOOD);
        if (bank < minBlood) {
            // No cooldown spent on a refused cast: a wasted 16s on an empty bank reads as a bug.
            caster.sendMessage(Component.text(
                    String.format("Not enough blood (%.0f / %.0f).", bank, minBlood), NamedTextColor.RED));
            return;
        }

        fireSurge(caster, bank, cooldowns);
    }

    /** Cashes a live channel out into a Surge, which is the bait-then-burst read. */
    private void surgeFromChannel(Player caster) {
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        double bank = bloodOf(caster.getUniqueId());
        double minBlood = num("blood_surge", "min-blood", SURGE_MIN_BLOOD);

        // Surge's own gates still apply. If either refuses, the channel simply stops rather than the
        // keypress doing nothing at all.
        if (!featureOn("blood_surge") || cooldowns.isActive(caster, "blood_surge") || bank < minBlood) {
            boolean onCooldown = cooldowns.isActive(caster, "blood_surge");
            stopChannel(caster, "the flow closes");
            if (onCooldown) {
                AbilityFeedback.denyCooldown(caster, "Blood Surge", "blood_surge",
                        cooldowns.remainingSeconds(caster, "blood_surge"));
            }
            return;
        }

        stopChannel(caster, null);
        fireSurge(caster, bank, cooldowns);
    }

    /**
     * The burst itself.
     *
     * <p>Reach and damage both scale linearly with the bank, and the ring is drawn at the
     * <b>actual</b> scaled reach so the visual tells the truth about what it hit.
     */
    private void fireSurge(Player caster, double bank, CooldownManager cooldowns) {
        double max = num("passives", "blood-max", BLOOD_MAX);
        double minBlood = num("blood_surge", "min-blood", SURGE_MIN_BLOOD);
        double span = Math.max(1.0, max - minBlood);
        double t = Math.max(0.0, Math.min(1.0, (bank - minBlood) / span));

        double reach = lerp(num("blood_surge", "reach-min", SURGE_REACH_MIN),
                num("blood_surge", "reach-max", SURGE_REACH_MAX), t);
        double damage = lerp(num("blood_surge", "damage-min", SURGE_DAMAGE_MIN),
                num("blood_surge", "damage-max", SURGE_DAMAGE_MAX), t);
        double pierce = Math.max(0.0, Math.min(1.0,
                num("blood_surge", "armour-pierce", SURGE_ARMOUR_PIERCE)));

        setBlood(caster, 0.0);   // the whole bank, whatever it was
        cooldowns.start(caster, "blood_surge", HexConfig.get() == null ? BLOOD_SURGE_COOLDOWN_MS
                : HexConfig.get().cooldownMs("sanguis", "blood_surge", BLOOD_SURGE_COOLDOWN_MS));

        int hit = 0;
        for (Entity entity : caster.getWorld().getNearbyEntities(caster.getLocation(), reach, reach, reach)) {
            LivingEntity victim = validTarget(caster, entity);
            if (victim == null) continue;
            if (victim.getLocation().distance(caster.getLocation()) > reach) continue;

            // Split, not DamageModifier: the pierced share goes through Combat.trueDamage, which
            // clears i-frames itself and leaves noDamageTicks at 0 — so the ordinary half that
            // follows is not swallowed by invulnerability frames. The ordering matters; do not swap.
            Combat.trueDamage(victim, damage * pierce, caster);
            if (pierce < 1.0) {
                victim.setNoDamageTicks(0);
                victim.damage(damage * (1.0 - pierce), caster);
            }
            hit++;
            drawVictimHit(victim, t);
        }

        caster.sendMessage(Glyphs.statusLine("Blood Surge", HexColors.SANGUIS,
                Component.text(String.format("%.0f blood, %d struck", bank, hit), NamedTextColor.GRAY)));

        drawSurge(caster, reach, t);
    }

    /**
     * The burst's visuals, layered and staggered across three ticks.
     *
     * <p>Every layer scales with {@code t}, the same 0..1 factor that drives damage and reach, so a
     * full-bank Surge is visibly and audibly bigger than a minimum one. Drawn <b>information first</b>:
     * the ground ring marks the true hitbox edge and the per-victim puffs mark who was caught, so when
     * {@link VfxBudget} starts refusing it is the spray and debris that vanish, not the readable parts.
     */
    private void drawSurge(Player caster, double reach, double t) {
        Location cast = caster.getLocation();
        safeVfx(() -> {
            // 1. The edge, at the ACTUAL reach, so the visual cannot lie about what it hit.
            HexShapes.ring(cast, reach, Math.min(72, (int) (reach * 12)), HexPalette.SANGUIS, 1.2f);

            // 2. The caster's own bank draining out of them.
            for (int i = 0; i < 3; i++) {
                if (!VfxBudget.tryGlobal()) break;
                cast.getWorld().spawnParticle(Particle.DUST,
                        cast.clone().add(0, 1.4 - i * 0.5, 0), 2, 0.25, 0.1, 0.25, 0.0, BLOOD_DUST);
            }

            AbilitySounds.note(cast, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 0.5f);
            // A bigger bank lands deeper: louder and lower with t.
            AbilitySounds.note(cast, Sound.ENTITY_WARDEN_SONIC_BOOM,
                    (float) (0.4 + t * 0.4), (float) (1.8 - t * 0.6));

            // 3. The shockwave, one ring per tick rather than three stacked on tick 0.
            HexShapes.expandingRings(cast, reach, 0, 3, HexPalette.SANGUIS);
            for (int step = 1; step <= 2; step++) {
                final int s = step;
                Bukkit.getScheduler().runTaskLater(plugin, () -> safeVfx(() -> {
                    HexShapes.expandingRings(cast, reach, s, 3, HexPalette.SANGUIS);
                    if (s == 1) {
                        AbilitySounds.note(cast, Sound.BLOCK_HONEY_BLOCK_BREAK, 0.8f, 0.4f);
                    } else if (t > 0.5) {
                        // Only a large bank earns the payoff crack.
                        AbilitySounds.note(cast, Sound.ENTITY_GENERIC_EXPLODE,
                                (float) (0.3 + t * 0.3), 1.6f);
                    }
                }), step);
            }

            // 4. Decoration last, so the budget cuts it before anything informative.
            drawSpray(cast, reach, t);
        });
    }

    /**
     * The outward dome of blood and debris.
     *
     * <p>Uses the same golden-angle distribution as {@code HexShapes.sphere}, kept to the upper half
     * so the spray throws outward and up rather than into the floor.
     */
    private void drawSpray(Location cast, double reach, double t) {
        int points = 12 + (int) (t * 24);
        double radius = reach * 0.7;
        double golden = Math.PI * (3.0 - Math.sqrt(5.0));

        for (int i = 0; i < points; i++) {
            if (!VfxBudget.tryGlobal()) return;
            double y = 1 - (i / (double) Math.max(1, points - 1));   // 1..0: the upper hemisphere
            double r = Math.sqrt(Math.max(0, 1 - y * y));
            double theta = golden * i;
            Location p = cast.clone().add(
                    Math.cos(theta) * r * radius, y * radius, Math.sin(theta) * r * radius);
            cast.getWorld().spawnParticle(Particle.DUST, p, 2, 0.1, 0.1, 0.1, 0.0, BLOOD_DUST);
        }

        // Chunky debris: dust alone reads as mist, block crumbs read as blood.
        if (VfxBudget.tryGlobal()) {
            cast.getWorld().spawnParticle(Particle.BLOCK, cast.clone().add(0, 0.8, 0),
                    8 + (int) (t * 16), reach * 0.3, 0.4, reach * 0.3, 0.0,
                    Material.REDSTONE_BLOCK.createBlockData());
        }
    }

    /** Marks one struck victim, so a hit stays legible in a crowd. */
    private void drawVictimHit(LivingEntity victim, double t) {
        Location at = victim.getLocation().add(0, 1, 0);
        safeVfx(() -> {
            if (VfxBudget.tryGlobal()) {
                at.getWorld().spawnParticle(Particle.DUST, at,
                        24 + (int) (t * 24), 0.4, 0.5, 0.4, 0.0, BLOOD_DUST);
            }
            HexShapes.helix(victim.getLocation(), 0.45, 1.8, 6, 1.5, HexPalette.SANGUIS, 1.0f);
        });
    }

    private static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    // ==============================================================================================
    //  Heal Channel
    // ==============================================================================================

    private void startChannel(Player caster) {
        if (!featureOn("heal_channel")) {
            caster.sendMessage(Component.text("Heal Channel is disabled.", NamedTextColor.RED));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(caster, "heal_channel")) {
            AbilityFeedback.denyCooldown(caster, "Heal Channel", "heal_channel",
                    cooldowns.remainingSeconds(caster, "heal_channel"));
            return;
        }

        double minRemaining = num("heal_channel", "min-blood-remaining", CHANNEL_MIN_BLOOD);
        if (bloodOf(caster.getUniqueId()) <= minRemaining) {
            caster.sendMessage(Component.text("Not enough blood to channel.", NamedTextColor.RED));
            return;
        }

        UUID id = caster.getUniqueId();
        Channel channel = new Channel();
        channels.put(id, channel);

        cooldowns.start(caster, "heal_channel", HexConfig.get() == null ? HEAL_CHANNEL_COOLDOWN_MS
                : HexConfig.get().cooldownMs("sanguis", "heal_channel", HEAL_CHANNEL_COOLDOWN_MS));

        applyRoot(caster);
        caster.sendMessage(Glyphs.statusLine("Heal Channel", HexColors.SANGUIS,
                Component.text("rooted — blood to hearts", NamedTextColor.GRAY)));

        int interval = Math.max(1, integer("heal_channel", "tick-interval", CHANNEL_TICK_INTERVAL));
        final int[] beats = {0};
        channel.taskId = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                tickChannel(id, beats[0]++);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Sanguis 'heal_channel' tick failed", e);
                Player online = Bukkit.getPlayer(id);
                if (online != null) stopChannel(online, "the flow breaks");
            }
        }, interval, interval).getTaskId();
    }

    /**
     * Pins the caster in place.
     *
     * <p>Slowness 255 rather than cancelling {@code PlayerMoveEvent}: cancelling a move fights client
     * prediction and rubber-bands the player, while the effect stops movement outright and leaves the
     * camera completely free.
     */
    private void applyRoot(Player caster) {
        caster.addPotionEffect(new PotionEffect(
                PotionEffectType.SLOWNESS, Integer.MAX_VALUE, 255, false, false, false));
    }

    private void tickChannel(UUID id, int beat) {
        Channel channel = channels.get(id);
        if (channel == null) return;
        Player caster = Bukkit.getPlayer(id);
        if (caster == null || !caster.isOnline() || caster.isDead() || !holdsHex(caster)) {
            endChannelState(id, caster);
            return;
        }

        double minRemaining = num("heal_channel", "min-blood-remaining", CHANNEL_MIN_BLOOD);
        double bank = bloodOf(id);
        int interval = Math.max(1, integer("heal_channel", "tick-interval", CHANNEL_TICK_INTERVAL));
        double perSecond = num("heal_channel", "blood-per-second", CHANNEL_BLOOD_PER_SECOND);

        // Never take the last point: the bank floors at min-blood-remaining, it does not empty.
        double drain = Math.min(perSecond * interval / 20.0, bank - minRemaining);
        if (drain <= 0) {
            stopChannel(caster, "the well runs dry");
            return;
        }
        setBlood(caster, bank - drain);

        if (channel.skipNextTick) {
            // A hit costs one tick of healing, but the blood is still spent. Standing still has a
            // price; it just is not an interruption.
            channel.skipNextTick = false;
        } else {
            double heartsPer10 = num("heal_channel", "hearts-per-10-blood", CHANNEL_HEARTS_PER_10_BLOOD);
            heal(caster, drain / 10.0 * heartsPer10 * 2.0);   // hearts -> HP
        }

        double remaining = bloodOf(id);
        safeVfx(() -> {
            int points = 4 + (int) Math.round(remaining / 100.0 * 12);
            HexShapes.helix(caster.getLocation(), 0.6, 2.2, points, 2.0, HexPalette.SANGUIS, 1.0f);
            if (beat % 2 == 0) {
                AbilitySounds.note(caster, Sound.ENTITY_WARDEN_HEARTBEAT, 0.4f, 1.0f);
            }
        });
    }

    /** A hit costs the next healing tick. It never breaks the channel. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChannelHit(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Channel channel = channels.get(player.getUniqueId());
        if (channel != null) channel.skipNextTick = true;
    }

    private void stopChannel(Player caster, String reason) {
        UUID id = caster.getUniqueId();
        if (!channels.containsKey(id)) return;
        endChannelState(id, caster);

        if (reason != null) {
            caster.sendMessage(Glyphs.statusLine("Heal Channel", HexColors.SANGUIS,
                    Component.text(reason, NamedTextColor.GRAY)));
        }
        safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_BEACON_DEACTIVATE, 0.6f, 1.2f));
    }

    /** Cancels the task and lifts the root. Safe with a null player (they may have logged out). */
    private void endChannelState(UUID id, Player caster) {
        Channel channel = channels.remove(id);
        if (channel != null && channel.taskId != -1) {
            Bukkit.getScheduler().cancelTask(channel.taskId);
        }
        if (caster != null) caster.removePotionEffect(PotionEffectType.SLOWNESS);
    }

    /** Stops every channel. Called from {@code SanguisHex.onDisable()}. */
    public void clearAllChannels() {
        for (UUID id : new ArrayList<>(channels.keySet())) {
            endChannelState(id, Bukkit.getPlayer(id));
        }
        channels.clear();
    }

    // ==============================================================================================
    //  Shared helpers
    // ==============================================================================================

    private LivingEntity validTarget(Player caster, Entity entity) {
        if (!(entity instanceof LivingEntity victim)) return null;
        if (victim.getUniqueId().equals(caster.getUniqueId())) return null;
        if (victim.isDead() || !victim.isValid()) return null;
        if (victim instanceof Player p
                && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
            return null;
        }
        Trust trust = Trust.get();
        if (trust != null && !trust.canHarm(caster, victim)) return null;
        return victim;
    }

    // ==============================================================================================
    //  Blood HUD
    // ==============================================================================================

    /**
     * The bar glyphs, shared with Incendium's Heat bar.
     *
     * <p>There is no {@code hexedalpha:sanguis} font and adding one means new pack assets. Reusing
     * the cinder glyphs costs nothing and is known to tint — Incendium already recolours this exact
     * glyph red for Wildfire. Only one hex's bar is on screen at a time, so sharing is safe.
     */
    private static final Key BLOOD_FONT = Key.key("hexedalpha", "cinder");
    private static final TextColor BLOOD_BAR_COLOR = NamedTextColor.RED;

    /**
     * Maps the bank to a bar glyph, tinted red.
     *
     * <p><b>Nothing may be appended to the returned component.</b> It carries a custom font, font is
     * an inherited style in Adventure, and that font defines only the bar glyphs — appended text
     * renders as boxes. It must also stay exactly one glyph wide: {@code HexCooldownDisplay} builds a
     * fixed 182px line around it and cancels the glyph's own +1 advance by hand.
     */
    public Component buildBloodBar(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        double max = num("passives", "blood-max", BLOOD_MAX);
        double value = Math.max(0.0, Math.min(max, bloodOf(player.getUniqueId())));
        double pct = max <= 0 ? 0.0 : value / max * 100.0;
        int level = (int) Math.round(pct / 100.0 * 20.0);   // 0..20, one glyph per 5%
        char glyph = (char) (0xE000 + level);

        return Component.text(String.valueOf(glyph)).font(BLOOD_FONT).color(BLOOD_BAR_COLOR);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        // The bank is NOT cleared: it survives a relog for as long as the server is up.
        endChannelState(id, player);
        clearGlow(player);
        HexedAlpha.getInstance().getCooldownManager().clearAll(player);
    }

    /** Death empties the bank outright. */
    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        blood.remove(id);
        endChannelState(id, player);
        clearGlow(player);
    }

    /** A world change keeps the bank but stops the channel: the root would otherwise follow them. */
    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        endChannelState(event.getPlayer().getUniqueId(), event.getPlayer());
    }
}
