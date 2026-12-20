package me.Beheld.hexedAlpha.AegisHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Aegis Hex ("The Bulwark"), forged onto a shield.
 *
 * <p>The first non-weapon hex, and the first that can be wielded <b>beside</b> another. It is held
 * in the off hand next to whatever you are swinging, which is why it overrides both
 * {@link #holds(Player)} and {@link #offHandEligible()}: the shared display code needs to know not
 * only that the player holds it, but that they may be holding a second hex at the same time.
 */
public class AegisHex extends Hex {

    @Override
    public String id() {
        return "aegis";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return AegisHexListener.isAegisHexed(item);
    }

    /**
     * Either hand. A shield belongs in the off hand and will be there nine times out of ten, but
     * a player who puts it in their main hand is still holding it.
     */
    @Override
    public boolean holds(Player player) {
        return AegisHexListener.holdsAegis(player);
    }

    @Override
    public boolean offHandEligible() {
        return true;
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("plant", "release", "taunt");
    }

    @Override
    public void onDisable() {
        AegisHexListener listener = AegisHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
