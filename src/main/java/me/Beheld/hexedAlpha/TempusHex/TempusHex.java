package me.Beheld.hexedAlpha.TempusHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Tempus Hex ("Hourglass Edge"): Rewind, Stasis and the Quicken/Dilate aura.
 *
 * <p>Undo your mistakes, hold a foe in a single moment, and bend the pace of everyone around you.
 * Every undo is borrowed, and the curse collects.
 *
 * <p>Borrowed Time stacks are the one piece of Tempus state that <b>persists across a relog</b>, so
 * disable-time cleanup here is about live tasks rather than about the debt itself.
 */
public class TempusHex extends Hex {

    @Override
    public String id() {
        return "tempus";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return TempusHexListener.isTempusHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("rewind", "stasis", "time_aura");
    }

    @Override
    public void onDisable() {
        TempusHexListener listener = TempusHexListener.getInstance();
        if (listener == null) return;
        // A Stasis anchor is a repeating task holding a player in place, and Borrowed Time writes a
        // MAX_HEALTH modifier into player data. Neither may outlive the plugin.
        listener.shutdown();
    }
}
