package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Augurium Hex ("The Omen"), forged onto a sword.
 *
 * <p>Places conditional prophecies rather than dealing damage. Nothing here needs disable-time
 * cleanup beyond the live omens, each of which owns a display entity and a task.
 */
public class AuguriumHex extends Hex {

    @Override
    public String id() {
        return "augurium";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return AuguriumHexListener.isAuguriumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("shadow_daggers", "hubris", "doom");
    }

    @Override
    public void onDisable() {
        AuguriumHexListener listener = AuguriumHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
