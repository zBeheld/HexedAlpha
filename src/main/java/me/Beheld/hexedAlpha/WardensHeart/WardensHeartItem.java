package me.Beheld.hexedAlpha.WardensHeart;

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
 * The Warden's Heart: a HEAVY_CORE tagged in the {@code hexed} namespace. It is dropped by the
 * Warden and is a crafting ingredient for the Sculk Hex, but is deliberately crippled as a mace
 * component — {@link WardensHeartListener} cancels placing it and nulls any mace recipe it sits in.
 */
public final class WardensHeartItem {

    /** PDC marker distinguishing a Warden's Heart from a plain heavy core. */
    public static final NamespacedKey WARDENS_HEART_KEY =
            new NamespacedKey("hexed", "wardens_heart");

    private WardensHeartItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.HEAVY_CORE);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Warden's Heart", NamedTextColor.DARK_AQUA, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.DARK_AQUA)
                .flavor("The still-beating heart of the deep dark,", "torn from a fallen Warden.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                WARDENS_HEART_KEY, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    /** @return true if the item is a tagged Warden's Heart (not just any heavy core). */
    public static boolean isWardensHeart(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(WARDENS_HEART_KEY, PersistentDataType.BOOLEAN);
    }
}
