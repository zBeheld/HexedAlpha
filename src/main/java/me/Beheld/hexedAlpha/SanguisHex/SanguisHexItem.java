package me.Beheld.hexedAlpha.SanguisHex;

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

public class SanguisHexItem {

    /** Marks the consumable Sanguis Hex item (a clot of blood that will not dry). */
    public static final NamespacedKey SanguisHexKey =
            new NamespacedKey("hexed", "sanguishex_key");

    public static ItemStack createSanguisHex() {
        ItemStack item = new ItemStack(Material.GHAST_TEAR);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Sanguis Hex", HexColors.SANGUIS, TextDecoration.BOLD));
        meta.lore(HexLore.sanguisItem());

        meta.getPersistentDataContainer().set(
                SanguisHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSanguisHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SanguisHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Sanguis Hex weapon (the blade the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.sanguisBlade();
    }
}
