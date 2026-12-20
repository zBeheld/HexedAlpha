package me.Beheld.hexedAlpha.LuxHex;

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

public class LuxHexItem {

    /** Marks the consumable Lux Hex item. */
    public static final NamespacedKey LuxHexKey = new NamespacedKey("hexed", "luxhex_key");

    public static ItemStack createLuxHex() {
        ItemStack item = new ItemStack(Material.GLOWSTONE_DUST);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Lux Hex", HexColors.LUX, TextDecoration.BOLD));
        meta.lore(HexLore.luxItem());

        meta.getPersistentDataContainer().set(LuxHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isLuxHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(LuxHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Lux Hex weapon (the blade the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.luxBlade();
    }
}
