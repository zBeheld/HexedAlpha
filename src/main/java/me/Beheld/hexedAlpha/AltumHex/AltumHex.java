package me.Beheld.hexedAlpha.AltumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Altum Hex: a support kit — Rising Tide, Lifeline and Typhoon. */
public class AltumHex extends Hex {

    @Override
    public String id() {
        return "altum";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return AltumHexListener.isAltumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        // Quickening is deliberately absent: it is a short-cooldown farming gesture, not a combat
        // ability, and a slot for it would sit on the bar saying nothing worth reading.
        return List.of("rising_tide", "lifeline", "typhoon");
    }

    @Override
    public void onDisable() {
        AltumHexListener listener = AltumHexListener.getInstance();
        if (listener != null) listener.shutdown();
    }
}
