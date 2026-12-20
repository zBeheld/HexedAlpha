package me.Beheld.hexedAlpha.IncendiumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Incendium Hex ("Incendium Blade"): Fireball, Detonate, and Meteor Strike. The Heat/Cinder
 * bar is composed separately by the display via {@code buildHeatBar}; here we only declare the
 * ability slots and the disable-time cleanup for meteors and cinder labels.
 */
public class IncendiumHex extends Hex {

    @Override
    public String id() {
        return "incendium";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return IncendiumHexListener.isIncendiumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("fireball", "detonate", "meteor_strike");
    }

    @Override
    public void onDisable() {
        // Remove in-flight Meteor Strike displays (main + minis) and Cinder stack labels so none
        // are orphaned in-world.
        if (IncendiumHexListener.getInstance() != null) {
            IncendiumHexListener.getInstance().endAllMeteors();
            IncendiumHexListener.getInstance().removeAllCinderLabels();
            // A 1-tick sweep task per in-flight fireball would otherwise outlive the plugin.
            IncendiumHexListener.getInstance().cancelFireballSweeps();
        }
    }
}
