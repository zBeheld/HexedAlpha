package me.Beheld.hexedAlpha.VinculumHex;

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

public class VinculumHexItem {

    /** Marks the consumable Vinculum Hex item. */
    public static final NamespacedKey VinculumHexKey =
            new NamespacedKey("hexed", "vinculumhex_key");

    public static ItemStack createVinculumHex() {
        ItemStack item = new ItemStack(Material.LEAD);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Vinculum Hex", HexColors.VINCULUM, TextDecoration.BOLD));
        meta.lore(HexLore.vinculumItem());

        meta.getPersistentDataContainer().set(VinculumHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isVinculumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(VinculumHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Vinculum Hex weapon (the sword the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.vinculumBlade();
    }
}
