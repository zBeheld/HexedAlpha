package me.Beheld.hexedAlpha.LuxHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Lux Hex ("Dawnbreaker"): Sunlance, Halo and Judgement.
 *
 * <p>The counter to the stealth hexes. It hunts what hides and, by its curse, can never hide itself.
 * The Radiance meter is composed separately by the display via {@code buildRadianceBar}; here we only
 * declare the ability slots and the disable-time cleanup.
 */
public class LuxHex extends Hex {

    @Override
    public String id() {
        return "lux";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return LuxHexListener.isLuxHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("sunlance", "halo", "judgement");
    }

    @Override
    public void onDisable() {
        LuxHexListener listener = LuxHexListener.getInstance();
        if (listener == null) return;
        // Placed light blocks are REAL blocks in the world and a Judgement mark is a live task; neither
        // may outlive the plugin, and nothing else would ever clean either up.
        listener.shutdown();
    }
}
