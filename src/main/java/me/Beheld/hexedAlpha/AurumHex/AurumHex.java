package me.Beheld.hexedAlpha.AurumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Aurum Hex ("Avarice"), forged onto a sword.
 *
 * <p>Greed as a gamble: Coin is earned from every fight, grows while banked, spills when the
     * holder is hurt, and slows them in proportion to what they carry.
     *
     * <p>Coin is persisted to player data and two attribute modifiers are written there too, so a
     * disable must flush the balance and strip the modifiers rather than simply dropping them.
 */
public class AurumHex extends Hex {

    @Override
    public String id() {
        return "aurum";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return AurumHexListener.isAurumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("midas_touch", "fistful", "repossess", "jackpot");
    }

    @Override
    public void onDisable() {
        AurumHexListener listener = AurumHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
