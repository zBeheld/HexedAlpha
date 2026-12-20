package me.Beheld.hexedAlpha.SpeculumHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Speculum Hex ("Mirrorglass"): Reflect, Mimic and Doppelganger.
 *
 * <p>The most systemic hex in the plugin: it reads what other hexes do, borrows their abilities, and
 * sends their damage back. That is why it is built last, on top of {@code AbilityCastLog},
 * {@code MimicContext} and {@code HexDamage}.
 *
 * <p>Disable-time cleanup matters more here than for most hexes, because it installs a global
 * reflector on {@code HexDamage} that would otherwise outlive the plugin.
 */
public class SpeculumHex extends Hex {

    @Override
    public String id() {
        return "speculum";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return SpeculumHexListener.isSpeculumHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("reflect", "mimic", "doppelganger");
    }

    @Override
    public void onDisable() {
        SpeculumHexListener listener = SpeculumHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
