package me.Beheld.hexedAlpha;

import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import org.bukkit.NamespacedKey;
import org.bukkit.event.Listener;

/**
 * Holds the single source of truth for the hexed-weapon marker key.
 *
 * <p>Hex-to-weapon forging no longer happens on a vanilla anvil: it was moved wholesale to the
 * Mythic Anvil ritual (see {@link me.Beheld.hexedAlpha.MythicAnvil.HexForge} and
 * {@link me.Beheld.hexedAlpha.MythicAnvil.MythicRitual}). Vanilla anvils are back to fully vanilla
 * behaviour for everyone, so this class no longer registers any anvil event handlers — it survives
 * only to expose {@link #hasHexKey}, which {@code StrengthHexListener} and the forge both reference.
 */
public class AnvilListener implements Listener {

    // Single source of truth for the hexed-weapon marker (see StrengthHexItem).
    public static final NamespacedKey hasHexKey =
            StrengthHexItem.strengthHexWeaponKey;
}
