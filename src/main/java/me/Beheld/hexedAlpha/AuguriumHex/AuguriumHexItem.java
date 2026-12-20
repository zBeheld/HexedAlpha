package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.lore.HexLore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

public class AuguriumHexItem {

    /** Marks the consumable Augurium Hex item. */
    public static final NamespacedKey AuguriumHexKey =
            new NamespacedKey("hexed", "auguriumhex_key");

    public static ItemStack createAuguriumHex() {
        ItemStack item = new ItemStack(Material.OMINOUS_BOTTLE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Augurium Hex", HexColors.AUGURIUM, TextDecoration.BOLD));
        meta.lore(HexLore.auguriumItem());

        meta.getPersistentDataContainer().set(AuguriumHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isAuguriumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AuguriumHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for an Augurium Hex weapon.
     *
     * <p>No longer takes a count. Haruspex stored omens in the blade and showed them here; it was
     * removed with the rest of the old kit, so there is nothing per-weapon left to render and the
     * lore is the same on every Omen.
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.auguriumBlade();
    }
}
