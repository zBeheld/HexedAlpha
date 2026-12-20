package me.Beheld.hexedAlpha.AltumHex;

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

public class AltumHexItem {

    /** Marks the consumable Altum Hex item (the heart of the sea). */
    public static final NamespacedKey AltumHexKey =
            new NamespacedKey("hexed", "altumhex_key");

    public static ItemStack createAltumHex() {
        ItemStack item = new ItemStack(Material.HEART_OF_THE_SEA);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Altum Hex", NamedTextColor.AQUA, TextDecoration.BOLD));
        meta.lore(HexLore.altumItem());

        meta.getPersistentDataContainer().set(
                AltumHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isAltumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AltumHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for an Altum Hex weapon (the blade the hex is fused onto).
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.altumBlade();
    }
}
