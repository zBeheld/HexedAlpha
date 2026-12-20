package me.Beheld.hexedAlpha.CreeperHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Creeper Hex ("The Bomber"): Stab Shot and Detonation. */
public class CreeperHex extends Hex {

    @Override
    public String id() {
        return "creeper";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return CreeperHexListener.isCreeperHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("stab", "detonation");
    }
}
