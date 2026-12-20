package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Modifiers;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * What is left of the old borrowed table: the action-bar labels, and a sweep for its leftovers.
 *
 * <p><b>The table itself is gone.</b> A borrower now has their partner's real passives, applied by
 * the partner's own hex through {@link me.Beheld.hexedAlpha.core.PassiveShare}, rather than a
 * lesser echo invented here. What was once twenty entries of attribute modifiers, potion effects
 * and reactive rules is now two things:
 *
 * <ul>
 *   <li><b>{@link #label}</b>, the short word on the holder's action bar naming what their partner
 *       is carrying. Still needed, and still one entry per hex: a partner holding something must
 *       always read as something, including the hexes that share nothing.
 *   <li><b>{@link #clearAttributes}</b>, which strips the three modifiers the old table used to
 *       apply. This is not dead code and must not be removed as such. An attribute modifier is
 *       written into player data and survives restarts, so a player who was mid-borrow when the
 *       server upgraded still carries one with nothing left alive to take it off. It is called on
 *       every path that ends a borrow, which makes the sweep free.
 * </ul>
 */
final class VinculumBorrowed {

    // The old table's three modifier keys, kept only so they can be found and stripped.
    private static final NamespacedKey DAMAGE_KEY =
            new NamespacedKey("hexedalpha", "vinculum_borrowed_damage");
    private static final NamespacedKey ARMOUR_KEY =
            new NamespacedKey("hexedalpha", "vinculum_borrowed_armour");
    private static final NamespacedKey KNOCKBACK_KEY =
            new NamespacedKey("hexedalpha", "vinculum_borrowed_knockback");

    private VinculumBorrowed() {
    }

    /**
     * Removes every attribute modifier the old lesser-passive table could apply.
     *
     * <p>Safe for a player who never had one, which is now almost everyone: the cost is three
     * attribute scans on a path that already runs.
     */
    static void clearAttributes(Player holder) {
        if (holder == null) return;
        Modifiers.clear(holder, Attribute.ATTACK_DAMAGE, DAMAGE_KEY);
        Modifiers.clear(holder, Attribute.ARMOR, ARMOUR_KEY);
        Modifiers.clear(holder, Attribute.KNOCKBACK_RESISTANCE, KNOCKBACK_KEY);
    }

    /** @return whether the borrowed feature is on at all. */
    static boolean entryOn(String hexId) {
        if (hexId == null || hexId.isBlank()) return false;
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.flag("vinculum", "borrowed", "enabled", true);
    }

    /** @return a short label for the action bar, or an empty string when nothing is borrowed. */
    static String label(String partnerHexId) {
        if (partnerHexId == null || !entryOn(partnerHexId)) return "";
        return switch (partnerHexId.toLowerCase(Locale.ROOT)) {
            case "strength" -> "strength";
            case "ice" -> "rime";
            case "sculk" -> "silence";
            case "speed" -> "swift";
            case "creeper" -> "blastproof";
            case "fulminare" -> "earthed";
            case "altum" -> "tide";
            case "sanguis" -> "lifesteal";
            case "aranea" -> "unwebbed";
            case "incendium" -> "fireproof";
            case "lux" -> "dawn";
            case "tempus" -> "haste";
            case "gravitas" -> "footing";
            case "pallor" -> "unseen";
            case "speculum" -> "mirrored edge";
            case "aurum" -> "gilded";
            case "augurium" -> "unread";
            case "persona" -> "masked";
            case "hasta" -> "spurs";
            case "aegis" -> "guarded";
            case "vorax" -> "fed";
            case "vinculum" -> "mirrored";
            default -> "";
        };
    }
}
