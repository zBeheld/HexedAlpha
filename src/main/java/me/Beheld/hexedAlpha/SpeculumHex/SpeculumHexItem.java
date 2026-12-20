package me.Beheld.hexedAlpha.SpeculumHex;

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

public class SpeculumHexItem {

    /** Marks the consumable Speculum Hex item. */
    public static final NamespacedKey SpeculumHexKey = new NamespacedKey("hexed", "speculumhex_key");

    public static ItemStack createSpeculumHex() {
        ItemStack item = new ItemStack(Material.AMETHYST_SHARD);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Speculum Hex", HexColors.SPECULUM, TextDecoration.BOLD));
        meta.lore(HexLore.speculumItem());

        meta.getPersistentDataContainer().set(SpeculumHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSpeculumHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SpeculumHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Speculum Hex weapon (the blade the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.speculumBlade();
    }
}
