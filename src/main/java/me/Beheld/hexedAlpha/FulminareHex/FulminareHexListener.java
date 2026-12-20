package me.Beheld.hexedAlpha.FulminareHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public class FulminareHexListener implements Listener {

    /** Marks a weapon (a Trident) that has absorbed the Fulminare Hex. */
    public static final NamespacedKey hasFulminareHexKey =
            new NamespacedKey("hexed", "hasfulminarehex");

    // --- Conductor (passive) ---
    private static final long CONDUCTOR_WINDOW_MS = 3000;   // chain window between hits
    private static final long CONDUCTOR_BUFF_MS = 3000;     // how long the reach buff lasts
    private static final double CONDUCTOR_REACH_BONUS = 4.0; // +reach granted at max stacks
    private static final int CONDUCTOR_MAX_STACKS = 5;      // stacks needed to fire the buff

    // --- Thunder Absorption (passive) ---
    private static final double THUNDER_HEAL = 4.0;         // health restored on lightning (2 hearts)
    private static final int THUNDER_REPAIR = 50;           // durability mended on the staff
    private static final long THUNDER_HEAL_COOLDOWN_MS = 5000; // min gap between absorption heals

    // --- Eye of the Storm (active 1) ---
    public static final long EYE_COOLDOWN_MS = 45_000;
    private static final double EYE_RANGE = 30.0;           // how far the storm can be placed
    private static final int EYE_DURATION_TICKS = 200;      // 10s storm
    private static final double EYE_RADIUS = 6.0;           // strike / effect radius
    private static final double EYE_CLOUD_HEIGHT = 8.0;     // canopy height above the center
    private static final int EYE_INTERVAL_TICKS = 20;       // one storm pulse per second
    private static final int EYE_STRIKES_PER_INTERVAL = 2;  // scattered lightning bolts around the zone per pulse
    private static final int EYE_TARGET_STRIKES = 5;        // bolts slammed directly onto the anchored target per pulse
    private static final int EYE_DISORIENT_TICKS = 60;      // nausea/darkness refresh per pulse

    // --- Thundering Ascent (active 2) ---
    public static final long ASCENT_COOLDOWN_MS = 60_000;
    private static final double ASCENT_RANGE = 25.0;        // target acquisition range
    private static final double ASCENT_SQUARE_RADIUS = 2.0; // half-width of the mirror square
    private static final int ASCENT_STEPS = 12;             // corner-to-corner bounces
    private static final double ASCENT_HEIGHT_PER_STEP = 1.5; // height gained per bounce
    private static final int ASCENT_INTERVAL_TICKS = 3;     // ticks between bounces (rapid)
    private static final int ASCENT_PAUSE_TICKS = 10;       // hang time at the top before the slam
    private static final double ASCENT_SLAM_DAMAGE = 9.0;   // impact damage (4.5 hearts)
    private static final int ASCENT_NAUSEA_TICKS = 100;     // nausea applied on impact (5s)
    // Hard maximum lifetime in the guard set: full ascent + slam pause + a generous
    // margin. A safety-net timer force-frees the victim after this so nothing — not
    // even a thrown VFX call — can ever leave them permanently invincible.
    private static final int ASCENT_SAFETY_TICKS =
            ASCENT_STEPS * ASCENT_INTERVAL_TICKS + ASCENT_PAUSE_TICKS + 60;

    // --- Lightning VFX palette (the shared electric-arc look across every ability) ---
    // The signature 3-layer dust trio, emitted together at a point for the arc look.
    private static final Color ARC_PALE_CYAN    = Color.fromRGB(178, 255, 255);
    private static final Color ARC_BRIGHT_CYAN  = Color.fromRGB( 51, 255, 255);
    private static final Color ARC_VOLT_YELLOW  = Color.fromRGB(255, 222,   0);
    private static final Color ARC_CORE_MAGENTA = Color.fromRGB(255,   0, 128); // energized core
    private static final float ARC_SIZE_PALE    = 1.6f;
    private static final float ARC_SIZE_BRIGHT  = 1.4f;
    private static final float ARC_SIZE_VOLT    = 1.35f;
    private static final float ARC_SIZE_CORE    = 1.2f;
    private static final int ARC_DUST_COUNT     = 1;     // per-layer dust count per arcDust point
    private static final double BEAM_SPACING    = 0.25;  // blocks between beam sample points
    private static final int BEAM_MAX_STEPS     = 80;    // hard cap on points for one beam
    private static final int FLASH_BURST_COUNT  = 30;    // END_ROD points for a white impact flash
    // Layered thunder pitches for a fat clap.
    private static final float[] THUNDER_PITCHES = {2.0f, 1.5f, 1.0f, 0.5f};

    /** Stable key for the Conductor reach modifier, so we never stack duplicates. */
    private static final NamespacedKey CONDUCTOR_REACH_MODIFIER_KEY =
            new NamespacedKey("hexed", "fulminare_conductor_reach");

    // Conductor / Voltaic state lives in the player's PDC so it persists with them.
    private static final NamespacedKey CONDUCTOR_STACKS_KEY =
            new NamespacedKey("hexed", "fulminare_conductor_stacks");
    private static final NamespacedKey CONDUCTOR_LASTHIT_KEY =
            new NamespacedKey("hexed", "fulminare_conductor_lasthit");

    private final JavaPlugin plugin;

    // Victims currently mid-Thundering-Ascent — environmental/fall damage is
    // suppressed for these so only the final slam lands. A UUID is removed right
    // before the slam so the slam damage itself isn't cancelled.
    private final Set<UUID> ascendingVictims = new HashSet<>();

    public FulminareHexListener(JavaPlugin plugin) {
        this.plugin = plugin;
        registerInvokers();
    }

    /** True if the given item is a Fulminare Staff (the hexed trident). */
    public static boolean isFulminareHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasFulminareHexKey, PersistentDataType.BOOLEAN);
    }

    // --- Block placement: the consumable can't be placed ---

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (FulminareHexItem.isFulminareHex(event.getItemInHand())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Fulminare Hex cannot be placed. Use it in an anvil with a trident.",
                    NamedTextColor.RED));
        }
    }

    // --- Landed-hit passives: Conductor + Voltaic Skin ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDealDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target)) return;

        // A landed hit counts from either a melee swing with the staff or a thrown
        // Fulminare Staff trident. resolveAttacker validates both and returns the holder.
        Player player = resolveAttacker(event.getDamager());
        if (player == null) return;
        if (target.equals(player)) return;

        handleConductor(player);
    }

    // --- Passive: a thrown Fulminare Staff calls down lightning where it lands ---

    @EventHandler(ignoreCancelled = true)
    public void onTridentLand(org.bukkit.event.entity.ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Trident trident)) return;
        if (!isFulminareHexed(trident.getItemStack())) return;
        if (!(trident.getShooter() instanceof Player)) return;

        // Strike where it actually landed: the hit block face, the struck entity, or
        // the trident's own position as a fallback.
        Location strike = trident.getLocation();
        if (event.getHitBlock() != null) {
            strike = event.getHitBlock().getLocation().add(0.5, 1.0, 0.5);
        } else if (event.getHitEntity() != null) {
            strike = event.getHitEntity().getLocation();
        }

        World world = trident.getWorld();
        world.strikeLightning(strike); // real, damaging lightning where the trident lands

        final Location fx = strike.clone();
        safeVfx(() -> {
            flashBurst(world, fx);
            arcDust(world, fx, 0.4, 3);
            thunderClap(world, fx, 0.9f);
        });
    }

    /**
     * Returns the wielding player if the damager is either (a) a player whose main
     * hand holds a Fulminare Staff, or (b) a thrown Fulminare Staff trident whose
     * shooter is a player. Returns null otherwise.
     */
    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player p) {
            // Widened for Conductor, which is this method's only caller and is a passive. The
            // trident branch below is NOT widened and cannot be: it needs the real hexed trident,
            // so a borrower with no staff to throw is excluded by the item itself.
            return PassiveShare.or(isFulminareHexed(p.getInventory().getItemInMainHand()),
                    p, "fulminare") ? p : null;
        }
        if (damager instanceof Trident trident) {
            ProjectileSource shooter = trident.getShooter();
            if (shooter instanceof Player p && isFulminareHexed(trident.getItemStack())) {
                return p;
            }
        }
        return null;
    }

    /**
     * Conductor: chain hits within CONDUCTOR_WINDOW_MS to build stacks. At max
     * stacks, grant a temporary reach buff and reset. Stacks are dropped if the
     * window elapses with no further hit.
     */
    private void handleConductor(Player player) {
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        long now = System.currentTimeMillis();
        long last = pdc.getOrDefault(CONDUCTOR_LASTHIT_KEY, PersistentDataType.LONG, 0L);
        int stacks = pdc.getOrDefault(CONDUCTOR_STACKS_KEY, PersistentDataType.INTEGER, 0);

        if (now - last <= CONDUCTOR_WINDOW_MS) {
            stacks = Math.min(stacks + 1, CONDUCTOR_MAX_STACKS);
        } else {
            stacks = 1;
        }
        pdc.set(CONDUCTOR_LASTHIT_KEY, PersistentDataType.LONG, now);

        if (stacks >= CONDUCTOR_MAX_STACKS) {
            grantReachBuff(player);
            stacks = 0;
        }
        pdc.set(CONDUCTOR_STACKS_KEY, PersistentDataType.INTEGER, stacks);

        // Expiry: if no newer hit lands within the window, drop all stacks.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            long latest = pdc.getOrDefault(CONDUCTOR_LASTHIT_KEY, PersistentDataType.LONG, 0L);
            if (latest == now) {
                pdc.set(CONDUCTOR_STACKS_KEY, PersistentDataType.INTEGER, 0);
            }
        }, CONDUCTOR_WINDOW_MS / 50);
    }

    /** Grants the +reach buff via a temporary AttributeModifier, never duplicating it. */
    private void grantReachBuff(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        if (attr == null) return;

        // Never stack duplicate modifiers.
        removeReachBuff(player);

        attr.addModifier(new AttributeModifier(
                CONDUCTOR_REACH_MODIFIER_KEY,
                CONDUCTOR_REACH_BONUS,
                AttributeModifier.Operation.ADD_NUMBER));

        World world = player.getWorld();
        Location loc = player.getLocation().add(0, 1, 0);
        // Quick arc burst + a short rising electric hum on the holder.
        safeVfx(() -> {
            arcDust(world, loc, 0.4, 4);
            AbilitySounds.note(loc, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.8f, 1.2f);
            AbilitySounds.note(loc, Sound.ENTITY_GUARDIAN_AMBIENT, 0.7f, 1.6f);
        });
        player.sendActionBar(Component.text(
                "⚡ Conductor surges — reach extended!", NamedTextColor.YELLOW, TextDecoration.BOLD));

        // Remove the buff on expiry.
        Bukkit.getScheduler().runTaskLater(plugin,
                () -> removeReachBuff(player), CONDUCTOR_BUFF_MS / 50);
    }

    /** Strips any Conductor reach modifier we previously added. */
    private void removeReachBuff(Player player) {
        AttributeInstance attr = player.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        if (attr == null) return;
        for (AttributeModifier mod : attr.getModifiers()) {
            if (mod.getKey().equals(CONDUCTOR_REACH_MODIFIER_KEY)) {
                attr.removeModifier(mod);
            }
        }
    }

    // --- Passive: Thunder Absorption ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLightningDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.LIGHTNING) return;

        ItemStack staff = player.getInventory().getItemInMainHand();
        boolean realStaff = isFulminareHexed(staff);
        if (!PassiveShare.or(realStaff, player, "fulminare")) return;

        // The storm never harms the wielder — the bolt is always negated.
        event.setCancelled(true);

        // The heal/repair is rate-limited so chaining bolts (e.g. throwing the trident
        // at your own feet) can't insta-refill health. The damage stays cancelled even
        // while the heal is on cooldown.
        // The heal proc rate-limit lives in the shared cooldown store under an internal key
        // (not shown on the action bar). The damage stays cancelled even while it is gating.
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "thunder_heal")) {
            return;
        }
        cooldowns.start(player, "thunder_heal", THUNDER_HEAL_COOLDOWN_MS);

        AttributeInstance maxAttr = player.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = maxAttr != null ? maxAttr.getValue() : 20.0;
        player.setHealth(Math.min(maxHealth, player.getHealth() + THUNDER_HEAL));

        // Mend the staff's durability via Damageable meta. Holders only, and not because a
        // borrower is being short-changed: there is no staff in their hand to mend. Healing them is
        // the half of this passive that can transfer, so it already has.
        if (realStaff && staff.getItemMeta() instanceof Damageable dmg) {
            dmg.setDamage(Math.max(0, dmg.getDamage() - THUNDER_REPAIR));
            staff.setItemMeta((ItemMeta) dmg);
        }

        // A brief "suction" of arc energy pulled toward the holder + END_ROD streaks
        // + a charge hum, signalling the heal.
        World world = player.getWorld();
        Location loc = player.getLocation().add(0, 1, 0);
        safeVfx(() -> {
            for (int i = 0; i < 12; i++) {
                double angle = 2 * Math.PI * i / 12;
                Location ring = loc.clone().add(Math.cos(angle) * 1.6, 0.2, Math.sin(angle) * 1.6);
                arcDust(world, ring, 0.05, ARC_DUST_COUNT);
            }
            world.spawnParticle(Particle.END_ROD, loc, 16, 0.1, 0.5, 0.1, 0.06);
            AbilitySounds.note(player.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_3, 1.0f, 1.3f);
            AbilitySounds.note(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.9f, 1.4f);
            AbilitySounds.note(player.getLocation(), Sound.ENTITY_GUARDIAN_AMBIENT, 0.7f, 1.5f);
        });
        player.sendActionBar(Component.text(
                "⚡ Thunder Absorption — you drink the storm.", NamedTextColor.YELLOW, TextDecoration.BOLD));
    }

    // --- Active abilities ---

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return; // ignore the off-hand duplicate event

        Player player = event.getPlayer();
        if (!isFulminareHexed(player.getInventory().getItemInMainHand())) return;
        if (!player.isSneaking()) return;

        Action action = event.getAction();
        boolean rightClick = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        boolean leftClick = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;

        if (rightClick) {
            // Sneak + Right-click: Thundering Ascent
            thunderingAscent(player);
        } else if (leftClick) {
            // Sneak + Left-click: Eye of the Storm
            eyeOfTheStorm(player);
        }
    }

    /**
     * Eye of the Storm — ray-trace to a fixed point and conjure a geographically
     * fixed storm there: repeated real lightning, a grey cloud canopy, and
     * disorientation for anyone caught in the radius (the caster is exempt).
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
        me.Beheld.hexedAlpha.core.AbilityCastLog.registerInvoker("eye_of_storm",
                (borrower, scale) -> {
                    eyeOfTheStorm(borrower, true);
                    return true;
                });
    }

    private void eyeOfTheStorm(Player player) {
        eyeOfTheStorm(player, false);
    }

    private void eyeOfTheStorm(Player player, boolean borrowed) {
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (!borrowed && cooldowns.isActive(player, "eye_of_storm")) {
            AbilityFeedback.denyCooldown(player, "Eye of the Storm", "eye_of_storm", cooldowns.remainingSeconds(player, "eye_of_storm"));
            return;
        }

        World world = player.getWorld();
        Location eye = player.getEyeLocation();

        // The storm must be anchored to a victim — only fires when aiming at a living
        // entity. Ray-trace entities (not blocks); abort without cooldown if none.
        RayTraceResult ray = world.rayTraceEntities(eye, eye.getDirection(), EYE_RANGE, 0.5,
                e -> e instanceof LivingEntity && !e.equals(player));
        if (ray == null || !(ray.getHitEntity() instanceof LivingEntity victim)) {
            player.sendActionBar(Component.text(
                    "Eye of the Storm needs a target to anchor to.", NamedTextColor.RED));
            return;
        }

        if (!HexConfig.get().isEnabled("fulminare")) return; // hex disabled in config
        if (!borrowed) {
            cooldowns.start(player, "eye_of_storm", HexConfig.get().cooldownMs("fulminare", "eye_of_storm", EYE_COOLDOWN_MS));
        }
        player.sendMessage(Component.text(
                "A storm gathers over your foe!", NamedTextColor.YELLOW, TextDecoration.BOLD));
        safeVfx(() -> thunderClap(world, victim.getLocation(), 1.0f));

        final UUID casterId = player.getUniqueId();
        // Center follows the victim while they live; if they die/leave it holds at
        // their last known position so the storm still plays out its duration.
        final Location center = victim.getLocation();
        final int[] elapsed = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (elapsed[0] >= EYE_DURATION_TICKS) {
                task.cancel();
                return;
            }
            elapsed[0] += EYE_INTERVAL_TICKS;

            // Keep the eye centered around the victim as they move.
            if (victim.isValid() && victim.getWorld().equals(world)) {
                center.setX(victim.getLocation().getX());
                center.setY(victim.getLocation().getY());
                center.setZ(victim.getLocation().getZ());
            }

            // Intensity ramp: a 5-tier escalation over the storm's life, nudged up by
            // how many players are caught inside, so a crowded storm feels fiercer.
            double progress = Math.min(1.0, (double) elapsed[0] / EYE_DURATION_TICKS);
            int inside = (int) world.getNearbyEntities(center, EYE_RADIUS, EYE_RADIUS * 2, EYE_RADIUS)
                    .stream().filter(e -> e instanceof Player p && !p.getUniqueId().equals(casterId)).count();
            final int tier = Math.min(5, 1 + (int) (progress * 4) + Math.min(1, inside / 2));

            // Hammer the anchored target directly: a barrage of real, damaging bolts
            // dropped straight onto the storm's center (which tracks the victim) every
            // pulse, so the foe is relentlessly struck no matter where they run.
            final Location targetStrike = center.clone();
            for (int i = 0; i < EYE_TARGET_STRIKES; i++) {
                world.strikeLightning(targetStrike); // gameplay (damage) directly on the target
                safeVfx(() -> {
                    flashBurst(world, targetStrike);
                    arcDust(world, targetStrike, 0.3, 3);
                    thunderClap(world, targetStrike, 0.9f);
                });
            }

            // Real, damaging lightning scattered across the zone. sqrt() spreads the
            // points uniformly over the whole disc (not bunched at the center), and
            // each bolt is snapped to its own terrain column so strikes vary in height
            // and follow the ground instead of all landing on one flat plane. These
            // surrounding bolts persist alongside the target barrage above.
            for (int i = 0; i < EYE_STRIKES_PER_INTERVAL; i++) {
                double angle = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
                double r = Math.sqrt(ThreadLocalRandom.current().nextDouble()) * EYE_RADIUS;
                double sx = center.getX() + Math.cos(angle) * r;
                double sz = center.getZ() + Math.sin(angle) * r;
                int sy = world.getHighestBlockYAt((int) Math.floor(sx), (int) Math.floor(sz));
                Location strike = new Location(world, sx, sy + 1, sz);
                world.strikeLightning(strike); // gameplay (damage)
                // Per-strike VFX, guarded.
                safeVfx(() -> {
                    flashBurst(world, strike);
                    arcDust(world, strike, 0.2 + 0.05 * tier, 1 + tier / 2);
                    thunderClap(world, strike, 0.4f + 0.12f * tier);
                });
            }

            // All-cosmetic field: grey canopy, glow aura, and a spark crackle field
            // that escalate with the tier. Guarded so a particle error can't abort.
            final Location c = center.clone();
            safeVfx(() -> {
                // Grey storm-cloud canopy hanging above the area (unchanged look).
                Particle.DustOptions grey = new Particle.DustOptions(Color.fromRGB(80, 80, 90), 3.0f);
                for (int i = 0; i < 24; i++) {
                    double angle = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
                    double rr = ThreadLocalRandom.current().nextDouble() * EYE_RADIUS;
                    Location cloud = c.clone().add(
                            Math.cos(angle) * rr, EYE_CLOUD_HEIGHT, Math.sin(angle) * rr);
                    world.spawnParticle(Particle.DUST, cloud, 2, 0.3, 0.2, 0.3, 0.0, grey);
                    world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, cloud, 1, 0.2, 0.1, 0.2, 0.0);
                }
                // Glow aura + electric crackle field within the radius, scaled by tier.
                int field = 4 * tier;
                for (int i = 0; i < field; i++) {
                    double angle = ThreadLocalRandom.current().nextDouble() * 2 * Math.PI;
                    double rr = ThreadLocalRandom.current().nextDouble() * EYE_RADIUS;
                    double h = ThreadLocalRandom.current().nextDouble() * 2.5;
                    Location p = c.clone().add(Math.cos(angle) * rr, h, Math.sin(angle) * rr);
                    world.spawnParticle(Particle.GLOW, p, 1, 0.2, 0.2, 0.2, 0.0);
                    world.spawnParticle(Particle.ELECTRIC_SPARK, p, 1, 0.2, 0.2, 0.2, 0.05);
                }
            });

            // Disorient everyone in the radius except the caster.
            for (Entity entity : world.getNearbyEntities(center, EYE_RADIUS, EYE_RADIUS * 2, EYE_RADIUS)) {
                if (!(entity instanceof Player caught)) continue;
                if (caught.getUniqueId().equals(casterId)) continue;
                if (!Trust.get().canHarm(casterId, caught)) continue; // trusted players are spared
                caught.addPotionEffect(new PotionEffect(
                        PotionEffectType.NAUSEA, EYE_DISORIENT_TICKS, 0, false, false, true));
                caught.addPotionEffect(new PotionEffect(
                        PotionEffectType.DARKNESS, EYE_DISORIENT_TICKS, 0, false, false, true));
            }
        }, 0L, EYE_INTERVAL_TICKS);
    }

    /**
     * Thundering Ascent — ray-trace a living victim, then bounce them around the
     * corners of a conceptual square (spiralling up its central axis) and finally
     * slam them down for massive damage. The square/beam is purely conceptual — no
     * real block or entity is spawned for it.
     */
    private void thunderingAscent(Player player) {
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns.isActive(player, "thundering_ascent")) {
            AbilityFeedback.denyCooldown(player, "Thundering Ascent", "thundering_ascent", cooldowns.remainingSeconds(player, "thundering_ascent"));
            return;
        }

        World world = player.getWorld();
        Location eye = player.getEyeLocation();
        RayTraceResult ray = world.rayTraceEntities(eye, eye.getDirection(), ASCENT_RANGE, 0.5,
                e -> e instanceof LivingEntity && !e.equals(player));
        if (ray == null || !(ray.getHitEntity() instanceof LivingEntity victim)) {
            // No target: abort without consuming the cooldown.
            player.sendActionBar(Component.text("No target for Thundering Ascent.", NamedTextColor.RED));
            return;
        }

        if (!HexConfig.get().isEnabled("fulminare")) return; // hex disabled in config
        cooldowns.start(player, "thundering_ascent", HexConfig.get().cooldownMs("fulminare", "thundering_ascent", ASCENT_COOLDOWN_MS));
        player.sendMessage(Component.text(
                "The storm seizes your foe!", NamedTextColor.YELLOW, TextDecoration.BOLD));

        // Conceptual mirror square in plan view; central axis at the victim's X/Z.
        final double centerX = victim.getLocation().getX();
        final double centerZ = victim.getLocation().getZ();
        final double startY = victim.getLocation().getY();
        final double r = ASCENT_SQUARE_RADIUS;
        // Corners ordered to trace the perimeter: (+r,+r) -> (+r,-r) -> (-r,-r) -> (-r,+r).
        final double[][] corners = {{r, r}, {r, -r}, {-r, -r}, {-r, r}};
        final double maxY = world.getMaxHeight() - 1;

        final UUID victimId = victim.getUniqueId();
        ascendingVictims.add(victimId);

        // Safety net: no matter what throws (a VFX exception, scheduling failure,
        // anything), force-free the victim from the guard set after a hard maximum
        // lifetime so they can never remain permanently invincible.
        Bukkit.getScheduler().runTaskLater(plugin,
                () -> ascendingVictims.remove(victimId), ASCENT_SAFETY_TICKS);

        // Ground anchor for the conceptual central beam, and a tracker for the
        // previous corner so each bounce draws an arc to the next one.
        final Location columnBase = findGroundLevel(world, new Location(world, centerX, startY, centerZ));
        final Location[] prevCorner = { victim.getLocation().clone() };

        final int[] step = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            // Bail cleanly if the victim logged out or died mid-ascent.
            if (ascentEnded(victim)) {
                task.cancel();
                ascendingVictims.remove(victimId);
                return;
            }

            if (step[0] >= ASCENT_STEPS) {
                task.cancel();
                slamDown(player, victim, victimId, world, centerX, centerZ, startY, maxY);
                return;
            }

            int i = step[0];
            double[] c = corners[i % 4];
            double y = Math.min(startY + (i + 1) * ASCENT_HEIGHT_PER_STEP, maxY);
            Location to = new Location(world, centerX + c[0], y, centerZ + c[1],
                    victim.getLocation().getYaw(), victim.getLocation().getPitch());
            // Gameplay first: teleport and advance the step BEFORE any cosmetic call,
            // so a thrown VFX can never stall the loop on the same step.
            Location from = prevCorner[0];
            victim.teleport(to);
            step[0]++;

            // Lightning arc style: the glowing central column (ground -> current top),
            // an arc connecting the previous corner to the new one, a flash at the
            // landing, a moderate clap, and an arc burst around the victim.
            safeVfx(() -> {
                Location columnTop = new Location(world, centerX, to.getY(), centerZ);
                drawBeam(world, columnBase, columnTop, BEAM_SPACING);
                arcCore(world, columnTop);
                drawBeam(world, from.clone().add(0, 1, 0), to.clone().add(0, 1, 0), BEAM_SPACING);
                flashBurst(world, to.clone().add(0, 1, 0));
                thunderClap(world, to, 0.7f);
                arcDust(world, to.clone().add(0, 1, 0), 0.4, 3);
            });
            prevCorner[0] = to.clone();
        }, 0L, ASCENT_INTERVAL_TICKS);
    }

    /**
     * Final stage of Thundering Ascent: lift the victim to the top of the beam,
     * pause briefly, then return them to ground level at the center and deal the
     * explicit slam damage (attributed to the caster). Vanilla fall damage is
     * suppressed throughout, so the slam is the only damage that lands.
     */
    private void slamDown(Player caster, LivingEntity victim, UUID victimId, World world,
                          double centerX, double centerZ, double startY, double maxY) {
        double topY = Math.min(startY + ASCENT_STEPS * ASCENT_HEIGHT_PER_STEP, maxY);
        Location top = new Location(world, centerX, topY, centerZ,
                victim.getLocation().getYaw(), victim.getLocation().getPitch());
        // Gameplay (the teleport) first; cosmetics in a guarded block so a thrown
        // particle/sound can NEVER abort before the descent+slam is scheduled below.
        victim.teleport(top);
        safeVfx(() -> {
            // Charged flash + hum at the apex before the slam.
            flashBurst(world, top);
            arcDust(world, top, 0.5, 4);
            AbilitySounds.note(top, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.2f, 1.4f);
            AbilitySounds.note(top, Sound.ENTITY_GUARDIAN_AMBIENT, 1.0f, 0.8f);
        });

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (ascentEnded(victim)) {
                ascendingVictims.remove(victimId);
                return;
            }

            // Return to ground at the center; teleport resets fall distance so vanilla
            // fall damage won't pre-empt the slam. The victim is still suppressed here,
            // so the drop deals nothing.
            Location impact = findGroundLevel(world, new Location(world, centerX, topY, centerZ));
            victim.teleport(impact);

            // Deal the slam on the NEXT tick: damage applied in the same tick as a
            // teleport is silently dropped by the server (the entity's hurt state
            // hasn't caught up to its new position yet). Clearing noDamageTicks makes
            // sure no leftover invulnerability frames swallow the hit either.
            Bukkit.getScheduler().runTask(plugin, () -> {
                ascendingVictims.remove(victimId);
                if (ascentEnded(victim)) return;

                victim.setNoDamageTicks(0);

                // The slam is dealt as TRUE damage via direct health reduction (like
                // handleVoltaic's Voltaic Skin shock), so it can't be reduced, blocked
                // by PvP/region/protection rules, or swallowed by an immunity window —
                // player-attributed victim.damage(...) was landing 0 against players.
                // A tiny attributed tick first lets the caster be credited on a kill;
                // in a no-PvP/protected area that tick may be blocked, but the setHealth
                // slam below still applies the full damage regardless.
                victim.damage(0.01, caster);
                victim.setNoDamageTicks(0);
                double newHealth = Math.max(0.0, victim.getHealth() - ASCENT_SLAM_DAMAGE);
                victim.setHealth(newHealth);
                victim.addPotionEffect(new PotionEffect(
                        PotionEffectType.NAUSEA, ASCENT_NAUSEA_TICKS, 0, false, false, true));

                // Big payoff on impact — guarded so nothing here can undo the gameplay.
                safeVfx(() -> {
                    victim.playHurtAnimation(0f);
                    Location fx = victim.getLocation();
                    flashBurst(world, fx.clone().add(0, 1, 0));
                    world.strikeLightningEffect(fx);
                    world.spawnParticle(Particle.EXPLOSION_EMITTER, fx.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
                    // Arc-dust shockwave ring layered over the spark ring.
                    spawnRing(fx, Particle.ELECTRIC_SPARK, 2.0, 24, 0.05);
                    arcRing(world, fx, 2.0, 20);
                    thunderClap(world, fx, 1.4f);
                });
            });
        }, ASCENT_PAUSE_TICKS);
    }

    // --- Ascent damage suppression: only the slam may land ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAscendingDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity le)) return;
        if (ascendingVictims.contains(le.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * Runs cosmetic effects (particles, sounds, lightning visuals) guarded so a
     * version-specific particle-data error or any other VFX exception can never
     * abort the gameplay logic around it — which previously stranded ascent victims
     * permanently in the damage-suppression set.
     */
    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Fulminare VFX error (ignored): " + e.getMessage());
        }
    }

    // --- Lightning VFX toolkit (shared across every Fulminare ability) ---

    /**
     * The signature electric-arc look: the three-color dust trio emitted together at
     * a point, plus an ELECTRIC_SPARK crackle pass. {@code countPer} is the per-layer
     * count and {@code spread} the gaussian offset.
     */
    private void arcDust(World w, Location loc, double spread, int countPer) {
        w.spawnParticle(Particle.DUST, loc, countPer, spread, spread, spread, 0.0,
                new Particle.DustOptions(ARC_PALE_CYAN, ARC_SIZE_PALE));
        w.spawnParticle(Particle.DUST, loc, countPer, spread, spread, spread, 0.0,
                new Particle.DustOptions(ARC_BRIGHT_CYAN, ARC_SIZE_BRIGHT));
        w.spawnParticle(Particle.DUST, loc, countPer, spread, spread, spread, 0.0,
                new Particle.DustOptions(ARC_VOLT_YELLOW, ARC_SIZE_VOLT));
        w.spawnParticle(Particle.ELECTRIC_SPARK, loc, countPer, spread, spread, spread, 0.04);
    }

    /** A shifting energized core flourish (yellow→magenta) for sustained beams. */
    private void arcCore(World w, Location loc) {
        w.spawnParticle(Particle.DUST_COLOR_TRANSITION, loc, 1, 0.04, 0.04, 0.04, 0.0,
                new Particle.DustTransition(ARC_VOLT_YELLOW, ARC_CORE_MAGENTA, ARC_SIZE_CORE));
    }

    /**
     * Draws a lightning beam by lerping {@code from}→{@code to} in steps of
     * {@code spacing} and calling {@link #arcDust} at each. Total points are capped
     * at {@link #BEAM_MAX_STEPS} so long beams can't blow the per-tick particle budget.
     */
    private void drawBeam(World w, Location from, Location to, double spacing) {
        Vector delta = to.toVector().subtract(from.toVector());
        double length = delta.length();
        if (length < 1.0E-4) {
            arcDust(w, from, 0.05, ARC_DUST_COUNT);
            return;
        }
        int steps = Math.min(BEAM_MAX_STEPS, Math.max(1, (int) Math.ceil(length / spacing)));
        Vector stepVec = delta.multiply(1.0 / steps);
        Location p = from.clone();
        for (int i = 0; i <= steps; i++) {
            arcDust(w, p, 0.05, ARC_DUST_COUNT);
            p.add(stepVec);
        }
    }

    /** A ring of arcDust at ground level for shockwave payoffs. */
    private void arcRing(World w, Location center, double radius, int points) {
        for (int i = 0; i < points; i++) {
            double angle = (2 * Math.PI * i) / points;
            Location p = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            arcDust(w, p, 0.05, ARC_DUST_COUNT);
        }
    }

    /** Bright dataless white burst for impact moments (no FLASH — that needs a Color). */
    private void flashBurst(World w, Location loc) {
        w.spawnParticle(Particle.END_ROD, loc, FLASH_BURST_COUNT, 0.0, 0.0, 0.0, 0.05);
    }

    /**
     * A fat layered thunderclap: the same bolt at several descending pitches at once,
     * mixed with an electric hum and a low trident-thunder body.
     */
    private void thunderClap(World w, Location loc, float volume) {
        for (float pitch : THUNDER_PITCHES) {
            AbilitySounds.note(loc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, volume, pitch);
        }
        AbilitySounds.note(loc, Sound.ENTITY_GUARDIAN_AMBIENT, volume * 0.6f, 1.4f);
        AbilitySounds.note(loc, Sound.ITEM_TRIDENT_THUNDER, volume * 0.4f, 0.8f);
    }

    /** True if a Thundering Ascent victim has died or logged out and the run should stop. */
    private boolean ascentEnded(LivingEntity victim) {
        if (victim.isDead()) return true;
        return victim instanceof Player p && !p.isOnline();
    }

    /** Scans downward from {@code start} until the first non-air block, returning the space above it. */
    private Location findGroundLevel(World world, Location start) {
        Location ground = start.clone();
        while (ground.getY() > world.getMinHeight() && ground.getBlock().getType().isAir()) {
            ground.subtract(0.0, 1.0, 0.0);
        }
        return ground.add(0.0, 1.0, 0.0);
    }

    /** Spawns a ground-level ring of particles for shockwave-style pop. */
    private void spawnRing(Location center, Particle particle, double radius, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double angle = (2 * Math.PI * i) / points;
            Location point = center.clone().add(Math.cos(angle) * radius, 0.2, Math.sin(angle) * radius);
            center.getWorld().spawnParticle(particle, point, 1, 0, 0, 0, speed);
        }
    }

    // --- Cleanup ---

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        ascendingVictims.remove(player.getUniqueId());
        removeReachBuff(player);
        // clearAll also clears the internal "thunder_heal" proc gate that used to live in a local map.
        HexedAlpha.getInstance().getCooldownManager().clearAll(player);
    }
}
