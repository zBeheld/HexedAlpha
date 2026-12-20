package me.Beheld.hexedAlpha.SanguisHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Sanguis Hex ("Bloodletter"): Blood Surge and Heal Channel.
 *
 * <p>Aggressive sustain — it heals only by attacking, and its curse blocks every other route. The
 * Blood bar is composed separately by the display via {@code buildBloodBar}; here we only declare the
 * ability slots and the disable-time cleanup.
 */
public class SanguisHex extends Hex {

    @Override
    public String id() {
        return "sanguis";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return SanguisHexListener.isSanguisHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("blood_surge", "heal_channel");
    }

    @Override
    public void onDisable() {
        SanguisHexListener listener = SanguisHexListener.getInstance();
        if (listener == null) return;
        // A channel owns a task and a rooting potion effect; a mark owns a glow and a team entry.
        // Neither may outlive the plugin.
        listener.clearAllChannels();
        listener.clearAllMarks();
    }
}
