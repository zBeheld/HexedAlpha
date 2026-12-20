package me.Beheld.hexedAlpha.SculkHex;

import me.Beheld.hexedAlpha.lore.HexLore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

public class SculkHexItem {
    public static final NamespacedKey SculkHexKey =
            new NamespacedKey("hexed", "sculkhex_key");

    public static ItemStack createSculkHex() {
        ItemStack item = new ItemStack(Material.SCULK);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Sculk Hex", NamedTextColor.DARK_GRAY, TextDecoration.BOLD));
        meta.lore(HexLore.sculkItem());

        meta.getPersistentDataContainer().set(
                SculkHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSculkHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SculkHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Sculk Hex Blade (used by the anvil). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.sculkBlade();
    }
}
