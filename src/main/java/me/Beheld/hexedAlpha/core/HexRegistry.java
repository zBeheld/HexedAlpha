package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The central registry of all hexes. It gives the rest of the plugin one place to ask
 * "what hex is this player wielding?" (for the always-on cooldown bar) and "tear every hex
 * down" (on plugin disable), replacing the scattered per-listener singleton lookups.
 */
public class HexRegistry {

    private final List<Hex> hexes = new ArrayList<>();

    /** Registers a hex. Registration order is also the action-bar slot order between hexes. */
    public void register(Hex hex) {
        hexes.add(hex);
    }

    /** @return all registered hexes, in registration order. */
    public List<Hex> all() {
        return hexes;
    }

    /**
     * @return the hex forged onto this item, or {@code null} if it is not a hex weapon
     *
     * <p>The item-level question, where the rest of this class asks player-level ones. Identified by
     * each hex's own {@link Hex#isHexedWeapon}, which reads the weapon's PDC, so a renamed vanilla
     * sword is never matched and a renamed hex weapon always is.
     *
     * <p>Not to be confused with {@code HexForge.hexIdOf}, which identifies an <b>unforged hex
     * token</b> by a different key entirely. The two are one letter apart in use and opposites in
     * meaning.
     */
    public Hex hexFor(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        for (Hex hex : hexes) {
            if (hex.isHexedWeapon(item)) return hex;
        }
        return null;
    }

    /**
     * @return the hex the player is wielding in their <b>main hand</b>, or the off-hand hex if that
     *         is the only one, or {@code null}.
     *
     * <p>Main hand wins. Since Aegis arrived a player can genuinely wield two hexes at once, and
     * everything that asks this question wants one answer: which hex is this player's identity
     * right now. The passive aura and the "is ready" cue both read it, and both should name the
     * weapon in the player's hand rather than the shield in the other one.
     *
     * <p>Use {@link #heldAll(Player)} where all of them matter, such as the cooldown bar.
     */
    public Hex heldBy(Player player) {
        if (player == null) return null;
        ItemStack main = player.getInventory().getItemInMainHand();
        for (Hex hex : hexes) {
            if (hex.isHexedWeapon(main)) return hex;
        }
        for (Hex hex : hexes) {
            if (hex.holds(player)) return hex;
        }
        return null;
    }

    /**
     * @return every hex the player is wielding, <b>main hand first</b>, in registration order
     *         within each hand. Empty when they hold none.
     *
     * <p>At most two in practice: one main-hand weapon hex and one off-hand hex (Aegis). A list
     * rather than a pair, so a second off-hand hex later needs no new method here.
     */
    public List<Hex> heldAll(Player player) {
        List<Hex> held = new ArrayList<>(2);
        if (player == null) return held;
        // A mirror-clone is a real player as far as the server is concerned, so without this it
        // would be offered passives, counted as a bond partner and handed an action bar. One gate
        // here covers every "for each online player" loop in the plugin, because they all come
        // through this method to ask what someone is holding.
        if (me.Beheld.hexedAlpha.SpeculumHex.MirrorClones.isClone(player)) return held;

        ItemStack main = player.getInventory().getItemInMainHand();
        for (Hex hex : hexes) {
            if (hex.isHexedWeapon(main)) {
                held.add(hex);
                break;   // one weapon per hand
            }
        }

        ItemStack off = player.getInventory().getItemInOffHand();
        for (Hex hex : hexes) {
            // Only a hex that says it may be wielded off-hand counts there. Without that test, a
            // sword hex merely stowed in the off hand would light up the bar as if it were in use.
            if (hex.offHandEligible() && hex.isHexedWeapon(off) && !held.contains(hex)) {
                held.add(hex);
                break;
            }
        }
        return held;
    }

    /** Runs every hex's {@link Hex#onDisable()} cleanup. */
    public void disableAll() {
        for (Hex hex : hexes) {
            hex.onDisable();
        }
    }
}
