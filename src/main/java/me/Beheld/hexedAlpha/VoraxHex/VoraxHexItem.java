package me.Beheld.hexedAlpha.VoraxHex;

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

public class VoraxHexItem {

    /** Marks the consumable Vorax Hex item. */
    public static final NamespacedKey VoraxHexKey = new NamespacedKey("hexed", "voraxhex_key");

    public static ItemStack createVoraxHex() {
        ItemStack item = new ItemStack(Material.ROTTEN_FLESH);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Vorax Hex", HexColors.VORAX, TextDecoration.BOLD));
        meta.lore(HexLore.voraxItem());

        meta.getPersistentDataContainer().set(VoraxHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isVoraxHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(VoraxHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Vorax Hex weapon (the axe the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.voraxBlade();
    }
}
