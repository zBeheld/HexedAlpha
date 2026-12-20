package me.Beheld.hexedAlpha.AegisHex;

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

public class AegisHexItem {

    /** Marks the consumable Aegis Hex item. */
    public static final NamespacedKey AegisHexKey = new NamespacedKey("hexed", "aegishex_key");

    public static ItemStack createAegisHex() {
        ItemStack item = new ItemStack(Material.HEAVY_CORE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Aegis Hex", HexColors.AEGIS, TextDecoration.BOLD));
        meta.lore(HexLore.aegisItem());

        meta.getPersistentDataContainer().set(AegisHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isAegisHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AegisHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for an Aegis Hex shield (the shield the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.aegisBlade();
    }
}
