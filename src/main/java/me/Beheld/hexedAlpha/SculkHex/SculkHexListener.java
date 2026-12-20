package me.Beheld.hexedAlpha.SculkHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SculkHexListener implements Listener {

    public static final NamespacedKey hasSculkHexKey =
            new NamespacedKey("hexed", "hassculkhex");

    private static SculkHexListener instance;

    private final JavaPlugin plugin;
    private final Set<UUID> armedPlayers = new HashSet<>();
    private final Set<UUID> sphereWielders = new HashSet<>();
    private final Set<UUID> trappedPlayers = new HashSet<>();
    /**
     * Wielders the Lightbound curse currently holds, recomputed once a second by the passive task.
     *
     * <p>Cached rather than evaluated inside the damage handler: a light lookup on every melee swing
     * on a busy server is wasted work, and the passive task already walks exactly this set of players
     * once a second. The cost is up to one second of lag when you step into or out of the light.
     */
    private final Set<UUID> lightbound = new HashSet<>();
    private BukkitTask passiveBlindnessTask;
    private BukkitTask fireDamageTask;
    private final SculkInvisibilityManager invisibilityManager;
    // Per-dome (keyed by victim UUID): the ORIGINAL BlockData of every cell we overwrote with
    // sculk, so it can be restored exactly (waterlogging, etc.) when the dome ends.
    private final HashMap<UUID, Map<Location, BlockData>> sphereBlocks = new HashMap<>();
    // All currently-protected dome block locations across every active dome (for the
    // unbreakability event handlers). Added on build, removed on restore.
    private final Set<Location> protectedBlocks = new HashSet<>();
    private final HashMap<UUID, BukkitTask> sphereTasks = new HashMap<>();

    public static final long COOLDOWN_MS = 90_000;   // Sculk Sphere: 1m30s
    public static final long SCAN_COOLDOWN_MS = 20_000;
    private static final int SCAN_DURATION_SECONDS = 4;
    private static final double SCAN_RANGE = 25.0;
    /** The scoreboard team that tints the reveal outline. */
    private static final String SCAN_TEAM = "sculk_scan";
    /** The health readout objective shown under revealed players' names. */
    private static final long BLINDNESS_INTERVAL_MS = 60_000;

    /** Flat melee damage the wielder loses while standing in light. 2.0 = one heart. */
    private static final double LIGHTBOUND_PENALTY = 3.0;
    /** Skylight at the feet that counts as "in the open" — only consulted in overworld daylight. */
    private static final int LIGHTBOUND_SKY_LEVEL = 12;
    /** Torch/lantern light at the feet that counts as "lit" — any world, any hour. */
    private static final int LIGHTBOUND_BLOCK_LEVEL = 10;
    /** Action-bar marker for the curse. Config-driven; see {@link #buildLightboundIndicator}. */
    private static final String LIGHTBOUND_SYMBOL = "◆";
    private static final double PASSIVE_RADIUS = 3.0;
    private static final double SPHERE_RADIUS = 7.5;
    private static final int SPHERE_DURATION_TICKS = 8 * 20;

    // Registry-based particles
    private static final Particle SQUID_INK_PARTICLE =
            Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("squid_ink"));
    private static final Particle SOUL_PARTICLE =
            Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("soul"));
    private static final Particle SCULK_CHARGE_PARTICLE =
            Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("sculk_charge_pop"));


    public SculkHexListener(JavaPlugin plugin) {
        instance = this;
        this.plugin = plugin;
        this.invisibilityManager = new SculkInvisibilityManager(plugin);
        registerInvokers();
        startPassiveBlindness();
        startFireDamageTask();
        // A hard kill mid-Scan leaves an outlined player and a swapped scoreboard behind, and nothing
        // else will ever undo either.
        clearAllScans();
    }

    public static SculkHexListener getInstance() {
        return instance;
    }

    /**
     * How deep we are inside a Sculk ability's own {@code damage()} call, so
     * {@link #onLightboundDamage} can tell the hex's own hits from the wielder's sword.
     *
     * <p>This is not hypothetical. {@code SculkBlackHoleTask} builds its swirl {@link
     * org.bukkit.damage.DamageSource} with {@code withDirectEntity(caster)}, so its 0.5 damage
     * arrives as an {@link EntityDamageByEntityEvent} whose damager <b>is the caster</b> —
     * indistinguishable in shape from a melee hit. A flat 2.0 subtraction would erase it outright.
     * Scan deals no damage at all, and Sculk Sphere only scales a melee event that already exists,
     * so the swirl is the one case that needs this.
     *
     * <p>A plain {@code int} is safe because both sides are main-thread only: {@code damage()} and
     * every handler observing it run on the server tick. A counter rather than a flag, so a nested
     * call cannot clear the outer one's guard on the way out.
     */
    private static int abilityDamageDepth = 0;

    /** Marks the start of damage dealt by a Sculk ability itself. Always pair with a finally. */
    public static void beginAbilityDamage() {
        abilityDamageDepth++;
    }

    /** Ends {@link #beginAbilityDamage}. Floors at zero so a stray call cannot go negative. */
    public static void endAbilityDamage() {
        if (abilityDamageDepth > 0) abilityDamageDepth--;
    }

    public static boolean isSculkHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasSculkHexKey, PersistentDataType.BOOLEAN);
    }

    // --- Block placement ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack inHand = event.getItemInHand();
        if (SculkHexItem.isSculkHex(inHand)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Sculk Hex cannot be placed. Use it in an anvil with a sword.",
                    NamedTextColor.RED));
        }
    }

    // --- Passive blindness: every 60s, blind all entities within 3 blocks ---

    private void startPassiveBlindness() {
        passiveBlindnessTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                ItemStack mainHand = player.getInventory().getItemInMainHand();
                boolean holdingSculkHex = isSculkHexed(mainHand);
                // Two separate questions on this pass, and the Lightbound curse below needs the
                // strict one. Invisibility is blacklistable: it is the strongest thing in the share
                // table, and a bond hands out a second permanently invisible player.
                boolean sharedInvisibility = PassiveShare.orUnlessBlacklisted(
                        holdingSculkHex, player, "sculk", "invisibility");
                boolean sharedPassives = PassiveShare.or(holdingSculkHex, player, "sculk");

                // Handle packet-based invisibility.
                //
                // Visibility.isSuspended is what lets Lux's Sunlance actually beat this hex. Sculk
                // re-applies invisibility EVERY tick while held, so revealing a Sculk holder without
                // this guard would last exactly one tick. While suspended we also actively drop the
                // existing hide, rather than merely declining to re-add it.
                if (sharedInvisibility
                        && !me.Beheld.hexedAlpha.core.Visibility.isSuspended(player.getUniqueId())) {
                    if (!invisibilityManager.isInvisible(player)) {
                        invisibilityManager.makeInvisible(player);
                        AbilitySounds.note(player, Sound.ENTITY_ALLAY_ITEM_TAKEN, 0.3f, 0.5f);
                    }
                } else {
                    // Reached both when the blade is sheathed AND when a reveal is suspending it, so
                    // a Sunlanced Sculk holder is stripped on the very next pass rather than waiting
                    // for them to put the weapon away.
                    if (invisibilityManager.isInvisible(player)) {
                        invisibilityManager.removeInvisibility(player);
                    }
                }

                // Recomputed for every online player, holders and not, so sheathing the blade clears
                // the state. Must sit ahead of the holder and cooldown guards below.
                // The CURSE, on real holders only. A borrower has the invisibility without the
                // light sensitivity that is supposed to pay for it, which is the brief's intent:
                // curses are never shared.
                tickLightbound(player, holdingSculkHex);

                if (!sharedPassives) continue;

                // Passive-blindness pulse gate lives in the shared cooldown store (internal key,
                // not shown on the bar) rather than a local timestamp map.
                if (cooldowns.isActive(player, "sculk_blindness")) continue;

                Location playerLoc = player.getLocation();
                boolean blinded = false;
                for (Entity entity : player.getWorld().getNearbyEntities(
                        playerLoc, PASSIVE_RADIUS, PASSIVE_RADIUS, PASSIVE_RADIUS)) {

                    if (!(entity instanceof LivingEntity living)) continue;
                    if (entity.getUniqueId().equals(player.getUniqueId())) continue;

                    living.addPotionEffect(new PotionEffect(
                            PotionEffectType.BLINDNESS, 100, 0, false, false, true));
                    blinded = true;

                    spawnVFX(SOUL_PARTICLE, living.getLocation().add(0, 1, 0), 10, 0.3, 0.3, 0.3, 0.01);
                }

                if (blinded) {
                    cooldowns.start(player, "sculk_blindness", BLINDNESS_INTERVAL_MS);
                    AbilitySounds.note(player, Sound.ENTITY_WARDEN_HEARTBEAT, 0.5f, 1.5f);
                    spawnVFX(SOUL_PARTICLE, player.getLocation().add(0, 1, 0), 20, 0.5, 0.5, 0.5, 0.01);
                }
            }
        }, 0L, 20L); // check every second
    }

    // ==============================================================================================
    //  Lightbound — the second curse: the blade is dulled wherever it can be seen
    // ==============================================================================================

    /** @return true when the hex and the curse are both switched on in config. */
    private boolean lightboundOn() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;   // config not loaded yet: fail to the shipped behaviour
        return cfg.isEnabled("sculk") && cfg.flag("sculk", "lightbound", "enabled", true);
    }

    private int lightboundInt(String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("sculk", "lightbound", key, def);
    }

    /**
     * Refreshes one player's Lightbound state and plays the transition cue.
     *
     * <p>Only the <b>transition</b> makes a sound. A per-tick cue for simply standing in a torch-lit
     * room would be a constant drone; what the player needs to hear is the moment it changes.
     */
    private void tickLightbound(Player player, boolean holdingSculkHex) {
        UUID id = player.getUniqueId();
        boolean now;
        try {
            now = holdingSculkHex && lightboundOn() && standingInLight(player);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Sculk 'lightbound' light check failed for " + player.getName(), e);
            return;   // leave the previous state alone rather than guessing at it
        }

        boolean was = lightbound.contains(id);
        if (now == was) return;
        if (now) {
            lightbound.add(id);
        } else {
            lightbound.remove(id);
        }

        HexConfig cfg = HexConfig.get();
        if (cfg != null && !cfg.flag("sculk", "lightbound", "sound", true)) return;
        try {
            // The same shriek both ways, pitched apart so the two edges are told apart by ear alone.
            AbilitySounds.note(player, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 0.3f, now ? 1.6f : 0.8f);
        } catch (Exception ignored) {
            // A sound fault must never cost the state change above.
        }
    }

    /**
     * Whether the block the player stands in is lit enough to bind the blade.
     *
     * <p>Two independent tests, because the two kinds of light mean different things:
     *
     * <ul>
     *   <li><b>Block light</b> — torches, lanterns, glowstone. Counts everywhere, at any hour, in
     *       any dimension. Lighting a room is a deliberate counter to this hex and should work.</li>
     *   <li><b>Sky light</b> — gated on {@link World#isDayTime()} and on the overworld. Sky light is
     *       stored as the light the sky <i>would</i> cast at noon, so an open field still reads 15 at
     *       midnight; without the daytime gate this would be a permanent "are you outdoors" tax
     *       rather than a day/night one. The Nether and the End have no day cycle at all, so they are
     *       excluded outright instead of counting as permanently bright.</li>
     * </ul>
     */
    private boolean standingInLight(Player player) {
        Block feet = player.getLocation().getBlock();

        if (feet.getLightFromBlocks() >= lightboundInt("block-light", LIGHTBOUND_BLOCK_LEVEL)) {
            return true;
        }

        World world = player.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) return false;
        if (!world.isDayTime()) return false;
        return feet.getLightFromSky() >= lightboundInt("sky-light", LIGHTBOUND_SKY_LEVEL);
    }

    /** @return whether the curse is currently gripping this player. */
    public boolean isLightbound(Player player) {
        return player != null && lightbound.contains(player.getUniqueId());
    }

    /**
     * The action-bar marker, composed by {@code HexCooldownDisplay} onto the slot line.
     *
     * <p>Returns {@link Component#empty()} for everyone the curse is not holding, which is how the
     * caller decides whether to reserve the space. <b>Never</b> carries a font of its own — font is
     * an inherited style in Adventure, and the display pins the whole line to the default font after
     * appending this.
     *
     * <p>The symbol is config-driven for the same reason Incendium's Doused marker is: a codepoint
     * that renders as a box under the server's resource pack looks exactly like a bug, and the owner
     * needs to be able to change it without a rebuild.
     */
    public Component buildLightboundIndicator(Player player) {
        if (player == null || !isLightbound(player)) return Component.empty();
        // Re-checked rather than trusted: the cache is up to a second stale, and a player who has
        // just sheathed the blade should not still be carrying the marker.
        if (!isSculkHexed(player.getInventory().getItemInMainHand())) return Component.empty();

        HexConfig cfg = HexConfig.get();
        String symbol = cfg == null ? LIGHTBOUND_SYMBOL
                : cfg.string("sculk", "lightbound", "symbol", LIGHTBOUND_SYMBOL);
        return Component.text(symbol + " ", HexColors.SCULK)
                .append(Glyphs.name("Lightbound", HexColors.SCULK));
    }

    /**
     * Applies the Lightbound penalty to the wielder's melee hits.
     *
     * <p>{@code HIGH} and {@code ignoreCancelled}, matching the sphere handler: late enough that
     * protection plugins have already cancelled whatever they mean to cancel, early enough that
     * {@code MONITOR} readers see the final number. Plain {@link EntityDamageEvent#setDamage(double)}
     * — <b>not</b> {@code DamageModifier}, which is deprecated in this API and throws on write.
     *
     * <p>Three filters keep this off everything that is not a sword swing: the ability-damage guard
     * (see {@link #abilityDamageDepth}), a cause allowlist that excludes the Black Hole swirl's
     * {@code MAGIC} cause along with every projectile and environmental source, and the requirement
     * that the damager be the player themselves rather than something they fired.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLightboundDamage(EntityDamageByEntityEvent event) {
        try {
            if (abilityDamageDepth > 0) return;

            EntityDamageEvent.DamageCause cause = event.getCause();
            if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                return;
            }
            if (!(event.getDamager() instanceof Player player)) return;
            if (!lightbound.contains(player.getUniqueId())) return;
            if (!lightboundOn()) return;
            if (!isSculkHexed(player.getInventory().getItemInMainHand())) return;

            HexConfig cfg = HexConfig.get();
            double penalty = cfg == null ? LIGHTBOUND_PENALTY
                    : cfg.number("sculk", "lightbound", "damage-penalty", LIGHTBOUND_PENALTY);
            if (penalty <= 0) return;

            event.setDamage(Math.max(0.0, event.getDamage() - penalty));
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Sculk 'lightbound' failed", e);
        }
    }

    // --- Fire damage if not wearing helmet ---

    private void startFireDamageTask() {
        fireDamageTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                ItemStack mainHand = player.getInventory().getItemInMainHand();
                if (!isSculkHexed(mainHand)) continue;

                // Check if wearing helmet
                ItemStack helmet = player.getInventory().getHelmet();
                if (helmet == null || helmet.getType() == Material.AIR) {
                    // Apply fire damage
                    player.damage(2.0);
                    player.setFireTicks(40); // 2 seconds of fire
                    spawnVFX(Particle.FLAME, player.getLocation().add(0, 1, 0), 10, 0.5, 0.5, 0.5, 0.01);
                    // Sound effect for fire damage
                    AbilitySounds.note(player, Sound.ENTITY_PLAYER_HURT_ON_FIRE, 0.8f, 1.2f);
                }
            }
        }, 0L, 40L); // every 2 seconds
    }

    // --- Prevent mobs from targeting sculk hex wielders ---

    @EventHandler
    public void onEntityTarget(EntityTargetEvent event) {
        if (!(event.getTarget() instanceof Player player)) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (!isSculkHexed(mainHand)) return;

        // Cancel targeting
        event.setCancelled(true);
    }

    // --- Bypass totems ---

    @EventHandler
    public void onEntityResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof LivingEntity entity)) return;

        // Check if the damage was from a sculk hex wielder
        if (entity.getLastDamageCause() instanceof EntityDamageByEntityEvent dmgEvent) {
            if (dmgEvent.getDamager() instanceof Player attacker) {
                ItemStack mainHand = attacker.getInventory().getItemInMainHand();
                if (PassiveShare.or(isSculkHexed(mainHand), attacker, "sculk")) {
                    // Cancel totem resurrection
                    event.setCancelled(true);
                    entity.sendMessage(Component.text(
                            "The Sculk Hex bypasses your totem!",
                            NamedTextColor.DARK_GRAY));
                    // Sound effect for totem bypass
                    AbilitySounds.note(entity.getLocation(), Sound.ENTITY_WARDEN_DEATH, 0.8f, 0.5f);
                    spawnVFX(SOUL_PARTICLE, entity.getLocation().add(0, 1, 0), 30, 0.5, 1, 0.5, 0.1);
                }
            }
        }
    }

    // ============================================================
    //  Scan
    // ============================================================

    /** Live scans: caster -> the players they lit. */
    private final Map<UUID, Set<UUID>> scanLit = new HashMap<>();
    /** Viewers whose scoreboard this hex swapped, and the board to give back. */
    /**
     * Caster -> (revealed target -> their floating health tag).
     *
     * <p>Replaces a {@code BELOW_NAME} scoreboard objective. That rendered under the nametag, which is
     * <b>occluded by blocks and fades with distance</b> - so the glow showed through walls and the
     * health did not, which was exactly the complaint. A {@link TextDisplay} with
     * {@code setSeeThrough(true)} renders through terrain.
     */
    private final Map<UUID, Map<UUID, UUID>> healthTags = new HashMap<>();
    /** Logged once if the per-viewer glow is unavailable, so the fallback is never silent. */
    private boolean warnedGlobalGlow;

    /**
     * Lights every enemy within range, through walls, for a few seconds.
     *
     * <p><b>The caster lights up too, and that is the whole cost.</b> Sculk's defining passive is
     * permanent invisibility, so casting this deliberately switches off the one thing the hex is built
     * around. A glowing invisible entity still renders its outline in vanilla, which is exactly the
     * intended effect — the wielder becomes a visible silhouette for the duration.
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
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("scan",
                (borrower, scale) -> {
                    castScan(borrower, true);
                    return true;
                });
    }

    private void castScan(Player caster) {
        castScan(caster, false);
    }

    private void castScan(Player caster, boolean borrowed) {
        if (!HexConfig.get().isEnabled("sculk")) return;
        if (!HexConfig.get().flag("sculk", "scan", "enabled", true)) {
            caster.sendMessage(Component.text("Scan is disabled.", NamedTextColor.RED));
            return;
        }
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (!borrowed && cooldowns.isActive(caster, "scan")) {
            AbilityFeedback.denyCooldown(caster, "Scan", "scan", cooldowns.remainingSeconds(caster, "scan"));
            return;
        }
        if (scanLit.containsKey(caster.getUniqueId())) {
            caster.sendMessage(Component.text("You are already listening.", NamedTextColor.RED));
            return;
        }

        double range = HexConfig.get().number("sculk", "scan", "range", SCAN_RANGE);
        double rangeSq = range * range;
        List<Player> found = new ArrayList<>();
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (other.getGameMode() == GameMode.CREATIVE || other.getGameMode() == GameMode.SPECTATOR) continue;
            if (other.getLocation().distanceSquared(caster.getLocation()) > rangeSq) continue;
            if (Trust.get() != null && !Trust.get().canHarm(caster, other)) continue;
            found.add(other);
        }

        if (found.isEmpty()) {
            // No cooldown burned on an empty field: losing 20s to a scan that found nobody reads as
            // a bug rather than a cost.
            caster.sendMessage(Component.text(
                    "Nothing answers within " + (int) range + " blocks.", NamedTextColor.RED));
            return;
        }

        // The audience: the caster plus everyone they trust. Anyone else must not see the reveal.
        Set<UUID> audience = new HashSet<>();
        audience.add(caster.getUniqueId());
        List<Player> viewers = new ArrayList<>();
        viewers.add(caster);
        for (Player other : caster.getWorld().getPlayers()) {
            if (other.equals(caster)) continue;
            if (Trust.get() != null && Trust.get().trusts(caster, other)) {
                audience.add(other.getUniqueId());
                viewers.add(other);
            }
        }

        Set<UUID> lit = new HashSet<>();
        for (Player target : found) {
            lightTarget(target, audience);
            lit.add(target.getUniqueId());
            AbilitySounds.note(target, Sound.ENTITY_WARDEN_LISTENING, 0.6f, 1.0f);
        }
        if (HexConfig.get().flag("sculk", "scan", "caster-glows", true)) {
            // Visible to EVERYONE, deliberately — the drawback is not a drawback if only allies see it.
            caster.setGlowing(true);
            lit.add(caster.getUniqueId());
        }
        scanLit.put(caster.getUniqueId(), lit);

        if (HexConfig.get().flag("sculk", "scan", "show-health", true)) {
            showHealth(caster, found, viewers);
        }

        if (!borrowed) cooldowns.start(caster, "scan",
                HexConfig.get().cooldownMs("sculk", "scan", SCAN_COOLDOWN_MS));
        caster.sendMessage(Glyphs.statusLine("Scan", HexColors.SCULK,
                Component.text(found.size() + " revealed", NamedTextColor.GRAY)));

        Location cast = caster.getLocation();
        safeScanVfx(() -> {
            HexShapes.expandingRings(cast, range, 6, 4, HexPalette.SCULK);
            AbilitySounds.note(cast, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.8f, 1.4f);
        });

        int duration = HexConfig.get().integer("sculk", "scan", "duration-seconds", SCAN_DURATION_SECONDS);
        UUID casterId = caster.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> endScan(casterId), duration * 20L);

        // The drift on each lit player, for as long as the scan lasts.
        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!scanLit.containsKey(casterId) || ticks[0]++ > duration * 4) {
                task.cancel();
                return;
            }
            safeScanVfx(() -> {
                for (UUID id : scanLit.getOrDefault(casterId, Set.of())) {
                    Player lit2 = Bukkit.getPlayer(id);
                    if (lit2 == null) continue;
                    lit2.getWorld().spawnParticle(Particle.SCULK_SOUL,
                            lit2.getLocation().add(0, 1.2, 0), 2, 0.3, 0.5, 0.3, 0.01);
                }
            });
        }, 5L, 5L);

        // The health tags follow their targets EVERY tick, not on the 5-tick drift above: at a quarter
        // of a second the tag visibly trails a running player.
        final int[] tagTicks = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!scanLit.containsKey(casterId) || tagTicks[0]++ > duration * 20) {
                task.cancel();
                return;
            }
            try {
                tickHealthTags();
            } catch (Exception e) {
                task.cancel();
                plugin.getLogger().warning("Sculk Scan tag tick failed: " + e.getMessage());
            }
        }, 1L, 1L);
    }

    /**
     * Lights one target for one audience.
     *
     * <p>Glow is set globally on the server so the metadata packets carry correct flags, then
     * {@link me.Beheld.hexedAlpha.core.port.PacketHider#restrictGlow} <b>strips</b> the glow bit from
     * everyone outside the audience. Stripping rather than injecting is what keeps the target's real
     * invisibility and sneaking flags intact for those viewers.
     *
     * <p>Without ProtocolLib the restriction cannot be enforced and the reveal is visible to all,
     * which is logged once rather than failing silently.
     */
    private void lightTarget(Player target, Set<UUID> audience) {
        target.setGlowing(true);
        var hider = HexedAlpha.getInstance().getPacketHider();
        boolean perViewer = hider != null && hider.restrictGlow(target, audience);
        if (!perViewer && !warnedGlobalGlow) {
            warnedGlobalGlow = true;
            plugin.getLogger().info("Sculk Scan: ProtocolLib unavailable, so the reveal glow is "
                    + "GLOBAL — the revealed player's own team can see it too.");
        }
        try {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team team = board.getTeam(SCAN_TEAM);
            if (team == null) {
                team = board.registerNewTeam(SCAN_TEAM);
                team.color(NamedTextColor.DARK_AQUA);
            }
            team.addEntry(target.getName());
        } catch (Exception e) {
            plugin.getLogger().warning("Sculk Scan team error (ignored): " + e.getMessage());
        }
    }

    /**
     * Raises a floating health tag over each revealed player, visible to the caster and their allies.
     *
     * <p>{@code setSeeThrough(true)} is the call that matters: it is what makes the text render through
     * terrain, matching the glow. The old scoreboard objective could not, whatever else it did.
     *
     * <p><b>Repositioned each tick rather than mounted as a passenger.</b> Mounting would ride the
     * target for free, but a player ejects their passengers by sneaking, so any scanned player could
     * drop the tag simply by crouching. Teleporting it is a few more lines and cannot be shaken off.
     */
    private void showHealth(Player caster, Collection<Player> targets, List<Player> viewers) {
        Map<UUID, UUID> tags = healthTags.computeIfAbsent(caster.getUniqueId(), k -> new HashMap<>());
        for (Player target : targets) {
            try {
                Location at = tagLocation(target);
                TextDisplay tag = target.getWorld().spawn(at, TextDisplay.class, d -> {
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setSeeThrough(true);
                    d.setViewRange(2.0f);        // a MULTIPLIER on 64 blocks, not a distance
                    d.setDefaultBackground(false);
                    d.setPersistent(false);
                    // Hidden from everyone, then shown to the audience below. The reveal is the
                    // caster's information, not a broadcast.
                    d.setVisibleByDefault(false);
                });
                tag.text(healthText(target));
                VfxSession.register(tag, "sculk", caster.getUniqueId());

                for (Player viewer : viewers) {
                    viewer.showEntity(plugin, tag);
                }
                tags.put(target.getUniqueId(), tag.getUniqueId());
            } catch (Exception e) {
                plugin.getLogger().warning("Sculk Scan health tag failed for "
                        + target.getName() + ": " + e.getMessage());
            }
        }
    }

    private static Location tagLocation(Player target) {
        return target.getLocation().add(0, target.getHeight() + 0.55, 0);
    }

    /** Hearts, to one decimal, in the usual red. */
    private static Component healthText(Player target) {
        double hearts = Math.max(0.0, target.getHealth()) / 2.0;
        return Component.text(String.format("%.1f \u2764", hearts), NamedTextColor.RED);
    }

    /** Follows the targets and refreshes the number. Called from the per-tick scan drift. */
    private void tickHealthTags() {
        if (healthTags.isEmpty()) return;
        for (Map<UUID, UUID> tags : healthTags.values()) {
            for (Map.Entry<UUID, UUID> entry : new ArrayList<>(tags.entrySet())) {
                Player target = Bukkit.getPlayer(entry.getKey());
                Entity display = Bukkit.getEntity(entry.getValue());
                if (target == null || !target.isOnline() || target.isDead()
                        || !(display instanceof TextDisplay tag) || !tag.isValid()) {
                    continue;   // reaped by endScan / dropFromScans
                }
                tag.teleport(tagLocation(target));
                tag.text(healthText(target));
            }
        }
    }

    /** Removes one caster's tags. */
    private void clearHealthTags(UUID casterId) {
        Map<UUID, UUID> tags = healthTags.remove(casterId);
        if (tags == null) return;
        for (UUID displayId : tags.values()) {
            removeTag(displayId);
        }
    }

    private void removeTag(UUID displayId) {
        if (displayId == null) return;
        try {
            Entity display = Bukkit.getEntity(displayId);
            if (display != null) {
                VfxSession.unregister(display);
                display.remove();
            } else {
                VfxSession.untrack(displayId);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Sculk Scan tag removal failed: " + e.getMessage());
        }
    }

    /** Ends one scan: glow off, restriction lifted, scoreboards restored. Idempotent. */
    private void endScan(UUID casterId) {
        Set<UUID> lit = scanLit.remove(casterId);
        if (lit == null) return;

        var hider = HexedAlpha.getInstance().getPacketHider();
        Scoreboard board = null;
        Team team = null;
        try {
            board = Bukkit.getScoreboardManager().getMainScoreboard();
            team = board.getTeam(SCAN_TEAM);
        } catch (Exception ignored) {
            // A missing scoreboard manager must not strand the glow below.
        }
        for (UUID id : lit) {
            Player target = Bukkit.getPlayer(id);
            if (target == null) continue;
            target.setGlowing(false);
            if (hider != null) hider.releaseGlow(target);
            if (team != null) team.removeEntry(target.getName());
        }

        clearHealthTags(casterId);

        Player caster = Bukkit.getPlayer(casterId);
        if (caster != null) {
            AbilitySounds.note(caster, Sound.ENTITY_WARDEN_HEARTBEAT, 0.4f, 0.8f);
        }
    }

    /**
     * Drops a departing player from every live scan, so no caster keeps a stale entry and no glow
     * restriction outlives its target.
     */
    private void dropFromScans(UUID gone) {
        var hider = HexedAlpha.getInstance().getPacketHider();
        Player target = Bukkit.getPlayer(gone);
        for (Set<UUID> lit : scanLit.values()) {
            if (!lit.remove(gone)) continue;
            if (target != null) {
                target.setGlowing(false);
                if (hider != null) hider.releaseGlow(target);
            }
        }
        // ...and their floating tag, wherever it was hanging.
        for (Map<UUID, UUID> tags : healthTags.values()) {
            removeTag(tags.remove(gone));
        }
    }

    /** Ends every scan. Called from {@code SculkHex.onDisable()} and at enable. */
    public void clearAllScans() {
        for (UUID casterId : new ArrayList<>(scanLit.keySet())) {
            endScan(casterId);
        }
        scanLit.clear();
        for (UUID casterId : new ArrayList<>(healthTags.keySet())) {
            clearHealthTags(casterId);
        }
        var hider = HexedAlpha.getInstance().getPacketHider();
        if (hider != null) hider.releaseAllGlow();
        try {
            Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(SCAN_TEAM);
            if (team != null) {
                for (String entry : new ArrayList<>(team.getEntries())) {
                    team.removeEntry(entry);
                    Player left = Bukkit.getPlayerExact(entry);
                    if (left != null) left.setGlowing(false);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Sculk Scan sweep failed: " + e.getMessage());
        }
    }

    /** Cosmetics guard: a particle fault must never abort the reveal around it. */
    private void safeScanVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Sculk Scan VFX error (ignored): " + e.getMessage());
        }
    }

    /**
     * The offhand key drives both swap abilities: <b>F</b> scans, <b>sneak + F</b> tears the hole.
     *
     * <p>The swap is cancelled for any holder either way, so the blade simply has no offhand swap
     * rather than one that works only sometimes. The sneak branch is checked first so a plain F can
     * never fall through into the Black Hole.
     */
    @EventHandler
    public void onSculkSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!isSculkHexed(player.getInventory().getItemInMainHand())) return;
        event.setCancelled(true);

        if (player.isSneaking()) {
            SculkBlackHoleListener.cast(plugin, player);
        } else {
            try {
                castScan(player);
            } catch (Exception e) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Sculk 'scan' failed for " + player.getName(), e);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSphereInteract(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_AIR &&
            event.getAction() != org.bukkit.event.block.Action.LEFT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (!player.isSneaking()) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (!isSculkHexed(mainHand)) return;

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();

        if (!HexConfig.get().isEnabled("sculk")) return; // hex disabled in config

        if (cooldowns.isActive(player, "sculk_sphere")) {
            AbilityFeedback.denyCooldown(player, "Sculk Hex", "sculk_sphere", cooldowns.remainingSeconds(player, "sculk_sphere"));
            return;
        }

        cooldowns.start(player, "sculk_sphere", HexConfig.get().cooldownMs("sculk", "sculk_sphere", COOLDOWN_MS));
        UUID uuid = player.getUniqueId();
        armedPlayers.add(uuid);

        player.sendMessage(Component.text("Sculk Hex armed! Your next hit will trap the target.",
                NamedTextColor.DARK_GRAY));

        // SFX
        AbilitySounds.note(player, "block.sculk_shrieker.shriek", 0.8f, 1.0f);
        AbilitySounds.note(player, "block.sculk_catalyst.bloom", 0.6f, 0.8f);

        // VFX: dark particles spiral around player
        Location loc = player.getLocation().add(0, 1, 0);
        spawnVFX(SQUID_INK_PARTICLE, loc, 30, 0.6, 0.6, 0.6, 0.01);
        spawnVFX(SOUL_PARTICLE, loc, 15, 0.4, 0.4, 0.4, 0);

        // Auto-expire armed state after 10 seconds
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (armedPlayers.remove(uuid)) {
                player.sendMessage(Component.text("Sculk Hex faded without landing a hit.",
                        NamedTextColor.GRAY));
                AbilitySounds.note(player, "block.sculk_sensor.clicking", 0.6f, 0.5f);
            }
        }, 10 * 20);
    }

    // --- Sphere on hit ---

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target)) return;

        if (!(event instanceof EntityDamageByEntityEvent dmgEvent)) return;
        if (!(dmgEvent.getDamager() instanceof Player player)) return;

        // Check if attacker is inside a sphere (critical hits)
        if (sphereWielders.contains(player.getUniqueId())) {
            // Make this a critical hit (1.5x damage). Vanilla has already applied the
            // 1.5x to genuinely critical hits before this event fires, so only apply
            // the crit formula when the hit wasn't already a crit — otherwise we'd
            // double-dip to 2.25x.
            if (!dmgEvent.isCritical()) {
                event.setDamage(event.getDamage() * 1.5);
            }

            // Spawn critical hit particles
            spawnVFX(org.bukkit.Particle.CRIT, target.getLocation().add(0, 1.5, 0),
                    15, 0.3, 0.5, 0.3, 0.1);
        }

        // Check if this is a sphere-armed hit
        if (!armedPlayers.contains(player.getUniqueId())) return;
        if (target.getUniqueId().equals(player.getUniqueId())) return;

        // Honour trust: never trap an ally the caster trusts. Keep the arm (don't
        // consume it) so the wielder can still spend it on a legitimate target.
        Trust trust = Trust.get();
        if (trust != null && !trust.canHarm(player, target)) return;

        armedPlayers.remove(player.getUniqueId());
        createSculkSphere(target, player);
    }

    private void createSculkSphere(LivingEntity target, Player wielder) {
        UUID targetId = target.getUniqueId();
        UUID wielderId = wielder.getUniqueId();
        Location sphereCenter = target.getLocation().clone();

        wielder.sendMessage(Component.text(
                "You trapped " + target.getName() + " in the void!",
                NamedTextColor.DARK_GRAY, net.kyori.adventure.text.format.TextDecoration.BOLD));

        if (target instanceof Player trappedPlayer) {
            trappedPlayer.sendMessage(Component.text(
                    "You have been trapped by " + wielder.getName() + "!",
                    NamedTextColor.DARK_GRAY, net.kyori.adventure.text.format.TextDecoration.BOLD));
            AbilitySounds.note(trappedPlayer, Sound.ENTITY_WARDEN_AMBIENT, 1.0f, 0.5f);

            // Apply darkness effect
            trappedPlayer.addPotionEffect(new PotionEffect(
                    PotionEffectType.DARKNESS, SPHERE_DURATION_TICKS + 10, 0, false, false, false));

            // Show title to trapped player
            trappedPlayer.showTitle(net.kyori.adventure.title.Title.title(
                    Component.text("TRAPPED", NamedTextColor.DARK_GRAY, net.kyori.adventure.text.format.TextDecoration.BOLD),
                    Component.text("in the void", NamedTextColor.GRAY),
                    net.kyori.adventure.title.Title.Times.times(
                            java.time.Duration.ofMillis(100),
                            java.time.Duration.ofSeconds(2),
                            java.time.Duration.ofMillis(500)
                    )
            ));

            // Track trapped player
            trappedPlayers.add(targetId);
        }

        // SFX: dramatic sculk impact with layered sounds
        Location impactLoc = target.getLocation();
        AbilitySounds.note(impactLoc, "block.sculk_shrieker.shriek", 2.0f, 0.3f);
        AbilitySounds.note(impactLoc, Sound.ENTITY_WARDEN_ROAR, 1.0f, 1.2f);
        AbilitySounds.note(impactLoc, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 0.5f);
        AbilitySounds.note(impactLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 0.8f);

        // VFX: massive explosion of dark particles with multiple layers
        Location targetLoc = target.getLocation().add(0, 1, 0);

        // Inner core explosion
        spawnVFX(SQUID_INK_PARTICLE, targetLoc, 150, 2.0, 2.0, 2.0, 0.03);
        spawnVFX(SOUL_PARTICLE, targetLoc, 80, 1.5, 1.5, 1.5, 0);
        spawnVFX(SCULK_CHARGE_PARTICLE, targetLoc, 60, 1.2, 1.2, 1.2, 0.02);

        // Outer ring explosion
        for (int i = 0; i < 8; i++) {
            double angle = (i * Math.PI * 2) / 8;
            Location ringLoc = targetLoc.clone().add(
                    Math.cos(angle) * 3,
                    0,
                    Math.sin(angle) * 3
            );
            spawnVFX(SQUID_INK_PARTICLE, ringLoc, 30, 0.5, 0.5, 0.5, 0.02);
            spawnVFX(SOUL_PARTICLE, ringLoc, 15, 0.3, 0.3, 0.3, 0);
        }

        // Lightning strikes around the sphere
        for (int i = 0; i < 6; i++) {
            double angle = (i * Math.PI * 2) / 6;
            Location lightningLoc = sphereCenter.clone().add(
                    Math.cos(angle) * (SPHERE_RADIUS - 1),
                    0,
                    Math.sin(angle) * (SPHERE_RADIUS - 1)
            );
            sphereCenter.getWorld().strikeLightningEffect(lightningLoc);
        }

        // Teleport anyone already in sphere area out of it (except wielder and target). With
        // solid walls, launching just slams intruders into the wall, so we relocate them instead.
        for (Entity entity : sphereCenter.getWorld().getNearbyEntities(
                sphereCenter, SPHERE_RADIUS, SPHERE_RADIUS, SPHERE_RADIUS)) {
            if (entity instanceof EnderPearl) continue; // don't fling pearls out of the domain
            if (entity.getUniqueId().equals(wielderId)) continue;
            if (entity.getUniqueId().equals(targetId)) continue;
            if (!(entity instanceof LivingEntity living)) continue;

            spawnVFX(SOUL_PARTICLE, living.getLocation().add(0, 1, 0), 25, 0.6, 0.6, 0.6, 0.03);
            spawnVFX(SQUID_INK_PARTICLE, living.getLocation().add(0, 1, 0), 20, 0.5, 0.5, 0.5, 0.02);
            teleportOutsideDome(living, sphereCenter);
        }

        // Create the physical sculk dome out of real blocks (originals saved for restore).
        Map<Location, BlockData> savedBlocks = new HashMap<>();
        buildSphereShellLayered(sphereCenter, savedBlocks);
        sphereBlocks.put(targetId, savedBlocks);

        // The shell itself is real blocks and needs no help being seen. What it lacked was a moment
        // of forming: without one the dome simply exists, with no cue that an ability just resolved.
        // A shockwave out to the shell radius and a shriek read as the trap closing.
        final Location vfxCentre = sphereCenter.clone();
        final java.util.UUID vfxOwner = wielderId;
        try {
            me.Beheld.hexedAlpha.core.vfx.HexShapes.shockwave(
                    vfxCentre, SPHERE_RADIUS, 12,
                    me.Beheld.hexedAlpha.core.vfx.HexPalette.SCULK,
                    me.Beheld.hexedAlpha.core.vfx.VfxLevel.MAJOR, vfxOwner);
            me.Beheld.hexedAlpha.core.vfx.HexShapes.sphere(
                    vfxCentre, SPHERE_RADIUS * 0.9, 0,
                    me.Beheld.hexedAlpha.core.vfx.HexPalette.SCULK, 1.6f,
                    me.Beheld.hexedAlpha.core.vfx.VfxLevel.MAJOR);

            // Tendrils drawing inward for the dome's life, so the inside of the shell is not a dead
            // grey room. Ambient, so a busy fight drops this before it drops anything that matters.
            me.Beheld.hexedAlpha.core.vfx.HexShapes.spiralIn(
                    vfxCentre.clone().subtract(0, 1.5, 0), SPHERE_RADIUS * 0.75, 4.0,
                    SPHERE_DURATION_TICKS,
                    me.Beheld.hexedAlpha.core.vfx.HexPalette.SCULK,
                    me.Beheld.hexedAlpha.core.vfx.VfxLevel.AMBIENT, vfxOwner);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Sculk 'sculk_sphere' VFX failed for " + wielder.getName(), e);
        }

        // Trap target with slowness
        target.addPotionEffect(new PotionEffect(
                PotionEffectType.SLOWNESS, SPHERE_DURATION_TICKS + 10, 255, false, false, false));

        // Track wielder for critical hits
        sphereWielders.add(wielderId);

        // Enforce barrier for duration with enhanced ambient effects
        BukkitTask task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!target.isValid()) return;

            // The trapped target is NOT snapped back to the centre. A snap-back used to run here at
            // SPHERE_RADIUS - 1.5, i.e. 6.0 against a 7.5 shell, so a victim walking anywhere inside a
            // 1.5-block band well clear of the wall was yanked to the middle almost at once. Raising
            // the threshold to 7.5 would not fix it either: a player leaning on the inside of the shell
            // would then be snapped from contact with it. The shell is real blocks built by
            // buildSphereShellLayered, so containment is the wall's job and the teleport was redundant
            // even when the radii agreed.

            // Enforce barrier: teleport anyone who entered back out (except wielder and target)
            for (Entity entity : sphereCenter.getWorld().getNearbyEntities(
                    sphereCenter, SPHERE_RADIUS, SPHERE_RADIUS, SPHERE_RADIUS)) {
                if (entity instanceof EnderPearl) continue; // don't fling pearls out of the domain
                if (entity.getUniqueId().equals(wielderId)) continue;
                if (entity.getUniqueId().equals(targetId)) continue;
                if (!(entity instanceof LivingEntity living)) continue;

                teleportOutsideDome(living, sphereCenter);
            }

            // Sap anyone still inside the dome (the trapped victim included) with Weakness 255,
            // refreshed each run so it lasts exactly as long as they're inside. Skip the caster,
            // and skip any ally the caster trusts (the caster may be offline mid-effect, so the
            // UUID-keyed trust check is used).
            Trust sapTrust = Trust.get();
            for (Player inside : sphereCenter.getWorld().getPlayers()) {
                if (inside.getUniqueId().equals(wielderId)) continue;
                if (sapTrust != null && !sapTrust.canHarm(wielderId, inside)) continue;
                if (inside.getLocation().distance(sphereCenter) > SPHERE_RADIUS) continue;
                inside.addPotionEffect(new PotionEffect(
                        PotionEffectType.WEAKNESS, 30, 255, true, false));
            }

            // Enhanced ambient particles inside sphere - pulsing effect
            Location sphereLoc = sphereCenter.clone().add(0, 1, 0);

            // Inner mist
            spawnVFX(SOUL_PARTICLE, sphereLoc, 8, 2.0, 2.0, 2.0, 0);

            // Rotating particle rings
            long ticks = System.currentTimeMillis() / 50;
            for (int i = 0; i < 4; i++) {
                double angle = (ticks * 0.1) + (i * Math.PI / 2);
                Location ringLoc = sphereLoc.clone().add(
                        Math.cos(angle) * (SPHERE_RADIUS - 2),
                        Math.sin(ticks * 0.05) * 2,
                        Math.sin(angle) * (SPHERE_RADIUS - 2)
                );
                spawnVFX(SQUID_INK_PARTICLE, ringLoc, 3, 0.1, 0.1, 0.1, 0);
            }

            // Occasional lightning inside sphere
            if (ticks % 40 == 0) {
                Location lightningLoc = sphereLoc.clone().add(
                        (Math.random() - 0.5) * SPHERE_RADIUS,
                        Math.random() * 2,
                        (Math.random() - 0.5) * SPHERE_RADIUS
                );
                sphereCenter.getWorld().strikeLightningEffect(lightningLoc);
            }

        }, 0L, 5L); // every 0.25 seconds

        sphereTasks.put(targetId, task);

        // End sphere after duration with dramatic collapse
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            task.cancel();

            // Remove wielder tracking
            sphereWielders.remove(wielderId);

            // Remove trapped player tracking
            if (target instanceof Player) {
                trappedPlayers.remove(targetId);
            }

            // SFX: dramatic collapse with multiple layers
            AbilitySounds.note(sphereCenter, Sound.ENTITY_WARDEN_DEATH, 0.8f, 1.5f);
            AbilitySounds.note(sphereCenter, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.2f);
            AbilitySounds.note(sphereCenter, Sound.BLOCK_GLASS_BREAK, 1.0f, 0.5f);

            // VFX: massive collapse burst
            Location collapseLoc = target.isValid() ? target.getLocation().add(0, 1, 0) : sphereCenter.clone().add(0, 1, 0);

            // Core explosion
            spawnVFX(SQUID_INK_PARTICLE, collapseLoc, 200, 3.0, 3.0, 3.0, 0.08);
            spawnVFX(SOUL_PARTICLE, collapseLoc, 100, 2.5, 2.5, 2.5, 0.04);

            // Expanding rings
            for (int i = 0; i < 12; i++) {
                double angle = (i * Math.PI * 2) / 12;
                Location ringLoc = collapseLoc.clone().add(
                        Math.cos(angle) * 4,
                        0,
                        Math.sin(angle) * 4
                );
                spawnVFX(SQUID_INK_PARTICLE, ringLoc, 40, 0.8, 0.8, 0.8, 0.05);
                spawnVFX(SOUL_PARTICLE, ringLoc, 20, 0.5, 0.5, 0.5, 0.03);
            }

            // Lightning during collapse
            for (int i = 0; i < 8; i++) {
                double angle = (i * Math.PI * 2) / 8;
                Location lightningLoc = collapseLoc.clone().add(
                        Math.cos(angle) * 5,
                        0,
                        Math.sin(angle) * 5
                );
                sphereCenter.getWorld().strikeLightningEffect(lightningLoc);
            }

            // Restore the original blocks the dome overwrote (and drop their protection).
            restoreDome(sphereBlocks.remove(targetId));

            if (target instanceof Player trappedPlayer && target.isValid()) {
                trappedPlayer.sendMessage(Component.text("The void releases you.",
                        NamedTextColor.GRAY));
            }
        }, SPHERE_DURATION_TICKS);
    }

    private void buildSphereShellLayered(Location center, Map<Location, BlockData> savedBlocks) {
        // Build the hollow sculk shell layer by layer from bottom to top for visual effect.
        // Same geometry/radius as before, so the interior stays air and the victim doesn't
        // suffocate — we just swap BlockDisplays for real blocks.
        int radius = (int) SPHERE_RADIUS;
        double tolerance = 0.8;

        // Group cells by Y level
        Map<Integer, List<Location>> layers = new HashMap<>();

        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    double distance = Math.sqrt(x * x + y * y + z * z);

                    if (Math.abs(distance - SPHERE_RADIUS) < tolerance) {
                        Location blockLoc = center.clone().add(x, y + 1, z);
                        layers.computeIfAbsent(y, k -> new ArrayList<>()).add(blockLoc);
                    }
                }
            }
        }

        BlockData sculk = Material.SCULK.createBlockData();

        // Build each layer with a delay (5 ticks between layers)
        final int[] delay = {0};
        for (int y = -radius; y <= radius; y++) {
            List<Location> layerBlocks = layers.get(y);
            if (layerBlocks != null) {
                final int currentDelay = delay[0];
                final List<Location> blocksToPlace = new ArrayList<>(layerBlocks);

                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    for (Location blockLoc : blocksToPlace) {
                        Block block = blockLoc.getWorld().getBlockAt(blockLoc);
                        Location key = block.getLocation();
                        // Save the ORIGINAL block data so we can restore it exactly later
                        // (waterlogging etc.). applyPhysics=false so we don't trigger block
                        // updates, falling blocks, water flow, or sculk spreading.
                        savedBlocks.put(key, block.getBlockData());
                        block.setBlockData(sculk, false);
                        protectedBlocks.add(key);
                    }
                }, currentDelay);

                delay[0] += 5; // 5 ticks (0.25 seconds) per layer
            }
        }
    }

    /**
     * Restores every original block a dome overwrote and drops those cells from protection.
     * applyPhysics=false on restore too, so no block updates/flow are triggered. Idempotent —
     * safe to call from the normal end, onPlayerQuit, and onDisable.
     */
    private void restoreDome(Map<Location, BlockData> savedBlocks) {
        if (savedBlocks == null) return;
        for (Map.Entry<Location, BlockData> entry : savedBlocks.entrySet()) {
            entry.getKey().getBlock().setBlockData(entry.getValue(), false);
            protectedBlocks.remove(entry.getKey());
        }
        savedBlocks.clear();
    }

    /** Restores all still-active domes (used on plugin shutdown so no sculk is left behind). */
    public void restoreAllDomes() {
        for (Map<Location, BlockData> saved : sphereBlocks.values()) {
            if (saved == null) continue;
            for (Map.Entry<Location, BlockData> entry : saved.entrySet()) {
                entry.getKey().getBlock().setBlockData(entry.getValue(), false);
            }
        }
        sphereBlocks.clear();
        protectedBlocks.clear();
    }

    /**
     * Relocates a living intruder just outside the dome shell (radius + 2), keeping their
     * current height but nudging up out of any solid block so they don't suffocate.
     */
    /**
     * Throws a bystander clear of the dome, onto somewhere they actually fit.
     *
     * <p>The previous version pushed them to {@code centre + direction * 9.5} and kept that raw
     * double as the landing X/Z, then checked only the single 1x2 column containing that exact point.
     * A player is <b>0.6 blocks wide</b>, so for most angles the hitbox straddled a neighbouring block
     * that was never tested, and they ended up embedded in it. Its escape search also only walked
     * <i>upward</i>, and if it ran out of world it teleported them to max height regardless of what
     * was there.
     *
     * <p>This lands on a <b>block centre</b> so the hitbox fits inside the column it was checked
     * against, searches up <i>and</i> down, and tries several bearings and distances before giving up.
     * If nothing is safe it leaves the entity exactly where it is: staying inside the dome is a far
     * better outcome than being stuffed into rock.
     */
    private void teleportOutsideDome(LivingEntity e, Location center) {
        Vector dir = e.getLocation().toVector().subtract(center.toVector());
        dir.setY(0);
        if (dir.lengthSquared() < 1.0e-4) dir = new Vector(1, 0, 0);
        dir.normalize();

        double baseAngle = Math.atan2(dir.getZ(), dir.getX());
        World world = center.getWorld();
        if (world == null) return;

        // Straight out first, then progressively wider bearings, then further out. Directly away from
        // the dome is the intended exit; the rest are fallbacks for when it is walled in.
        double[] bearings = {0, Math.toRadians(25), Math.toRadians(-25), Math.toRadians(55),
                Math.toRadians(-55), Math.toRadians(110), Math.toRadians(-110), Math.PI};
        double[] distances = {SPHERE_RADIUS + 2.0, SPHERE_RADIUS + 3.5, SPHERE_RADIUS + 5.0};

        // Two passes: prefer somewhere with a floor, but accept any gap rather than fail.
        for (boolean needFloor : new boolean[]{true, false}) {
            for (double distance : distances) {
                for (double bearing : bearings) {
                    double a = baseAngle + bearing;
                    int bx = (int) Math.floor(center.getX() + Math.cos(a) * distance);
                    int bz = (int) Math.floor(center.getZ() + Math.sin(a) * distance);
                    Location safe = findStandableY(world, bx, bz, e.getLocation().getY(), needFloor);
                    if (safe == null) continue;

                    // Their own facing: spinning someone on the way out is disorienting.
                    safe.setYaw(e.getLocation().getYaw());
                    safe.setPitch(e.getLocation().getPitch());
                    e.teleport(safe);
                    return;
                }
            }
        }
        // Nothing safe anywhere: leave them put rather than embed them in terrain.
    }

    /**
     * Finds a spot in one block column that a player-sized entity fits in.
     *
     * @param needFloor whether to insist on something solid underfoot
     * @return a location on the block's <b>centre</b>, or {@code null} if the column has no gap
     */
    private Location findStandableY(World world, int bx, int bz, double preferredY, boolean needFloor) {
        int start = (int) Math.floor(preferredY);
        int min = world.getMinHeight();
        int max = world.getMaxHeight() - 2;

        // Walk outward from the entity's own height so they land as close to it as possible.
        for (int offset = 0; offset <= 12; offset++) {
            for (int sign : offset == 0 ? new int[]{1} : new int[]{1, -1}) {
                int y = start + sign * offset;
                if (y < min || y > max) continue;

                if (!world.getBlockAt(bx, y, bz).isPassable()) continue;
                if (!world.getBlockAt(bx, y + 1, bz).isPassable()) continue;   // head room
                if (needFloor && y - 1 >= min && world.getBlockAt(bx, y - 1, bz).isPassable()) continue;

                // +0.5 centres them in the column that was just checked, so the 0.6-wide hitbox
                // cannot overlap a neighbouring block. This is the whole fix.
                return new Location(world, bx + 0.5, y, bz + 0.5);
            }
        }
        return null;
    }

    // --- VFX helper ---

    private void spawnVFX(Particle particle, Location loc, int count,
                          double dx, double dy, double dz, double speed) {
        if (particle == null) return;
        loc.getWorld().spawnParticle(particle, loc, count, dx, dy, dz, speed);
    }

    // --- Cleanup ---

    /** Death ends a caster's scan and clears any glow they were carrying from one. */
    @EventHandler
    public void onScanDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        UUID uuid = event.getEntity().getUniqueId();
        endScan(uuid);
        dropFromScans(uuid);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Player player = event.getPlayer();
        armedPlayers.remove(uuid);
        lightbound.remove(uuid);  // purely in-memory, but it must not leak across a relog
        endScan(uuid);            // their own scan, if they were casting one
        dropFromScans(uuid);      // ...and any scan that had lit THEM
        // Reset the passive-blindness pulse gate on quit (it used to live in a local map that was
        // cleared here). Ability cooldowns are intentionally left intact, as before.
        HexedAlpha.getInstance().getCooldownManager().clear(player, "sculk_blindness");

        // Remove invisibility if player had it
        if (invisibilityManager.isInvisible(player)) {
            invisibilityManager.removeInvisibility(player);
        }

        // Cooldowns are managed globally by HexCooldownDisplay

        // If this player was trapped in a dome, restore its blocks so it isn't orphaned.
        BukkitTask sphereTask = sphereTasks.remove(uuid);
        if (sphereTask != null) {
            sphereTask.cancel();
        }
        restoreDome(sphereBlocks.remove(uuid));
        trappedPlayers.remove(uuid);
    }

    // --- Dome unbreakability ---

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (protectedBlocks.contains(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> protectedBlocks.contains(b.getLocation()));
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> protectedBlocks.contains(b.getLocation()));
    }

    @EventHandler
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block block : event.getBlocks()) {
            if (protectedBlocks.contains(block.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block block : event.getBlocks()) {
            if (protectedBlocks.contains(block.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onBlockBurn(BlockBurnEvent event) {
        if (protectedBlocks.contains(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockFade(BlockFadeEvent event) {
        if (protectedBlocks.contains(event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockFromTo(BlockFromToEvent event) {
        if (protectedBlocks.contains(event.getToBlock().getLocation())) {
            event.setCancelled(true);
        }
    }
}
