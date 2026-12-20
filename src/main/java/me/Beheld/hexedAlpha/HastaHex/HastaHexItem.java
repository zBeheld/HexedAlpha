package me.Beheld.hexedAlpha.HastaHex;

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

public class HastaHexItem {

    /** Marks the consumable Hasta Hex item. */
    public static final NamespacedKey HastaHexKey = new NamespacedKey("hexed", "hastahex_key");

    public static ItemStack createHastaHex() {
        ItemStack item = new ItemStack(Material.SADDLE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Hasta Hex", HexColors.HASTA, TextDecoration.BOLD));
        meta.lore(HexLore.hastaItem());

        meta.getPersistentDataContainer().set(HastaHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isHastaHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(HastaHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Hasta Hex weapon (the spear the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.hastaBlade();
    }
}
