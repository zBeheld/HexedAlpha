package me.Beheld.hexedAlpha.TempusHex;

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

public class TempusHexItem {

    /** Marks the consumable Tempus Hex item. */
    public static final NamespacedKey TempusHexKey = new NamespacedKey("hexed", "tempushex_key");

    public static ItemStack createTempusHex() {
        ItemStack item = new ItemStack(Material.CLOCK);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Tempus Hex", HexColors.TEMPUS, TextDecoration.BOLD));
        meta.lore(HexLore.tempusItem());

        meta.getPersistentDataContainer().set(TempusHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isTempusHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(TempusHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Tempus Hex weapon (the blade the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.tempusBlade();
    }
}
