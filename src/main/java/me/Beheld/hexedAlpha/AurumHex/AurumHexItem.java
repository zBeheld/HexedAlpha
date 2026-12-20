package me.Beheld.hexedAlpha.AurumHex;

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

public class AurumHexItem {

    /** Marks the consumable Aurum Hex item. */
    public static final NamespacedKey AurumHexKey = new NamespacedKey("hexed", "aurumhex_key");

    public static ItemStack createAurumHex() {
        ItemStack item = new ItemStack(Material.GILDED_BLACKSTONE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Aurum Hex", HexColors.AURUM, TextDecoration.BOLD));
        meta.lore(HexLore.aurumItem());

        meta.getPersistentDataContainer().set(AurumHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isAurumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AurumHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Aurum Hex weapon (the sword the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.aurumBlade();
    }
}
