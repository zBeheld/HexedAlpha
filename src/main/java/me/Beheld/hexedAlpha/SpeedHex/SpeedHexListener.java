package me.Beheld.hexedAlpha.SpeedHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Concealment;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@SuppressWarnings("deprecation") // Registry.ENCHANTMENT lookup is the version-stable way to fetch enchants
public class SpeedHexListener implements Listener {

    public static final NamespacedKey hasSpeedHexKey =
            new NamespacedKey("hexed", "hasspeedhex");

    // Marks boots whose Depth Strider / Soul Speed were granted by the hex,
    // so we only ever strip enchants we added ourselves.
    public static final NamespacedKey speedBootsKey =
            new NamespacedKey("hexed", "speed_hex_boots");

    private final JavaPlugin plugin;
    private final HashMap<UUID, Integer> dodgeCounters = new HashMap<>();
    private final Set<UUID> armedBackstab = new HashSet<>();
    private final Set<UUID> maxHealthDebuffed = new HashSet<>();
    private final Set<UUID> noFallDamage = new HashSet<>();
    /** Players inside a Ghost Mode window -> the epoch-millis it ends. */
    private final Map<UUID, Long> ghostUntil = new HashMap<>();
    /**
     * The scoreboard team each ghost belonged to before the cast, by team name. Captured so expiry
     * restores them precisely — dropping them to no team would eject them from another plugin's.
     */
    private final Map<UUID, String> ghostPreviousTeam = new HashMap<>();
    private final HashMap<UUID, Long> lastDashClick = new HashMap<>();
    // Passives
    private static final int SPEED_AMPLIFIER = 0; // Speed I
    private static final int DODGE_INTERVAL = 5; // dodge every 5th hit
    private static final int DEPTH_STRIDER_LEVEL = 3;
    private static final int SOUL_SPEED_LEVEL = 3;

    // Speed Dash
    public static final long DASH_COOLDOWN_MS = 30_000; // 30s
    private static final double DASH_FORWARD = 3.0; // ~30 blocks forward
    private static final double DASH_UP = 1.2;      // ~10 blocks up
    private static final int DASH_SPEED_TICKS = 5 * 20; // Speed V window
    private static final int DASH_SPEED_AMPLIFIER = 4; // Speed V
    private static final int DASH_NOFALL_TICKS = 15 * 20; // fall-damage immunity window after a dash

    // Ghost Mode: total concealment plus extreme mobility, on shift + swap-hands.
    public static final long GHOST_COOLDOWN_MS = 90_000; // 1m30s
    private static final int GHOST_DURATION_TICKS = 3 * 20;
    private static final int GHOST_SPEED_AMPLIFIER = 6; // Speed VII  (amplifier is level - 1)
    private static final int GHOST_JUMP_AMPLIFIER = 2;  // Jump Boost III
    /** The team used to suppress a ghost's nametag; created on demand, shared by every ghost. */
    private static final String GHOST_TEAM = "hexed_ghost";
    private static final long DASH_DOUBLE_CLICK_MS = 400; // window to register a double right-click

    // The dash / blink streak: a short palette-dust trail drawn along the travel direction.
    private static final int STREAK_POINTS = 12;
    private static final double STREAK_SPACING = 0.45;

    // Backstab
    public static final long BACKSTAB_COOLDOWN_MS = 30_000; // 30s
    private static final int BACKSTAB_RANGE = 20;
    // How far off the line of sight a candidate may sit and still count as "on the ray". Widened so
    // aim stays forgiving, but perpendicular distance is what ranks candidates, not raw proximity.
    private static final double BACKSTAB_RAY_RADIUS = 3.0;
    private static final int BACKSTAB_ARM_TICKS = 5 * 20;
    private static final double BACKSTAB_DAMAGE_MULT = 1.5;
    private static final int BACKSTAB_DEBUFF_TICKS = 5 * 20; // slowness + poison 5s

    // Weaknesses
    private static final int HUNGER_TICKS = 5 * 20; // 5 seconds
    private static final int HUNGER_AMPLIFIER = 1; // Hunger II
    private static final double REDUCED_MAX_HEALTH = 18.0; // 9 hearts
    private static final double DEFAULT_MAX_HEALTH = 20.0;

    // Thin white speed-line dust (small scale) layered into the wind trails, SVM-style.
    private static final Particle.DustOptions WHITE_LINE =
            new Particle.DustOptions(Color.fromRGB(240, 248, 255), 0.2f);

    private static final Enchantment DEPTH_STRIDER =
            Registry.ENCHANTMENT.get(NamespacedKey.minecraft("depth_strider"));
    private static final Enchantment SOUL_SPEED =
            Registry.ENCHANTMENT.get(NamespacedKey.minecraft("soul_speed"));

    /** The scout kit: Step Assist and Wayfarer. */
    private final ScoutPassives scout;

    public SpeedHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        this.scout = new ScoutPassives(plugin, this);
        sweepLeakedGhosts();
        // Strips attribute modifiers left behind by a crash, before anything re-applies them.
        scout.sweepOnEnable(plugin.getServer());
        startPassiveTask();
    }

    /** Strips every scout modifier. Called from {@link SpeedHex#onDisable()}. */
    public void clearScoutPassives() {
        scout.clearAll();
    }

    /** The live listener instance, for {@link SpeedHex#onDisable()}. */
    private static SpeedHexListener instance;

    public static SpeedHexListener getInstance() {
        return instance;
    }

    public static boolean isSpeedHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasSpeedHexKey, PersistentDataType.BOOLEAN);
    }

    private boolean hasSpeedHexInInventory(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (isSpeedHexed(item)) return true;
        }
        return false;
    }

    // --- Passives: Speed I, boot enchants, and the 9-heart weakness ---

    private void startPassiveTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean holding = isSpeedHexed(player.getInventory().getItemInMainHand());
                // The passives, borrowers included. `holding` stays the strict answer because the
                // nine-heart weakness at the bottom of this pass is the curse.
                boolean passives = PassiveShare.or(holding, player, "speed");

                if (passives) {
                    // Skip the Speed I passive while Ghost Mode owns the effect: re-applying it here
                    // would overwrite Speed VII within a tick and the ability would appear to do
                    // nothing. One owner at a time — Ghost Mode does not re-apply its own effect.
                    if (!isGhost(player.getUniqueId())) {
                        player.addPotionEffect(new PotionEffect(
                                PotionEffectType.SPEED, 60, SPEED_AMPLIFIER, false, false, true));
                    }
                    applyBootEnchants(player);

                    // Wind shimmer swirling around the wielder's feet — suppressed entirely during
                    // Ghost Mode. A trail of particles following an invisible player is a perfect
                    // position tracker and would defeat the whole ability. Real holders only: it
                    // says "this player has the blade out", which of a borrower is untrue.
                    if (holding && !isGhost(player.getUniqueId())) {
                        Location feet = player.getLocation();
                        spawnRing(feet, Particle.SMALL_GUST, 0.6, 3, 0.0);
                        player.getWorld().spawnParticle(Particle.END_ROD,
                                feet.clone().add(0, 0.3, 0), 1, 0.25, 0.4, 0.25, 0.005);
                    }
                } else {
                    clearBootEnchants(player);
                }

                // The scout kit rides this same pass. It is handed a boolean rather than checking
                // for itself, because a false value is its signal to STRIP its attribute modifiers,
                // not merely to skip a turn. That is also what undoes a borrower's wayfarer mount
                // bonus the moment their pact ends, by the same path a holder uses.
                scout.tick(player, passives);

                // The CURSE: the weapon makes you light and fragile, 9 hearts while it is carried.
                // Never shared, and never widened: a borrower is not carrying anything.
                updateMaxHealth(player, hasSpeedHexInInventory(player));
            }
        }, 0L, 20L); // refresh every second
    }

    private void applyBootEnchants(Player player) {
        ItemStack boots = player.getInventory().getBoots();
        if (boots == null || boots.getType() == Material.AIR) return;

        ItemMeta meta = boots.getItemMeta();
        if (meta == null) return;

        boolean changed = false;
        if (DEPTH_STRIDER != null && meta.getEnchantLevel(DEPTH_STRIDER) < DEPTH_STRIDER_LEVEL) {
            meta.addEnchant(DEPTH_STRIDER, DEPTH_STRIDER_LEVEL, true);
            changed = true;
        }
        if (SOUL_SPEED != null && meta.getEnchantLevel(SOUL_SPEED) < SOUL_SPEED_LEVEL) {
            meta.addEnchant(SOUL_SPEED, SOUL_SPEED_LEVEL, true);
            changed = true;
        }
        if (changed) {
            meta.getPersistentDataContainer().set(speedBootsKey, PersistentDataType.BOOLEAN, true);
            boots.setItemMeta(meta);
        }
    }

    private void clearBootEnchants(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null || !item.hasItemMeta()) continue;
            ItemMeta meta = item.getItemMeta();
            if (!meta.getPersistentDataContainer().has(speedBootsKey, PersistentDataType.BOOLEAN)) continue;

            if (DEPTH_STRIDER != null) meta.removeEnchant(DEPTH_STRIDER);
            if (SOUL_SPEED != null) meta.removeEnchant(SOUL_SPEED);
            meta.getPersistentDataContainer().remove(speedBootsKey);
            item.setItemMeta(meta);
        }
    }

    private void updateMaxHealth(Player player, boolean inInventory) {
        AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
        if (attr == null) return;

        UUID uuid = player.getUniqueId();
        if (inInventory) {
            if (attr.getBaseValue() != REDUCED_MAX_HEALTH) {
                attr.setBaseValue(REDUCED_MAX_HEALTH);
            }
            if (player.getHealth() > REDUCED_MAX_HEALTH) {
                player.setHealth(REDUCED_MAX_HEALTH);
            }
            maxHealthDebuffed.add(uuid);
        } else if (maxHealthDebuffed.remove(uuid)) {
            attr.setBaseValue(DEFAULT_MAX_HEALTH);
        }
    }

    // --- Passive: dodge every 5th incoming hit ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTakeHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!PassiveShare.or(isSpeedHexed(player.getInventory().getItemInMainHand()),
                player, "speed")) {
            return;
        }

        int count = dodgeCounters.merge(player.getUniqueId(), 1, Integer::sum);
        if (count % DODGE_INTERVAL != 0) return;

        // Dodge: negate the hit entirely.
        event.setCancelled(true);
        Location loc = player.getLocation().add(0, 1, 0);
        player.getWorld().spawnParticle(Particle.GUST, loc, 1, 0, 0, 0, 0);
        player.getWorld().spawnParticle(Particle.SWEEP_ATTACK, loc, 2, 0.3, 0.3, 0.3, 0);
        player.getWorld().spawnParticle(Particle.CLOUD, loc, 20, 0.4, 0.6, 0.4, 0.08);
        spawnRing(player.getLocation(), Particle.SMALL_GUST, 1.0, 12, 0.0);
        spawnRing(player.getLocation(), Particle.END_ROD, 0.8, 10, 0.02);
        AbilitySounds.note(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 1.6f);
        AbilitySounds.note(player.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 0.6f, 1.6f);
        player.sendActionBar(Component.text("Dodged!", NamedTextColor.AQUA, TextDecoration.BOLD));
    }

    // --- Backstab: empowered next hit after blinking behind the target ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBackstabHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (!isSpeedHexed(player.getInventory().getItemInMainHand())) return;
        if (!armedBackstab.remove(player.getUniqueId())) return;

        event.setDamage(event.getDamage() * BACKSTAB_DAMAGE_MULT);
        target.addPotionEffect(new PotionEffect(
                PotionEffectType.SLOWNESS, BACKSTAB_DEBUFF_TICKS, 1, false, false, true));
        target.addPotionEffect(new PotionEffect(
                PotionEffectType.POISON, BACKSTAB_DEBUFF_TICKS, 0, false, false, true));

        Location loc = target.getLocation().add(0, 1, 0);
        AbilitySounds.note(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 1.4f);
        AbilitySounds.note(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.9f, 1.2f);
        target.getWorld().spawnParticle(Particle.CRIT, loc, 35, 0.5, 0.6, 0.5, 0.4);
        target.getWorld().spawnParticle(Particle.ENCHANTED_HIT, loc, 25, 0.4, 0.5, 0.4, 0.2);
        target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, loc, 2, 0.3, 0.3, 0.3, 0);
        target.getWorld().spawnParticle(Particle.SMALL_GUST, loc, 4, 0.3, 0.4, 0.3, 0.0);
        target.getWorld().spawnParticle(Particle.DUST, loc, 12, 0.5, 0.6, 0.5, 0.0, WHITE_LINE);
        spawnRing(target.getLocation(), Particle.CRIT, 1.0, 14, 0.1);
        player.sendMessage(Component.text("Backstab!", NamedTextColor.DARK_AQUA, TextDecoration.BOLD));
    }

    // --- Active abilities ---

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (!HexConfig.get().isEnabled("speed")) return; // hex disabled in config

        // Sneak + double Right-click: Speed Dash
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            Player player = event.getPlayer();
            if (event.getHand() != EquipmentSlot.HAND) return; // ignore the off-hand duplicate event
            if (!player.isSneaking()) return;
            if (!isSpeedHexed(player.getInventory().getItemInMainHand())) return;

            // Require two right-clicks in quick succession so it isn't triggered by accident.
            UUID clicker = player.getUniqueId();
            long now = System.currentTimeMillis();
            if (now - lastDashClick.getOrDefault(clicker, 0L) > DASH_DOUBLE_CLICK_MS) {
                lastDashClick.put(clicker, now); // first click; wait for the second
                return;
            }
            lastDashClick.remove(clicker); // consume the double-click

            CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
            if (cooldowns.isActive(player, "speed_dash")) {
                AbilityFeedback.denyCooldown(player, "Speed Dash", "speed_dash", cooldowns.remainingSeconds(player, "speed_dash"));
                return;
            }

            cooldowns.start(player, "speed_dash", HexConfig.get().cooldownMs("speed", "speed_dash", DASH_COOLDOWN_MS));

            // Launch up and in the direction the player is facing.
            Vector dash = player.getEyeLocation().getDirection().normalize().multiply(DASH_FORWARD);
            dash.setY(DASH_UP);
            player.setVelocity(dash);

            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.SPEED, DASH_SPEED_TICKS, DASH_SPEED_AMPLIFIER, false, false, true));
            applyAbilityCost(player);

            // The dash carries you far and high, so cancel the fall it causes.
            UUID dasher = player.getUniqueId();
            noFallDamage.add(dasher);
            Bukkit.getScheduler().runTaskLater(plugin, () -> noFallDamage.remove(dasher), DASH_NOFALL_TICKS);
            startDashTrail(player);

            // Launch VFX: a palette cone opening along the dash line plus a ground shock ring, so
            // the takeoff reads from a distance and not just to the dasher.
            Location launch = player.getLocation();
            HexShapes.cone(launch, 1.1, 1.4, 16, HexPalette.SPEED, 1.1f);
            HexShapes.ring(launch, 1.6, 16, HexPalette.SPEED, 1.0f);
            HexShapes.helix(launch, 0.7, 2.0, 20, 2.0, HexPalette.SPEED, 0.9f);

            player.sendMessage(Component.text("Speed Dash!", NamedTextColor.AQUA, TextDecoration.BOLD));
            AbilitySounds.note(player, Sound.ITEM_TRIDENT_RIPTIDE_3, 1.0f, 1.2f);
            AbilitySounds.note(player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 1.5f);
            AbilitySounds.note(player, Sound.ENTITY_BREEZE_SHOOT, 1.0f, 1.2f);
            Location dashLoc = player.getLocation();
            player.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, dashLoc.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
            player.getWorld().spawnParticle(Particle.SWEEP_ATTACK, dashLoc.clone().add(0, 1, 0), 2, 0.3, 0.3, 0.3, 0);
            player.getWorld().spawnParticle(Particle.CLOUD, dashLoc.clone().add(0, 1, 0), 8, 0.4, 0.5, 0.4, 0.12);
            spawnRing(dashLoc, Particle.SMALL_GUST, 1.3, 18, 0.0);
            spawnHelix(dashLoc, Particle.END_ROD, 0.8, 2.2, 24, 2.0);
            // A speed-coloured streak along the dash line. VFX only — it never gates the ability.
            try {
                dashStreak(player.getLocation().clone().add(0, 1, 0), player.getLocation().getDirection());
            } catch (Exception ignored) {
                // VFX must never break the ability.
            }
        }

    }

    /** Both abilities leave the wielder hungry for a minute. */
    private void applyAbilityCost(Player player) {
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.HUNGER, HUNGER_TICKS, HUNGER_AMPLIFIER, false, true, true));
    }

    private String targetName(LivingEntity target) {
        return target instanceof Player p ? p.getName() : target.getType().name().toLowerCase();
    }

    /**
     * Picks the backstab target by marching along the player's line of sight rather than grabbing
     * whatever is nearest. Every candidate is scored by how far it sits off the aim ray (its
     * perpendicular distance), so the thing the player is actually pointing at wins.
     *
     * <p>Priority: <b>players always outrank mobs</b>. Among players, the one closest to the ray
     * wins (ties broken by distance to the caster). A mob is only chosen when no player is anywhere
     * near the ray. Mobs remain valid targets — this is a priority change, not a restriction.
     *
     * <p>Exclusions: self, dead/invalid entities, armor stands, and spectators are never targeted.
     */
    private LivingEntity findBackstabTarget(Player player) {
        Location eye = player.getEyeLocation();
        Vector look = eye.getDirection().normalize();

        LivingEntity bestPlayer = null, bestMob = null;
        double bestPlayerPerp = Double.MAX_VALUE, bestPlayerAlong = Double.MAX_VALUE;
        double bestMobPerp = Double.MAX_VALUE, bestMobAlong = Double.MAX_VALUE;

        for (Entity entity : player.getWorld().getNearbyEntities(
                eye, BACKSTAB_RANGE, BACKSTAB_RANGE, BACKSTAB_RANGE)) {
            if (entity.equals(player)) continue;
            if (!(entity instanceof LivingEntity living)) continue;
            if (living.isDead() || !living.isValid()) continue;
            if (living instanceof ArmorStand) continue;
            if (living instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) continue;
            if (!Trust.get().canHarm(player, living)) continue; // trusted players can't be backstab-targeted

            // Aim at the entity's mid-height so tall/short targets are judged from their center.
            Vector toEntity = living.getLocation().add(0, living.getHeight() * 0.5, 0)
                    .toVector().subtract(eye.toVector());
            double along = toEntity.dot(look);                 // projection onto the ray (~distance ahead)
            if (along <= 1.0E-4 || along > BACKSTAB_RANGE) continue; // behind the player or out of range

            // Perpendicular distance from the aim ray = how far off-aim the candidate is.
            double perp = toEntity.clone().subtract(look.clone().multiply(along)).length();
            if (perp > BACKSTAB_RAY_RADIUS) continue;          // not on the ray at all

            if (living instanceof Player) {
                if (perp < bestPlayerPerp || (perp == bestPlayerPerp && along < bestPlayerAlong)) {
                    bestPlayerPerp = perp; bestPlayerAlong = along; bestPlayer = living;
                }
            } else {
                if (perp < bestMobPerp || (perp == bestMobPerp && along < bestMobAlong)) {
                    bestMobPerp = perp; bestMobAlong = along; bestMob = living;
                }
            }
        }
        // Players always win when any is near the ray; otherwise fall back to the nearest mob.
        return bestPlayer != null ? bestPlayer : bestMob;
    }

    /** Cancels the fall damage caused by a recent Speed Dash. */
    @EventHandler(ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!noFallDamage.remove(player.getUniqueId())) return;

        event.setCancelled(true);
        Location land = player.getLocation();
        land.getWorld().spawnParticle(Particle.GUST, land.clone().add(0, 0.2, 0), 1, 0, 0, 0, 0);
        land.getWorld().spawnParticle(Particle.CLOUD, land, 25, 0.5, 0.1, 0.5, 0.08);
        spawnRing(land, Particle.SMALL_GUST, 1.0, 12, 0.0);
        AbilitySounds.note(player, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f, 1.8f);
    }

    /** Spawns an upward spiral of particles for a swirling launch effect. */
    private void spawnHelix(Location base, Particle particle, double radius, double height, int points, double turns) {
        for (int i = 0; i < points; i++) {
            double t = (double) i / points;
            double angle = turns * 2 * Math.PI * t;
            Location p = base.clone().add(Math.cos(angle) * radius, height * t, Math.sin(angle) * radius);
            base.getWorld().spawnParticle(particle, p, 1, 0, 0, 0, 0);
        }
    }

    /** Brief spiralling wind trail that streaks behind the player after a dash. */
    private void startDashTrail(Player player) {
        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (ticks[0] >= 16 || !player.isOnline()) {
                task.cancel();
                return;
            }
            // A dash trail that outlives the dash into a Ghost Mode cast would follow the invisible
            // player around. Kill it outright rather than pausing: the dash is over either way.
            if (isGhost(player.getUniqueId())) {
                task.cancel();
                return;
            }
            int t = ticks[0]++;
            Location loc = player.getLocation().add(0, 1, 0);
            // Twin spiral streamers trailing the dash — the shape that reads at speed, so it stays
            // every tick. The billowing CLOUD behind it was the smoke: down from 4/tick to 1 on
            // alternate ticks, which reads as a wisp instead of a fog bank.
            double angle = t * 0.9;
            for (int s = 0; s < 2; s++) {
                double a = angle + s * Math.PI;
                Location p = loc.clone().add(Math.cos(a) * 0.6, 0, Math.sin(a) * 0.6);
                player.getWorld().spawnParticle(Particle.END_ROD, p, 1, 0, 0, 0, 0);
            }
            if (t % 2 == 0) {
                player.getWorld().spawnParticle(Particle.CLOUD, loc, 1, 0.2, 0.3, 0.2, 0.01);
                player.getWorld().spawnParticle(Particle.DUST, loc, 1, 0.3, 0.3, 0.3, 0.0, WHITE_LINE);
            }
        }, 1L, 1L);
    }

    /**
     * The speed-coloured streak that sells a dash or a blink-away: a short trail of palette dust and
     * gust flecks running {@code direction} from {@code from}. Pure VFX — it damages nothing.
     */
    private void dashStreak(Location from, org.bukkit.util.Vector direction) {
        if (from.getWorld() == null) return;
        org.bukkit.util.Vector step = direction.clone().setY(0);
        if (step.lengthSquared() < 1.0E-6) step = new org.bukkit.util.Vector(0, 0, 1);
        step.normalize().multiply(STREAK_SPACING);
        Particle.DustTransition dust = HexPalette.SPEED.transition(1.1f);
        Location at = from.clone();
        for (int i = 0; i < STREAK_POINTS; i++) {
            at.add(step);
            from.getWorld().spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0.1, 0.1, 0.1, 0, dust);
            from.getWorld().spawnParticle(Particle.SMALL_GUST, at, 1, 0.1, 0.1, 0.1, 0.0);
        }
    }

    /** Spawns a ground-level ring of particles for shockwave-style pop. */
    private void spawnRing(Location center, Particle particle, double radius, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double angle = (2 * Math.PI * i) / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0.15, Math.sin(angle) * radius);
            center.getWorld().spawnParticle(particle, point, 1, 0, 0, 0, speed);
        }
    }

    /**
     * Blinks the caster behind their target and arms the follow-up strike.
     *
     * <p>Bound to the offhand swap (F) rather than a click: the caster has already reached the
     * gate in {@link #onSpeedSwap}, which has verified the weapon and consumed the swap.
     */
    private void castBackstab(Player player) {
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "backstab")) {
            AbilityFeedback.denyCooldown(player, "Backstab", "backstab", cooldowns.remainingSeconds(player, "backstab"));
            return;
        }

        // Ray-based, priority-aware target: players always outrank mobs.
        LivingEntity target = findBackstabTarget(player);
        if (target == null) {
            player.sendMessage(Component.text(
                    "No target to backstab!", NamedTextColor.RED));
            return;
        }

        cooldowns.start(player, "backstab", HexConfig.get().cooldownMs("speed", "backstab", BACKSTAB_COOLDOWN_MS));

        // Blink to a spot just behind the target, facing them.
        Location targetLoc = target.getLocation();
        Vector facing = targetLoc.getDirection().setY(0);
        if (facing.lengthSquared() < 1.0E-4) facing = new Vector(0, 0, 1);
        facing.normalize();

        Location origin = player.getLocation().clone();
        Location dest = targetLoc.clone().subtract(facing.multiply(1.2));
        dest.setDirection(targetLoc.toVector().subtract(dest.toVector()));
        player.teleport(dest);

        armedBackstab.add(player.getUniqueId());
        applyAbilityCost(player);

        player.sendMessage(Component.text(
                "You blink behind " + targetName(target) + "! Strike now.",
                NamedTextColor.DARK_AQUA));
        AbilitySounds.note(origin, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.3f);
        AbilitySounds.note(player, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.3f);
        AbilitySounds.note(player, Sound.ENTITY_PHANTOM_FLAP, 0.8f, 1.4f);
        // Vanish at the old spot...
        Location from = origin.clone().add(0, 1, 0);
        from.getWorld().spawnParticle(Particle.CLOUD, from, 25, 0.3, 0.5, 0.3, 0.06);
        from.getWorld().spawnParticle(Particle.PORTAL, from, 30, 0.3, 0.6, 0.3, 0.4);
        // Collapsing rings where they left, a dust line to where they land, and an arrival
        // burst — the blink now reads as a path rather than two unrelated puffs.
        HexShapes.collapsingRings(from, 1.4, 0, 1, HexPalette.SPEED);
        HexShapes.line(from, dest.clone().add(0, 1, 0), 18, HexPalette.SPEED, 0.8f);
        HexShapes.ring(dest, 1.0, 14, HexPalette.SPEED, 1.0f);
        HexShapes.sphere(dest.clone().add(0, 1, 0), 0.7, 14, HexPalette.SPEED, 0.9f);
        // A streak at the vanish point sells the blink-away. VFX only.
        try {
            dashStreak(from, origin.getDirection());
        } catch (Exception ignored) {
            // VFX must never break the ability.
        }
        // ...and reappear behind the target in a gust.
        Location to = player.getLocation().add(0, 1, 0);
        to.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, to, 1, 0, 0, 0, 0);
        to.getWorld().spawnParticle(Particle.SMALL_GUST, to, 6, 0.3, 0.5, 0.3, 0.0);
        spawnRing(player.getLocation(), Particle.END_ROD, 0.9, 14, 0.02);

        // Disarm if the player never lands the strike.
        UUID uuid = player.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (armedBackstab.remove(uuid)) {
                player.sendMessage(Component.text(
                        "Your backstab window closed.", NamedTextColor.GRAY));
            }
        }, BACKSTAB_ARM_TICKS);
    }

    // --- Offhand swap (F): Backstab, or Ghost Mode when sneaking ---

    /**
     * The weapon's offhand key drives both of its swap abilities: <b>F</b> alone blinks behind a
     * target (Backstab), <b>sneak + F</b> vanishes (Ghost Mode).
     *
     * <p>The swap is cancelled for any speed-weapon holder either way, so the weapon simply has no
     * offhand swap rather than one that works only sometimes — the same rule the other hexes'
     * swap-hands abilities follow.
     */
    @EventHandler
    public void onSpeedSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!isSpeedHexed(player.getInventory().getItemInMainHand())) return;

        event.setCancelled(true);

        // Hoisted above the branch so BOTH abilities respect the hex toggle. Backstab never checked
        // it on its old left-click binding, which meant disabling the speed hex left it castable.
        if (!HexConfig.get().isEnabled("speed")) return;

        if (!player.isSneaking()) {
            castBackstab(player);
            return;
        }

        UUID uuid = player.getUniqueId();
        if (isGhost(uuid)) return; // already vanished

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "ghost_mode")) {
            AbilityFeedback.denyCooldown(player, "Ghost Mode", "ghost_mode",
                    cooldowns.remainingSeconds(player, "ghost_mode"));
            return;
        }

        HexConfig cfg = HexConfig.get();
        cooldowns.start(player, "ghost_mode", cfg.cooldownMs("speed", "ghost_mode", GHOST_COOLDOWN_MS));
        int ticks = cfg.ticksFromSeconds("speed", "ghost_mode", "duration-seconds", GHOST_DURATION_TICKS);
        int speedAmp = cfg.integer("speed", "ghost_mode", "speed-amplifier", GHOST_SPEED_AMPLIFIER);
        int jumpAmp = cfg.integer("speed", "ghost_mode", "jump-amplifier", GHOST_JUMP_AMPLIFIER);

        ghostUntil.put(uuid, System.currentTimeMillis() + ticks * 50L);

        // ambient / particles / icon all false: a visible particle is the commonest way an ability
        // like this leaks the caster's position.
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, speedAmp, false, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, jumpAmp, false, false, false));

        conceal(player);
        hideNametag(player);

        // Fall immunity rides the EXISTING dash window, not the 3s duration: with Jump Boost III the
        // caster is often still airborne when the window shuts, and dying on landing would be a bug.
        noFallDamage.add(uuid);
        Bukkit.getScheduler().runTaskLater(plugin, () -> noFallDamage.remove(uuid), DASH_NOFALL_TICKS);

        applyAbilityCost(player);

        // A cast tell everyone can hear: a silent vanish is unreadable to play against. The cloud
        // marks where they WERE, and nothing tracks where they go.
        Location at = player.getLocation();
        AbilitySounds.note(at, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.0f, 1.2f);
        AbilitySounds.note(at, Sound.ENTITY_PHANTOM_FLAP, 0.6f, 1.4f);
        at.getWorld().spawnParticle(Particle.CLOUD, at.clone().add(0, 1, 0), 20, 0.3, 0.8, 0.3, 0.02);
        // The vanish signature: a shell plus rings collapsing inward to nothing. All of it marks
        // where they WERE — nothing tracks where they go.
        HexShapes.sphere(at.clone().add(0, 1, 0), 0.9, 18, HexPalette.SPEED, 1.0f);
        for (int step = 0; step < 3; step++) {
            final int s = step;
            final Location ring = at.clone();
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> HexShapes.collapsingRings(ring, 1.5, s, 3, HexPalette.SPEED), s * 2L);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> endGhost(uuid, true), ticks);
    }

    /**
     * @return whether this player's Ghost Mode window is still open.
     *
     * <p>A pure read, deliberately: an earlier version ended the window here as a side effect, which
     * meant the once-per-second passive task could prune it first and swallow the scheduled expiry
     * cue. The scheduled task is the sole owner of ending a window.
     */
    private boolean isGhost(UUID uuid) {
        // A forced reveal (Lux's Sunlance, or its Unveiled curse) outranks Ghost Mode: the window
        // keeps running, but the player is not hidden while it holds.
        if (me.Beheld.hexedAlpha.core.Visibility.isSuspended(uuid)) return false;
        Long until = ghostUntil.get(uuid);
        return until != null && System.currentTimeMillis() < until;
    }

    /**
     * Removes the caster from every other client entirely, via plain Bukkit {@code hidePlayer}.
     *
     * <p>This replaces a packet approach that could not work. The metadata invisibility bit is
     * exactly what an Invisibility potion sets: it hides the skin and <b>nothing else</b> — armour,
     * nametag, hitbox and particles all remain — so hiding "completely" that way meant patching each
     * gap with more packets. Removing the entity from the viewer instead hides all of it in one
     * call, needs no ProtocolLib, and has nothing to serialize that a version bump can break.
     *
     * <p>Two consequences are accepted deliberately: the caster drops out of the viewer's tab list
     * for the window, and a client cannot aim at an entity it does not know about, so the caster is
     * untargetable rather than merely hard to see.
     */
    private void conceal(Player player) {
        // hidePlayer leaves NO server-side flag a renderer could read, so the concealment has to be
        // declared explicitly or every always-on aura keeps drawing on the ghost.
        Concealment.mark(player);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(player)) continue;
            viewer.hidePlayer(plugin, player);
        }
    }

    /** The inverse. {@code showPlayer} on a viewer who never hid them is a safe no-op. */
    private void reveal(Player player) {
        Concealment.unmark(player);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (viewer.equals(player)) continue;
            viewer.showPlayer(plugin, player);
        }
    }

    /**
     * Parks the player on a nametag-suppressing team, remembering the one they were on. An invisible
     * player whose nametag still floats above them is not concealed at all.
     */
    private void hideNametag(Player player) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team previous = board.getEntryTeam(player.getName());
            if (previous != null) {
                ghostPreviousTeam.put(player.getUniqueId(), previous.getName());
            }
            Team ghosts = board.getTeam(GHOST_TEAM);
            if (ghosts == null) {
                ghosts = board.registerNewTeam(GHOST_TEAM);
                ghosts.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            }
            ghosts.addEntry(player.getName());
        } catch (Exception e) {
            plugin.getLogger().warning("Ghost Mode could not hide a nametag: " + e.getMessage());
        }
    }

    /** Puts the player back on exactly the team they came from, or on none if they had none. */
    private void restoreNametag(Player player, UUID uuid) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team ghosts = board.getTeam(GHOST_TEAM);
            if (ghosts != null) ghosts.removeEntry(player.getName());

            String previous = ghostPreviousTeam.remove(uuid);
            if (previous == null) return;                      // they were on no team: leave them off
            Team team = board.getTeam(previous);
            if (team != null) team.addEntry(player.getName());
        } catch (Exception e) {
            plugin.getLogger().warning("Ghost Mode could not restore a nametag: " + e.getMessage());
        }
    }

    /**
     * Ends a window from any path. Idempotent.
     *
     * <p>Deliberately does <b>not</b> remove the SPEED effect: that would strip the hex's Speed I
     * passive too and leave the wielder slower than baseline until the passive task caught up. The
     * Ghost Mode effect is left to lapse on its own, and the passive resumes on its next pass.
     *
     * @param cue whether to play the "you are visible again" note
     */
    private void endGhost(UUID uuid, boolean cue) {
        if (ghostUntil.remove(uuid) == null && !ghostPreviousTeam.containsKey(uuid)) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) {
            Concealment.unmark(uuid);
            ghostPreviousTeam.remove(uuid);
            return;
        }
        reveal(player);
        restoreNametag(player, uuid);
        if (cue) {
            // Reappearance needs its own tell: rings snapping outward where they materialise, so an
            // opponent gets the same half-second of warning the caster got on the way in.
            Location back = player.getLocation();
            AbilitySounds.note(back, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.7f, 0.8f);
            HexShapes.expandingRings(back, 1.3, 0, 1, HexPalette.SPEED);
            HexShapes.sphere(back.clone().add(0, 1, 0), 0.8, 16, HexPalette.SPEED, 1.0f);
            back.getWorld().spawnParticle(Particle.CLOUD, back.clone().add(0, 1, 0), 12, 0.3, 0.6, 0.3, 0.02);
        }
    }

    /** Ends every live window (plugin disable). Called from {@link SpeedHex#onDisable()}. */
    public void clearAllGhosts() {
        for (UUID uuid : new java.util.ArrayList<>(ghostUntil.keySet())) {
            endGhost(uuid, false);
        }
        ghostUntil.clear();
        ghostPreviousTeam.clear();
        Concealment.clear();
    }

    /**
     * Undoes a concealment that outlived its window — a crash or hard kill mid-cast. Runs at enable,
     * when a leaked ghost would otherwise be an invisible, untracked player.
     */
    private void sweepLeakedGhosts() {
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team ghosts = board.getTeam(GHOST_TEAM);
            // Unconditional restore across every pair: showPlayer on someone who was never hidden is
            // a no-op, and a leaked hide is a permanently invisible player — worth the O(n^2) once.
            for (Player viewer : plugin.getServer().getOnlinePlayers()) {
                for (Player target : plugin.getServer().getOnlinePlayers()) {
                    if (!viewer.equals(target)) viewer.showPlayer(plugin, target);
                }
                if (ghosts != null) ghosts.removeEntry(viewer.getName());
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Ghost Mode enable sweep failed: " + e.getMessage());
        }
    }

    /**
     * A joining player has a fresh, empty hidden-set, so every live ghost would be plainly visible
     * to them. Hide each one from the newcomer.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onGhostJoin(PlayerJoinEvent event) {
        if (ghostUntil.isEmpty()) return;
        Player joiner = event.getPlayer();
        for (UUID uuid : ghostUntil.keySet()) {
            if (!isGhost(uuid)) continue;
            Player ghost = Bukkit.getPlayer(uuid);
            if (ghost != null && !ghost.equals(joiner)) joiner.hidePlayer(plugin, ghost);
        }
    }

    /** A death ends the window outright — concealment must never survive a respawn. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onGhostDeath(PlayerDeathEvent event) {
        endGhost(event.getEntity().getUniqueId(), false);
    }

    // --- Cleanup ---

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        dodgeCounters.remove(uuid);
        armedBackstab.remove(uuid);
        noFallDamage.remove(uuid);
        lastDashClick.remove(uuid);
        endGhost(uuid, false);
        HexedAlpha.getInstance().getCooldownManager().clearAll(player);

        // Restore max health (the attribute base value persists across relogs).
        if (maxHealthDebuffed.remove(uuid)) {
            AttributeInstance attr = player.getAttribute(Attribute.MAX_HEALTH);
            if (attr != null) attr.setBaseValue(DEFAULT_MAX_HEALTH);
        }

        // Strip any boot enchants the hex granted.
        clearBootEnchants(player);
        // ...and every scout modifier, which would otherwise survive the relog.
        scout.clear(player);
    }

    /** A dismount must release the mount's speed modifier immediately, not on the next pass. */
    @EventHandler
    public void onVehicleExit(VehicleExitEvent event) {
        scout.onVehicleExit(event.getExited());
    }

    /** Death drops the trail and any mount boost along with the ghost window. */
    @EventHandler
    public void onScoutDeath(PlayerDeathEvent event) {
        scout.clear(event.getEntity());
    }

    /** A world change strands trail nodes in a world the holder has left. */
    @EventHandler
    public void onScoutWorldChange(PlayerChangedWorldEvent event) {
        scout.clear(event.getPlayer());
    }
}
