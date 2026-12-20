package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Vinculum Hex ("The Pact"), forged onto a sword.
 *
 * <p>The only hex whose state belongs to a pair rather than to a player. Built last of the six
 * because its Borrowed Passive needs an entry for every other hex in the plugin, so it could only
 * be written once they all existed.
 */
public class VinculumHex extends Hex {

    @Override
    public String id() {
        return "vinculum";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return VinculumHexListener.isVinculumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("swap", "transfusion", "last_stand", "hearth");
    }

    @Override
    public void onDisable() {
        VinculumHexListener listener = VinculumHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
