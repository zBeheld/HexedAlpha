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
 * Condensed Magma Cream: a MAGMA_CREAM tagged in the {@code hexed} namespace, pressed from a full
 * crafting grid of magma cream (9 creams yield 2, mirroring the Condensed Blaze Rod). Its only use
 * is smothering soul sand into {@link SoulMagmaItem Soul Magma}; that recipe references it through
 * {@link org.bukkit.inventory.RecipeChoice.ExactChoice} so plain magma cream will NOT satisfy it.
 */
public final class CondensedMagmaCreamItem {

    /** PDC marker distinguishing Condensed Magma Cream from plain magma cream. */
    public static final NamespacedKey CONDENSED_MAGMA_CREAM_KEY =
            new NamespacedKey("hexed", "condensed_magma_cream");

    private CondensedMagmaCreamItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.MAGMA_CREAM);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Condensed Magma Cream", NamedTextColor.GOLD, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.GOLD)
                .flavor("Nine measures of molten cream,", "churned down to one thick drop.")
                .note("Smothers soul sand into Soul Magma.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                CONDENSED_MAGMA_CREAM_KEY, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    /** @return true if the item is tagged Condensed Magma Cream (not just any magma cream). */
    public static boolean isCondensedMagmaCream(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(CONDENSED_MAGMA_CREAM_KEY, PersistentDataType.BOOLEAN);
    }
}
