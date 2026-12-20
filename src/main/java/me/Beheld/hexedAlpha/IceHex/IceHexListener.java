package me.Beheld.hexedAlpha.IceHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Messages;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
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
import org.bukkit.util.Transformation;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class IceHexListener implements Listener {

    public static final NamespacedKey hasIceHexKey =
            new NamespacedKey("hexed", "hasicehex");

    /**
     * Stamped on a player for exactly as long as they carry a Rimeguard ward, and the reason a
     * leaked invulnerability flag is recoverable. Player PDC is written to their playerdata, so it
     * survives a crash: {@link #sweepLeakedWards} and {@link #onWardJoin} use it to find and clear
     * a flag that outlived the session that set it.
     */
    private static final NamespacedKey WARD_MARKER =
            new NamespacedKey("hexedalpha", "rimeguard_ward");

    private static IceHexListener instance;

    private final JavaPlugin plugin;
    private final Set<UUID> frozenEntities = new HashSet<>();
    private final HashMap<UUID, BukkitTask> freezeTasks = new HashMap<>();
    private final HashMap<UUID, BlockDisplay> iceCubes = new HashMap<>();
    private final HashMap<UUID, Long> freezeStartTimes = new HashMap<>();
    /** Live Rimeguard domes, keyed by caster. A caster may hold at most one. */
    private final Map<UUID, RimeguardSession> rimeguards = new HashMap<>();
    /** When each holder last had a meal cut short, driving the action-bar indicator. */
    private final Map<UUID, Long> lastPreservedTrigger = new HashMap<>();

    /** Last position of each hex holder, so the step trail only fires when they actually move. */
    private final Map<UUID, Location> lastTrailPos = new HashMap<>();
    /** Players frozen by a Rimeguard cast -> the epoch-millis their freeze ends. */
    private final Map<UUID, Long> frozenUntil = new HashMap<>();

    public static final long COOLDOWN_MS = 30_000; // 30s
    /** Rimeguard's default cooldown; the real value comes from config at cast time. */
    public static final long RIMEGUARD_COOLDOWN_MS = 90_000;
    /** Rimeguard defaults, all overridable under {@code hexes.ice.abilities.rimeguard}. */
    private static final int RIMEGUARD_DURATION_TICKS = 6 * 20;
    private static final double RIMEGUARD_RADIUS = 2.5;
    private static final int RIMEGUARD_LAYERS = 5;
    /** Preserved: the curse is on by default, and halves the saturation a meal grants. */
    private static final boolean PRESERVED_ENABLED = true;
    private static final double PRESERVED_SATURATION_MULT = 0.5;
    /** How long the indicator lingers after a meal is cut. */
    private static final long PRESERVED_INDICATOR_MS = 3_000L;

    /** Ice crumbs in the per-hit impact burst. */
    private static final int WARD_IMPACT_PARTICLES = 8;
    /** How hard the ward shoves an attacker back, and the little lift that goes with it. */
    private static final double WARD_KNOCKBACK = 0.35;
    private static final double WARD_KNOCKBACK_Y = 0.15;
    /** Ceiling on the attacker's resulting speed, so hits cannot chain into a launch. */
    private static final double WARD_KNOCKBACK_MAX = 1.2;
    /** Slowness applied to anyone who melees a standing dome. */
    private static final int RIMEGUARD_CHILL_TICKS = 2 * 20;
    /** Snow crumbs per step pass; overridable via {@code ice.ice_hex.trail-particles}. */
    private static final int TRAIL_PARTICLES = 2;
    /** How often the passive pass runs. Cheap enough now to run faster than the old bloom. */
    private static final long TRAIL_INTERVAL_TICKS = 4L;
    /** Horizontal movement below this since the last pass counts as standing still. */
    private static final double TRAIL_MIN_MOVE = 0.08;
    /** Rimeguard's cast-time freeze on nearby players: duration, reach, and freeze-damage toggle. */
    private static final int RIMEGUARD_FREEZE_SECONDS = 5;
    private static final double RIMEGUARD_FREEZE_RADIUS = 6.0;
    private static final boolean RIMEGUARD_FREEZE_DAMAGE = false;
    private static final int FREEZE_TICKS = 5 * 20;
    private static final double PASSIVE_RADIUS = 1.5;

    // Registry-based particles (safe for 1.21.11)
    private static final Particle SNOWFLAKE_PARTICLE =
            Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("snowflake"));

    /**
     * @return the registry-resolved snowflake particle, or {@code null} if this server does not have
     *         it. Shared with {@link RimeguardSession} so the lookup happens once, not per class.
     */
    private static final Particle ITEM_SNOWBALL_PARTICLE =
            Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("item_snowball"));

    /**
     * @return the registry-resolved snowflake particle, or {@code null} if this server does not have
     *         it. Shared with {@link RimeguardSession} so the lookup happens once, not per class.
     */
    static Particle snowflakeParticle() {
        return SNOWFLAKE_PARTICLE;
    }

    public IceHexListener(JavaPlugin plugin) {
        instance = this;
        this.plugin = plugin;
        sweepLeakedWards();
        startPassiveAura();
    }

    /**
     * Clears an invulnerability flag left behind by a ward that never ended — a crash or a hard kill
     * mid-shield. Only players carrying {@link #WARD_MARKER} are touched, so a flag set by anything
     * else is left alone.
     *
     * <p>On a cold start this finds nobody, because no player is online yet when the plugin enables;
     * {@link #onWardJoin} is the path that actually recovers a crash. This one covers a live
     * re-enable, where players are already on.
     */
    private void sweepLeakedWards() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            clearWard(player);
        }
    }

    /** The crash-recovery path: a player who logs in still flagged is cleared before they can move. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onWardJoin(PlayerJoinEvent event) {
        clearWard(event.getPlayer());
    }

    /**
     * Takes the ward's invulnerability off a player and drops its marker. Safe to call on anyone:
     * it does nothing unless {@link #WARD_MARKER} says the flag is ours, which is what stops it
     * clobbering invulnerability another plugin or an admin set.
     */
    private void clearWard(Player player) {
        if (player == null) return;
        if (!player.getPersistentDataContainer().has(WARD_MARKER, PersistentDataType.BYTE)) return;
        player.setInvulnerable(false);
        player.getPersistentDataContainer().remove(WARD_MARKER);
    }

    /**
     * Ends a ward from any exit path: drops the session, then clears the flag <b>unconditionally</b>
     * rather than trusting the session to still be there. A leaked flag is a permanently unkillable
     * player who stays that way across relogs, so this is deliberately belt-and-braces.
     */
    private void endWard(UUID uuid) {
        rimeguards.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return;
        player.setInvulnerable(false);
        player.getPersistentDataContainer().remove(WARD_MARKER);
    }

    public static IceHexListener getInstance() {
        return instance;
    }

    public static boolean isIceHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasIceHexKey, PersistentDataType.BOOLEAN);
    }

    // --- Block placement ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack inHand = event.getItemInHand();
        if (IceHexItem.isIceHex(inHand)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Ice Hex cannot be placed. Use it in an anvil with a sword.",
                    NamedTextColor.RED));
        }
    }

    // --- Shared gate: imbued weapon in main hand, hex on, not frozen ---
    private boolean iceReady(Player player) {
        if (!isIceHexed(player.getInventory().getItemInMainHand())) return false;
        if (!HexConfig.get().isEnabled("ice")) return false;
        return !frozenEntities.contains(player.getUniqueId());
    }

    private void sendRegionDenied(Player player) {
        Messages m = Messages.get();
        player.sendMessage(m != null
                ? m.msg("region-no-build", "<red>You cannot use that here.</red>")
                : Component.text("You cannot use that here.", NamedTextColor.RED));
    }

    // --- Rimeguard on shift + swap-hands (F) ---

    /**
     * Raises a Rimeguard dome on <b>sneak + F</b>.
     *
     * <p>The swap is cancelled for <b>any</b> ice-weapon holder, sneaking or not: gating the cancel
     * on sneak would give the weapon a working offhand swap sometimes and a dead F key at others,
     * which reads as broken. The ice weapon simply has no offhand swap. Strength, Altum and
     * Incendium gate the same event on their own main-hand item, so nothing conflicts, and a plain
     * F press with a non-ice item still swaps normally.
     */
    @EventHandler
    public void onRimeguardSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!isIceHexed(player.getInventory().getItemInMainHand())) return;

        // Consume the swap so the hands never actually switch while holding the ice weapon.
        event.setCancelled(true);

        if (!player.isSneaking()) return;   // SHIFT + SWAP_HANDS; a plain F is silently spent
        if (!iceReady(player)) return;      // hex enabled, weapon held, caster not frozen

        UUID uuid = player.getUniqueId();
        RimeguardSession live = rimeguards.get(uuid);
        if (live != null && !live.isShattered()) {
            return; // one dome at a time; the cooldown normally prevents reaching this
        }

        RegionGuard rg = RegionGuard.get();
        if (rg != null && !rg.abilitiesAllowed(player.getLocation())) {
            sendRegionDenied(player);
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "rimeguard")) {
            AbilityFeedback.denyCooldown(player, "Rimeguard", "rimeguard",
                    cooldowns.remainingSeconds(player, "rimeguard"));
            return;
        }

        // Every tunable is read here, at cast time, so /hexreload takes effect on the next cast.
        HexConfig cfg = HexConfig.get();
        cooldowns.start(player, "rimeguard", cfg.cooldownMs("ice", "rimeguard", RIMEGUARD_COOLDOWN_MS));
        double radius = cfg.number("ice", "rimeguard", "radius", RIMEGUARD_RADIUS);
        int layers = cfg.integer("ice", "rimeguard", "layers", RIMEGUARD_LAYERS);
        int duration = cfg.ticksFromSeconds("ice", "rimeguard", "duration-seconds", RIMEGUARD_DURATION_TICKS);
        // Marker first, flag second: if anything below throws, the marker is already durable and the
        // sweep can find the player again.
        player.getPersistentDataContainer().set(WARD_MARKER, PersistentDataType.BYTE, (byte) 1);
        player.setInvulnerable(true);

        rimeguards.put(uuid, new RimeguardSession(plugin, player, radius, layers, duration,
                () -> endWard(uuid)));

        applyRimeguardFreeze(player, cfg);
    }

    /**
     * The cast's offensive half: every other player in reach is frozen solid for the window. Mobs
     * are untouched — they keep only the passive slowness aura.
     *
     * <p>The freeze is the whole effect. An earlier version also locked the victim's weapon out
     * (hotbar cooldown sweep + cancelled swings and right-clicks); that was dropped as redundant
     * with the shield's own damage reduction.
     */
    private void applyRimeguardFreeze(Player caster, HexConfig cfg) {
        int seconds = cfg.integer("ice", "rimeguard", "freeze-seconds", RIMEGUARD_FREEZE_SECONDS);
        if (seconds <= 0) return;
        double reach = cfg.number("ice", "rimeguard", "freeze-radius", RIMEGUARD_FREEZE_RADIUS);
        int ticks = seconds * 20;
        long until = System.currentTimeMillis() + seconds * 1000L;

        List<UUID> caught = new ArrayList<>();
        for (Entity entity : caster.getWorld().getNearbyEntities(caster.getLocation(), reach, reach, reach)) {
            if (!(entity instanceof Player target)) continue;                // players only
            if (target.getUniqueId().equals(caster.getUniqueId())) continue; // never the caster
            if (Trust.get() != null && !Trust.get().canHarm(caster, target)) continue;
            if (RegionGuard.get() != null && !RegionGuard.get().abilitiesAllowed(target.getLocation())) continue;

            frozenUntil.put(target.getUniqueId(), until);
            target.setFreezeTicks(target.getMaxFreezeTicks());
            caught.add(target.getUniqueId());
            AbilitySounds.note(target, Sound.BLOCK_POWDER_SNOW_PLACE, 0.8f, 0.7f);
        }
        if (caught.isEmpty()) return;

        // Freeze ticks decay at 2/tick out of powder snow, so one call fades in about a second:
        // re-pin every tick, then clear it outright at expiry so the vignette drops on the very tick
        // the window ends rather than trailing off afterwards.
        final int[] elapsed = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            boolean done = elapsed[0]++ >= ticks;
            for (UUID id : caught) {
                Player target = Bukkit.getPlayer(id);
                if (target == null) continue;
                if (done) {
                    // Only thaw players this cast still owns: a later cast may have re-frozen them.
                    if (!isFrozen(id)) target.setFreezeTicks(0);
                } else if (isFrozen(id)) {
                    target.setFreezeTicks(target.getMaxFreezeTicks());
                }
            }
            if (done) {
                for (UUID id : caught) frozenUntil.remove(id, until);
                task.cancel();
            }
        }, 1L, 1L);
    }

    /** @return whether this player is inside a Rimeguard freeze window right now. */
    private boolean isFrozen(UUID id) {
        Long until = frozenUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            frozenUntil.remove(id);
            return false;
        }
        return true;
    }

    /**
     * Suppresses the vanilla freeze tick's 1 HP every 2s while a freeze is running. The frozen state
     * is a <b>tell</b>, not a damage source; {@code freeze-damage: true} restores it.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFreezeDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FREEZE) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!isFrozen(player.getUniqueId())) return;
        if (HexConfig.get().flag("ice", "rimeguard", "freeze-damage", RIMEGUARD_FREEZE_DAMAGE)) return;
        event.setCancelled(true);
    }

    /** Lifts every live freeze, thawing anyone still caught. */
    private void clearAllFreezes() {
        for (UUID id : new ArrayList<>(frozenUntil.keySet())) {
            Player target = Bukkit.getPlayer(id);
            if (target != null) target.setFreezeTicks(0);
        }
        frozenUntil.clear();
    }

    /**
     * Counts melee hits against a standing ward, and gives the attacker the feedback that real
     * invulnerability takes away.
     *
     * <p>{@link PrePlayerAttackEntityEvent} fires <i>before</i> any damage logic, so unlike
     * {@code EntityDamageEvent} it still reaches us while the target carries the invulnerability
     * flag — that is what makes the flag and the layer counter coexist.
     *
     * <p>The event is deliberately <b>not</b> cancelled: vanilla should proceed and be rejected by
     * the invulnerability check. Cancelling would additionally suppress the attacker's swing-cooldown
     * reset and desync their client.
     *
     * <p><b>Scope:</b> this event is player melee only. Mob attacks and projectiles are still fully
     * negated by the flag but spend no layer.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onWardAttacked(PrePlayerAttackEntityEvent event) {
        if (!(event.getAttacked() instanceof Player victim)) return;
        RimeguardSession ward = rimeguards.get(victim.getUniqueId());
        if (ward == null || ward.isShattered()) return;
        if (!event.willAttack()) return; // the swing was never going to land; it costs no layer

        Player attacker = event.getPlayer();
        if (attacker.getUniqueId().equals(victim.getUniqueId())) return;
        if (Trust.get() != null && !Trust.get().canHarm(attacker, victim)) return;

        wardImpact(attacker, victim, ward);
        attacker.addPotionEffect(new PotionEffect(
                PotionEffectType.SLOWNESS, RIMEGUARD_CHILL_TICKS, 0, false, true, true));
        ward.damage();
    }

    /**
     * The ward's own impact signature, standing in for the hit flash, hurt sound and knockback that
     * invulnerability suppresses. Without this a swing passes through in silence and reads as lag or
     * a broken hitbox rather than as a shield.
     */
    private void wardImpact(Player attacker, Player victim, RimeguardSession ward) {
        Location at = victim.getLocation();

        // Pitch climbs as the ward fails, read before damage() spends this hit's layer.
        float pitch = 0.8f + 0.6f * (1f - (float) ward.layers() / ward.startingLayers());
        AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 0.9f, pitch);
        AbilitySounds.note(at, Sound.BLOCK_GLASS_BREAK, 0.5f, pitch);

        // Frost burst roughly where the blow landed.
        Location impact = attacker.getLocation().toVector()
                .add(at.toVector()).multiply(0.5).toLocation(at.getWorld()).add(0, 1, 0);
        int allowed = 0;
        for (int i = 0; i < WARD_IMPACT_PARTICLES; i++) {
            if (!VfxBudget.tryGlobal()) break;
            allowed++;
        }
        if (allowed > 0) {
            impact.getWorld().spawnParticle(Particle.BLOCK, impact, allowed,
                    0.3, 0.3, 0.3, 0.0, Material.ICE.createBlockData());
        }
        HexShapes.ring(impact, 0.6, 8, HexPalette.ICE, 1.0f);

        // Shove the ATTACKER off, not the victim — the wall pushing back sells it far better, and
        // invulnerability has removed the knockback they would normally have dealt.
        Vector away = at.toVector().subtract(attacker.getLocation().toVector());
        away.setY(0);
        if (away.lengthSquared() < 1.0E-6) away = new Vector(0, 0, 1);
        away.normalize().multiply(-WARD_KNOCKBACK);
        away.setY(WARD_KNOCKBACK_Y);
        Vector result = attacker.getVelocity().add(away);
        // Capped so repeated hits can never be chained into launching someone off the map.
        if (result.lengthSquared() > WARD_KNOCKBACK_MAX * WARD_KNOCKBACK_MAX) {
            result = result.normalize().multiply(WARD_KNOCKBACK_MAX);
        }
        attacker.setVelocity(result);
    }

    /**
     * Clears the ward on death so total immunity can never carry into a respawn. A shielded player
     * can still die — the ward expiring on the same tick as a killing blow, or a damage type tagged
     * {@code bypasses_invulnerability} such as {@code /kill} — and neither the session nor the
     * invulnerability flag may survive that.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRimeguardDeath(PlayerDeathEvent event) {
        UUID uuid = event.getEntity().getUniqueId();
        RimeguardSession ward = rimeguards.remove(uuid);
        if (ward != null) ward.removeSilently();
        endWard(uuid);
        if (frozenUntil.remove(uuid) != null) event.getEntity().setFreezeTicks(0);
    }

    /** Brings down every live dome (plugin disable). Called from {@link IceHex#onDisable()}. */
    public void shatterAllRimeguards() {
        for (UUID id : new ArrayList<>(rimeguards.keySet())) {
            RimeguardSession dome = rimeguards.get(id);
            if (dome != null) dome.removeSilently();
            endWard(id);
        }
        rimeguards.clear();
        clearAllFreezes(); // nobody stays frozen because the plugin went down
    }

    // --- Preserved: the Ice curse — no natural healing while the weapon is held ---

    /**
     * Ice's curse. Rimeguard wins any short exchange outright, so Ice pays for it in stamina: while
     * the weapon is in your main hand, food grants only a fraction of its normal <b>saturation</b>.
     *
     * <p>Saturation is the hidden buffer that drains before the food bar moves, and it is what gates
     * fast regeneration — so halving it means the carrier both regenerates more slowly and gets
     * hungry sooner. The food bar itself fills normally; only the buffer is cut. Ice still fades in a long
     * fight, but it degrades gradually rather than being locked out of healing.
     *
     * <p>Applies while the weapon is <b>anywhere in the inventory</b> — the same test
     * {@code Hex.carries} makes, not {@code holds}. Sheathing it does not lift the curse; only
     * putting it down does.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPreservedConsume(PlayerItemConsumeEvent event) {
        cutSaturation(event.getPlayer());
    }

    /**
     * Cake is eaten by interacting with the block, so it never raises {@link PlayerItemConsumeEvent}
     * and would otherwise be a free full-saturation meal for a hex holder.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPreservedCake(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getClickedBlock() == null || event.getClickedBlock().getType() != Material.CAKE) return;
        cutSaturation(event.getPlayer());
    }

    /**
     * Samples saturation now and, on the next tick, keeps only {@code saturation-multiplier} of
     * whatever the meal added.
     *
     * <p>The correction cannot happen in the event: vanilla applies food and saturation <i>after</i>
     * {@link PlayerItemConsumeEvent} fires, so there is nothing to modify yet. Sampling before and
     * fixing up once the value exists is the only reliable order.
     */
    private void cutSaturation(Player player) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null || !cfg.isEnabled("ice")) return;
        if (!cfg.flag("ice", "preserved", "enabled", PRESERVED_ENABLED)) return;
        if (!carriesIceHex(player)) return;

        final float before = player.getSaturation();
        final float multiplier =
                (float) cfg.number("ice", "preserved", "saturation-multiplier", PRESERVED_SATURATION_MULT);

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            // Re-check: a player can drop or stash the weapon during the eat animation, and
            // correcting a meal for a weapon they no longer carry would be wrong.
            if (!carriesIceHex(player)) return;

            float gain = player.getSaturation() - before;
            if (gain <= 0f) return; // nothing was gained (already full, or the eat was interrupted)

            // Vanilla clamps saturation to the current food level, and the corrected value is always
            // below the one it just accepted, so no manual clamp is needed here.
            player.setSaturation(before + gain * multiplier);

            lastPreservedTrigger.put(player.getUniqueId(), System.currentTimeMillis());
            player.playSound(player.getLocation(), Sound.BLOCK_POWDER_SNOW_STEP, 0.4f, 1.6f);
        });
    }

    /**
     * The action-bar tell for the curse, composed by {@link me.Beheld.hexedAlpha.HexCooldownDisplay}
     * into its line — sending it directly would be overwritten by the next display tick.
     *
     * @return the indicator, or {@link Component#empty()} unless this player carries the ice weapon
     *         and has had a meal cut within the last {@value #PRESERVED_INDICATOR_MS} ms
     */
    public Component buildPreservedIndicator(Player player) {
        if (player == null) return Component.empty();
        // Timestamp first: this runs on every display tick for every hex holder, and the map lookup
        // is far cheaper than the inventory scan, which only the recently-cut path needs to pay for.
        Long last = lastPreservedTrigger.get(player.getUniqueId());
        if (last == null || System.currentTimeMillis() - last > PRESERVED_INDICATOR_MS) {
            return Component.empty();
        }
        if (!carriesIceHex(player)) return Component.empty();
        return Component.text("\u2744 ", HexColors.ICE).append(Glyphs.name("Preserved", HexColors.ICE));
    }

    /**
     * @return whether the ice weapon is anywhere in this player's inventory — main hand, off hand,
     *         hotbar or storage. Mirrors {@code Hex.carries}, which is the condition the Preserved
     *         curse now applies on.
     */
    private static boolean carriesIceHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isIceHexed(item)) return true;
        }
        return isIceHexed(player.getInventory().getItemInOffHand());
    }

    // --- Passive frost aura: a snow-step trail + slowness I to nearby entities ---

    /**
     * The wielder's passive: a light snow-crumb trail under their feet while they move, and
     * Slowness I on anything living nearby.
     *
     * <p>The trail is deliberately small. It uses {@link Particle#BLOCK} with snow-block data —
     * the vanilla snow-footstep look, small opaque crumbs — rather than {@code SNOWFLAKE}, whose
     * large translucent flakes whited out the holder's own screen at the old 14-per-half-second
     * rate. It also only emits while the player is <b>actually moving</b>: standing still used to
     * cost exactly as much as sprinting. {@link PassiveAuraTask} already draws the rotating identity
     * ring for the held hex, so there is no second ring here.
     */
    private void startPassiveAura() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                ItemStack mainHand = player.getInventory().getItemInMainHand();
                UUID uuid = player.getUniqueId();
                // The snow trail travels with the aura rather than being split off: they share one
                // gate, and a borrowed frost aura with no frost under it would read as a bug.
                if (!PassiveShare.or(isIceHexed(mainHand), player, "ice")) {
                    lastTrailPos.remove(uuid); // dropped the weapon: forget where they were
                    continue;
                }

                Location playerLoc = player.getLocation();

                // Step trail: only while moving, and only horizontally — falling is not a footstep.
                Location previous = lastTrailPos.put(uuid, playerLoc.clone());
                boolean moved = previous != null
                        && previous.getWorld() == playerLoc.getWorld()
                        && horizontalDistance(previous, playerLoc) >= TRAIL_MIN_MOVE;
                if (moved) {
                    int count = HexConfig.get().integer("ice", "ice_hex", "trail-particles", TRAIL_PARTICLES);
                    if (count > 0) {
                        player.getWorld().spawnParticle(Particle.BLOCK, playerLoc, count,
                                0.15, 0.05, 0.15, 0.0, Material.SNOW_BLOCK.createBlockData());
                    }
                }

                for (Entity entity : player.getWorld().getNearbyEntities(
                        playerLoc, PASSIVE_RADIUS, PASSIVE_RADIUS, PASSIVE_RADIUS)) {

                    if (!(entity instanceof LivingEntity living)) continue;
                    if (entity.getUniqueId().equals(uuid)) continue;

                    // Apply Slowness I for 2 seconds (refreshed every pass)
                    living.addPotionEffect(new PotionEffect(
                            PotionEffectType.SLOWNESS, 40, 0, false, false, true));

                    // One flake marks the chilled target — enough to read, not a cloud.
                    if (SNOWFLAKE_PARTICLE != null) {
                        living.getWorld().spawnParticle(SNOWFLAKE_PARTICLE,
                                living.getLocation().add(0, 0.5, 0), 1, 0.1, 0.2, 0.1, 0.002);
                    }
                }
            }
        }, 0L, TRAIL_INTERVAL_TICKS); // a step trail wants a higher rate than the old bloom
    }

    /** @return the distance between two locations ignoring Y, so falling never counts as a step. */
    private static double horizontalDistance(Location a, Location b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // --- Freeze on shift+hit + shield damage interception ---

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        // Check if a frozen entity is trying to deal damage
        if (event instanceof EntityDamageByEntityEvent dmgEvent) {
            Entity damager = dmgEvent.getDamager();
            if (frozenEntities.contains(damager.getUniqueId())) {
                event.setCancelled(true);
                spawnVFX(SNOWFLAKE_PARTICLE, damager.getLocation().add(0, 1, 0), 3, 0.2, 0.2, 0.2, 0);
                return;
            }
        }

        if (!(event.getEntity() instanceof LivingEntity target)) return;

        // Frozen entity takes 25% reduced damage from any source
        if (frozenEntities.contains(target.getUniqueId())) {
            event.setDamage(event.getDamage() * 0.75);
            spawnVFX(SNOWFLAKE_PARTICLE, target.getLocation().add(0, 1, 0), 5, 0.3, 0.3, 0.3, 0);
            return;
        }

        // Player with ice hex sword hits an entity while sneaking — freeze it
        if (!(event instanceof EntityDamageByEntityEvent dmgEvent)) return;
        if (!(dmgEvent.getDamager() instanceof Player player)) return;
        if (!player.isSneaking()) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (!isIceHexed(mainHand)) return;
        if (!HexConfig.get().isEnabled("ice")) return; // hex disabled in config

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();

        // Check cooldown
        if (cooldowns.isActive(player, "ice_hex")) {
            AbilityFeedback.denyCooldown(player, "Ice Hex", "ice_hex", cooldowns.remainingSeconds(player, "ice_hex"));
            return;
        }

        if (target.getUniqueId().equals(player.getUniqueId())) return;
        if (!Trust.get().canHarm(player, target)) return; // trusted players are spared (no freeze, no cooldown)

        // Start cooldown
        cooldowns.start(player, "ice_hex", HexConfig.get().cooldownMs("ice", "ice_hex", COOLDOWN_MS));
        freezeEntity(target, player, FREEZE_TICKS);
    }

    /**
     * Freezes {@code target} with the full Ice Hex Freeze indicator — the FROZEN title + chat, the
     * packed-ice {@link BlockDisplay} cube, position pinning, crack escalation, and thaw cleanup — for
     * {@code durationTicks}. Reusable by other Ice abilities (e.g. Permafrost Lance's finale) so their
     * freezes look identical to the SHIFT_HIT freeze. No-op if {@code target} is already frozen.
     */
    public void freeze(LivingEntity target, Player freezer, int durationTicks) {
        freezeEntity(target, freezer, durationTicks);
    }

    private void freezeEntity(LivingEntity target, Player freezer, int durationTicks) {
        UUID entityId = target.getUniqueId();
        if (!frozenEntities.add(entityId)) return; // already frozen — never stack cubes/tasks
        freezeStartTimes.put(entityId, System.currentTimeMillis());
        int seconds = Math.max(1, durationTicks / 20);

        target.addPotionEffect(new PotionEffect(
                PotionEffectType.SLOWNESS, durationTicks, 255, false, false, true));
        target.addPotionEffect(new PotionEffect(
                PotionEffectType.JUMP_BOOST, durationTicks, 128, false, false, true));

        if (target instanceof Player frozenPlayer) {
            frozenPlayer.sendMessage(Component.text(
                    "You have been frozen by " + freezer.getName() + "!",
                    NamedTextColor.AQUA));
            AbilitySounds.note(frozenPlayer, Sound.ENTITY_PLAYER_HURT_FREEZE, 1.0f, 0.8f);
            // "FROZEN" title popup
            frozenPlayer.showTitle(net.kyori.adventure.title.Title.title(
                    Component.text("FROZEN", NamedTextColor.AQUA, TextDecoration.BOLD),
                    Component.text("for " + seconds + " seconds", NamedTextColor.GRAY),
                    net.kyori.adventure.title.Title.Times.times(
                            java.time.Duration.ofMillis(100),
                            java.time.Duration.ofMillis(durationTicks * 50L),
                            java.time.Duration.ofMillis(500)
                    )
            ));
        }
        freezer.sendMessage(Component.text(
                "You froze " + target.getName() + " for " + seconds + " seconds!",
                NamedTextColor.AQUA));

        // SFX: dramatic freeze impact
        Location impactLoc = target.getLocation();
        AbilitySounds.note(impactLoc, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.6f);
        AbilitySounds.note(impactLoc, Sound.ENTITY_WARDEN_AMBIENT, 0.6f, 2.0f);
        AbilitySounds.note(impactLoc, Sound.BLOCK_GLASS_BREAK, 1.0f, 0.8f);

        // VFX: explosion of ice particles
        Location targetLoc = target.getLocation().add(0, 1, 0);
        spawnVFX(SNOWFLAKE_PARTICLE, targetLoc, 80, 1.0, 1.0, 1.0, 0.02);
        spawnVFX(SNOWFLAKE_PARTICLE, targetLoc, 40, 0.8, 0.8, 0.8, 0);
        spawnVFX(ITEM_SNOWBALL_PARTICLE, targetLoc, 20, 0.6, 0.6, 0.6, 0.01);
        spawnVFX(Particle.CLOUD, targetLoc, 30, 0.5, 0.5, 0.5, 0.01);
        spawnVFX(Particle.END_ROD, targetLoc, 35, 0.5, 0.8, 0.5, 0.08);
        spawnRing(target.getLocation(), SNOWFLAKE_PARTICLE, 1.6, 24, 0.02);
        // Layered SVM-style frost palette: pale-blue small dust + white larger dust + ice shards.
        targetLoc.getWorld().spawnParticle(Particle.DUST, targetLoc, 30, 0.7, 0.9, 0.7, 0.0,
                new Particle.DustOptions(Color.fromRGB(166, 204, 255), 0.6f));
        targetLoc.getWorld().spawnParticle(Particle.DUST, targetLoc, 15, 0.6, 0.8, 0.6, 0.0,
                new Particle.DustOptions(Color.fromRGB(230, 245, 255), 1.4f));
        targetLoc.getWorld().spawnParticle(Particle.BLOCK, targetLoc, 25, 0.6, 0.8, 0.6, 0.0,
                Material.ICE.createBlockData());
        AbilitySounds.note(impactLoc, Sound.BLOCK_POWDER_SNOW_BREAK, 1.2f, 0.8f);
        AbilitySounds.note(impactLoc, Sound.ENTITY_PLAYER_HURT_FREEZE, 1.0f, 0.7f);

        Location freezeLoc = target.getLocation().clone();

        // Spawn ice cube (BlockDisplay) around the frozen entity
        spawnIceCube(entityId, freezeLoc);

        // Periodically snap the entity back and apply effects
        BukkitTask task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!target.isValid() || !frozenEntities.contains(entityId)) return;

            Location current = target.getLocation();
            current.setX(freezeLoc.getX());
            current.setY(freezeLoc.getY());
            current.setZ(freezeLoc.getZ());
            target.teleport(current);

            // Frostbite DoT: 1 damage per second (0.5 hearts)
            target.damage(1.0);

            // Breath particles: small white clouds from mouth area
            Location breathLoc = target.getLocation().add(0, 1.5, 0);
            spawnVFX(Particle.CLOUD, breathLoc, 3, 0.1, 0.1, 0.1, 0.001);

            // Ice cube cracks: intensify over time
            long frozenTime = System.currentTimeMillis() - freezeStartTimes.getOrDefault(entityId, System.currentTimeMillis());
            int crackIntensity = (int) (frozenTime / 1000); // 1 crack per second
            if (crackIntensity > 0) {
                spawnVFX(Particle.CRIT, target.getLocation().add(0, 1, 0), crackIntensity * 2, 0.3, 0.5, 0.3, 0.1);
            }

            // VFX: continuous ice aura
            spawnVFX(SNOWFLAKE_PARTICLE,
                    target.getLocation().add(0, 1, 0), 15, 0.4, 0.6, 0.4, 0.005);
            spawnVFX(ITEM_SNOWBALL_PARTICLE,
                    target.getLocation().add(0, 0.5, 0), 8, 0.3, 0.3, 0.3, 0);
        }, 0L, 5L); // runs every 0.25 seconds

        freezeTasks.put(entityId, task);

        // Unfreeze after 5 seconds with thaw slow
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            unfreezeEntity(entityId);
            if (target instanceof Player frozenPlayer && target.isValid()) {
                frozenPlayer.sendMessage(Component.text("You have been unfrozen!",
                        NamedTextColor.GRAY));
                // Thaw slow: Slowness I for 2 seconds after unfreeze
                frozenPlayer.addPotionEffect(new PotionEffect(
                        PotionEffectType.SLOWNESS, 40, 0, false, false, true));
                // SFX: thaw sound
                AbilitySounds.note(frozenPlayer, Sound.BLOCK_SNOW_BREAK, 1.0f, 1.2f);
                AbilitySounds.note(frozenPlayer, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 0.8f);
                // VFX: thaw burst (shatter effect)
                spawnVFX(Particle.CLOUD,
                        frozenPlayer.getLocation().add(0, 1, 0), 40, 0.8, 0.8, 0.8, 0.05);
                spawnVFX(SNOWFLAKE_PARTICLE,
                        frozenPlayer.getLocation().add(0, 1, 0), 50, 1.2, 1.0, 1.2, 0.1);
                spawnVFX(Particle.END_ROD,
                        frozenPlayer.getLocation().add(0, 1, 0), 40, 0.8, 1.0, 0.8, 0.12);
                spawnRing(frozenPlayer.getLocation(), SNOWFLAKE_PARTICLE, 1.4, 20, 0.05);
            }
        }, durationTicks);
    }

    private void unfreezeEntity(UUID entityId) {
        frozenEntities.remove(entityId);
        freezeStartTimes.remove(entityId);
        BukkitTask task = freezeTasks.remove(entityId);
        if (task != null) {
            task.cancel();
        }
        removeIceCube(entityId);
    }

    // --- Ice cube (BlockDisplay) ---

    private void spawnIceCube(UUID entityId, Location location) {
        Location displayLoc = location.clone();
        displayLoc.setY(displayLoc.getY() - 0.5); // pivot is at base, raise to encase entity
        displayLoc.setYaw(0f);
        displayLoc.setPitch(0f);

        BlockDisplay display = displayLoc.getWorld().spawn(
                displayLoc, BlockDisplay.class, bd -> {
                    BlockData iceData = Material.PACKED_ICE.createBlockData();
                    bd.setBlock(iceData);

                    // Scale the block slightly larger than the entity
                    Transformation transform = new Transformation(
                            new Vector3f(-0.6f, -0.25f, -0.6f),  // left translation to center
                            new org.joml.Quaternionf(),         // no rotation
                            new Vector3f(1.2f, 2.5f, 1.2f),    // scale: 1.2 wide, 2.5 tall, 1.2 deep
                            new org.joml.Quaternionf()          // no right rotation
                    );
                    bd.setTransformation(transform);

                    bd.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
                    // A MULTIPLIER on the 64-block base, not a distance: 64f asked for 4096 blocks.
                    bd.setViewRange(2.0f);
                }
        );

        // Track for orphan-sweep/disable cleanup; removeIceCube pairs the untrack.
        me.Beheld.hexedAlpha.core.vfx.VfxSession.register(display, "ice", null);
        iceCubes.put(entityId, display);
    }

    private void removeIceCube(UUID entityId) {
        BlockDisplay display = iceCubes.remove(entityId);
        if (display != null && display.isValid()) {
            // Spawn shatter particles at the cube location
            Location loc = display.getLocation().add(0, 1, 0);
            spawnVFX(SNOWFLAKE_PARTICLE, loc, 60, 1.0, 1.2, 1.0, 0.1);
            spawnVFX(Particle.CLOUD, loc, 20, 0.8, 0.8, 0.8, 0.02);
            spawnVFX(Particle.END_ROD, loc, 30, 0.9, 1.0, 0.9, 0.1);
            spawnRing(display.getLocation(), SNOWFLAKE_PARTICLE, 1.3, 18, 0.05);
            AbilitySounds.note(display.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.5f, 1.0f);
            AbilitySounds.note(display.getLocation(), Sound.BLOCK_POWDER_SNOW_BREAK, 1.2f, 0.9f);

            me.Beheld.hexedAlpha.core.vfx.VfxSession.unregister(display);
            display.remove();
        }
    }

    // --- VFX helper: only spawns if the particle is valid ---

    private void spawnVFX(Particle particle, Location loc, int count,
                          double dx, double dy, double dz, double speed) {
        if (particle == null) return;
        loc.getWorld().spawnParticle(particle, loc, count, dx, dy, dz, speed);
    }

    /** Spawns a ground-level ring of particles for shockwave-style pop. */
    private void spawnRing(Location center, Particle particle, double radius, int points, double speed) {
        if (particle == null) return;
        for (int i = 0; i < points; i++) {
            double angle = (2 * Math.PI * i) / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0.15, Math.sin(angle) * radius);
            center.getWorld().spawnParticle(particle, point, 1, 0, 0, 0, speed);
        }
    }

    // --- Cleanup ---

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        // Clear cooldowns for this player
        HexedAlpha.getInstance().getCooldownManager().clearAll(player);

        if (frozenEntities.remove(uuid)) {
            freezeStartTimes.remove(uuid);
            BukkitTask task = freezeTasks.remove(uuid);
            if (task != null) task.cancel();
            removeIceCube(uuid);
        }

        // Drop any dome the quitting player was holding. VfxCleanup.onQuit also reaps their owned
        // displays, but this cancels the session's task and clears the map entry too.
        lastTrailPos.remove(uuid);
        lastPreservedTrigger.remove(uuid);

        // Thaw the quitting player, so they do not come back frozen.
        if (frozenUntil.remove(uuid) != null) {
            player.setFreezeTicks(0);
        }

        RimeguardSession dome = rimeguards.remove(uuid);
        if (dome != null) dome.removeSilently();
        endWard(uuid);
    }
}
