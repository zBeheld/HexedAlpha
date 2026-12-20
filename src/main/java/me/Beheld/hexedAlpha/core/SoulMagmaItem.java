package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.core.lore.LoreBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Soul Magma: a MAGMA_BLOCK tagged in the {@code hexed} namespace, made by surrounding a soul sand
 * block with {@link CondensedMagmaCreamItem Condensed Magma Cream}. It is the corner ingredient of
 * the Incendium Hex; that recipe references it through {@link
 * org.bukkit.inventory.RecipeChoice.ExactChoice} so a plain magma block will NOT satisfy it.
 */
public final class SoulMagmaItem {

    /** PDC marker distinguishing Soul Magma from a plain magma block. */
    public static final NamespacedKey SOUL_MAGMA_KEY =
            new NamespacedKey("hexed", "soul_magma");

    private SoulMagmaItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.MAGMA_BLOCK);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Soul Magma", NamedTextColor.GOLD, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.GOLD)
                .flavor("Soul sand drowned in molten cream —", "the trapped souls burn on.")
                .note("A crafting component for the Incendium Hex.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                SOUL_MAGMA_KEY, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    /** @return true if the item is tagged Soul Magma (not just any magma block). */
    public static boolean isSoulMagma(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SOUL_MAGMA_KEY, PersistentDataType.BOOLEAN);
    }
}
