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
 * The Condensed Blaze Rod: a BLAZE_ROD tagged in the {@code hexed} namespace, pressed from a full
 * crafting grid of blaze rods (9 rods yield 2). It is a crafting ingredient for the Strength and
 * Incendium hexes; recipes reference it through {@link
 * org.bukkit.inventory.RecipeChoice.ExactChoice} so a plain blaze rod will NOT satisfy them.
 */
public final class CondensedBlazeRodItem {

    /** PDC marker distinguishing a Condensed Blaze Rod from a plain blaze rod. */
    public static final NamespacedKey CONDENSED_BLAZE_ROD_KEY =
            new NamespacedKey("hexed", "condensed_blaze_rod");

    private CondensedBlazeRodItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.BLAZE_ROD);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Condensed Blaze Rod", NamedTextColor.GOLD, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.GOLD)
                .flavor("Nine rods of blaze fire,", "pressed into one searing core.")
                .note("A crafting component for the deeper hexes.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                CONDENSED_BLAZE_ROD_KEY, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    /** @return true if the item is a tagged Condensed Blaze Rod (not just any blaze rod). */
    public static boolean isCondensedBlazeRod(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(CONDENSED_BLAZE_ROD_KEY, PersistentDataType.BOOLEAN);
    }
}
