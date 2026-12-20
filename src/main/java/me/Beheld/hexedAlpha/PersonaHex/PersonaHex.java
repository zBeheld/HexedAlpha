package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Persona Hex ("The Masks"), forged onto a sword.
 *
 * <p>Six abilities on one weapon, reached two at a time through whichever of the three masks is on.
 * The bar therefore shows all six slots at once: {@link #abilityKeys()} is a property of the hex,
 * not of the mask, and position alone identifies an ability. The mask readout beside the bar is
 * what tells the holder which pair their inputs currently reach.
 */
public class PersonaHex extends Hex {

    @Override
    public String id() {
        return "persona";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return PersonaHexListener.isPersonaHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        // Grouped by mask, in cycle order: Tragedy, Comedy, Silence. Primary then secondary.
        return List.of("lament", "final_act", "pratfall", "punchline", "hush", "stillness");
    }

    @Override
    public void onDisable() {
        PersonaHexListener listener = PersonaHexListener.getInstance();
        if (listener == null) return;
        listener.shutdown();
    }
}
