package me.Beheld.hexedAlpha.FulminareHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Fulminare Hex ("Fulminare Staff"): Eye of the Storm and Thundering Ascent. Thunder Heal is a
 * passive proc gated by its own internal cooldown, so it is not shown on the bar.
 */
public class FulminareHex extends Hex {

    @Override
    public String id() {
        return "fulminare";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return FulminareHexListener.isFulminareHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("eye_of_storm", "thundering_ascent");
    }
}
