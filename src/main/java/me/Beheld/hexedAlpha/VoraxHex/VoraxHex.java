package me.Beheld.hexedAlpha.VoraxHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Vorax Hex ("The Maw"), forged onto an axe.
 *
 * <p>Feed it items and it gains their properties, so your inventory decides your build. The stomach
 * lives on the <b>weapon</b>, not the player: hand the axe over and the new owner inherits whatever
 * is still being digested.
 *
 * <p>Nothing here needs disable-time cleanup beyond live sessions, because the state that matters is
 * item data rather than anything held in memory.
 */
public class VoraxHex extends Hex {

    @Override
    public String id() {
        return "vorax";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return VoraxHexListener.isVoraxHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("feed", "regurgitate", "gorge");
    }

    @Override
    public void onDisable() {
        VoraxHexListener listener = VoraxHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
