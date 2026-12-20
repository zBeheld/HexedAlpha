package me.Beheld.hexedAlpha.IncendiumHex;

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

public class IncendiumHexItem {

    /** Marks the consumable Incendium Hex item (a smouldering ember of fire). */
    public static final NamespacedKey IncendiumHexKey =
            new NamespacedKey("hexed", "incendiumhex_key");

    public static ItemStack createIncendiumHex() {
        ItemStack item = new ItemStack(Material.FIRE_CHARGE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Incendium Hex", NamedTextColor.GOLD, TextDecoration.BOLD));
        meta.lore(HexLore.incendiumItem());

        meta.getPersistentDataContainer().set(
                IncendiumHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isIncendiumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(IncendiumHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Builds the full lore for an Incendium Hex weapon (the blade the hex is fused onto).
     */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.incendiumBlade();
    }
}
