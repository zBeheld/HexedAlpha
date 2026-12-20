package me.Beheld.hexedAlpha.VoraxHex;

import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * What each item does once the Maw has swallowed it.
 *
 * <p>Nineteen entries, each with an on-hit effect. The effects are genuinely heterogeneous:
 * igniting, knocking back, teleporting, poisoning, exploding, freezing and adding flat damage are
 * not variations on one parameter.
 *
 * <p><b>The projectile column is gone.</b> Every entry used to carry a spat version of itself with a
 * scaling damage number, which made nineteen meals read as one ability with nineteen particle
 * colours. Six of them now have a real regurgitation of their own in {@link VoraxRegurgitate}, and
 * the other thirteen are on-hit only.
 *
 * <p><b>So the behaviours live in code and the numbers live in config.</b> A fully data-driven table
 * would need a small scripting language to express "every third hit, blink behind the target", and
 * the result would be harder to read and impossible to verify. Each entry instead has a config block
 * at {@code hexes.vorax.feed.<MATERIAL>} carrying its {@code enabled} flag and its numbers, so an
 * owner can retune or switch off any entry without a rebuild. Deviations from a literal reading of
 * the brief are noted in the final report.
 */
public final class VoraxFeedTable {

    /** Every material the Maw will accept, in the brief's order. */
    private static final Set<Material> ACCEPTED = new LinkedHashSet<>(List.of(
            Material.BLAZE_ROD, Material.SLIME_BALL, Material.ENDER_PEARL, Material.SPIDER_EYE,
            Material.FERMENTED_SPIDER_EYE, Material.GUNPOWDER, Material.TNT, Material.COBWEB,
            Material.OBSIDIAN, Material.AMETHYST_SHARD, Material.ICE, Material.PACKED_ICE,
            Material.BLUE_ICE, Material.GLOWSTONE_DUST, Material.ECHO_SHARD,
            Material.ROTTEN_FLESH, Material.PRISMARINE_SHARD,
            // Added with the rework: both are regurgitatable, and both also do something on hit,
            // because an item the Maw eats purely to spit it back would make Feed a loading screen.
            Material.FIRE_CHARGE, Material.POINTED_DRIPSTONE));

    private VoraxFeedTable() {
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private static double num(Material type, String key, double def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        String path = "hexes.vorax.feed." + type.name() + "." + key;
        org.bukkit.configuration.ConfigurationSection section =
                cfg.section("hexes.vorax.feed." + type.name());
        return section == null ? def : section.getDouble(key, def);
    }

    private static int integer(Material type, String key, int def) {
        return (int) Math.round(num(type, key, def));
    }

    /** @return whether this entry is switched on. An owner may disable any single item. */
    private static boolean enabled(Material type) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        org.bukkit.configuration.ConfigurationSection section =
                cfg.section("hexes.vorax.feed." + type.name());
        return section == null || section.getBoolean("enabled", true);
    }

    /**
     * @return what this meal does when the holder lands a hit, in words, from its live config
     *
     * <p>Written here rather than in the command, because the numbers and the behaviour are here: a
     * description assembled somewhere else is one that drifts the first time an entry is retuned.
     * {@code /maw} prints these, so a player can read the table without reading the config.
     */
    public static String describeOnHit(Material type) {
        if (type == null) return "";
        int nth = everyNthHit(type);
        String every = nth > 1 ? "Every " + nth + " hits: " : "";
        return every + switch (type) {
            case BLAZE_ROD -> "sets them alight for "
                    + seconds(integer(type, "ignite-ticks", 60)) + "s";
            case FIRE_CHARGE -> "sets them alight for "
                    + seconds(integer(type, "ignite-ticks", 40)) + "s";
            case SLIME_BALL -> "throws them back";
            case ENDER_PEARL -> "blinks you behind them";
            case SPIDER_EYE -> "Poison for "
                    + seconds(integer(type, "duration-ticks", 60)) + "s";
            case FERMENTED_SPIDER_EYE -> "Weakness for "
                    + seconds(integer(type, "duration-ticks", 60)) + "s";
            case GUNPOWDER -> "a blast of " + hearts(num(type, "damage", 3.0)) + " around them";
            case COBWEB -> "Slowness II for "
                    + seconds(integer(type, "duration-ticks", 20)) + "s";
            case OBSIDIAN -> "+" + hearts(num(type, "bonus-damage", 1.0)) + " damage";
            case AMETHYST_SHARD -> "+" + hearts(num(type, "bonus-damage", 1.0)) + " damage";
            case POINTED_DRIPSTONE -> "+" + hearts(num(type, "bonus-damage", 1.0)) + " damage";
            case PRISMARINE_SHARD -> "+" + hearts(num(type, "bonus-damage", 2.0))
                    + " damage to anything wet";
            case ICE, PACKED_ICE, BLUE_ICE -> "freezes them for "
                    + seconds(integer(type, "freeze-ticks", 40)) + "s";
            case GLOWSTONE_DUST -> "Glowing for "
                    + seconds(integer(type, "duration-ticks", 80)) + "s";
            case ECHO_SHARD -> "Darkness for "
                    + seconds(integer(type, "duration-ticks", 40)) + "s";
            case ROTTEN_FLESH -> "Hunger II for "
                    + seconds(integer(type, "duration-ticks", 60)) + "s";
            case TNT -> "nothing on hit";
            default -> "nothing on hit";
        };
    }

    /** Ticks as a tidy number of seconds, without a trailing ".0" on the common case. */
    private static String seconds(int ticks) {
        double value = ticks / 20.0;
        return value == Math.rint(value) ? String.valueOf((int) value)
                : String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    /** Damage points as hearts, which is how every number a player reads in this plugin is written. */
    private static String hearts(double damage) {
        double value = damage / 2.0;
        String number = value == Math.rint(value) ? String.valueOf((int) value)
                : String.format(java.util.Locale.ROOT, "%.1f", value);
        return number + (value == 1.0 ? " heart" : " hearts");
    }

    /** @return whether the Maw will eat this item at all. */
    public static boolean accepts(Material type) {
        return type != null && ACCEPTED.contains(type) && enabled(type);
    }

    public static Set<Material> accepted() {
        return new LinkedHashSet<>(ACCEPTED);
    }

    // ==============================================================================================
    //  Melee
    // ==============================================================================================

    /**
     * @return flat damage this type adds to a melee hit
     *
     * <p>Prismarine only pays out when the target is wet, which is the one conditional entry in the
     * table and the reason this takes the victim rather than just the material.
     */
    public static double bonusDamage(Material type, LivingEntity victim) {
        if (!accepts(type)) return 0.0;
        return switch (type) {
            case OBSIDIAN -> num(type, "bonus-damage", 1.0);
            case AMETHYST_SHARD -> num(type, "bonus-damage", 1.0);
            case POINTED_DRIPSTONE -> num(type, "bonus-damage", 1.0);
            case PRISMARINE_SHARD -> isWet(victim) ? num(type, "bonus-damage", 2.0) : 0.0;
            default -> 0.0;
        };
    }

    /** @return how many hits between procs for the staggered entries; 1 means every hit. */
    public static int everyNthHit(Material type) {
        return switch (type) {
            case ENDER_PEARL, GUNPOWDER -> Math.max(1, integer(type, "every-nth-hit", 3));
            default -> 1;
        };
    }

    /**
     * Applies one type's on-hit effect.
     *
     * @param hitCount the holder's running hit count, for the staggered entries
     */
    public static void applyOnHit(org.bukkit.plugin.Plugin plugin, Player caster,
                                  LivingEntity victim, Material type, int hitCount) {
        if (!accepts(type) || victim == null) return;

        int nth = everyNthHit(type);
        boolean procs = nth <= 1 || hitCount % nth == 0;

        switch (type) {
            case BLAZE_ROD -> victim.setFireTicks(integer(type, "ignite-ticks", 60));

            case FIRE_CHARGE -> victim.setFireTicks(integer(type, "ignite-ticks", 40));

            case SLIME_BALL -> {
                // Added to whatever knockback the hit already applied, hence the velocity add.
                Vector away = victim.getLocation().toVector()
                        .subtract(caster.getLocation().toVector());
                if (away.lengthSquared() < 1.0E-4) away = new Vector(0, 1, 0);
                victim.setVelocity(victim.getVelocity().add(
                        away.normalize().multiply(num(type, "knockback", 1.5) * 0.3).setY(0.25)));
            }

            case ENDER_PEARL -> {
                if (!procs) return;
                // Behind the target, facing them: a flank, not a swap.
                Location behind = victim.getLocation().clone()
                        .add(victim.getLocation().getDirection().normalize().multiply(-1.2));
                behind.setY(victim.getLocation().getY());
                if (!behind.getBlock().getType().isSolid()
                        && !behind.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
                    behind.setDirection(victim.getLocation().toVector()
                            .subtract(behind.toVector()));
                    caster.teleport(behind);
                }
            }

            case SPIDER_EYE -> victim.addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                    integer(type, "duration-ticks", 60), 0, true, true, true));

            case FERMENTED_SPIDER_EYE -> victim.addPotionEffect(
                    new PotionEffect(PotionEffectType.WEAKNESS,
                            integer(type, "duration-ticks", 60), 0, true, true, true));

            case GUNPOWDER -> {
                if (!procs) return;
                blast(caster, victim.getLocation(), num(type, "damage", 3.0),
                        num(type, "radius", 2.0));
            }

            case COBWEB -> victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,
                    integer(type, "duration-ticks", 20), 1, true, true, true));

            case ICE -> freeze(victim, integer(type, "freeze-ticks", 40));
            case PACKED_ICE -> freeze(victim, integer(type, "freeze-ticks", 60));
            case BLUE_ICE -> freeze(victim, integer(type, "freeze-ticks", 80));

            case GLOWSTONE_DUST -> victim.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,
                    integer(type, "duration-ticks", 80), 0, true, false, true));

            case ECHO_SHARD -> victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS,
                    integer(type, "duration-ticks", 40), 0, true, false, true));

            case ROTTEN_FLESH -> {
                // Hunger only means anything to a player; a mob has no food bar.
                if (victim instanceof Player hungry) {
                    hungry.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER,
                            integer(type, "duration-ticks", 60), 1, true, true, true));
                }
            }

            // Flat-damage entries are handled by bonusDamage and have no separate on-hit effect.
            case OBSIDIAN, AMETHYST_SHARD, PRISMARINE_SHARD, TNT, POINTED_DRIPSTONE -> {
            }

            default -> {
            }
        }
    }

    // ==============================================================================================
    //  Shared effects
    // ==============================================================================================

    private static void potion(LivingEntity victim, PotionEffectType type, int ticks, int amp) {
        if (victim == null) return;
        victim.addPotionEffect(new PotionEffect(type, ticks, amp, true, true, true));
    }

    private static void freeze(LivingEntity victim, int ticks) {
        if (victim == null) return;
        try {
            victim.setFreezeTicks(Math.min(victim.getMaxFreezeTicks(),
                    victim.getFreezeTicks() + ticks));
        } catch (Throwable ignored) {
            // Freeze ticks are version-sensitive; the rest of the hit still landed.
        }
    }

    /**
     * An explosion that damages but never edits terrain.
     *
     * <p>Done by hand rather than with {@code createExplosion}, because every blast in this table is
     * specified as doing no terrain damage and the vanilla call would also need block-protection
     * handling it cannot get right on its own.
     */
    private static void blast(Player caster, Location at, double damage, double radius) {
        if (at.getWorld() == null || damage <= 0) return;
        for (Entity entity : at.getWorld().getNearbyEntities(at, radius, radius, radius)) {
            if (entity.equals(caster)) continue;
            if (!(entity instanceof LivingEntity living) || living.isDead()) continue;
            if (living.getLocation().distance(at) > radius) continue;

            living.setNoDamageTicks(0);
            living.damage(damage, caster);
        }
    }

    /** @return whether the target is in water or standing in the rain. */
    private static boolean isWet(LivingEntity victim) {
        if (victim == null) return false;
        try {
            if (victim.isInWater()) return true;
            Location at = victim.getLocation();
            return at.getWorld() != null && at.getWorld().hasStorm()
                    && at.getWorld().getHighestBlockYAt(at) <= at.getBlockY();
        } catch (Exception ignored) {
            return false;
        }
    }
}
