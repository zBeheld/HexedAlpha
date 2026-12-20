package me.Beheld.hexedAlpha.FulminareHex;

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

public class FulminareHexItem {

    /** Marks the consumable Fulminare Hex item (the lightning rod). */
    public static final NamespacedKey FulminareHexKey =
            new NamespacedKey("hexed", "fulminarehex_key");

    public static ItemStack createFulminareHex() {
        ItemStack item = new ItemStack(Material.LIGHTNING_ROD);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Fulminare Hex", NamedTextColor.YELLOW, TextDecoration.BOLD));
        meta.lore(HexLore.fulminareItem());

        meta.getPersistentDataContainer().set(
                FulminareHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isFulminareHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(FulminareHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for a Fulminare Staff (the trident the hex is fused onto).
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.fulminareBlade();
    }
}
