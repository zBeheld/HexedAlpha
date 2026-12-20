package me.Beheld.hexedAlpha.IceHex;

import me.Beheld.hexedAlpha.lore.HexLore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public class IceHexItem {
    public static final NamespacedKey IceHexKey =
            new NamespacedKey("hexed", "icehex_key");

    public static ItemStack createIceHex() {
        ItemStack item = new ItemStack(Material.BLUE_ICE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Ice Hex", NamedTextColor.AQUA, TextDecoration.BOLD));
        meta.lore(HexLore.iceItem());

        meta.getPersistentDataContainer().set(
                IceHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isIceHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(IceHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Applies the frost blade model and properties to a sword
     */
    @SuppressWarnings("deprecation")
    public static ItemStack applyFrostBlade(ItemStack sword) {
        if (sword == null) return null;

        ItemStack frostBlade = sword.clone();
        ItemMeta meta = frostBlade.getItemMeta();

        if (meta == null) return frostBlade;

        // Apply custom model data for 3D model
        meta.setCustomModelData(1);

        // Update display name
        meta.displayName(Component.text("Absolute Blizzard", NamedTextColor.AQUA, TextDecoration.BOLD));

        // Update lore
        meta.lore(HexLore.iceBlade());

        // Mark as ice hexed - use the same key as IceHexListener
        meta.getPersistentDataContainer().set(
                IceHexListener.hasIceHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        // Add enchantment glint
        meta.setEnchantmentGlintOverride(true);

        frostBlade.setItemMeta(meta);
        return frostBlade;
    }
}
