package me.Beheld.hexedAlpha.AraneaHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Aranea Hex ("Silkstring"): a bow with switchable modes, gated by a three-hit charge rather than by
 * cooldowns.
 *
 * <p>The only hex whose weapon is not a melee weapon, and the only one with no cooldown-gated
 * abilities. Both facts show up in {@link #abilityKeys()}.
 */
public class AraneaHex extends Hex {

    @Override
    public String id() {
        return "aranea";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return AraneaHexListener.isAraneaHexed(item);
    }

    /**
     * Deliberately empty: Aranea's abilities are gated by the charge system, not by timers, so there
     * is nothing for the action bar's cooldown slots to count down. The mode-and-charge indicator that
     * {@code AraneaHexListener.buildModeIndicator} composes takes their place on the bar.
     *
     * <p>{@code HexCooldownDisplay} handles this without a guard: it iterates this list to build the
     * slots and hands the result to {@code Glyphs.join}, which returns {@code Component.empty()} for an
     * empty list rather than throwing. The indicator is then appended to that empty component.
     */
    @Override
    public List<String> abilityKeys() {
        return List.of();
    }

    @Override
    public void onDisable() {
        AraneaHexListener listener = AraneaHexListener.getInstance();
        if (listener == null) return;
        // Live arrow tracking and the fall-damage grace set are in-memory only, but the silk-line
        // tasks are real scheduled work that must not outlive the plugin.
        listener.shutdown();
    }
}
