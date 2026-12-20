package me.Beheld.hexedAlpha.CreeperHex;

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

public class CreeperHexItem {

    /** Marks the consumable Creeper Hex item (the creeper head). */
    public static final NamespacedKey CreeperHexKey =
            new NamespacedKey("hexed", "creeperhex_key");

    public static ItemStack createCreeperHex() {
        ItemStack item = new ItemStack(Material.CREEPER_HEAD);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Creeper Hex", NamedTextColor.GREEN, TextDecoration.BOLD));
        meta.lore(HexLore.creeperItem());

        meta.getPersistentDataContainer().set(
                CreeperHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isCreeperHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(CreeperHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for a Creeper Hex weapon.
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.creeperBlade();
    }
}
