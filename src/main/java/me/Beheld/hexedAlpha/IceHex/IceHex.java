package me.Beheld.hexedAlpha.IceHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Ice Hex: the Freeze ability and the Rimeguard dome. */
public class IceHex extends Hex {

    @Override
    public String id() {
        return "ice";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return IceHexListener.isIceHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("ice_hex", "rimeguard");
    }

    @Override
    public void onDisable() {
        // Bring down every live Rimeguard so no dome panel outlives the plugin. VfxSession.disableAll
        // would sweep the displays anyway, but this also cancels their tasks and clears the map.
        IceHexListener listener = IceHexListener.getInstance();
        if (listener != null) listener.shatterAllRimeguards();
    }
}
