package me.Beheld.hexedAlpha.AurumHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.text.MeterBar;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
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
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Aurum, "Avarice": greed as a gamble.
 *
 * <p>Coin is power, and holding it is dangerous. It is earned from every fight rather than only from
 * players, it grows while banked, it <b>spills onto the ground</b> when the holder is hurt, and it
 * slows them in proportion to how much they carry. Every ability is a decision about whether to spend
 * it, keep it, or stake the lot.
 *
 * <p><b>This replaced an earlier kit</b> of Tithe, Ransom, Bribe and a daily tribute. All four failed
 * the same way in different clothes: each only did something under a precondition the player did not
 * control. Tithe needed the target to be carrying a buff, Bribe needed piglins nearby, Ransom paid in
 * experience, and the tribute was an errand rather than a cost. Everything here works in any fight,
 * anywhere, which is the whole design brief.
 */
public class AurumHexListener implements Listener {

    /** Marks a sword the Aurum hex has been forged onto. */
    public static final NamespacedKey hasAurumHexKey = new NamespacedKey("hexed", "has_aurum_hex");

    /**
     * Coin balance, persisted on the player.
     *
     * <p>Deliberately the <b>same key the previous kit used</b>, so an existing purse survives the
     * rework rather than being silently zeroed. It is clamped to the new maximum on load.
     */
    private static final NamespacedKey COIN_KEY = new NamespacedKey("hexedalpha", "aurum_coin");

    /** Owner of a spilled nugget, and when it fell, so the reclaim window can be judged. */
    private static final NamespacedKey NUGGET_OWNER = new NamespacedKey("hexedalpha", "aurum_nugget");
    private static final NamespacedKey NUGGET_TIME =
            new NamespacedKey("hexedalpha", "aurum_nugget_at");

    /**
     * Attribute modifier keys.
     *
     * <p>Never rename these. A modifier is written into the player's own data file, so a changed key
     * strands the old one there with nothing left running that knows how to remove it.
     */
    private static final NamespacedKey SLOW_KEY =
            new NamespacedKey("hexedalpha", "aurum_weighed_down");
    private static final NamespacedKey TOUGH_KEY = new NamespacedKey("hexedalpha", "aurum_gilded");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long MIDAS_COOLDOWN_MS = 30_000;
    public static final long FISTFUL_COOLDOWN_MS = 20_000;
    public static final long REPOSSESS_COOLDOWN_MS = 60_000;
    public static final long JACKPOT_COOLDOWN_MS = 90_000;

    // --- Coin ---
    private static final int COIN_MAX = 100;
    private static final int COIN_PER_MOB_HIT = 1;
    private static final int COIN_PER_PLAYER_HIT = 2;
    private static final int COIN_PER_PLAYER_KILL = 5;
    private static final int MOB_GAIN_PER_SECOND = 1;

    // --- Spill ---
    private static final int SPILL_PER_HEART = 1;
    private static final int RECLAIM_SECONDS = 10;

    // --- Midas Touch ---
    private static final int MIDAS_COIN_COST = 10;
    private static final int MIDAS_HITS = 3;
    private static final int MIDAS_ARM_SECONDS = 8;
    private static final int GILDED_SECONDS = 3;
    private static final int GILDED_SLOW_AMPLIFIER = 2;
    private static final double GILDED_DAMAGE_BONUS = 0.25;
    private static final int GILDED_NUGGETS_MIN = 2;
    private static final int GILDED_NUGGETS_MAX = 6;

    // --- Fistful of Gold ---
    private static final int FISTFUL_MIN_COINS = 5;
    private static final int FISTFUL_MAX_COINS = 20;
    private static final double FISTFUL_SPREAD_DEGREES = 18.0;
    private static final double FISTFUL_PELLET_SPEED = 1.8;
    private static final double FISTFUL_PELLET_DAMAGE = 1.0;
    private static final int FISTFUL_MAX_PER_TARGET = 8;
    private static final double FISTFUL_RANGE = 18.0;
    private static final double FISTFUL_RETURN_FRACTION = 0.5;

    // --- Repossess ---
    private static final int REPOSSESS_TICKS = 80;
    private static final int REPOSSESS_IMMUNITY_SECONDS = 6;

    // --- Jackpot ---
    private static final int JACKPOT_MIN_STAKE = 20;
    private static final int JACKPOT_SPIN_TICKS = 30;
    private static final int JACKPOT_TRIPLE_WEIGHT = 8;
    private static final int JACKPOT_PAIR_WEIGHT = 32;
    private static final double JACKPOT_BLAST_RADIUS = 5.0;
    private static final double JACKPOT_BLAST_DAMAGE = 8.0;
    private static final int JACKPOT_BUFF_SECONDS = 8;
    private static final double JACKPOT_CONSOLATION_HEAL = 2.0;
    private static final List<String> JACKPOT_SYMBOLS =
            List.of("⛃", "◆", "✦", "☠");

    // --- Passives ---
    private static final int OUT_OF_COMBAT_SECONDS = 10;
    private static final double INTEREST_RATE = 0.05;
    private static final int INTEREST_INTERVAL_SECONDS = 60;
    private static final double TOUGHNESS_PER_PIECE = 1.0;
    private static final double COIN_GAIN_PER_PIECE = 0.25;

    // --- Weighed Down (curse) ---
    private static final double MAX_SLOW = 0.15;

    private static final long DOUBLE_SNEAK_MS = 400;

    private static AurumHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** Coin per player, mirrored from their PDC so the hot paths never read persistent data. */
    private final Map<UUID, Integer> coin = new HashMap<>();
    /** When each player last gained Coin from a mob, for the per-second cap. */
    private final Map<UUID, Long> lastMobGain = new HashMap<>();
    /** When each player last dealt or took damage, for Interest. */
    private final Map<UUID, Long> lastCombat = new HashMap<>();
    /** When each player last accrued interest. */
    private final Map<UUID, Long> lastInterest = new HashMap<>();
    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();

    /** Caster -> their armed Midas Touch. */
    private final Map<UUID, MidasArm> midasArms = new HashMap<>();
    /** Target -> when their Gilded state ends. */
    private final Map<UUID, Long> gildedUntil = new HashMap<>();
    /** Target -> the gold shell around them while Gilded. */
    private final Map<UUID, BlockDisplay> gildedShells = new HashMap<>();

    /** Target -> when their hand is released. */
    private final Map<UUID, Long> repossessedUntil = new HashMap<>();
    /** Target -> when they may be repossessed again. */
    private final Map<UUID, Long> repossessImmuneUntil = new HashMap<>();
    /** Target -> the chains wrapped around their hand. */
    private final Map<UUID, List<ItemDisplay>> repossessChains = new HashMap<>();

    /** Caster -> their live volley. */
    private final Map<UUID, AurumPelletSession> volleys = new HashMap<>();
    /** Caster -> their live spin. */
    private final Map<UUID, AurumJackpotSession> spins = new HashMap<>();

    /** Last applied slow factor, so the modifier is only rewritten when the value actually moves. */
    private final Map<UUID, Double> appliedSlow = new HashMap<>();

    private BukkitTask passiveTask;
    private int passivePass;

    /** One armed Midas Touch: which target, how many stacks, and when the arming lapses. */
    private static final class MidasArm {
        UUID targetId;
        int stacks;
        final long expiresAt;

        MidasArm(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    public AurumHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startPassiveTask();
    }

    public static AurumHexListener getInstance() {
        return instance;
    }

    public static boolean isAurumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasAurumHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isAurumHexed(player.getInventory().getItemInMainHand());
    }

    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isAurumHexed(item)) return true;
        }
        return isAurumHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("aurum");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("aurum")) return false;
        return cfg.flag("aurum", ability, "enabled", true);
    }

    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("aurum", ability, key, def);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("aurum", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("aurum", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("aurum", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Avarice", HexColors.AURUM,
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
            plugin.getLogger().warning("Aurum VFX error (ignored): " + e.getMessage());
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
                    "Aurum feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Coin
    // ==============================================================================================

    public int coinOf(UUID id) {
        return coin.getOrDefault(id, 0);
    }

    private int coinMax() {
        return Math.max(1, integer("coin", "max", COIN_MAX));
    }

    private void setCoin(Player player, int value) {
        int clamped = Math.max(0, Math.min(coinMax(), value));
        UUID id = player.getUniqueId();
        Integer before = coin.put(id, clamped);
        try {
            player.getPersistentDataContainer().set(COIN_KEY, PersistentDataType.INTEGER, clamped);
        } catch (Exception ignored) {
            // A failed write costs persistence this session, not correctness.
        }
        // The curse scales with the balance, so a change is exactly when to refresh it.
        if (before == null || before != clamped) refreshWeight(player);
    }

    /** Loads a persisted purse, clamping it into the new range. */
    private void loadCoin(Player player) {
        int value = 0;
        try {
            Integer stored = player.getPersistentDataContainer()
                    .get(COIN_KEY, PersistentDataType.INTEGER);
            if (stored != null) value = Math.max(0, stored);
        } catch (Exception ignored) {
        }
        // Clamped rather than rejected: the old kit capped at 64 and a saved 64 is still a real purse.
        coin.put(player.getUniqueId(), Math.min(coinMax(), value));
        refreshWeight(player);
    }

    /**
     * Adds Coin, scaled by how much gold armour the holder wears.
     *
     * <p>The armour bonus is applied here rather than at each gain site, so every source gets it for
     * free and a source added later cannot forget it.
     */
    private void gainCoin(Player player, double amount) {
        if (amount <= 0) return;
        double scaled = amount * (1.0 + goldPieces(player)
                * num("gilded", "coin-gain-per-piece", COIN_GAIN_PER_PIECE));
        int gain = (int) Math.floor(scaled);
        if (gain <= 0) return;
        setCoin(player, coinOf(player.getUniqueId()) + gain);
    }

    /** @return how many pieces of gold armour the player is wearing, 0 to 4. */
    private int goldPieces(Player player) {
        int count = 0;
        try {
            for (ItemStack piece : player.getInventory().getArmorContents()) {
                if (piece == null) continue;
                switch (piece.getType()) {
                    case GOLDEN_HELMET, GOLDEN_CHESTPLATE, GOLDEN_LEGGINGS, GOLDEN_BOOTS -> count++;
                    default -> {
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return count;
    }

    /** The action-bar meter, in Aurum gold. Same one-glyph shape as every other meter. */
    public Component buildCoinBar(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("coin")) return Component.empty();
        return MeterBar.build("aurum", "coin", coinOf(player.getUniqueId()), coinMax(),
                TextColor.color(0xFFC83D), MeterBar.DEFAULT_FONT);
    }

    /**
     * The numeric balance, which rides the slot line beside the bar.
     *
     * <p>Separate from the bar because the bar carries a font, and font is an inherited style in
     * Adventure: a number appended to it would render as missing-glyph boxes and would break the
     * fixed-width layout the display builds around a one-glyph meter.
     */
    public Component buildCoinCount(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        if (!featureOn("coin")) return Component.empty();
        return Component.text(coinOf(player.getUniqueId()) + "/" + coinMax(), HexColors.AURUM);
    }

    // --- Gains -----------------------------------------------------------------------------------

    /** Coin from landing a hit. Mobs are rate-limited; players are not. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDealDamage(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            touchCombat(player.getUniqueId());
            if (!holdsHex(player) || !hexOn() || !featureOn("coin")) return;

            EntityDamageEvent.DamageCause cause = event.getCause();
            if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                return;
            }

            if (event.getEntity() instanceof Player) {
                gainCoin(player, integer("coin", "per-player-hit", COIN_PER_PLAYER_HIT));
                return;
            }

            // Rate-limited, because a mob farm would otherwise fill the purse for free.
            long now = System.currentTimeMillis();
            long gap = 1000L
                    / Math.max(1, integer("coin", "mob-gain-per-second", MOB_GAIN_PER_SECOND));
            if (now - lastMobGain.getOrDefault(player.getUniqueId(), 0L) < gap) return;
            lastMobGain.put(player.getUniqueId(), now);
            gainCoin(player, integer("coin", "per-mob-hit", COIN_PER_MOB_HIT));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum coin gain failed", e);
        }
    }

    /** Coin from a player kill, and the Gilded bonus drop. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        try {
            LivingEntity dead = event.getEntity();
            Player killer = dead.getKiller();

            // A Gilded mob is worth more, whoever finished it.
            if (!(dead instanceof Player) && isGilded(dead.getUniqueId())) {
                int min = integer("midas_touch", "bonus-nuggets-min", GILDED_NUGGETS_MIN);
                int max = integer("midas_touch", "bonus-nuggets-max", GILDED_NUGGETS_MAX);
                int extra = min + ThreadLocalRandom.current().nextInt(Math.max(1, max - min + 1));
                event.getDrops().add(new ItemStack(Material.GOLD_NUGGET, extra));
            }
            clearGilded(dead.getUniqueId());

            if (killer == null || !holdsHex(killer) || !hexOn()) return;

            if (dead instanceof Player && featureOn("coin")) {
                gainCoin(killer, integer("coin", "per-player-kill", COIN_PER_PLAYER_KILL));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum death rewards failed", e);
        }
    }

    // ==============================================================================================
    //  Spill: the core tension
    // ==============================================================================================

    /**
     * Drops Coin on the ground when the holder is hurt by something living.
     *
     * <p>This is the counterweight to Interest. Banking pays, so carrying has to be a liability, and
     * the hex becomes a running decision about when to cash out.
     *
     * <p><b>Only damage from a living source spills by default.</b> Spilling on fall, fire or poison
     * would mean a lava swim emptied the purse with nobody there to take it: a loss with no
     * counterplay for either side. {@code ambient-damage-spills} can turn that on.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTakeDamage(EntityDamageEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            touchCombat(player.getUniqueId());
            if (!holdsHex(player) || !hexOn() || !featureOn("spill")) return;

            boolean fromLiving = event instanceof EntityDamageByEntityEvent byEntity
                    && byEntity.getDamager() instanceof LivingEntity;
            if (!fromLiving && !flag("spill", "ambient-damage-spills", false)) return;

            int perHeart = integer("spill", "spill-per-heart", SPILL_PER_HEART);
            int hearts = (int) Math.floor(event.getFinalDamage() / 2.0);
            int drop = Math.min(coinOf(player.getUniqueId()), hearts * perHeart);
            if (drop <= 0) return;

            setCoin(player, coinOf(player.getUniqueId()) - drop);
            spillNuggets(player, player.getLocation().add(0, 0.6, 0), drop, true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum 'spill' failed", e);
        }
    }

    /**
     * Scatters {@code count} owner-tagged gold nuggets at {@code at}.
     *
     * <p>Each is a real item entity carrying the owner's id and a timestamp. Inside the reclaim window
     * only the owner may pick it up, and doing so returns Coin rather than the item; afterwards the
     * tag is dropped and it becomes an ordinary nugget anyone can take. The robbery is the point.
     *
     * <p>No custom name, deliberately: a floating label would turn a subtle tell into a beacon.
     */
    private void spillNuggets(Player owner, Location at, int count, boolean announce) {
        if (at.getWorld() == null || count <= 0) return;
        long now = System.currentTimeMillis();

        for (int i = 0; i < count; i++) {
            try {
                Item item = at.getWorld().dropItem(at, new ItemStack(Material.GOLD_NUGGET, 1));
                item.getPersistentDataContainer().set(NUGGET_OWNER, PersistentDataType.STRING,
                        owner.getUniqueId().toString());
                item.getPersistentDataContainer().set(NUGGET_TIME, PersistentDataType.LONG, now);

                // Scatter a little, so a big spill reads as a pile rather than one stack.
                item.setVelocity(new Vector(
                        (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.25,
                        0.18 + ThreadLocalRandom.current().nextDouble() * 0.12,
                        (ThreadLocalRandom.current().nextDouble() - 0.5) * 0.25));
                // A short delay, so the owner does not instantly re-absorb their own spill.
                item.setPickupDelay(12);
            } catch (Exception ignored) {
                // One failed nugget is not worth aborting the rest.
            }
        }

        final int dropped = count;
        safeVfx(() -> {
            HexShapes.burst(at, HexPalette.AURUM, Math.min(20, 4 + dropped * 2), 0.35, 0.06,
                    VfxLevel.CAST);
            AbilitySounds.note(at, Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.9f);
            AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.4f, 1.7f);
        });
        if (announce) {
            owner.sendActionBar(Component.text("Spilled " + count + " Coin", HexColors.AURUM));
        }
    }

    /**
     * Enforces the reclaim window, and turns an owner's pickup back into Coin.
     *
     * <p>The window is judged from the stored timestamp at the moment someone reaches for the nugget,
     * rather than by scrubbing tags on a timer: one check instead of a task per item, and it cannot
     * drift if the server lags.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        try {
            Item item = event.getItem();
            String ownerId = item.getPersistentDataContainer()
                    .get(NUGGET_OWNER, PersistentDataType.STRING);
            if (ownerId == null) return;

            Long dropped = item.getPersistentDataContainer()
                    .get(NUGGET_TIME, PersistentDataType.LONG);
            long window = integer("spill", "reclaim-seconds", RECLAIM_SECONDS) * 1000L;
            boolean reserved = dropped != null && System.currentTimeMillis() - dropped < window;

            if (!reserved) {
                // The window has passed: drop the tags and let it behave as ordinary gold.
                item.getPersistentDataContainer().remove(NUGGET_OWNER);
                item.getPersistentDataContainer().remove(NUGGET_TIME);
                return;
            }

            if (!(event.getEntity() instanceof Player picker)) {
                event.setCancelled(true);   // no hoppers or mobs inside the window either
                return;
            }
            if (!picker.getUniqueId().toString().equals(ownerId)) {
                event.setCancelled(true);   // it is still theirs
                return;
            }

            // The owner reclaims it as Coin, not as an item.
            event.setCancelled(true);
            item.remove();
            if (featureOn("coin")) setCoin(picker, coinOf(picker.getUniqueId()) + 1);
            safeVfx(() -> AbilitySounds.note(picker, Sound.ENTITY_ITEM_PICKUP, 0.5f, 2.0f));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum nugget pickup failed", e);
        }
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> arms Midas Touch, <b>sneak + F</b> throws a fistful. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;
        if (isRepossessed(player.getUniqueId())) {
            player.sendActionBar(Component.text("Your hand is repossessed", NamedTextColor.RED));
            return;
        }

        if (player.isSneaking()) {
            guarded("fistful", player, () -> castFistful(player));
        } else {
            guarded("midas_touch", player, () -> castMidasTouch(player));
        }
    }

    /** Double sneak stakes the purse. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("jackpot", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("jackpot", player, () -> castJackpot(player));
    }

    /** Sneak + hit repossesses a hand; a plain hit adds a Midas stack if one is armed. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn()) return;
            if (!(event.getEntity() instanceof LivingEntity target)) return;
            if (!isEnemy(player, target)) return;

            if (player.isSneaking()) {
                guarded("repossess", player, () -> castRepossess(player, target));
            } else {
                guarded("midas-stack", player, () -> addMidasStack(player, target));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum hit routing failed", e);
        }
    }

    // ==============================================================================================
    //  Midas Touch
    // ==============================================================================================

    private void castMidasTouch(Player caster) {
        if (!featureOn("midas_touch")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "midas_touch")) {
            AbilityFeedback.denyCooldown(caster, "Avarice", "midas_touch",
                    cooldowns.remainingSeconds(caster, "midas_touch"));
            return;
        }

        int cost = integer("midas_touch", "coin-cost", MIDAS_COIN_COST);
        int have = coinOf(caster.getUniqueId());
        if (have < cost) {
            caster.sendMessage(deny(String.format("not enough Coin, %d of %d", have, cost)));
            safeVfx(() -> AbilitySounds.playDeny(caster, "midas_touch"));
            return;   // no cooldown started
        }

        setCoin(caster, have - cost);
        if (cooldowns != null) {
            cooldowns.start(caster, "midas_touch", cooldownMs("midas_touch", MIDAS_COOLDOWN_MS));
        }

        int seconds = integer("midas_touch", "arm-seconds", MIDAS_ARM_SECONDS);
        midasArms.put(caster.getUniqueId(),
                new MidasArm(System.currentTimeMillis() + seconds * 1000L));

        safeVfx(() -> {
            HexShapes.burst(caster.getEyeLocation(), HexPalette.AURUM, 12, 0.2, 0.04, VfxLevel.CAST);
            AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 0.7f);
        });
        caster.sendMessage(Glyphs.statusLine("Midas Touch", HexColors.AURUM,
                Component.text(integer("midas_touch", "hits", MIDAS_HITS)
                        + " hits on one foe, " + seconds + "s", NamedTextColor.GRAY)));
    }

    /**
     * Adds a Gilded stack, and gilds the target on the last one.
     *
     * <p>Stacks are tracked against a <b>single</b> target. Switching targets resets them, which is
     * what makes the ability a commitment rather than a free aura.
     */
    private void addMidasStack(Player caster, LivingEntity target) {
        if (!featureOn("midas_touch")) return;
        MidasArm arm = midasArms.get(caster.getUniqueId());
        if (arm == null) return;
        if (System.currentTimeMillis() >= arm.expiresAt) {
            midasArms.remove(caster.getUniqueId());
            return;
        }

        UUID targetId = target.getUniqueId();
        if (!targetId.equals(arm.targetId)) {
            arm.targetId = targetId;
            arm.stacks = 0;
        }
        arm.stacks++;

        final int stacks = arm.stacks;
        safeVfx(() -> {
            // Each stack draws a tighter ring, so the count reads without a number.
            double radius = Math.max(0.3, 1.2 - 0.3 * stacks);
            HexShapes.ring(target.getLocation().add(0, 1.0, 0), radius, 0,
                    HexPalette.AURUM, 1.6f, VfxLevel.CAST);
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f,
                    0.6f + 0.2f * stacks);
        });

        if (arm.stacks < integer("midas_touch", "hits", MIDAS_HITS)) return;
        midasArms.remove(caster.getUniqueId());
        gild(caster, target);
    }

    /** Applies the Gilded state: slowed, and taking more from everything. */
    private void gild(Player caster, LivingEntity target) {
        int seconds = integer("midas_touch", "gilded-seconds", GILDED_SECONDS);
        UUID id = target.getUniqueId();
        gildedUntil.put(id, System.currentTimeMillis() + seconds * 1000L);

        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, seconds * 20,
                integer("midas_touch", "slow-amplifier", GILDED_SLOW_AMPLIFIER),
                true, false, true));

        safeVfx(() -> {
            // A gold shell just larger than the hitbox, full-bright so it reads at any light level.
            BlockDisplay shell = VfxModels.staticBlock(
                    target.getLocation().add(0, target.getHeight() * 0.5, 0),
                    Material.GOLD_BLOCK.createBlockData(),
                    Math.max(1.05, target.getWidth() * 1.05), "aurum",
                    caster.getUniqueId(), VfxLevel.MAJOR);
            if (shell != null) gildedShells.put(id, shell);

            HexShapes.burst(target.getLocation().add(0, 1, 0), HexPalette.AURUM, 20, 0.4, 0.08,
                    VfxLevel.MAJOR);
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 0.5f);
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_CHAIN_PLACE, 0.9f, 0.8f);
        });

        if (target instanceof Player victim) {
            victim.sendActionBar(Component.text("Gilded", HexColors.AURUM));
        }
        caster.sendMessage(Glyphs.statusLine("Midas Touch", HexColors.AURUM,
                Component.text("gilded for " + seconds + "s", NamedTextColor.GRAY)));

        Bukkit.getScheduler().runTaskLater(plugin, () -> clearGilded(id), seconds * 20L);
    }

    private boolean isGilded(UUID id) {
        Long until = gildedUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            clearGilded(id);
            return false;
        }
        return true;
    }

    private void clearGilded(UUID id) {
        boolean had = gildedUntil.remove(id) != null;
        BlockDisplay shell = gildedShells.remove(id);
        if (shell == null) return;

        Location at = shell.getLocation();
        VfxModels.remove(shell);
        if (!had) return;
        safeVfx(() -> {
            HexShapes.burst(at, HexPalette.AURUM, 16, 0.35, 0.1, VfxLevel.CAST);
            AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.8f, 1.2f);
        });
    }

    /**
     * A Gilded target takes more damage from <b>every</b> source, not only from the holder.
     *
     * <p>A plain multiplier at {@code HIGH} rather than an attribute modifier: a modifier on a mob can
     * outlive the effect if anything goes wrong, and this has to come off cleanly after a few seconds.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGildedDamage(EntityDamageEvent event) {
        try {
            if (!hexOn() || !featureOn("midas_touch")) return;
            if (!isGilded(event.getEntity().getUniqueId())) return;

            double bonus = num("midas_touch", "damage-taken-bonus", GILDED_DAMAGE_BONUS);
            if (bonus <= 0) return;
            event.setDamage(event.getDamage() * (1.0 + bonus));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum gilded damage bonus failed", e);
        }
    }

    // ==============================================================================================
    //  Fistful of Gold
    // ==============================================================================================

    private void castFistful(Player caster) {
        if (!featureOn("fistful")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "fistful")) {
            AbilityFeedback.denyCooldown(caster, "Avarice", "fistful",
                    cooldowns.remainingSeconds(caster, "fistful"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        int min = integer("fistful", "min-coins", FISTFUL_MIN_COINS);
        int max = integer("fistful", "max-coins", FISTFUL_MAX_COINS);
        int have = coinOf(caster.getUniqueId());
        if (have < min) {
            caster.sendMessage(deny(String.format("need at least %d Coin, you have %d", min, have)));
            safeVfx(() -> AbilitySounds.playDeny(caster, "fistful"));
            return;   // no cooldown started
        }

        int spend = Math.min(have, max);
        setCoin(caster, have - spend);
        if (cooldowns != null) {
            cooldowns.start(caster, "fistful", cooldownMs("fistful", FISTFUL_COOLDOWN_MS));
        }

        // One pellet per coin, scattered in a cone around the aim.
        double spread = num("fistful", "spread-degrees", FISTFUL_SPREAD_DEGREES);
        Vector aim = caster.getEyeLocation().getDirection().normalize();
        List<Vector> directions = new ArrayList<>();
        for (int i = 0; i < spend; i++) {
            directions.add(scatter(aim, spread));
        }

        // Half the coins land where the pellets stopped, reclaimable exactly like a spill.
        final int[] refundsLeft = {
                (int) Math.floor(spend * num("fistful", "return-fraction", FISTFUL_RETURN_FRACTION))
        };
        UUID id = caster.getUniqueId();

        AurumPelletSession session = new AurumPelletSession(plugin, caster, directions,
                num("fistful", "pellet-speed", FISTFUL_PELLET_SPEED),
                num("fistful", "pellet-damage", FISTFUL_PELLET_DAMAGE),
                num("fistful", "range", FISTFUL_RANGE),
                integer("fistful", "max-pellets-per-target", FISTFUL_MAX_PER_TARGET),
                this::isEnemy,
                (where, hit) -> {
                    if (refundsLeft[0] <= 0) return;
                    refundsLeft[0]--;
                    spillNuggets(caster, where, 1, false);
                },
                () -> volleys.remove(id));
        volleys.put(id, session);

        safeVfx(() -> {
            Location muzzle = caster.getEyeLocation().add(aim.clone().multiply(0.6));
            HexShapes.burst(muzzle, HexPalette.AURUM, 18, 0.2, 0.08, VfxLevel.CAST);
            HexShapes.flash(muzzle, HexPalette.AURUM, 1, VfxLevel.CAST);
            AbilitySounds.note(caster, Sound.ENTITY_ITEM_PICKUP, 1.0f, 0.6f);
            AbilitySounds.note(caster, Sound.BLOCK_CHAIN_BREAK, 0.8f, 1.4f);
        });
        caster.sendMessage(Glyphs.statusLine("Fistful of Gold", HexColors.AURUM,
                Component.text(spend + " coins thrown", NamedTextColor.GRAY)));
    }

    /**
     * @return {@code aim} nudged by up to {@code degrees} in a random direction
     *
     * <p>Rotated on two axes perpendicular to the aim, with a square-root radius, which spreads
     * pellets evenly across the cone. Jittering each axis independently instead would clump them
     * toward the centre and the corners.
     */
    private Vector scatter(Vector aim, double degrees) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Vector reference = Math.abs(aim.getY()) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
        Vector right = aim.clone().crossProduct(reference).normalize();
        Vector up = right.clone().crossProduct(aim).normalize();

        double angle = r.nextDouble() * Math.PI * 2;
        double magnitude = Math.tan(Math.toRadians(degrees)) * Math.sqrt(r.nextDouble());
        return aim.clone()
                .add(right.multiply(Math.cos(angle) * magnitude))
                .add(up.multiply(Math.sin(angle) * magnitude))
                .normalize();
    }

    // ==============================================================================================
    //  Repossess
    // ==============================================================================================

    /**
     * Seizes a target's main hand.
     *
     * <p><b>The seizure is on the hand, not the item.</b> Tracking the item would let the victim
     * escape by scrolling to another slot, which is the first thing anyone tries. Every block below is
     * keyed on the player, so switching slots changes nothing.
     */
    private void castRepossess(Player caster, LivingEntity target) {
        if (!featureOn("repossess")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "repossess")) {
            AbilityFeedback.denyCooldown(caster, "Avarice", "repossess",
                    cooldowns.remainingSeconds(caster, "repossess"));
            return;
        }

        UUID targetId = target.getUniqueId();
        Long immune = repossessImmuneUntil.get(targetId);
        if (immune != null && System.currentTimeMillis() < immune) {
            caster.sendMessage(deny("their hand is still sore"));
            return;   // no cooldown started
        }
        if (!regionAllows(target.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        int ticks = integer("repossess", "duration-ticks", REPOSSESS_TICKS);
        if (cooldowns != null) {
            cooldowns.start(caster, "repossess", cooldownMs("repossess", REPOSSESS_COOLDOWN_MS));
        }

        repossessedUntil.put(targetId, System.currentTimeMillis() + ticks * 50L);
        wrapChains(caster, target, ticks);

        if (target instanceof Player victim) {
            victim.sendActionBar(Component.text("Your hand is repossessed", NamedTextColor.RED));
        }
        safeVfx(() -> AbilitySounds.note(target.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1.0f, 0.6f));

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            repossessedUntil.remove(targetId);
            repossessImmuneUntil.put(targetId, System.currentTimeMillis()
                    + integer("repossess", "immunity-seconds", REPOSSESS_IMMUNITY_SECONDS) * 1000L);
            releaseChains(targetId);
            Entity e = Bukkit.getEntity(targetId);
            if (e instanceof Player victim) {
                victim.sendActionBar(Component.text("Your hand is free", HexColors.AURUM));
            }
        }, ticks);

        caster.sendMessage(Glyphs.statusLine("Repossess", HexColors.AURUM,
                Component.text("seized for " + (ticks / 20.0) + "s", NamedTextColor.GRAY)));
    }

    private boolean isRepossessed(UUID id) {
        Long until = repossessedUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            repossessedUntil.remove(id);
            return false;
        }
        return true;
    }

    private void wrapChains(Player caster, LivingEntity target, int ticks) {
        safeVfx(() -> {
            List<ItemDisplay> chains = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                ItemDisplay chain = VfxModels.spinningItem(
                        target.getLocation().add(0, 1.0 + i * 0.18, 0), Material.IRON_CHAIN,
                        0.45, 6, ticks, "aurum", caster.getUniqueId(), VfxLevel.CAST);
                if (chain != null) chains.add(chain);
            }
            if (!chains.isEmpty()) repossessChains.put(target.getUniqueId(), chains);
        });
    }

    private void releaseChains(UUID id) {
        List<ItemDisplay> chains = repossessChains.remove(id);
        if (chains == null) return;
        for (ItemDisplay chain : chains) VfxModels.remove(chain);
        Entity e = Bukkit.getEntity(id);
        if (e != null) {
            safeVfx(() -> AbilitySounds.note(e.getLocation(), Sound.BLOCK_CHAIN_BREAK, 0.9f, 1.3f));
        }
    }

    /** A repossessed hand cannot swing. Covers mobs as well as players. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRepossessedAttack(EntityDamageByEntityEvent event) {
        try {
            if (isRepossessed(event.getDamager().getUniqueId())) event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum repossess attack-block failed", e);
        }
    }

    /** Nor shoot. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRepossessedProjectile(ProjectileLaunchEvent event) {
        try {
            if (event.getEntity().getShooter() instanceof Entity shooter
                    && isRepossessed(shooter.getUniqueId())) {
                event.setCancelled(true);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum repossess projectile-block failed", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRepossessedBow(EntityShootBowEvent event) {
        if (isRepossessed(event.getEntity().getUniqueId())) event.setCancelled(true);
    }

    /**
     * Nor use the item, which is also how hex abilities are blocked.
     *
     * <p><b>A stated limitation.</b> There is no shared entry point every hex ability passes through,
     * so the inputs are blocked instead: a right-click here, and the offhand swap in
     * {@link #onSwapHands}. A double-sneak ability is therefore <i>not</i> caught by this, and that is
     * recorded rather than hidden.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRepossessedUse(PlayerInteractEvent event) {
        try {
            if (event.getAction() != Action.RIGHT_CLICK_AIR
                    && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
                return;
            }
            if (event.getHand() != EquipmentSlot.HAND) return;
            if (!isRepossessed(event.getPlayer().getUniqueId())) return;

            event.setCancelled(true);
            event.setUseItemInHand(Event.Result.DENY);
            event.getPlayer().sendActionBar(
                    Component.text("Your hand is repossessed", NamedTextColor.RED));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum repossess use-block failed", e);
        }
    }

    // ==============================================================================================
    //  Jackpot
    // ==============================================================================================

    /**
     * Stakes the whole purse on three reels.
     *
     * <p>The outcome is <b>rolled here, once, before the animation starts</b>. See
     * {@link AurumJackpotSession} for why: no gameplay may depend on the reels finishing, because a
     * disconnect or a world change can interrupt them.
     */
    private void castJackpot(Player caster) {
        if (!featureOn("jackpot")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "jackpot")) {
            AbilityFeedback.denyCooldown(caster, "Avarice", "jackpot",
                    cooldowns.remainingSeconds(caster, "jackpot"));
            return;
        }
        if (spins.containsKey(caster.getUniqueId())) return;   // already spinning

        int minStake = integer("jackpot", "min-stake", JACKPOT_MIN_STAKE);
        int stake = coinOf(caster.getUniqueId());
        if (stake < minStake) {
            caster.sendMessage(deny(String.format("stake at least %d Coin, you have %d",
                    minStake, stake)));
            safeVfx(() -> AbilitySounds.playDeny(caster, "jackpot"));
            return;   // no cooldown started
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        if (cooldowns != null) {
            cooldowns.start(caster, "jackpot", cooldownMs("jackpot", JACKPOT_COOLDOWN_MS));
        }

        // The stake leaves the purse now, so damage during the spin has nothing left to spill.
        setCoin(caster, 0);

        AurumJackpotSession.Outcome outcome = roll();
        UUID id = caster.getUniqueId();
        final int staked = stake;

        spins.put(id, new AurumJackpotSession(plugin, caster, outcome, symbols(),
                integer("jackpot", "spin-ticks", JACKPOT_SPIN_TICKS),
                result -> guarded("jackpot-payout", caster, () -> payout(caster, result, staked)),
                () -> spins.remove(id)));

        caster.sendMessage(Glyphs.statusLine("Jackpot", HexColors.AURUM,
                Component.text(staked + " Coin staked", NamedTextColor.GRAY)));
    }

    /**
     * Rolls the outcome from the configured weights.
     *
     * <p>Weights are shares of 100 rather than entries in a pool, so {@code triple-weight: 8} reads
     * as "8 percent" and Bust is simply whatever is left. Changing one weight therefore does not
     * silently re-price the others.
     */
    private AurumJackpotSession.Outcome roll() {
        int triple = Math.max(0, integer("jackpot", "triple-weight", JACKPOT_TRIPLE_WEIGHT));
        int pair = Math.max(0, integer("jackpot", "pair-weight", JACKPOT_PAIR_WEIGHT));
        int rolled = ThreadLocalRandom.current().nextInt(100);
        if (rolled < triple) return AurumJackpotSession.Outcome.TRIPLE;
        if (rolled < triple + pair) return AurumJackpotSession.Outcome.PAIR;
        return AurumJackpotSession.Outcome.BUST;
    }

    private List<String> symbols() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return JACKPOT_SYMBOLS;
        List<String> configured = cfg.stringList("aurum", "jackpot", "symbols", JACKPOT_SYMBOLS);
        return configured == null || configured.isEmpty() ? JACKPOT_SYMBOLS : configured;
    }

    /** Applies the staked result. Runs exactly once per spin, even if the spin was torn down early. */
    private void payout(Player caster, AurumJackpotSession.Outcome outcome, int stake) {
        switch (outcome) {
            case TRIPLE -> {
                double radius = num("jackpot", "blast-radius", JACKPOT_BLAST_RADIUS);
                double damage = num("jackpot", "blast-damage", JACKPOT_BLAST_DAMAGE);
                Location at = caster.getLocation();

                for (Entity entity : caster.getWorld()
                        .getNearbyEntities(at, radius, radius, radius)) {
                    if (!isEnemy(caster, entity)) continue;
                    if (!(entity instanceof LivingEntity living)) continue;
                    if (living.getLocation().distance(at) > radius) continue;

                    living.setNoDamageTicks(0);
                    living.damage(damage, caster);
                    Vector away = living.getLocation().toVector().subtract(at.toVector());
                    if (away.lengthSquared() < 1.0E-4) away = new Vector(0, 1, 0);
                    living.setVelocity(away.normalize().multiply(0.7).setY(0.4));
                }

                setCoin(caster, stake * 2);
                caster.sendMessage(Glyphs.statusLine("Jackpot", HexColors.AURUM,
                        Component.text("triple gold, " + coinOf(caster.getUniqueId()) + " Coin",
                                NamedTextColor.GRAY)));

                if (flag("jackpot", "jackpot-broadcast", true)) {
                    Component line = Component.text(caster.getName() + " hit the jackpot.",
                            HexColors.AURUM);
                    for (Player nearby : caster.getWorld().getPlayers()) {
                        if (nearby.getLocation().distanceSquared(at) <= 64 * 64) {
                            nearby.sendMessage(line);
                        }
                    }
                }
            }
            case PAIR -> {
                int seconds = integer("jackpot", "buff-seconds", JACKPOT_BUFF_SECONDS);
                caster.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH,
                        seconds * 20, 1, true, true, true));
                caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,
                        seconds * 20, 1, true, true, true));
                setCoin(caster, stake / 2);
                caster.sendMessage(Glyphs.statusLine("Jackpot", HexColors.AURUM,
                        Component.text("a pair, half back", NamedTextColor.GRAY)));
            }
            case BUST -> {
                double heal = num("jackpot", "consolation-heal", JACKPOT_CONSOLATION_HEAL);
                AttributeInstance maxAttr = caster.getAttribute(Attribute.MAX_HEALTH);
                double max = maxAttr == null ? 20.0 : maxAttr.getValue();
                caster.setHealth(Math.min(max, caster.getHealth() + heal));
                caster.sendMessage(Glyphs.statusLine("Jackpot", HexColors.AURUM,
                        Component.text("bust, the purse is gone", NamedTextColor.GRAY)));
            }
        }
    }

    // ==============================================================================================
    //  Passives: Interest, Gilded armour, piglin neutrality
    // ==============================================================================================

    private void touchCombat(UUID id) {
        lastCombat.put(id, System.currentTimeMillis());
    }

    /**
     * Grows a banked purse while out of combat.
     *
     * <p>This is what makes Spill hurt. Hoarding is the strongest play, so losing a hoard has to be
     * the strongest punishment. The minimum of +1 keeps a small purse from stalling at no growth.
     */
    private void tickInterest(Player player) {
        if (!featureOn("interest")) return;
        UUID id = player.getUniqueId();

        long idle = integer("interest", "out-of-combat-seconds", OUT_OF_COMBAT_SECONDS) * 1000L;
        if (System.currentTimeMillis() - lastCombat.getOrDefault(id, 0L) < idle) return;

        long interval = integer("interest", "interval-seconds", INTEREST_INTERVAL_SECONDS) * 1000L;
        if (System.currentTimeMillis() - lastInterest.getOrDefault(id, 0L) < interval) return;
        lastInterest.put(id, System.currentTimeMillis());

        int have = coinOf(id);
        if (have <= 0 || have >= coinMax()) return;

        int growth = Math.max(1, (int) Math.floor(have * num("interest", "rate", INTEREST_RATE)));
        setCoin(player, have + growth);
        safeVfx(() -> AbilitySounds.note(player, Sound.ENTITY_ITEM_PICKUP, 0.4f, 1.9f));
        player.sendActionBar(Component.text("+" + growth + " Coin interest", HexColors.AURUM));
    }

    /** Gold armour adds armour toughness while the weapon is held. */
    private void tickGildedArmour(Player player, boolean held) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.ARMOR_TOUGHNESS);
            if (inst == null) return;

            double wanted = held && hexOn() && featureOn("gilded")
                    ? goldPieces(player) * num("gilded", "toughness-per-piece", TOUGHNESS_PER_PIECE)
                    : 0.0;

            AttributeModifier existing = null;
            for (AttributeModifier m : inst.getModifiers()) {
                if (TOUGH_KEY.equals(m.getKey())) existing = m;
            }

            if (wanted <= 0) {
                if (existing != null) inst.removeModifier(existing);
                return;
            }
            if (existing != null) {
                if (Math.abs(existing.getAmount() - wanted) < 0.001) return;   // unchanged
                inst.removeModifier(existing);
            }
            inst.addModifier(new AttributeModifier(TOUGH_KEY, wanted,
                    AttributeModifier.Operation.ADD_NUMBER));
        } catch (Throwable ignored) {
            // Attribute differences must never break the pass.
        }
    }

    /** Piglins ignore the holder even without gold armour. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPiglinAnger(EntityTargetEvent event) {
        try {
            if (!(event.getEntity() instanceof PiglinAbstract)) return;
            if (!(event.getTarget() instanceof Player player)) return;
            if (!hexOn() || !featureOn("piglin_neutral")) return;
            if (!PassiveShare.or(carriesHex(player), player, "aurum")) return;
            event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum piglin neutrality failed", e);
        }
    }

    // ==============================================================================================
    //  Weighed Down (curse) and Hoarded
    // ==============================================================================================

    /**
     * Slows the holder in proportion to the purse.
     *
     * <p>Rewritten when Coin changes and refreshed twice a second by the pass, rather than every
     * tick: an attribute write is cheap but not free, and the value only moves when Coin does.
     *
     * <p>A {@code MULTIPLY_SCALAR_1} modifier, so it scales whatever the player's base speed happens
     * to be instead of fighting other speed effects with a flat number.
     */
    private void refreshWeight(Player player) {
        try {
            AttributeInstance inst = player.getAttribute(Attribute.MOVEMENT_SPEED);
            if (inst == null) return;

            double wanted = 0.0;
            if (hexOn() && featureOn("weighed_down") && carriesHex(player)) {
                double maxSlow = num("weighed_down", "max-slow", MAX_SLOW);
                wanted = -maxSlow * (coinOf(player.getUniqueId()) / (double) coinMax());
            }

            Double applied = appliedSlow.get(player.getUniqueId());
            if (applied != null && Math.abs(applied - wanted) < 0.001) return;

            for (AttributeModifier m : inst.getModifiers()) {
                if (SLOW_KEY.equals(m.getKey())) inst.removeModifier(m);
            }
            if (wanted < -0.0005) {
                inst.addModifier(new AttributeModifier(SLOW_KEY, wanted,
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1));
                appliedSlow.put(player.getUniqueId(), wanted);
            } else {
                appliedSlow.remove(player.getUniqueId());
            }
        } catch (Throwable ignored) {
            // Attribute differences must never break the curse.
        }
    }

    /** Strips both of this hex's attribute modifiers from a player. */
    private void stripModifiers(Player player) {
        try {
            AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) {
                for (AttributeModifier m : speed.getModifiers()) {
                    if (SLOW_KEY.equals(m.getKey())) speed.removeModifier(m);
                }
            }
            AttributeInstance tough = player.getAttribute(Attribute.ARMOR_TOUGHNESS);
            if (tough != null) {
                for (AttributeModifier m : tough.getModifiers()) {
                    if (TOUGH_KEY.equals(m.getKey())) tough.removeModifier(m);
                }
            }
        } catch (Throwable ignored) {
        }
        appliedSlow.remove(player.getUniqueId());
    }

    /**
     * Hoarded: the weapon cannot be stowed in an ender chest.
     *
     * <p>Four ways in, so four handlers: a click, a shift-click, a drag and a hopper. Blocking only
     * the click leaves the other three open, which turns a drawback into a formality.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnderClick(InventoryClickEvent event) {
        try {
            if (!hexOn() || !flag("weighed_down", "hoarded", true)) return;
            if (event.getInventory().getType() != InventoryType.ENDER_CHEST) return;

            boolean placing = event.getClickedInventory() != null
                    && event.getClickedInventory().getType() == InventoryType.ENDER_CHEST
                    && isAurumHexed(event.getCursor());
            boolean shifting = event.isShiftClick() && isAurumHexed(event.getCurrentItem());

            if (placing || shifting) refuseHoard(event.getWhoClicked(), event::setCancelled);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum hoard-block (click) failed", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnderDrag(InventoryDragEvent event) {
        try {
            if (!hexOn() || !flag("weighed_down", "hoarded", true)) return;
            if (event.getInventory().getType() != InventoryType.ENDER_CHEST) return;
            for (ItemStack stack : event.getNewItems().values()) {
                if (isAurumHexed(stack)) {
                    refuseHoard(event.getWhoClicked(), event::setCancelled);
                    return;
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum hoard-block (drag) failed", e);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnderHopper(InventoryMoveItemEvent event) {
        try {
            if (!hexOn() || !flag("weighed_down", "hoarded", true)) return;
            if (event.getDestination().getType() != InventoryType.ENDER_CHEST) return;
            if (isAurumHexed(event.getItem())) event.setCancelled(true);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum hoard-block (hopper) failed", e);
        }
    }

    private void refuseHoard(org.bukkit.entity.HumanEntity who,
                             java.util.function.Consumer<Boolean> cancel) {
        cancel.accept(true);
        if (who instanceof Player player) {
            player.sendMessage(deny("it will not be put away"));
            safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_CHEST_LOCKED, 0.7f, 0.8f));
        }
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            passivePass++;
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    boolean held = holdsHex(player);
                    // The gold-armour toughness passive, which applies or reverses from this one
                    // boolean. Its Coin half is a resource multiplier and is inert for a borrower,
                    // because Coin GAIN is not a passive and their purse never fills.
                    tickGildedArmour(player, PassiveShare.or(held, player, "aurum"));

                    // Once a second for the curse: it only moves when Coin does, and a Coin change
                    // already refreshes it directly. This catches picking the weapon up or dropping it.
                    if (passivePass % 2 == 0) refreshWeight(player);

                    if (!held || !hexOn()) continue;
                    tickInterest(player);

                    // A heavy purse starts dripping gold off the weapon.
                    if (coinOf(player.getUniqueId()) >= coinMax() * 0.75 && passivePass % 3 == 0) {
                        safeVfx(() -> HexShapes.burst(player.getLocation().add(0, 1.0, 0),
                                HexPalette.AURUM, 2, 0.15, 0.01, VfxLevel.AMBIENT));
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Aurum passive pass failed for " + player.getName(), e);
                }
            }
        }, 10L, 10L);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Coin persists, so it is read back here rather than starting at zero.
        loadCoin(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // Flush the balance before dropping the mirror, so a quit never loses Coin.
        setCoin(player, coinOf(player.getUniqueId()));
        stripModifiers(player);
        clearPlayer(player.getUniqueId());
    }

    /**
     * Death does not empty the purse.
     *
     * <p>Spill already takes Coin during the fight that killed them, so charging again on death
     * would be the same loss twice.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID id = player.getUniqueId();
        clearGilded(id);
        releaseChains(id);
        repossessedUntil.remove(id);
        midasArms.remove(id);
        stripModifiers(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        // A volley and a spin are both anchored to where they started.
        endVolley(id);
        endSpin(id);
        midasArms.remove(id);
    }

    private void endVolley(UUID id) {
        AurumPelletSession volley = volleys.remove(id);
        if (volley != null) volley.end();
    }

    private void endSpin(UUID id) {
        AurumJackpotSession spin = spins.remove(id);
        if (spin != null) spin.end();   // resolves the already-rolled outcome before tearing down
    }

    /** Everything keyed to one player, except the persisted Coin. */
    public void clearPlayer(UUID id) {
        coin.remove(id);
        lastMobGain.remove(id);
        lastCombat.remove(id);
        lastInterest.remove(id);
        lastSneak.remove(id);
        midasArms.remove(id);
        repossessedUntil.remove(id);
        repossessImmuneUntil.remove(id);
        appliedSlow.remove(id);
        clearGilded(id);
        releaseChains(id);
        endVolley(id);
        endSpin(id);
    }

    /** Called from {@code AurumHex.onDisable()}. */
    public void shutdown() {
        try {
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }

            for (Player player : Bukkit.getOnlinePlayers()) {
                // Flush every balance: Coin is persistent state and a disable must not drop it.
                if (coin.containsKey(player.getUniqueId())) {
                    setCoin(player, coinOf(player.getUniqueId()));
                }
                // Attribute modifiers live in player data, so they must come off while the plugin
                // can still reach them.
                stripModifiers(player);
            }

            for (UUID id : new ArrayList<>(volleys.keySet())) endVolley(id);
            for (UUID id : new ArrayList<>(spins.keySet())) endSpin(id);
            for (UUID id : new ArrayList<>(gildedUntil.keySet())) clearGilded(id);
            for (UUID id : new ArrayList<>(repossessChains.keySet())) releaseChains(id);

            coin.clear();
            lastMobGain.clear();
            lastCombat.clear();
            lastInterest.clear();
            lastSneak.clear();
            midasArms.clear();
            gildedUntil.clear();
            gildedShells.clear();
            repossessedUntil.clear();
            repossessImmuneUntil.clear();
            appliedSlow.clear();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aurum shutdown failed", e);
        }
    }
}
