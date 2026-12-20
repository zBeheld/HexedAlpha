package me.Beheld.hexedAlpha.GravitasHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.Impact;
import me.Beheld.hexedAlpha.core.vfx.VfxAnimator;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.UUID;

/**
 * Every visual and sound the Lodestone makes, and nothing else.
 *
 * <p><b>Cosmetic only, and that is structural rather than a convention.</b> Not one method here is
 * allowed to decide anything: no damage, no state, no targeting. The sessions and the listener call
 * in at the moments they already know about. The reason is budget: {@link VfxAnimator} drops clips
 * when the budget is full and cancels them on a world change, so anything load-bearing inside a clip
 * silently stops happening under exactly the conditions where a fight is busiest. Anchor was
 * originally written that way and resolved nothing in a crowd.
 *
 * <p><b>Every method swallows its own failure.</b> Callers should not have to remember to wrap a
 * visual, and a dropped effect must never be able to reach the ability that triggered it.
 *
 * <p><b>The beat structure is modelled on Lux.</b> Each ability gets a cast, a travel or a hold, and
 * an impact, with two or three layered sounds at each end rather than one note: a body, a transient
 * and a tail. That layering is most of what makes Dawnbreaker's abilities feel finished, and it was
 * the main thing the Lodestone lacked.
 */
final class GravitasVfx {

    /** Mass at or above which the weapon starts shedding motes. */
    private static final double MOTE_MASS = 75.0;

    private GravitasVfx() {
    }

    /** Runs a visual and eats anything it throws. */
    private static void safe(Runnable body) {
        try {
            body.run();
        } catch (Throwable ignored) {
            // A visual may never affect the ability that asked for it.
        }
    }

    /** @return the first solid block below {@code from}, within 24 blocks, or {@code from}. */
    private static Location groundUnder(Location from) {
        World world = from.getWorld();
        if (world == null) return from;
        Location probe = from.clone();
        for (int i = 0; i < 24; i++) {
            Block block = probe.getBlock();
            if (block.getType().isSolid()) return probe.add(0, 1, 0);
            probe.subtract(0, 1, 0);
            if (probe.getY() < world.getMinHeight()) break;
        }
        return from;
    }

    private static BlockData blockUnder(Location at) {
        try {
            Block under = at.clone().subtract(0, 1, 0).getBlock();
            if (under.getType().isSolid()) return under.getBlockData();
        } catch (Exception ignored) {
        }
        return Material.DEEPSLATE.createBlockData();
    }

    // ==============================================================================================
    //  Meteor
    // ==============================================================================================

    /** Beat one: gravity gathers into the caster's feet. */
    static void meteorCast(Player caster) {
        safe(() -> {
            Location feet = caster.getLocation();
            for (int step = 0; step < 3; step++) {
                HexShapes.collapsingRings(feet, 3.0, step, 3, HexPalette.GRAVITAS);
            }
            AbilitySounds.note(caster, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.9f, 0.7f);
            AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.5f, 0.5f);
            AbilitySounds.note(feet, Sound.ENTITY_RAVAGER_STEP, 0.7f, 0.5f);
        });
    }

    /** Beat two: a spiral climbing away from the launch point. */
    static void meteorRise(Location launch, UUID owner) {
        safe(() -> HexShapes.spiralOut(launch, 1.6, 7.0, 14, HexPalette.GRAVITAS,
                VfxLevel.CAST, owner));
    }

    /**
     * Beat three: the landing ring, on the ground, where everyone can see it.
     *
     * <p><b>MAJOR on purpose.</b> This is the one visual in the hex that an enemy needs more than
     * the caster does: it is the warning that lets them move. A CAST-level effect can be dropped
     * under budget, and a telegraph that sometimes does not draw is worse than none, because players
     * learn to trust it.
     *
     * <p>The ring tightens and the pulse quickens as the hang runs out, so it reads as a countdown
     * rather than a marker.
     */
    static void meteorTelegraph(Location aimed, int tick, double progress, double radius) {
        safe(() -> {
            // Quickening: every third tick at first, every tick by the end. Driven off the caller's
            // tick counter, because progress is a fraction and cannot say "it is time again".
            int period = progress > 0.7 ? 1 : (progress > 0.4 ? 2 : 3);
            if (tick % period != 0) return;

            Location spot = groundUnder(aimed);
            HexShapes.ring(spot, radius, 30, HexPalette.GRAVITAS, 1.4f, VfxLevel.MAJOR);
            HexShapes.ring(spot, radius * (1.0 - progress * 0.55), 18, HexPalette.GRAVITAS,
                    1.0f, VfxLevel.MAJOR);
            if (progress > 0.75) {
                HexShapes.burst(spot.clone().add(0, 0.2, 0), HexPalette.GRAVITAS, 4, radius * 0.4,
                        0.02, VfxLevel.MAJOR);
            }
        });
    }

    /** Beat four: a falling column of stone behind the caster. */
    static void meteorFall(Player caster, UUID owner) {
        safe(() -> {
            Location at = caster.getLocation();
            VfxModels.stretchedBeam(at.clone().add(0, 3.2, 0), at, HexPalette.GRAVITAS.edgeBlock(),
                    0.55, 3, "gravitas", owner, VfxLevel.CAST);
            HexShapes.burst(at.clone().add(0, 1.0, 0), HexPalette.GRAVITAS, 5, 0.3, 0.03,
                    VfxLevel.CAST);
        });
    }

    /**
     * Beat five: the landing.
     *
     * <p>Scaled by the same two things the damage is, fall height and Mass, so the size of the
     * explosion is an honest read on how hard it hit rather than a constant.
     */
    static void meteorImpact(Player caster, Location at, double radius, double blocksFallen,
                             double mass) {
        safe(() -> {
            double weight = Math.min(1.0, (blocksFallen / 24.0) * 0.6 + (mass / 100.0) * 0.4);
            double reach = radius * (1.0 + weight * 0.6);

            HexShapes.flash(at, HexPalette.GRAVITAS, 1 + (int) (weight * 2), VfxLevel.MAJOR);
            HexShapes.shockwave(at, reach, 12, HexPalette.GRAVITAS, VfxLevel.MAJOR,
                    caster.getUniqueId());
            for (int step = 0; step < 3; step++) {
                HexShapes.expandingRings(at, reach, step, 3, HexPalette.GRAVITAS);
            }
            HexShapes.groundCrack(at, reach * 0.8, blockUnder(at), VfxLevel.MAJOR);
            HexShapes.burst(at.clone().add(0, 0.5, 0), HexPalette.GRAVITAS,
                    24 + (int) (weight * 20), reach * 0.45, 0.14, VfxLevel.MAJOR);

            AbilitySounds.note(at, Sound.ITEM_MACE_SMASH_GROUND, 1.0f, 0.6f);
            AbilitySounds.note(at, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.5f);
            AbilitySounds.note(at, Sound.ENTITY_GENERIC_EXPLODE, 0.35f, 0.6f);
        });
    }

    /** The per-target hit flourish, kept separate so the impact can be drawn once. */
    static void meteorHit(LivingEntity victim, Player caster) {
        safe(() -> Impact.at(victim, caster, Impact.Size.LARGE, HexPalette.GRAVITAS));
    }

    // ==============================================================================================
    //  Gravity Well
    // ==============================================================================================

    /** The stone in flight leaves a thin line behind it. */
    static void wellFlight(Location cursor) {
        safe(() -> HexShapes.burst(cursor, HexPalette.GRAVITAS, 2, 0.1, 0.01, VfxLevel.CAST));
    }

    /** The field opening: a flash and everything rushing inward. */
    static void wellOpen(Location centre, double radius, BlockData look, UUID owner) {
        safe(() -> {
            HexShapes.flash(centre, HexPalette.GRAVITAS, 2, VfxLevel.MAJOR);
            for (int step = 0; step < 3; step++) {
                HexShapes.collapsingRings(centre, radius, step, 3, HexPalette.GRAVITAS);
            }
            HexShapes.groundCrack(centre, radius, look, VfxLevel.MAJOR);
            HexShapes.spiralIn(centre, radius, 2.2, 20, HexPalette.GRAVITAS, VfxLevel.CAST, owner);

            AbilitySounds.note(centre, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1.0f, 0.5f);
            AbilitySounds.note(centre, Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 0.5f);
            AbilitySounds.note(centre, Sound.ENTITY_RAVAGER_STEP, 0.5f, 0.4f);
        });
    }

    /**
     * The field, while it lasts: an edge you can see, and motes falling inward.
     *
     * <p>The edge ring is the readability requirement. A field whose boundary cannot be seen is a
     * trap rather than an ability, so it is redrawn on a fixed 10-tick beat and drawn at CAST level
     * so it carries past the vanilla particle cutoff.
     */
    static void wellField(Location centre, double radius, int age, UUID owner) {
        safe(() -> {
            if (age % 10 == 1) {
                HexShapes.ring(centre.clone().add(0, 0.15, 0), radius, 32, HexPalette.GRAVITAS,
                        1.1f, VfxLevel.CAST);
            }
            if (age % 20 == 5) {
                HexShapes.spiralIn(centre, radius * 0.9, 1.8, 18, HexPalette.GRAVITAS,
                        VfxLevel.CAST, owner);
            }
        });
    }

    /** A dropped projectile: a puff where it gives up, and dust where it will land. */
    static void wellProjectileDrop(Location at) {
        safe(() -> {
            HexShapes.burst(at, HexPalette.GRAVITAS, 3, 0.1, 0.01, VfxLevel.CAST);
            HexShapes.groundCrack(groundUnder(at), 0.5, HexPalette.GRAVITAS, VfxLevel.CAST);
        });
    }

    /** The field closing in on itself. */
    static void wellEnd(Location centre, double radius) {
        if (centre == null) return;
        safe(() -> {
            for (int step = 0; step < 3; step++) {
                HexShapes.collapsingRings(centre, radius, step, 3, HexPalette.GRAVITAS);
            }
            AbilitySounds.note(centre, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 0.4f);
            AbilitySounds.note(centre, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.4f, 0.4f);
        });
    }

    // ==============================================================================================
    //  Crush
    // ==============================================================================================

    /** A column of weight dropped on one target. */
    static void crush(Player caster, LivingEntity target, boolean airborne) {
        safe(() -> {
            Location feet = target.getLocation();
            Location crown = feet.clone().add(0, target.getHeight() + 2.6, 0);
            VfxLevel level = airborne ? VfxLevel.MAJOR : VfxLevel.CAST;

            HexShapes.flash(feet.clone().add(0, target.getHeight() * 0.6, 0), HexPalette.GRAVITAS,
                    1, level);
            HexShapes.beam(crown, feet, HexPalette.GRAVITAS, level);
            HexShapes.groundCrack(groundUnder(feet), 1.4, blockUnder(feet), level);
            Impact.at(target, caster, airborne ? Impact.Size.LARGE : Impact.Size.MEDIUM,
                    HexPalette.GRAVITAS);

            AbilitySounds.note(feet, Sound.BLOCK_ANVIL_LAND, 0.9f, 0.5f);
            AbilitySounds.note(feet, Sound.ITEM_MACE_SMASH_AIR, 0.7f, 0.6f);
            AbilitySounds.note(feet, Sound.ENTITY_IRON_GOLEM_STEP, 0.8f, 0.5f);

            if (airborne) {
                HexShapes.shockwave(groundUnder(feet), 2.6, 10, HexPalette.GRAVITAS,
                        VfxLevel.MAJOR, caster.getUniqueId());
            }
        });
    }

    // ==============================================================================================
    //  Weight and Grounded
    // ==============================================================================================

    /**
     * One pip per stack, over the target's head.
     *
     * <p>Drawn only when the count changes, which is why the caller passes it: a counter redrawn
     * every tick is both noise and cost, and the information only moves when a stack lands.
     */
    static void weightPips(LivingEntity target, int stacks) {
        if (stacks <= 0) return;
        safe(() -> {
            Location crown = target.getLocation().add(0, target.getHeight() + 0.45, 0);
            for (int i = 0; i < stacks; i++) {
                HexShapes.ring(crown.clone().add(0, i * 0.16, 0), 0.26 + i * 0.03, 10,
                        HexPalette.GRAVITAS, 0.8f, VfxLevel.CAST);
            }
            AbilitySounds.note(crown, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.3f,
                    0.5f + stacks * 0.12f);
        });
    }

    /** The moment the pin lands. */
    static void grounded(LivingEntity target) {
        safe(() -> {
            Location feet = target.getLocation();
            for (int step = 0; step < 3; step++) {
                HexShapes.collapsingRings(feet, 2.2, step, 3, HexPalette.GRAVITAS);
            }
            HexShapes.groundCrack(groundUnder(feet), 1.6, blockUnder(feet), VfxLevel.MAJOR);
            HexShapes.flash(feet, HexPalette.GRAVITAS, 1, VfxLevel.MAJOR);

            AbilitySounds.note(feet, Sound.BLOCK_ANVIL_PLACE, 1.0f, 0.4f);
            AbilitySounds.note(feet, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.6f, 0.4f);
        });
    }

    /** The reminder, while the pin lasts, that they are held. */
    static void groundedUpkeep(LivingEntity target) {
        safe(() -> HexShapes.ring(target.getLocation().add(0, 0.12, 0), 0.75, 16,
                HexPalette.GRAVITAS, 0.9f, VfxLevel.CAST));
    }

    // ==============================================================================================
    //  Passives
    // ==============================================================================================

    /** Gravity's Pull: everything rushes in toward the smash. */
    static void pull(Location at, double radius, UUID owner) {
        safe(() -> {
            for (int step = 0; step < 3; step++) {
                HexShapes.collapsingRings(at.clone().add(0, 0.2, 0), radius, step, 3,
                        HexPalette.GRAVITAS);
            }
            HexShapes.spiralIn(at, radius, 1.4, 12, HexPalette.GRAVITAS, VfxLevel.CAST, owner);
            AbilitySounds.note(at, Sound.BLOCK_SCULK_CATALYST_BLOOM, 0.6f, 0.5f);
        });
    }

    /** The short drag line a pulled foe leaves behind. */
    static void dragTrail(LivingEntity pulled, Location toward) {
        safe(() -> {
            Location from = pulled.getLocation().add(0, 0.6, 0);
            if (from.getWorld() == null || !from.getWorld().equals(toward.getWorld())) return;
            Vector step = toward.toVector().subtract(from.toVector());
            if (step.lengthSquared() < 1.0e-6) return;
            HexShapes.line(from, from.clone().add(step.normalize().multiply(0.9)), 6,
                    HexPalette.GRAVITAS, 0.8f, VfxLevel.CAST);
        });
    }

    /** A heavy weapon sheds its weight: motes off the holder at high Mass. */
    static void massMotes(Player player, double mass) {
        if (mass < MOTE_MASS) return;
        safe(() -> HexShapes.burst(player.getLocation().add(0, 1.0, 0), HexPalette.GRAVITAS, 3,
                0.35, 0.01, VfxLevel.AMBIENT));
    }
}
