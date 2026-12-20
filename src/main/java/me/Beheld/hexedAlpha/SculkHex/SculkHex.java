package me.Beheld.hexedAlpha.SculkHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Sculk Hex: Scan, Sculk Sphere, and the Black Hole. */
public class SculkHex extends Hex {

    @Override
    public String id() {
        return "sculk";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return SculkHexListener.isSculkHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("scan", "sculk_sphere", "sculk_blackhole");
    }

    @Override
    public void onDisable() {
        // Restore any active Sculk dome blocks so no permanent sculk is left in the world.
        if (SculkHexListener.getInstance() != null) {
            SculkHexListener.getInstance().restoreAllDomes();
            // A leaked Scan leaves a permanently outlined player and, worse, a viewer stuck on a
            // scoreboard this plugin swapped in.
            SculkHexListener.getInstance().clearAllScans();
        }
    }
}
