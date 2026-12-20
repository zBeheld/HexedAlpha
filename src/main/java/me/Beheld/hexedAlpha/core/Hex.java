package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Shared lifecycle contract for a hex. Each of the eight hexes is a thin subclass that
 * wires the cross-cutting concerns to its (unchanged) listener + item classes:
 *
 * <ul>
 *   <li>weapon detection — {@link #isHexedWeapon(ItemStack)}, the same predicate the anvil
 *       and listeners use to recognise a hexed weapon;</li>
 *   <li>"is the player wielding this hex right now" — {@link #holds(Player)}, which drives the
 *       always-on cooldown bar;</li>
 *   <li>the ordered ability keys shown on that bar — {@link #abilityKeys()};</li>
 *   <li>cleanup on plugin disable — {@link #onDisable()}.</li>
 * </ul>
 *
 * The heavy, per-hex gameplay stays in the listeners; this base only unifies the shared
 * plumbing so every hex is registered, displayed, and torn down the same way.
 */
public abstract class Hex {

    /** Stable identifier for the hex (e.g. {@code "sculk"}). */
    public abstract String id();

    /** @return whether the item is this hex's hexed weapon (same check the anvil/listener use). */
    public abstract boolean isHexedWeapon(ItemStack item);

    /**
     * @return whether the player is currently wielding this hex, i.e. holding its hexed
     *         weapon in the main hand. This mirrors where the abilities and passives read
     *         the weapon from, so the always-on bar shows exactly when the abilities are usable.
     */
    public boolean holds(Player player) {
        return isHexedWeapon(player.getInventory().getItemInMainHand());
    }

    /**
     * @return whether this hex can be wielded from the <b>off hand</b> as well as the main hand.
     *
     * <p>False for every weapon hex, and true only for Aegis, whose whole identity is a shield held
     * beside something else. It exists because {@link #holds(Player)} alone is not enough
     * information: the shared code needs to know not just that a player holds this hex, but whether
     * it can be held <i>alongside</i> another one. A player can wield at most one main-hand hex and
     * at most one off-hand hex, and the cooldown bar shows both.
     *
     * <p>A hex that overrides this must also override {@link #holds(Player)} to look at both hands.
     */
    public boolean offHandEligible() {
        return false;
    }

    /**
     * @return whether the player is currently carrying this hex's weapon anywhere in their
     *         inventory (main hand, off hand, hotbar, or storage). Broader than {@link #holds}: it
     *         drives the "… is ready" notification, which should still fire if the player merely
     *         swapped the weapon off their main hand, but not if they dropped it entirely.
     */
    public boolean carries(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isHexedWeapon(item)) {
                return true;
            }
        }
        return isHexedWeapon(player.getInventory().getItemInOffHand());
    }

    /**
     * @return the cooldown keys for this hex's active abilities, in display order. The
     *         action bar shows one slot per key — a countdown while on cooldown, or a green
     *         {@code READY} while off cooldown — whenever the player {@link #holds} this hex.
     *         Internal/passive rate-limits (e.g. Thunder Heal) are intentionally omitted.
     */
    public abstract List<String> abilityKeys();

    /** Cleanup hook run from the plugin's {@code onDisable} (restore blocks, remove displays, ...). */
    public void onDisable() {
    }
}
