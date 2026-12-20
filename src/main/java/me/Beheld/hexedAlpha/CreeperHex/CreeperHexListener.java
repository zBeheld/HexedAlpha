package me.Beheld.hexedAlpha.CreeperHex;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameEvent;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;

public class CreeperHexListener implements Listener {

    public static final NamespacedKey hasCreeperHexKey =
            new NamespacedKey("hexed", "hascreeperhex");

    private final JavaPlugin plugin;

    // Stab shot (replaces the old Summon TNT) — a destructive trench carved from
    // the aim point down to bedrock, plus a clamped point-blank hit to players.
    // Destruction strength and player damage are independent knobs (see below).
    public static final long STAB_COOLDOWN_MS = 40_000;
    private static final double STAB_RANGE = 50.0;        // how far away you can aim the stab
    private static final int STAB_VERTICAL_STEP = 3;      // trench: one explosion every N blocks downward (higher = less lag)
    private static final float DESTRUCTION_POWER = 10.0f; // trench/surface: block-breaking power; wider radius = more destruction
    private static final double STAB_PLAYER_DAMAGE = 6.0; // max damage a stab deals a non-immune player (3 hearts)

    // True only while a stab's explosions are firing this tick, so onExplosionDamage
    // can clamp the (destruction-tuned) blast to STAB_PLAYER_DAMAGE for players.
    private boolean stabInProgress = false;

    // Detonation
    public static final long DETONATION_COOLDOWN_MS = 30_000;
    private static final int DETONATION_FUSE_TICKS = 30; // ~1.5s creeper-style swell
    private static final float DETONATION_POWER = 3.0f;       // DAMAGE blast — entity damage/knockback (unchanged)
    private static final float DETONATION_BLAST_POWER = 12.0f; // VISUAL/terrain blast — much larger, deals no player damage
    private static final boolean DETONATION_BREAK_BLOCKS = true;
    private static final double DETONATION_HEALTH = 2.0; // left at 1 heart

    // True only while the large (visual/terrain) detonation blast is firing, so the
    // explosion-damage and knockback handlers can suppress its effect on players —
    // the separate DETONATION_POWER blast still delivers the original hit.
    private boolean detonationBlastInProgress = false;

    // The caster of whichever Creeper explosion is firing this tick (stab or detonation).
    // Set only for the synchronous duration of a blast, so onExplosionDamage/Knockback can
    // consult Trust and spare an ally the caster trusts. Cleared in a finally, never sticky.
    private Player explosionSource = null;

    private static CreeperHexListener instance;

    public CreeperHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
    }

    /** @return the live listener, for another hex borrowing Stab Shot. */
    public static CreeperHexListener getInstance() {
        return instance;
    }

    /**
     * Fires Stab Shot for another hex.
     *
     * <p>Built for Vorax's Maw, which brings TNT back up. The public door onto the same
     * implementation: one trench, one surface blast, one damage clamp, one set of terrain rules.
     *
     * <p><b>One deliberate difference from a Creeper holder's own stab.</b> The caster is spared its
     * blast outright for the duration. A Creeper holder is already immune through this hex's
     * explosion passive, so nothing changes for them; anyone else calling this would otherwise be
     * caught by their own clamped surface explosion, which would make the borrowed ability a way to
     * hurt yourself at considerable expense.
     */
    public void castStabShot(Player caster) {
        if (caster == null) return;
        java.util.UUID casterId = caster.getUniqueId();
        stabCasters.add(casterId);
        try {
            stabShot(caster);
        } finally {
            stabCasters.remove(casterId);
        }
    }

    /**
     * Whoever is mid-stab, so their own blast cannot touch them whichever hex fired it.
     *
     * <p>A set rather than a field: two players can stab in the same tick, and the explosions are
     * synchronous within one cast but the casts are not serialised with each other.
     */
    private final java.util.Set<java.util.UUID> stabCasters = new java.util.HashSet<>();

    public static boolean isCreeperHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasCreeperHexKey, PersistentDataType.BOOLEAN);
    }

    // --- Block placement: the consumable can't be placed ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (CreeperHexItem.isCreeperHex(event.getItemInHand())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Creeper Hex cannot be placed. Use it in an anvil with a sword.",
                    NamedTextColor.RED));
        }
    }

    // --- Passive: footsteps make no sound (suppress movement vibrations) ---

    @EventHandler(ignoreCancelled = true)
    public void onGameEvent(GenericGameEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        GameEvent ge = event.getEvent();
        if (ge != GameEvent.STEP && ge != GameEvent.HIT_GROUND && ge != GameEvent.SWIM) return;

        if (!passivesActive(player)) return;
        event.setCancelled(true);
    }

    // --- Passive: explosions don't hurt you ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                && cause != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) return;

        // Holding the Creeper Hex, or borrowing it, = full explosion immunity (incl. your own
        // stab). Blacklistable: it is a binary immunity, so a bond doubles it outright.
        if (PassiveShare.orUnlessBlacklisted(
                isCreeperHexed(player.getInventory().getItemInMainHand()), player, "creeper",
                "explosion")) {
            event.setCancelled(true);
            return;
        }

        // Whoever is mid-stab is never hurt by their own stab. For a Creeper holder this is
        // already true through the immunity above; it is here for a hex that borrowed the ability
        // and has no such passive.
        if (stabCasters.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        // The large detonation blast is visual/terrain only — it must not add any
        // player damage. The separate DETONATION_POWER blast handles the real hit.
        if (detonationBlastInProgress) {
            event.setCancelled(true);
            return;
        }

        // Honour trust: a Creeper explosion must not harm a player the caster trusts.
        Trust trust = Trust.get();
        if (explosionSource != null && trust != null && !trust.canHarm(explosionSource, player)) {
            event.setCancelled(true);
            return;
        }

        // During a stab, the explosion power is tuned for destruction (DESTRUCTION_POWER),
        // which would one-shot players. Clamp the hit to STAB_PLAYER_DAMAGE while
        // preserving natural distance falloff below the cap.
        if (stabInProgress) {
            event.setDamage(Math.min(event.getDamage(), STAB_PLAYER_DAMAGE));
        }
    }

    // --- Passive: explosions don't knock you back ---

    @EventHandler(ignoreCancelled = true)
    public void onExplosionKnockback(EntityKnockbackEvent event) {
        if (event.getCause() != EntityKnockbackEvent.Cause.EXPLOSION) return;
        if (!(event.getEntity() instanceof Player player)) return;
        // The large detonation blast is visual/terrain only — don't let its bigger
        // radius add extra knockback; the DETONATION_POWER blast gives the real push.
        if (detonationBlastInProgress) {
            event.setCancelled(true);
            return;
        }
        // Trusted allies of the caster take no knockback from the blast either.
        Trust trust = Trust.get();
        if (explosionSource != null && trust != null && !trust.canHarm(explosionSource, player)) {
            event.setCancelled(true);
            return;
        }
        if (!PassiveShare.orUnlessBlacklisted(
                isCreeperHexed(player.getInventory().getItemInMainHand()), player, "creeper",
                "explosion")) {
            return;
        }
        event.setCancelled(true);
    }

    /** @return whether this player has Creeper's passives, a borrowed pact included. */
    private static boolean passivesActive(Player player) {
        return PassiveShare.or(
                isCreeperHexed(player.getInventory().getItemInMainHand()), player, "creeper");
    }

    // --- Abilities ---

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (!HexConfig.get().isEnabled("creeper")) return; // hex disabled in config

        // Sneak + Right-click: Stab shot
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            Player player = event.getPlayer();
            if (event.getHand() != EquipmentSlot.HAND) return; // ignore the off-hand duplicate
            if (!player.isSneaking()) return;
            if (!isCreeperHexed(player.getInventory().getItemInMainHand())) return;

            CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
            if (cooldowns.isActive(player, "stab")) {
                AbilityFeedback.denyCooldown(player, "Stab shot", "stab", cooldowns.remainingSeconds(player, "stab"));
                return;
            }

            cooldowns.start(player, "stab", HexConfig.get().cooldownMs("creeper", "stab", STAB_COOLDOWN_MS));
            stabShot(player);
        }

        // Sneak + Left-click: Detonation
        if (event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK) {
            Player player = event.getPlayer();
            if (!player.isSneaking()) return;
            if (!isCreeperHexed(player.getInventory().getItemInMainHand())) return;

            CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
            if (cooldowns.isActive(player, "detonation")) {
                AbilityFeedback.denyCooldown(player, "Detonation", "detonation", cooldowns.remainingSeconds(player, "detonation"));
                return;
            }

            cooldowns.start(player, "detonation", HexConfig.get().cooldownMs("creeper", "detonation", DETONATION_COOLDOWN_MS));
            detonate(player);
        }
    }

    /**
     * Stab shot — finds what the player is aiming at, carves a wide destructive
     * trench down into the earth, and detonates a surface explosion at the aim
     * point. All blasts are tuned for destruction (DESTRUCTION_POWER); player
     * damage is decoupled and clamped to STAB_PLAYER_DAMAGE in onExplosionDamage
     * (via stabInProgress), so terrain destruction and player damage tune apart.
     */
    private void stabShot(Player player) {
        World world = player.getWorld();
        Location eye = player.getEyeLocation();

        // Aim point: the first block OR living entity under the crosshair. Plain
        // rayTraceBlocks ignores entities, so aiming at an opponent used to pass
        // through them and land on a block behind/below, dealing no damage.
        Location target;
        RayTraceResult ray = world.rayTrace(eye, eye.getDirection(), STAB_RANGE,
                FluidCollisionMode.NEVER, true, 0.5,
                e -> e instanceof LivingEntity && !e.equals(player));
        if (ray != null && ray.getHitPosition() != null) {
            target = ray.getHitPosition().toLocation(world);
        } else {
            target = eye.add(eye.getDirection().multiply(STAB_RANGE));
        }

        // Surface (air block just above the ground) at the aim point.
        Location surface = findGroundLevel(world, target.clone().add(0, 3, 0));

        // RegionGuard: only carve terrain where the caster is allowed to build. Where
        // they can't, the blast still fires (entity damage where PvP is allowed) but
        // breaks no blocks. Checked once at the aim point (fails open without WorldGuard).
        RegionGuard region = HexedAlpha.getInstance().getRegionGuard();
        boolean canBreak = region == null || region.canModifyTerrain(player, surface);

        // stabInProgress gates the damage clamp in onExplosionDamage; explosionSource
        // gates the Trust check there. All the stab explosions below run synchronously
        // this tick, so both are only ever set during this one cast; the finally
        // guarantees they can't stick.
        stabInProgress = true;
        explosionSource = player;
        try {
            // Carve a destructive trench DOWN into the earth, surface to bedrock.
            // Destruction-only explosions (4-arg, no source) that break blocks as
            // terrain FX. A single column per layer — DESTRUCTION_POWER already
            // clears ~±4 blocks, so a ring of offsets was redundant and just added
            // lag. Starting one block BELOW the surface so the trench doesn't overlap
            // (and pre-absorb) the damaging surface blast fired afterwards. Stepping
            // by STAB_VERTICAL_STEP keeps the explosion count down on a full-depth
            // trench. (Must stay on the main thread — no async.) Skipped entirely where
            // the caster can't build — a trench with no block-breaking is pointless spam.
            if (canBreak) {
                int minY = world.getMinHeight();
                for (int y = (int) surface.getY() - 1; y >= minY; y -= STAB_VERTICAL_STEP) {
                    Location loc = new Location(world, surface.getX(), y, surface.getZ());
                    world.createExplosion(loc, DESTRUCTION_POWER, false, true);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 12, 0.2, 0.3, 0.2, 0.05);
                }
            }

            // Surface explosion with clear line of sight, fired AFTER the trench so
            // the trench can't pre-absorb it. Its power is a DESTRUCTION value too —
            // player damage is clamped separately to STAB_PLAYER_DAMAGE in
            // onExplosionDamage. The caster is the source for kill attribution; they
            // stay immune via the Creeper Hex passives. setFire=false; breaks blocks
            // only where the caster may build so entity damage still lands in arenas.
            world.createExplosion(surface, DESTRUCTION_POWER, false, canBreak, player);
        } finally {
            stabInProgress = false;
            explosionSource = null;
        }

        player.sendMessage(Component.text("The hex drives a stab into the earth!", NamedTextColor.GREEN));
        AbilitySounds.note(surface, Sound.ENTITY_CREEPER_PRIMED, 1.4f, 0.6f);
        AbilitySounds.note(surface, Sound.ITEM_TRIDENT_THUNDER, 0.8f, 1.0f);
        world.spawnParticle(Particle.ELECTRIC_SPARK, surface.clone().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.1);
    }

    /** Scans downward from {@code start} until the first non-air block, returning the space above it. */
    private Location findGroundLevel(World world, Location start) {
        Location ground = start.clone();
        while (ground.getY() > world.getMinHeight() && ground.getBlock().getType().isAir()) {
            ground.subtract(0.0, 1.0, 0.0);
        }
        return ground.add(0.0, 1.0, 0.0);
    }

    private void detonate(Player player) {
        World world = player.getWorld();
        AbilitySounds.note(player.getLocation(), Sound.ENTITY_CREEPER_PRIMED, 1.3f, 1.0f);

        final int[] ticks = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!player.isOnline()) {
                task.cancel();
                return;
            }

            if (ticks[0]++ >= DETONATION_FUSE_TICKS) {
                task.cancel();
                Location loc = player.getLocation();

                // RegionGuard: only carve terrain where the caster may build.
                RegionGuard region = HexedAlpha.getInstance().getRegionGuard();
                boolean canBreak = region == null || region.canModifyTerrain(player, loc);

                // explosionSource gates the Trust check in onExplosionDamage/Knockback
                // so a trusted ally is spared; cleared in the finally.
                explosionSource = player;
                try {
                    // Large visual/terrain blast — damage and knockback to players are
                    // suppressed (via detonationBlastInProgress), so it only makes the
                    // explosion bigger and carves more terrain where building is allowed.
                    detonationBlastInProgress = true;
                    try {
                        world.createExplosion(loc, DETONATION_BLAST_POWER, false, canBreak && DETONATION_BREAK_BLOCKS);
                    } finally {
                        detonationBlastInProgress = false;
                    }

                    // The real hit — unchanged power and no block-breaking, so entity
                    // damage and knockback stay exactly as before.
                    world.createExplosion(loc, DETONATION_POWER, false, false, player);
                } finally {
                    explosionSource = null;
                }
                world.spawnParticle(Particle.EXPLOSION_EMITTER, loc.clone().add(0, 1, 0), 1, 0, 0, 0, 0);

                // The blast can't hurt the wielder, but it leaves them on a sliver.
                if (player.getHealth() > DETONATION_HEALTH) {
                    player.setHealth(DETONATION_HEALTH);
                }
                return;
            }

            // Creeper-style swell while the fuse burns.
            Location loc = player.getLocation().add(0, 1, 0);
            world.spawnParticle(Particle.SMOKE, loc, 6, 0.4, 0.6, 0.4, 0.02);
            world.spawnParticle(Particle.FLAME, loc, 2, 0.3, 0.4, 0.3, 0.01);
        }, 0L, 1L);
    }

    // --- Cleanup ---

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        HexedAlpha.getInstance().getCooldownManager().clearAll(event.getPlayer());
    }
}
