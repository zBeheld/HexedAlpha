package me.Beheld.hexedAlpha.SpeedHex;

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

public class SpeedHexItem {

    /** Marks the consumable Speed Hex item (the rabbit's foot). */
    public static final NamespacedKey SpeedHexKey =
            new NamespacedKey("hexed", "speedhex_key");

    public static ItemStack createSpeedHex() {
        ItemStack item = new ItemStack(Material.RABBIT_FOOT);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Speed Hex", NamedTextColor.AQUA, TextDecoration.BOLD));
        meta.lore(HexLore.speedItem());

        meta.getPersistentDataContainer().set(
                SpeedHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSpeedHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SpeedHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for a Speed Hex weapon.
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.speedBlade();
    }
}
