package me.Beheld.hexedAlpha.AraneaHex;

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

public class AraneaHexItem {

    /**
     * Marks the consumable Aranea Hex item.
     *
     * <p>A <b>fermented</b> spider eye rather than a plain one, and deliberately so: the loose hex
     * items sit in a player's inventory for a long time before they reach an anvil, and a plain spider
     * eye is edible while a cobweb or string is placeable. Either would let a stray click destroy the
     * hex outright. A fermented eye is neither — it is a brewing reagent with no use-action of its own,
     * so there is no way to consume it by accident.
     */
    public static final NamespacedKey AraneaHexKey =
            new NamespacedKey("hexed", "araneahex_key");

    public static ItemStack createAraneaHex() {
        ItemStack item = new ItemStack(Material.FERMENTED_SPIDER_EYE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Aranea Hex", HexColors.ARANEA, TextDecoration.BOLD));
        meta.lore(HexLore.araneaItem());

        meta.getPersistentDataContainer().set(
                AraneaHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isAraneaHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AraneaHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for an Aranea Hex weapon (the bow the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.araneaBow();
    }
}
