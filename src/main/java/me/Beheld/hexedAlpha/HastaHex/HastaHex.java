package me.Beheld.hexedAlpha.HastaHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Hasta Hex ("The Lance"), forged onto a spear.
 *
 * <p>Three moves and a curse: bank your speed and spend it, hook them onto your point, or run
 * everything in a line through. No resource meter and no passives, by design. It layers on top of
 * the vanilla spear rather than competing with it: nothing here cancels a jab or a charge.
 */
public class HastaHex extends Hex {

    @Override
    public String id() {
        return "hasta";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return HastaHexListener.isHastaHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("bank", "harpoon", "skewer");
    }

    @Override
    public void onDisable() {
        HastaHexListener listener = HastaHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
