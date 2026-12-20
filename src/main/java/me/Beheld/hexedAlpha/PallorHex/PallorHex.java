package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Pallor Hex ("Heart of the Creaking"), forged onto an axe.
 *
 * <p>A placed Creaking Heart is a REAL block in the world and a Stare-down anchor is a live task;
     * neither may outlive the plugin, and nothing else would ever clean either up.
 */
public class PallorHex extends Hex {

    @Override
    public String id() {
        return "pallor";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return PallorHexListener.isPallorHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("rootbound", "resin_heart", "stare_down");
    }

    @Override
    public void onDisable() {
        PallorHexListener listener = PallorHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
