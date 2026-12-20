package me.Beheld.hexedAlpha.VoraxHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * What the Maw brings back up, and what happens when it does.
 *
 * <p><b>Six meals, six effects, six looks.</b> Everything else the Maw eats is on-hit only. The old
 * version gave every item the same scaling-damage projectile with a different particle, which made
 * fourteen entries read as one ability with a skin; these six are deliberately not variations on a
 * parameter, so each one owns its own method and its own cue.
 *
 * <p><b>Two of them are other hexes' abilities.</b> The fire charge throws Incendium's own fireball
 * and the TNT fires Creeper's own Stab Shot, both through those hexes' public entry points rather
 * than a copy: a second implementation of either would be a second thing to keep in step, and the
 * stab in particular carries terrain rules and a damage clamp that must not be forked.
 *
 * <p><b>The beams are raytraces, not projectiles.</b> They are instant by design, which also means
 * there is nothing to clean up afterwards, nothing to leak, and no travel time to tune.
 */
public final class VoraxRegurgitate {

    /** The six, in the brief's order. Anything else the Maw eats is on-hit only. */
    private static final Set<Material> BRINGS_UP = new LinkedHashSet<>(List.of(
            Material.FERMENTED_SPIDER_EYE, Material.BLAZE_ROD, Material.FIRE_CHARGE,
            Material.PRISMARINE_SHARD, Material.TNT, Material.POINTED_DRIPSTONE));

    private VoraxRegurgitate() {
    }

    // ==============================================================================================
    //  What can come back up
    // ==============================================================================================

    /** @return whether this meal has a regurgitation at all. */
    static boolean canBringUp(Material type) {
        return type != null && BRINGS_UP.contains(type) && enabled(type);
    }

    static Set<Material> all() {
        return new LinkedHashSet<>(BRINGS_UP);
    }

    /** @return the config key for a material, e.g. {@code pointed-dripstone}. */
    static String key(Material type) {
        return type.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    static int cost(Material type) {
        return (int) Math.round(num(type, "cost", switch (type) {
            case FERMENTED_SPIDER_EYE, PRISMARINE_SHARD -> 16;
            case BLAZE_ROD -> 32;
            case FIRE_CHARGE -> 8;
            case TNT -> 128;
            case POINTED_DRIPSTONE -> 48;
            default -> 0;
        }));
    }

    private static boolean enabled(Material type) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        return cfg.flag("vorax", "regurgitate", key(type) + ".enabled", true);
    }

    private static double num(Material type, String field, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("vorax", "regurgitate", key(type) + "." + field, def);
    }

    private static boolean flag(Material type, String field, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("vorax", "regurgitate", key(type) + "." + field, def);
    }

    private static double range() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 24.0 : cfg.number("vorax", "regurgitate", "range", 24.0);
    }

    // ==============================================================================================
    //  Firing
    // ==============================================================================================

    /**
     * Brings one meal back up.
     *
     * @param isEnemy the hex's own trust and region test, passed in rather than re-derived
     * @return whether anything was actually fired, so the caller only spends charges when it was
     */
    static boolean fire(JavaPlugin plugin, Player caster, Material type,
                        BiPredicate<Player, Entity> isEnemy) {
        if (!canBringUp(type)) return false;
        try {
            return switch (type) {
                case FERMENTED_SPIDER_EYE -> fermentedEye(caster, isEnemy);
                case BLAZE_ROD -> blazeRod(caster, isEnemy);
                case FIRE_CHARGE -> fireCharge(caster, type);
                case PRISMARINE_SHARD -> prismarine(plugin, caster, isEnemy);
                case TNT -> tnt(caster);
                case POINTED_DRIPSTONE -> dripstone(plugin, caster, isEnemy);
                default -> false;
            };
        } catch (Exception e) {
            plugin.getLogger().warning("Vorax regurgitate (" + type + ") failed for "
                    + caster.getName() + ": " + e.getMessage());
            return false;
        }
    }

    // ---------------------------------------------------------------- fermented spider eye

    /** Sickly green-purple, and 25 seconds of Poison. */
    private static boolean fermentedEye(Player caster, BiPredicate<Player, Entity> isEnemy) {
        Material type = Material.FERMENTED_SPIDER_EYE;
        Beam beam = beam(caster, isEnemy);
        drawBeam(caster, beam.end(), Color.fromRGB(96, 168, 54), Color.fromRGB(110, 48, 140));
        AbilitySounds.note(caster.getLocation(), Sound.ENTITY_GENERIC_SPLASH, 0.8f, 0.6f);
        AbilitySounds.note(caster.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 1.0f, 0.7f);

        if (beam.victim() == null) return true;
        int seconds = (int) Math.round(num(type, "poison-seconds", 25));
        int amplifier = (int) Math.round(num(type, "amplifier", 0));
        beam.victim().addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                seconds * 20, amplifier, true, true, true));
        World world = beam.end().getWorld();
        if (world != null) {
            world.spawnParticle(Particle.ENTITY_EFFECT, beam.end(), 20, 0.4, 0.5, 0.4, 0.0,
                    Color.fromRGB(96, 168, 54));
        }
        return true;
    }

    // ---------------------------------------------------------------- blaze rod

    /**
     * Drinks every water block around whoever it hits.
     *
     * <p><b>Permanent, and that is the point.</b> Every other terrain edit in this plugin reverts;
     * this one is the Maw having eaten something. It is therefore the most dangerous thing in the
     * hex for a server owner, so it is gated three ways: a per-block RegionGuard check, a hard cap on
     * the number of blocks, and a flood fill that only spreads through water so it cannot run away
     * through air.
     */
    private static boolean blazeRod(Player caster, BiPredicate<Player, Entity> isEnemy) {
        Material type = Material.BLAZE_ROD;
        Beam beam = beam(caster, isEnemy);
        drawBeam(caster, beam.end(), Color.fromRGB(255, 160, 32), Color.fromRGB(255, 220, 90));
        AbilitySounds.note(caster.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.5f);

        World world = beam.end().getWorld();
        if (world == null) return true;

        double damage = num(type, "damage", 0.0);
        if (beam.victim() != null && damage > 0) {
            beam.victim().setNoDamageTicks(0);
            beam.victim().damage(damage, caster);
        }
        if (beam.victim() == null) {
            // Nothing hit: the heat still arrives, centred where the beam stopped, because a 32
            // charge cast that did nothing at all because the aim was off would be unreadable.
            AbilitySounds.note(beam.end(), Sound.BLOCK_FIRE_EXTINGUISH, 0.6f, 1.2f);
        }

        int removed = dryOut(caster, beam.end(), type);
        AbilitySounds.note(beam.end(), Sound.BLOCK_FIRE_EXTINGUISH, 1.0f, 0.6f);
        if (removed > 0) {
            AbilitySounds.note(beam.end(), Sound.ENTITY_GENERIC_EXTINGUISH_FIRE, 1.0f, 0.8f);
        }
        return true;
    }

    /**
     * @return how many water blocks were drunk
     *
     * <p>A flood fill through water only, rather than a cube scan: a cube would reach through a wall
     * into the next room's pool, and the ability is about the water you aimed at.
     */
    private static int dryOut(Player caster, Location centre, Material type) {
        World world = centre.getWorld();
        if (world == null) return 0;

        double radius = num(type, "radius", 6.0);
        int cap = (int) Math.round(num(type, "max-blocks", 512));
        boolean unwaterlog = flag(type, "remove-waterlogged", true);
        boolean plants = flag(type, "remove-water-plants", false);
        RegionGuard guard = RegionGuard.get();

        Set<Location> seen = new HashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        Block origin = centre.getBlock();
        queue.add(origin);
        seen.add(origin.getLocation());

        int removed = 0;
        double radiusSq = radius * radius;
        while (!queue.isEmpty() && removed < cap) {
            Block block = queue.poll();
            // Same world throughout, so distanceSquared is safe here.
            if (block.getLocation().add(0.5, 0.5, 0.5).distanceSquared(centre) > radiusSq) continue;

            boolean touched = false;
            if (guard == null || guard.canModifyTerrain(caster, block.getLocation())) {
                touched = drain(block, unwaterlog, plants);
            }
            if (touched) {
                removed++;
                steam(block.getLocation());
            }

            for (org.bukkit.block.BlockFace face : new org.bukkit.block.BlockFace[]{
                    org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN,
                    org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
                    org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST}) {
                Block next = block.getRelative(face);
                if (!seen.add(next.getLocation())) continue;
                if (holdsWater(next)) queue.add(next);
            }
        }
        return removed;
    }

    /** @return whether this block has water in it at all, in any of the three forms. */
    private static boolean holdsWater(Block block) {
        if (block.getType() == Material.WATER) return true;
        if (block.getType() == Material.BUBBLE_COLUMN) return true;
        if (block.getType() == Material.KELP || block.getType() == Material.SEAGRASS
                || block.getType() == Material.TALL_SEAGRASS) {
            return true;
        }
        return block.getBlockData() instanceof Waterlogged logged && logged.isWaterlogged();
    }

    /** @return whether anything was actually changed. */
    private static boolean drain(Block block, boolean unwaterlog, boolean plants) {
        Material material = block.getType();
        if (material == Material.WATER || material == Material.BUBBLE_COLUMN) {
            block.setType(Material.AIR, false);
            return true;
        }
        if (plants && (material == Material.KELP || material == Material.SEAGRASS
                || material == Material.TALL_SEAGRASS)) {
            block.setType(Material.AIR, false);
            return true;
        }
        if (!unwaterlog) return false;
        if (block.getBlockData() instanceof Waterlogged logged && logged.isWaterlogged()) {
            logged.setWaterlogged(false);
            block.setBlockData(logged, false);
            return true;
        }
        // A flowing block that is neither: left alone rather than guessed at.
        if (block.getBlockData() instanceof Levelled) return false;
        return false;
    }

    private static void steam(Location at) {
        try {
            World world = at.getWorld();
            if (world == null) return;
            Location middle = at.clone().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.CLOUD, middle, 2, 0.2, 0.2, 0.2, 0.01);
            world.spawnParticle(Particle.WHITE_SMOKE, middle, 1, 0.2, 0.2, 0.2, 0.01);
        } catch (Exception ignored) {
            // Cosmetic, and there may be hundreds of these in one cast.
        }
    }

    // ---------------------------------------------------------------- fire charge

    /**
     * Throws Incendium's fireball, with the Maw's payload.
     *
     * <p>Through Incendium's own launcher, so the projectile, its widened hitbox, its two hit routes
     * and its cleanup are the same code. The Maw's version carries its damage in the projectile and
     * so lands as armour-ignoring damage with <b>no Heat and no Cinder</b>: those are Incendium's
     * economy, and feeding another hex's meter from here would be a quiet cross-hex dependency.
     */
    private static boolean fireCharge(Player caster, Material type) {
        me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener incendium =
                me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener.getInstance();
        if (incendium == null) return false;

        double damage = num(type, "damage", 3.0);
        boolean launched = incendium.launchPlainFireball(caster, damage,
                Material.NETHER_WART_BLOCK) != null;
        if (!launched) return false;

        AbilitySounds.note(caster.getLocation(), Sound.ENTITY_PLAYER_BURP, 1.0f, 0.4f);
        return true;
    }

    // ---------------------------------------------------------------- prismarine shard

    /**
     * An elder guardian's curse: fifteen seconds of Mining Fatigue III.
     *
     * <p>The laser is a real guardian, invisible, silent, AI-less and invulnerable, living for twenty
     * ticks. There is no API for "draw a guardian beam", and a borrowed guardian is both the exact
     * visual and self-cleaning: it is registered with {@code VfxSession} and removed on a timer, so
     * even a crash mid-cast leaves something recognisable rather than a hostile mob in the world.
     */
    private static boolean prismarine(JavaPlugin plugin, Player caster,
                                      BiPredicate<Player, Entity> isEnemy) {
        Material type = Material.PRISMARINE_SHARD;
        Beam beam = beam(caster, isEnemy);
        drawBeam(caster, beam.end(), Color.fromRGB(64, 224, 208), Color.fromRGB(28, 120, 140));

        if (beam.victim() == null) {
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_GUARDIAN_ATTACK, 0.7f, 1.4f);
            return true;
        }
        LivingEntity victim = beam.victim();
        int seconds = (int) Math.round(num(type, "fatigue-seconds", 15));
        int amplifier = (int) Math.round(num(type, "amplifier", 2));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE,
                seconds * 20, amplifier, true, true, true));

        showLaser(plugin, caster, victim);

        if (victim instanceof Player cursed) {
            // The curse face, privately: it is the vanilla cue for exactly this effect arriving.
            try {
                cursed.spawnParticle(Particle.ELDER_GUARDIAN, cursed.getLocation(), 1);
                AbilitySounds.note(cursed, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 1.0f, 1.0f);
            } catch (Exception ignored) {
                // Feedback only.
            }
        }
        return true;
    }

    private static void showLaser(JavaPlugin plugin, Player caster, LivingEntity victim) {
        try {
            World world = caster.getWorld();
            Guardian guardian = world.spawn(caster.getEyeLocation(), Guardian.class, g -> {
                g.setPersistent(false);
                g.setSilent(true);
                g.setInvisible(true);
                g.setInvulnerable(true);
                g.setAI(false);
                g.setCollidable(false);
                g.setRemoveWhenFarAway(true);
            });
            guardian.setTarget(victim);
            guardian.setLaser(true);
            VfxSession.register(guardian, "vorax", caster.getUniqueId());
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                try {
                    VfxSession.unregister(guardian);
                    if (guardian.isValid()) guardian.remove();
                } catch (Exception ignored) {
                }
            }, 20L);
        } catch (Exception e) {
            // No laser is a worse-looking cast, not a failed one: the Fatigue has already landed.
            plugin.getLogger().warning("Vorax guardian laser failed: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- TNT

    /**
     * Creeper's Stab Shot, and then the Maw cracks.
     *
     * <p>Through Creeper's own public entry point, so the trench, the surface blast, the damage clamp
     * and the terrain rules are one implementation rather than two. The fifteen minute lockout on
     * <b>every</b> Maw ability is what pays for borrowing another hex's strongest cast, and it is
     * applied by the caller because the cooldowns belong to the listener.
     */
    private static boolean tnt(Player caster) {
        me.Beheld.hexedAlpha.CreeperHex.CreeperHexListener creeper =
                me.Beheld.hexedAlpha.CreeperHex.CreeperHexListener.getInstance();
        if (creeper == null) return false;
        creeper.castStabShot(caster);
        return true;
    }

    // ---------------------------------------------------------------- pointed dripstone

    /** Stone grows in the wound: a hit, then a bleed that armour cannot stop. */
    private static boolean dripstone(JavaPlugin plugin, Player caster,
                                     BiPredicate<Player, Entity> isEnemy) {
        Material type = Material.POINTED_DRIPSTONE;
        Beam beam = beam(caster, isEnemy);
        drawBeam(caster, beam.end(), Color.fromRGB(140, 126, 112), Color.fromRGB(92, 80, 68));
        AbilitySounds.note(caster.getLocation(), Sound.BLOCK_POINTED_DRIPSTONE_BREAK, 1.0f, 0.6f);

        World world = beam.end().getWorld();
        if (world != null) {
            world.spawnParticle(Particle.FALLING_DRIPSTONE_WATER, beam.end(), 12, 0.3, 0.4, 0.3, 0.0);
            world.spawnParticle(Particle.DRIPPING_DRIPSTONE_LAVA, beam.end(), 6, 0.3, 0.4, 0.3, 0.0);
        }
        if (beam.victim() == null) return true;

        double damage = num(type, "damage", 3.0);
        if (damage > 0) {
            beam.victim().setNoDamageTicks(0);
            beam.victim().damage(damage, caster);
        }
        VoraxDripstoneSession.apply(plugin, caster, beam.victim(),
                (int) Math.round(num(type, "dot-seconds", 25) * 20),
                num(type, "tick-damage", 2.0),
                (int) Math.round(num(type, "tick-interval-ticks", 50)));
        return true;
    }

    /** @return whether milk should end a dripstone bleed. */
    static boolean milkCures() {
        return flag(Material.POINTED_DRIPSTONE, "milk-cures", true);
    }

    // ==============================================================================================
    //  The shared beam
    // ==============================================================================================

    /** One instant raytrace: whoever it hit, and where it stopped. */
    private record Beam(LivingEntity victim, Location end) {
    }

    /**
     * Traces from the caster's eye to the first enemy or block.
     *
     * <p>Entities and blocks in one call, so a foe standing in front of a wall is hit and a foe
     * behind it is not. {@code ignorePassableBlocks} is true and fluids are ignored, so a beam is
     * stopped by a wall but not by grass or by the water it is about to drink.
     */
    private static Beam beam(Player caster, BiPredicate<Player, Entity> isEnemy) {
        Location eye = caster.getEyeLocation();
        World world = caster.getWorld();
        double range = range();
        Vector direction = eye.getDirection().normalize();

        RayTraceResult result = world.rayTrace(eye, direction, range, FluidCollisionMode.NEVER,
                true, 0.4, entity -> entity instanceof LivingEntity
                        && !entity.equals(caster)
                        && (isEnemy == null || isEnemy.test(caster, entity)));

        if (result == null) {
            return new Beam(null, eye.clone().add(direction.multiply(range)));
        }
        Location end = result.getHitPosition() == null
                ? eye.clone().add(direction.multiply(range))
                : result.getHitPosition().toLocation(world);
        LivingEntity victim = result.getHitEntity() instanceof LivingEntity living ? living : null;
        return new Beam(victim, end);
    }

    /**
     * Draws a dense two-colour line.
     *
     * <p>Each regurgitation passes its own pair, which is the whole of "no shared look": the shape is
     * the same because they are all beams, and nothing else about them is.
     */
    private static void drawBeam(Player caster, Location end, Color core, Color edge) {
        try {
            World world = caster.getWorld();
            Location start = caster.getEyeLocation();
            if (world == null || end.getWorld() == null || !world.equals(end.getWorld())) return;

            Vector step = end.toVector().subtract(start.toVector());
            double length = step.length();
            if (length < 0.1) return;
            int points = (int) Math.min(120, Math.max(8, length * 4));
            step.multiply(1.0 / points);

            Particle.DustOptions coreDust = new Particle.DustOptions(core, 0.7f);
            Particle.DustOptions edgeDust = new Particle.DustOptions(edge, 1.1f);
            Location cursor = start.clone();
            List<Player> nobody = new ArrayList<>();
            for (int i = 0; i < points; i++) {
                cursor.add(step);
                world.spawnParticle(Particle.DUST, cursor, 1, 0.02, 0.02, 0.02, 0.0, coreDust);
                if (i % 3 == 0) {
                    world.spawnParticle(Particle.DUST, cursor, 1, 0.08, 0.08, 0.08, 0.0, edgeDust);
                    world.spawnParticle(Particle.TRAIL, cursor, 1, 0.0, 0.0, 0.0, 0.0,
                            new Particle.Trail(end.clone(), core, 8));
                }
            }
            nobody.clear();
        } catch (Exception ignored) {
            // A beam nobody can see still did its damage.
        }
    }

    /** The burst where a beam ends, in the meal's own colour. */
    static void impact(Location at, Color colour) {
        try {
            World world = at.getWorld();
            if (world == null) return;
            world.spawnParticle(Particle.DUST, at, 18, 0.3, 0.3, 0.3, 0.0,
                    new Particle.DustOptions(colour, 1.2f));
        } catch (Exception ignored) {
        }
    }

    /**
     * @return what this meal does when it comes back up, in words, from its live config
     *
     * <p>Two lines at most, because {@code /maw} shows nineteen of these and a paragraph each would
     * be unreadable. The cost is printed by the caller, which has the charges to compare it against.
     */
    static List<String> describe(Material type) {
        if (!BRINGS_UP.contains(type)) return List.of();
        return switch (type) {
            case FERMENTED_SPIDER_EYE -> List.of(
                    "Beam. Poison for " + (int) num(type, "poison-seconds", 25) + "s.");
            case BLAZE_ROD -> List.of(
                    "Beam. Drinks every water block",
                    "within " + (int) num(type, "radius", 6.0) + " of what it hits. Permanent.");
            case FIRE_CHARGE -> List.of(
                    "Throws a fireball for "
                            + hearts(num(type, "damage", 3.0)) + ",",
                    "through armour. No burning.");
            case PRISMARINE_SHARD -> List.of(
                    "An elder guardian's laser:",
                    "Mining Fatigue III for "
                            + (int) num(type, "fatigue-seconds", 15) + "s.");
            case TNT -> List.of(
                    "Drives a stab into the earth,",
                    "then the Maw breaks for "
                            + Math.max(1, (int) num(type, "break-cooldown-seconds", 900) / 60)
                            + " minutes.");
            case POINTED_DRIPSTONE -> List.of(
                    "Beam for " + hearts(num(type, "damage", 3.0)) + ", then "
                            + hearts(num(type, "tick-damage", 2.0)),
                    "every " + oneDecimal(num(type, "tick-interval-ticks", 50) / 20.0)
                            + "s for " + (int) num(type, "dot-seconds", 25) + "s, through armour.");
            default -> List.of();
        };
    }

    private static String hearts(double damage) {
        double value = damage / 2.0;
        return oneDecimal(value) + (value == 1.0 ? " heart" : " hearts");
    }

    private static String oneDecimal(double value) {
        return value == Math.rint(value) ? String.valueOf((int) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    /** @return {@link #describe}, for the {@code /maw} screen in another package. */
    public static List<String> describeFor(Material type) {
        return describe(type);
    }

    /** @return {@link #cost}, or 0 when this meal cannot be brought up at all. */
    public static int costFor(Material type) {
        return canBringUp(type) ? cost(type) : 0;
    }

    /** Lets the listener deal the plain damage path without re-deriving the helper. */
    static void trueDamage(LivingEntity victim, double amount, Player caster) {
        Combat.trueDamage(victim, amount, caster);
    }
}
