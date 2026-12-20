package me.Beheld.hexedAlpha.SpeedHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Speed Hex: Speed Dash, Backstab and Ghost Mode. */
public class SpeedHex extends Hex {

    @Override
    public String id() {
        return "speed";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return SpeedHexListener.isSpeedHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("speed_dash", "backstab", "ghost_mode");
    }

    @Override
    public void onDisable() {
        // A leaked Ghost Mode is an invisible, untracked player — never let one outlive the plugin.
        SpeedHexListener listener = SpeedHexListener.getInstance();
        if (listener == null) return;
        listener.clearAllGhosts();
        // Attribute modifiers outlive the plugin: a horse left fast, or a player left with altered
        // step height, would persist with nothing to connect it back here.
        listener.clearScoutPassives();
    }
}
