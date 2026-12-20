package me.Beheld.hexedAlpha.PallorHex;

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

public class PallorHexItem {

    /** Marks the consumable Pallor Hex item. */
    public static final NamespacedKey PallorHexKey = new NamespacedKey("hexed", "pallorhex_key");

    public static ItemStack createPallorHex() {
        ItemStack item = new ItemStack(Material.RESIN_CLUMP);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Pallor Hex", HexColors.PALLOR, TextDecoration.BOLD));
        meta.lore(HexLore.pallorItem());

        meta.getPersistentDataContainer().set(PallorHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isPallorHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(PallorHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Pallor Hex weapon (the axe the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.pallorBlade();
    }
}
