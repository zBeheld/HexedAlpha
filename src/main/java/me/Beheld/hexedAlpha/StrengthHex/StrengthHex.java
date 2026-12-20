package me.Beheld.hexedAlpha.StrengthHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Strength Hex: Bloodied, Heavy Blow, and Stalker. */
public class StrengthHex extends Hex {

    @Override
    public String id() {
        return "strength";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return StrengthHexListener.isStrengthHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        // Stalker is deliberately absent: it is a sustained session, not a ready/not-ready ability,
        // so a cooldown slot for it would sit on the bar saying nothing useful.
        return List.of("bloodied", "heavy_blow");
    }

    @Override
    public void onDisable() {
        // Bloodied is a damage multiplier keyed on a map: a leak is a player who hits harder forever.
        StrengthHexListener listener = StrengthHexListener.getInstance();
        if (listener == null) return;
        listener.clearAllBloodied();
        listener.clearAllTracking();
        // ...and an Efficiency X pickaxe would otherwise stay enchanted forever.
        listener.clearTitanPassives();
    }
}
