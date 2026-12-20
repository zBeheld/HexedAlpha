package me.Beheld.hexedAlpha.GravitasHex;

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

public class GravitasHexItem {

    /** Marks the consumable Gravitas Hex item. */
    public static final NamespacedKey GravitasHexKey = new NamespacedKey("hexed", "gravitashex_key");

    public static ItemStack createGravitasHex() {
        ItemStack item = new ItemStack(Material.HEAVY_CORE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Gravitas Hex", HexColors.GRAVITAS, TextDecoration.BOLD));
        meta.lore(HexLore.gravitasItem());

        meta.getPersistentDataContainer().set(GravitasHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isGravitasHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(GravitasHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Gravitas Hex weapon (the mace the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.gravitasBlade();
    }
}
