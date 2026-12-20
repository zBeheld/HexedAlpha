package me.Beheld.hexedAlpha.VoraxHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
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
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Vorax, "The Maw": feed it items and it gains their properties.
 *
 * <p>Your inventory is your build. The stomach holds up to three item types and lives on the
 * <b>weapon</b>, so handing the axe to someone else hands over what you fed it.
 *
 * <p>The curse is the other half of the identity: an empty Maw eventually eats your blocks, and
 * failing that, you. It only ever eats from a whitelist of common stone and dirt, never your gear.
 */
public class VoraxHexListener implements Listener {

    /** Marks an axe the Vorax hex has been forged onto. */
    public static final NamespacedKey hasVoraxHexKey = new NamespacedKey("hexed", "has_vorax_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long FEED_COOLDOWN_MS = 3_000;
    public static final long REGURGITATE_COOLDOWN_MS = 30_000;
    public static final long GORGE_COOLDOWN_MS = 90_000;

    // --- Stomach ---
    private static final int MAX_TYPES = 3;
    /** Per type, not in total. A full stack per Feed against 128 is four feeds to fill one slot. */
    private static final int MAX_CHARGES = 128;

    // --- Feed ---
    private static final int FEED_AMOUNT = 64;

    // --- Regurgitate ---
    private static final double REGURGITATE_RANGE = 24.0;
    /**
     * How long every Maw ability is locked after the TNT.
     *
     * <p>Fifteen minutes, and it is the price of borrowing another hex's strongest cast. Applied to
     * Feed and Gorge as well as to Regurgitate, so the Maw is genuinely out of action rather than
     * merely unable to spit again.
     */
    private static final int BREAK_COOLDOWN_SECONDS = 900;

    // --- Gorge ---
    private static final int GORGE_SECONDS = 6;
    private static final double GORGE_DAMAGE_PER_TYPE = 0.10;

    // --- Scavenger ---
    private static final int SCAVENGER_CHARGES = 2;

    // --- Compost ---
    private static final int ITEMS_PER_BONEMEAL = 7;
    private static final List<String> COMPOST_JUNK = List.of(
            "WHEAT_SEEDS", "BEETROOT_SEEDS", "MELON_SEEDS", "PUMPKIN_SEEDS", "POISONOUS_POTATO",
            "KELP", "DEAD_BUSH", "SHORT_GRASS");

    // --- Hunger (curse) ---
    private static final int STARVE_MINUTES = 10;
    private static final double STARVE_DAMAGE = 4.0;
    private static final int STARVE_WARN_SECONDS = 60;
    /**
     * What a starving Maw is allowed to eat.
     *
     * <p>A deliberately boring list. The curse has to bite without ever being the reason someone
     * loses their gear, so it only ever takes common stone and dirt.
     */
    private static final List<String> STARVE_BLOCKS = List.of(
            "DIRT", "COBBLESTONE", "COBBLED_DEEPSLATE", "NETHERRACK", "GRAVEL", "SAND",
            "ANDESITE", "DIORITE", "GRANITE", "TUFF");

    private static final long DOUBLE_SNEAK_MS = 400;

    private static VoraxHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** When each player last tapped sneak, for the double-sneak gesture. */
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    /** Running melee hit count per holder, for the every-third-hit entries. */
    private final Map<UUID, Integer> hitCount = new HashMap<>();
    /** Holders mid-Gorge, and when it ends. */
    private final Map<UUID, Long> gorgeUntil = new HashMap<>();
    /** Holders already warned that the Maw is about to starve, so the warning fires once. */
    private final Map<UUID, Long> starveWarned = new HashMap<>();

    private BukkitTask passiveTask;

    public VoraxHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startPassiveTask();
    }

    public static VoraxHexListener getInstance() {
        return instance;
    }

    public static boolean isVoraxHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasVoraxHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isVoraxHexed(player.getInventory().getItemInMainHand());
    }

    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isVoraxHexed(item)) return true;
        }
        return isVoraxHexed(player.getInventory().getItemInOffHand());
    }

    /** @return the held Vorax axe, or {@code null}. The stomach lives on this item. */
    private static ItemStack heldWeapon(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        return isVoraxHexed(main) ? main : null;
    }

    /** @return the carried Vorax axe wherever it is, for the curse and the compost counter. */
    private static ItemStack carriedWeapon(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (isVoraxHexed(main)) return main;
        ItemStack off = player.getInventory().getItemInOffHand();
        if (isVoraxHexed(off)) return off;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isVoraxHexed(item)) return item;
        }
        return null;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("vorax");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("vorax")) return false;
        return cfg.flag("vorax", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("vorax", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("vorax", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("vorax", ability, def);
    }

    private List<String> stringList(String ability, String key, List<String> def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        List<String> configured = cfg.stringList("vorax", ability, key, def);
        return configured == null || configured.isEmpty() ? def : configured;
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Maw", HexColors.VORAX,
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
            plugin.getLogger().warning("Vorax VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        // Another hex may interdict this cast (Persona's Hush). Only catalogued
        // ability keys are gated, so internal guarded(...) steps pass through.
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vorax feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Action bar
    // ==============================================================================================

    /**
     * The stomach readout: up to three types with their charges.
     *
     * <p>Not a meter: three independent counts cannot be a single bar, and which types are loaded
     * matters more than how full they are. Carries no font, so it rides the slot line.
     */
    public Component buildStomachIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        ItemStack weapon = heldWeapon(player);
        if (weapon == null) return Component.empty();

        Map<Material, Integer> stomach = VoraxStomach.read(weapon);
        if (stomach.isEmpty()) {
            return Component.text("Maw empty", NamedTextColor.DARK_GRAY);
        }

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Material, Integer> e : stomach.entrySet()) {
            if (sb.length() > 0) sb.append("  ");
            sb.append(VoraxStomach.fullName(e.getKey())).append(' ').append(e.getValue());
        }
        Component line = Component.text(sb.toString(), HexColors.VORAX);

        if (isGorging(player.getUniqueId())) {
            line = line.append(Component.text("  GORGE", NamedTextColor.RED));
        }
        return line;
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> spits, <b>sneak + F</b> feeds. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("feed", player, () -> castFeed(player));
        } else {
            guarded("regurgitate", player, () -> castRegurgitate(player));
        }
    }

    /** Double sneak gorges. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("gorge", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("gorge", player, () -> castGorge(player));
    }

    // ==============================================================================================
    //  Feed
    // ==============================================================================================

    private void castFeed(Player caster) {
        if (!featureOn("feed")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "feed")) {
            AbilityFeedback.denyCooldown(caster, "The Maw", "feed",
                    cooldowns.remainingSeconds(caster, "feed"));
            return;
        }

        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        ItemStack offHand = caster.getInventory().getItemInOffHand();
        if (offHand == null || offHand.getType() == Material.AIR) {
            caster.sendMessage(deny("hold something in your off hand to feed it"));
            return;   // no cooldown started
        }
        // `stomach.enabled` had been a live-looking setting that configured nothing since the hex
        // was written. It now means what it looks like: with the stomach off, the Maw swallows
        // nothing, so Feed refuses and the rest of the hex reads an empty stomach.
        if (!featureOn("stomach")) {
            caster.sendMessage(deny("it will not swallow"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "feed"));
            return;
        }

        Material type = offHand.getType();
        if (!VoraxFeedTable.accepts(type)) {
            caster.sendMessage(deny("it will not eat that"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "feed"));
            return;
        }

        int want = integer("feed", "feed-amount", FEED_AMOUNT);
        int eaten = Math.min(want, offHand.getAmount());
        if (eaten <= 0) return;

        if (cooldowns != null) {
            cooldowns.start(caster, "feed", cooldownMs("feed", FEED_COOLDOWN_MS));
        }

        Material evicted = VoraxStomach.feed(weapon, type, eaten,
                integer("stomach", "max-types", MAX_TYPES),
                integer("stomach", "max-charges", MAX_CHARGES));

        offHand.setAmount(offHand.getAmount() - eaten);
        caster.getInventory().setItemInOffHand(offHand.getAmount() <= 0 ? null : offHand);
        starveWarned.remove(caster.getUniqueId());

        final Material shown = type;
        safeVfx(() -> {
            // The item being eaten is the readable part: cracks of the actual material.
            caster.getWorld().spawnParticle(Particle.ITEM,
                    caster.getEyeLocation(), 14, 0.25, 0.25, 0.25, 0.05,
                    new ItemStack(shown));
            AbilitySounds.note(caster, Sound.ENTITY_GENERIC_EAT, 1.0f, 0.7f);
            AbilitySounds.note(caster, Sound.ENTITY_PLAYER_BURP, 0.7f, 0.8f);
        });

        // Built from components rather than concatenated, so what the player reads is the item's
        // own translated name rather than a word chopped out of the enum.
        Component msg = Component.text("ate " + eaten + " ", NamedTextColor.GRAY)
                .append(VoraxStomach.displayName(type).color(NamedTextColor.GRAY));
        if (evicted != null) {
            msg = msg.append(Component.text(", digested ", NamedTextColor.DARK_GRAY))
                    .append(VoraxStomach.displayName(evicted).color(NamedTextColor.DARK_GRAY));
        }
        caster.sendMessage(Glyphs.statusLine("Feed", HexColors.VORAX, msg));
    }

    // ==============================================================================================
    //  Regurgitate
    // ==============================================================================================

    /**
     * Brings the most recent regurgitatable meal back up.
     *
     * <p><b>Six meals have a regurgitation; the other thirteen are on-hit only.</b> So this walks the
     * stomach newest-first looking for one that can come up <i>and</i> is paid for, rather than
     * taking the newest meal and refusing if it happens to be one of the thirteen. "Most recently
     * fed" has to mean the most recent one this ability can actually use, or a stack of rotten flesh
     * would silently disarm it.
     *
     * <p><b>Nothing is spent and no cooldown starts unless something was fired.</b> The effects reach
     * into two other hexes and into the world, so any of them can decline, and the charges are only
     * taken once one has not.
     */
    private void castRegurgitate(Player caster) {
        if (!featureOn("regurgitate")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "regurgitate")) {
            AbilityFeedback.denyCooldown(caster, "The Maw", "regurgitate",
                    cooldowns.remainingSeconds(caster, "regurgitate"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        // types() is oldest first, so newest first is the reverse of it.
        Map<Material, Integer> stomach = VoraxStomach.read(weapon);
        List<Material> newestFirst = new ArrayList<>(VoraxStomach.types(weapon));
        java.util.Collections.reverse(newestFirst);

        Material type = null;
        int cost = 0;
        for (Material candidate : newestFirst) {
            if (!VoraxRegurgitate.canBringUp(candidate)) continue;
            int need = VoraxRegurgitate.cost(candidate);
            if (stomach.getOrDefault(candidate, 0) < need) continue;
            type = candidate;
            cost = need;
            break;
        }
        if (type == null) {
            caster.sendMessage(deny("nothing to bring up"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "regurgitate"));
            return;   // no cooldown started
        }

        if (!VoraxRegurgitate.fire(plugin, caster, type, this::isEnemy)) {
            caster.sendMessage(deny("it would not come up"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "regurgitate"));
            return;   // nothing spent either
        }
        VoraxStomach.spend(weapon, type, cost);

        if (cooldowns != null) {
            cooldowns.start(caster, "regurgitate", cooldownMs("regurgitate", REGURGITATE_COOLDOWN_MS));
        }
        // After the cooldown, so the fifteen minutes overwrite the thirty seconds and not the other
        // way round.
        if (type == Material.TNT) crackTheMaw(caster);

        final Material brought = type;
        final int spent = cost;
        safeVfx(() -> {
            caster.getWorld().spawnParticle(Particle.ITEM, caster.getEyeLocation(), 10,
                    0.2, 0.2, 0.2, 0.06, new ItemStack(brought));
            AbilitySounds.note(caster, Sound.ENTITY_PLAYER_BURP, 1.0f, 0.5f);
        });
        caster.sendMessage(Glyphs.statusLine("Regurgitate", HexColors.VORAX,
                Component.text("brought up ", NamedTextColor.GRAY)
                        .append(VoraxStomach.displayName(brought).color(NamedTextColor.GRAY))
                        .append(Component.text(" (" + spent + ")", NamedTextColor.DARK_GRAY))));
    }

    /**
     * The Maw cracks: every one of its abilities locked for fifteen minutes.
     *
     * <p>Feed and Gorge are locked as well as Regurgitate, which is the point: the hex is out of
     * action rather than merely unable to spit again. Borrowing another hex's strongest cast should
     * cost more than a cooldown on the ability that borrowed it.
     */
    private void crackTheMaw(Player caster) {
        int seconds = (int) Math.round(
                num("regurgitate", "tnt.break-cooldown-seconds", BREAK_COOLDOWN_SECONDS));
        if (seconds <= 0 || cooldowns == null) return;

        long ms = seconds * 1000L;
        for (String ability : new String[]{"feed", "regurgitate", "gorge"}) {
            cooldowns.start(caster, ability, ms);
        }
        caster.sendMessage(Glyphs.statusLine("The Maw", HexColors.VORAX,
                Component.text("has cracked: nothing for " + Math.max(1, seconds / 60) + " minutes",
                        NamedTextColor.RED)));
        safeVfx(() -> {
            caster.getWorld().spawnParticle(Particle.BLOCK, caster.getEyeLocation(), 26,
                    0.35, 0.35, 0.35, 0.0, Material.BONE_BLOCK.createBlockData());
            AbilitySounds.note(caster, Sound.BLOCK_BONE_BLOCK_BREAK, 1.0f, 0.5f);
            AbilitySounds.note(caster, Sound.ENTITY_SKELETON_DEATH, 0.8f, 0.5f);
        });
    }

    /**
     * Milk ends a dripstone bleed.
     *
     * <p>Needed explicitly: the bleed is a session rather than a potion effect, so vanilla's own
     * "milk clears your effects" does not touch it. {@code milk-cures} switches this off, in which
     * case the bleed is genuinely uncurable and the config comment says so.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrinkMilk(org.bukkit.event.player.PlayerItemConsumeEvent event) {
        try {
            if (event.getItem().getType() != Material.MILK_BUCKET) return;
            if (!VoraxRegurgitate.milkCures()) return;
            VoraxDripstoneSession.cure(event.getPlayer().getUniqueId());
        } catch (Exception ignored) {
            // Drinking milk must never fail because of this.
        }
    }

    // ==============================================================================================
    //  Gorge
    // ==============================================================================================

    private void castGorge(Player caster) {
        if (!featureOn("gorge")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "gorge")) {
            AbilityFeedback.denyCooldown(caster, "The Maw", "gorge",
                    cooldowns.remainingSeconds(caster, "gorge"));
            return;
        }

        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        int types = VoraxStomach.types(weapon).size();
        if (types <= 0) {
            caster.sendMessage(deny("nothing in the Maw to gorge on"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "gorge"));
            return;   // no cooldown started
        }

        int seconds = integer("gorge", "duration-seconds", GORGE_SECONDS);
        if (cooldowns != null) {
            cooldowns.start(caster, "gorge", cooldownMs("gorge", GORGE_COOLDOWN_MS));
        }

        UUID id = caster.getUniqueId();
        gorgeUntil.put(id, System.currentTimeMillis() + seconds * 1000L);

        safeVfx(() -> {
            HexShapes.shockwave(caster.getLocation(), 3.0, 12, HexPalette.VORAX,
                    VfxLevel.MAJOR, id);
            AbilitySounds.note(caster, Sound.ENTITY_RAVAGER_ROAR, 1.0f, 0.6f);
        });

        caster.sendMessage(Glyphs.statusLine("Gorge", HexColors.VORAX,
                Component.text(types + " types, +" + Math.round(types * 100
                        * num("gorge", "damage-per-type", GORGE_DAMAGE_PER_TYPE))
                        + "% for " + seconds + "s", NamedTextColor.GRAY)));

        Bukkit.getScheduler().runTaskLater(plugin, () -> endGorge(id), seconds * 20L);
    }

    private boolean isGorging(UUID id) {
        Long until = gorgeUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            gorgeUntil.remove(id);
            return false;
        }
        return true;
    }

    /** Ends a Gorge and empties the stomach, which is its whole cost. */
    private void endGorge(UUID id) {
        if (gorgeUntil.remove(id) == null) return;
        Player player = Bukkit.getPlayer(id);
        if (player == null) return;

        ItemStack weapon = carriedWeapon(player);
        if (weapon != null) VoraxStomach.clear(weapon);

        safeVfx(() -> {
            HexShapes.burst(player.getLocation().add(0, 1, 0), HexPalette.VORAX, 18, 0.4, 0.08,
                    VfxLevel.CAST);
            AbilitySounds.note(player, Sound.ENTITY_PLAYER_BURP, 1.0f, 0.4f);
        });
        player.sendMessage(deny("the Maw is empty again"));
    }

    // ==============================================================================================
    //  Melee: the stomach's on-hit effects
    // ==============================================================================================

    /**
     * Applies every stored type's effect, and spends a charge of each.
     *
     * <p>During a Gorge nothing is spent: that is what the ability buys, and emptying the stomach at
     * the end is the bill.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getDamager() instanceof Player player)) return;
            if (!holdsHex(player) || !hexOn()) return;

            EntityDamageEvent.DamageCause cause = event.getCause();
            if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                return;
            }
            if (!(event.getEntity() instanceof LivingEntity victim)) return;

            ItemStack weapon = heldWeapon(player);
            if (weapon == null) return;

            UUID id = player.getUniqueId();
            boolean gorging = isGorging(id);

            List<Material> applied = gorging
                    ? VoraxStomach.types(weapon)
                    : VoraxStomach.spendOneFromEach(weapon);
            if (applied.isEmpty()) return;

            int hits = hitCount.merge(id, 1, Integer::sum);

            // Flat bonuses first, so they are part of the damage the victim actually takes.
            double bonus = 0.0;
            for (Material type : applied) {
                bonus += VoraxFeedTable.bonusDamage(type, victim);
            }
            if (gorging) {
                int distinct = VoraxStomach.types(weapon).size();
                bonus += event.getDamage() * distinct
                        * num("gorge", "damage-per-type", GORGE_DAMAGE_PER_TYPE);
            }
            if (bonus > 0) event.setDamage(event.getDamage() + bonus);

            for (Material type : applied) {
                final Material t = type;
                guarded("vorax-onhit", player,
                        () -> VoraxFeedTable.applyOnHit(plugin, player, victim, t, hits));
            }

            safeVfx(() -> player.getWorld().spawnParticle(Particle.ITEM,
                    victim.getLocation().add(0, 1, 0), 6, 0.2, 0.2, 0.2, 0.05,
                    new ItemStack(applied.get(applied.size() - 1))));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Vorax on-hit failed", e);
        }
    }

    // ==============================================================================================
    //  Scavenger
    // ==============================================================================================

    /** Each kill tops up every stored type. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        try {
            Player killer = event.getEntity().getKiller();
            if (killer == null || !holdsHex(killer) || !hexOn()) return;
            if (!featureOn("scavenger")) return;

            ItemStack weapon = heldWeapon(killer);
            if (weapon == null || VoraxStomach.isEmpty(weapon)) return;

            VoraxStomach.refillAll(weapon,
                    integer("scavenger", "charges-per-kill", SCAVENGER_CHARGES),
                    integer("stomach", "max-charges", MAX_CHARGES));
            safeVfx(() -> AbilitySounds.note(killer, Sound.ENTITY_GENERIC_EAT, 0.5f, 1.4f));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Vorax 'scavenger' failed", e);
        }
    }

    // ==============================================================================================
    //  Compost
    // ==============================================================================================

    /**
     * Turns junk pickups into bone meal.
     *
     * <p>The remainder is kept on the weapon rather than rounded away, so picking up seeds across
     * several trips still eventually pays out.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        try {
            if (!(event.getEntity() instanceof Player player)) return;
            if (!carriesHex(player) || !hexOn() || !featureOn("compost")) return;

            Material type = event.getItem().getItemStack().getType();
            if (!stringList("compost", "junk", COMPOST_JUNK).contains(type.name())) return;

            ItemStack weapon = carriedWeapon(player);
            if (weapon == null) return;

            int amount = event.getItem().getItemStack().getAmount();
            event.setCancelled(true);
            event.getItem().remove();

            int per = Math.max(1, integer("compost", "items-per-bonemeal", ITEMS_PER_BONEMEAL));
            int total = VoraxStomach.compost(weapon) + amount;
            int meal = total / per;
            VoraxStomach.setCompost(weapon, total % per);

            if (meal > 0) {
                Map<Integer, ItemStack> leftover = player.getInventory()
                        .addItem(new ItemStack(Material.BONE_MEAL, meal));
                for (ItemStack drop : leftover.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), drop);
                }
                safeVfx(() -> AbilitySounds.note(player, Sound.ITEM_BONE_MEAL_USE, 0.6f, 1.2f));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Vorax 'compost' failed", e);
        }
    }

    // ==============================================================================================
    //  Hunger (curse)
    // ==============================================================================================

    /**
     * An empty Maw eventually eats something of yours.
     *
     * <p>Warned a minute in advance, because a curse that takes a stack with no notice is
     * indistinguishable from a bug. It only ever eats from the whitelist, and if you are carrying
     * none of it, it takes the damage out of you instead.
     */
    private void tickHunger(Player player) {
        if (!featureOn("hunger")) return;
        ItemStack weapon = carriedWeapon(player);
        if (weapon == null) return;
        if (!VoraxStomach.isEmpty(weapon)) {
            starveWarned.remove(player.getUniqueId());
            return;
        }

        long lastFed = VoraxStomach.lastFed(weapon);
        if (lastFed <= 0) {
            // Never fed: start the clock now rather than starving instantly on a fresh weapon.
            VoraxStomach.touchFed(weapon);
            return;
        }

        long starveMs = integer("hunger", "starve-minutes", STARVE_MINUTES) * 60_000L;
        long elapsed = System.currentTimeMillis() - lastFed;
        long warnMs = starveMs - integer("hunger", "warn-seconds", STARVE_WARN_SECONDS) * 1000L;

        UUID id = player.getUniqueId();
        if (elapsed >= warnMs && elapsed < starveMs) {
            if (!starveWarned.containsKey(id)) {
                starveWarned.put(id, System.currentTimeMillis());
                player.sendMessage(deny("the Maw is starving, feed it"));
                safeVfx(() -> AbilitySounds.note(player, Sound.ENTITY_RAVAGER_AMBIENT, 0.7f, 0.5f));
            }
            return;
        }
        if (elapsed < starveMs) return;

        // Time is up. Reset the clock first, so a failure below cannot make it starve every pass.
        VoraxStomach.touchFed(weapon);
        starveWarned.remove(id);

        List<String> allowed = stringList("hunger", "blocks", STARVE_BLOCKS);
        List<Integer> candidates = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.getAmount() <= 0) continue;
            if (allowed.contains(stack.getType().name())) candidates.add(i);
        }

        if (candidates.isEmpty()) {
            Combat.trueDamageSelf(player, num("hunger", "starve-damage", STARVE_DAMAGE));
            safeVfx(() -> AbilitySounds.note(player, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.4f));
            player.sendMessage(deny("with nothing to eat, it ate from you"));
            return;
        }

        int slot = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        ItemStack eaten = contents[slot];
        Material eatenType = eaten.getType();
        player.getInventory().setItem(slot, null);

        safeVfx(() -> {
            player.getWorld().spawnParticle(Particle.ITEM, player.getEyeLocation(), 16,
                    0.3, 0.3, 0.3, 0.06, new ItemStack(eatenType));
            AbilitySounds.note(player, Sound.ENTITY_GENERIC_EAT, 1.0f, 0.5f);
        });
        player.sendMessage(Glyphs.statusLine("The Maw", HexColors.VORAX,
                Component.text("it ate your ", NamedTextColor.GRAY)
                        .append(VoraxStomach.displayName(eatenType).color(NamedTextColor.GRAY))));
    }

    // ==============================================================================================
    //  The passive pass
    // ==============================================================================================

    private void startPassiveTask() {
        passiveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    if (!carriesHex(player) || !hexOn()) continue;
                    tickHunger(player);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Vorax passive pass failed for " + player.getName(), e);
                }
            }
        }, 100L, 100L);   // every 5s; the starvation clock is measured in minutes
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
        // The stomach rides the weapon, so it survives death with the item. Only session state goes.
        clearPlayer(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // Nothing of this hex's travels between worlds any more: the regurgitations are instant, and
        // a dripstone bleed is cured by its own session when the victim leaves.
        VoraxDripstoneSession.cure(event.getPlayer().getUniqueId());
    }

    /** Everything keyed to one player. The stomach is on the weapon and is not touched. */
    public void clearPlayer(UUID id) {
        lastSneak.remove(id);
        hitCount.remove(id);
        gorgeUntil.remove(id);
        starveWarned.remove(id);
        VoraxDripstoneSession.cure(id);
    }

    /** Called from {@code VoraxHex.onDisable()}. */
    public void shutdown() {
        try {
            if (passiveTask != null) {
                passiveTask.cancel();
                passiveTask = null;
            }
            // Every bleed on the server, not just this player's: they are sessions with their own
            // tasks, and one left running after a reload would keep damaging someone with no hex in
            // sight to explain it.
            VoraxDripstoneSession.cureAll();
            lastSneak.clear();
            hitCount.clear();
            gorgeUntil.clear();
            starveWarned.clear();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Vorax shutdown failed", e);
        }
    }
}
