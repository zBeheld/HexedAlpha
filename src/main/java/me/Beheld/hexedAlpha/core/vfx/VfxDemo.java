package me.Beheld.hexedAlpha.core.vfx;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A registry of ability VFX routines that can be replayed with no gameplay attached, so
 * {@code /hexvfx demo} can preview an effect without damaging anyone or burning a cooldown.
 *
 * <p><b>Why a registry rather than calling the abilities.</b> Ability VFX lives inside listener
 * methods behind cooldown, resource and targeting checks. A demo command cannot call those without
 * either triggering the gameplay or having the listener grow a "pretend" mode, and threading a
 * pretend flag through combat code to serve a preview command is exactly the kind of coupling that
 * later causes a real bug. Instead, an ability's <i>visual</i> half is written as a standalone method
 * taking a location, the listener calls it, and it is registered here. One routine, two callers,
 * no flags.
 *
 * <p>An ability with no registered routine falls back to {@link #showcase}, which exercises the whole
 * shared layer in that hex's identity. That fallback is deliberately honest: it demonstrates the
 * palette and the primitives rather than pretending to be the real effect.
 */
public final class VfxDemo {

    /** hexId -> abilityKey -> routine. Routine takes the origin and the player who asked. */
    private static final Map<String, Map<String, BiConsumer<Location, Player>>> ROUTINES =
            new LinkedHashMap<>();

    private VfxDemo() {
    }

    /**
     * Registers an ability's replayable VFX routine.
     *
     * <p>Call this from the owning hex's static initialiser or listener construction, passing the
     * same method the ability itself calls.
     */
    public static void register(String hexId, String abilityKey, BiConsumer<Location, Player> routine) {
        if (hexId == null || abilityKey == null || routine == null) return;
        ROUTINES.computeIfAbsent(hexId.toLowerCase(Locale.ROOT), k -> new LinkedHashMap<>())
                .put(abilityKey.toLowerCase(Locale.ROOT), routine);
    }

    /** @return whether this ability has a dedicated routine (rather than the generic showcase). */
    public static boolean has(String hexId, String abilityKey) {
        return routine(hexId, abilityKey) != null;
    }

    private static BiConsumer<Location, Player> routine(String hexId, String abilityKey) {
        if (hexId == null || abilityKey == null) return null;
        Map<String, BiConsumer<Location, Player>> byAbility =
                ROUTINES.get(hexId.toLowerCase(Locale.ROOT));
        return byAbility == null ? null : byAbility.get(abilityKey.toLowerCase(Locale.ROOT));
    }

    /** @return the ability keys with dedicated routines for a hex, for tab completion. */
    public static List<String> registered(String hexId) {
        Map<String, BiConsumer<Location, Player>> byAbility =
                ROUTINES.get(hexId == null ? "" : hexId.toLowerCase(Locale.ROOT));
        return byAbility == null ? List.of() : new ArrayList<>(byAbility.keySet());
    }

    /**
     * Plays an ability's VFX at {@code at}, or the generic showcase if it has no routine.
     *
     * @return true if a dedicated routine ran, false if the fallback showcase did
     */
    public static boolean play(String hexId, String abilityKey, Location at, Player viewer) {
        BiConsumer<Location, Player> r = routine(hexId, abilityKey);
        if (r != null) {
            try {
                r.accept(at, viewer);
                return true;
            } catch (Exception ignored) {
                // A broken demo must not break the command.
            }
        }
        HexPalette palette = HexPalette.fromId(hexId);
        if (palette != null) showcase(at, palette, viewer);
        return false;
    }

    /**
     * Exercises every primitive in the shared layer, in one hex's identity.
     *
     * <p>Useful on its own as the eyeball test for a palette retune: if a hex looks dim here, it will
     * look dim everywhere, and the fix belongs in {@link HexPalette} rather than in an ability.
     */
    public static void showcase(Location at, HexPalette palette, Player viewer) {
        if (at == null || at.getWorld() == null || palette == null) return;
        java.util.UUID owner = viewer == null ? null : viewer.getUniqueId();

        // Ground footprint, so the area reads immediately.
        HexShapes.shockwave(at, 5.0, 12, palette, VfxLevel.CAST, owner);
        HexShapes.groundCrack(at, 2.0, palette, VfxLevel.CAST);

        // A rising column and a converging charge, four ticks apart so they do not stack into mush.
        HexShapes.pillar(at, 3.0, palette, VfxLevel.CAST);
        HexShapes.spiralIn(at, 2.5, 2.5, 14, palette, VfxLevel.CAST, owner);

        // A beam out along the viewer's aim, which is what shows off TRAIL.
        if (viewer != null) {
            Location eye = viewer.getEyeLocation();
            HexShapes.beam(eye, eye.clone().add(eye.getDirection().multiply(14)), palette,
                    VfxLevel.MAJOR);
        }

        // The pack-free display layer: a spinning identity block and a shard burst.
        VfxModels.spinningBlock(at.clone().add(0, 2.2, 0), palette.edgeBlock(), 0.7, 9,
                30, palette.id(), owner, VfxLevel.MAJOR);
        VfxModels.shardBurst(at.clone().add(0, 0.4, 0), palette, 8, 1.6, 22, owner, VfxLevel.CAST);

        // And the impact frame, which is the thing that was silently broken before the overhaul.
        HexShapes.flash(at.clone().add(0, 1.0, 0), palette, 1, VfxLevel.MAJOR);
        HexShapes.burst(at.clone().add(0, 1.0, 0), palette, 24, 0.5, 0.2, VfxLevel.MAJOR);
    }
}
