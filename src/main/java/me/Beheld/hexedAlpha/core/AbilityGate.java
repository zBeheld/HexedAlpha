package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.core.event.HexAbilityPreCastEvent;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * The one place a hex ability can be refused by something other than its own hex.
 *
 * <p>Fires {@link HexAbilityPreCastEvent} and reports whether the cast may proceed. Persona's Hush
 * is the first consumer; anything later that needs to interdict a cast uses the same event.
 *
 * <p><b>Why a catalog filter rather than a plain hook.</b> Each listener's {@code guarded(key,
 * player, body)} wrapper is the natural single entry point, but it is not used only for ability
 * casts: Gravitas calls it with {@code "anchor-impact"}, Aurum with {@code "midas-stack"}, Speculum
 * with {@code "jackpot-payout"}. Firing a cancellable pre-cast event for those would let a silence
 * zone cancel an impact the caster had already paid for, which is a bug rather than a feature.
 *
 * <p>So the gate only engages for keys that {@link AbilityCatalog} knows, which is exactly the set of
 * real, player-facing abilities. Internal step names are not in the catalog and pass through
 * untouched, and no listener needed a second code path to say so.
 */
public final class AbilityGate {

    private AbilityGate() {
    }

    /**
     * @return whether {@code abilityKey} may be cast by {@code player} right now
     *
     * <p>Returns {@code true} for anything that is not a catalogued ability, so an internal
     * {@code guarded(...)} step is never gated. A cancelling listener's reason is shown to the
     * caster; without one the refusal is silent, which is why {@link
     * HexAbilityPreCastEvent#setDenyReason} exists.
     */
    public static boolean allowed(Player player, String abilityKey) {
        if (player == null || abilityKey == null) return true;
        // Not a real ability key: an internal guarded(...) step. Never gated.
        //
        // NOTE the test is isRegistered, not get(...) != null. AbilityCatalog.get NEVER returns null
        // by design: it synthesizes a humanized name for unknown keys. Using it here would have
        // gated every internal step, which is the exact bug this filter exists to prevent.
        if (!AbilityCatalog.isRegistered(abilityKey)) return true;

        try {
            HexAbilityPreCastEvent event =
                    new HexAbilityPreCastEvent(player, hexIdFor(player), abilityKey);
            Bukkit.getPluginManager().callEvent(event);
            if (!event.isCancelled()) return true;

            String reason = event.getDenyReason();
            if (reason != null && !reason.isBlank()) {
                player.sendMessage(Glyphs.statusLine(
                        AbilityCatalog.displayName(abilityKey), HexColors.SCULK,
                        Component.text(reason, NamedTextColor.GRAY)));
            }
            return false;
        } catch (Exception ignored) {
            // A faulty listener must never make an ability unusable: fail OPEN.
            return true;
        }
    }

    /** @return the id of the hex the player is holding, or {@code null}. */
    private static String hexIdFor(Player player) {
        try {
            me.Beheld.hexedAlpha.HexedAlpha plugin = me.Beheld.hexedAlpha.HexedAlpha.getInstance();
            if (plugin == null) return null;
            HexRegistry registry = plugin.getHexRegistry();
            if (registry == null) return null;
            Hex hex = registry.heldBy(player);
            return hex == null ? null : hex.id();
        } catch (Exception ignored) {
            return null;
        }
    }
}
