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
 * The Power Core: a NETHER_STAR tagged in the {@code hexed} namespace, forged from a netherite ingot
 * fused in magma cream. It is the shared "rare heart" ingredient for the hex recipes that previously
 * had none (Strength, Creeper, Fulminare, Incendium), so every one of those crafts must first sink a
 * netherite ingot into a Power Core.
 *
 * <p>Recipes reference it through {@link org.bukkit.inventory.RecipeChoice.ExactChoice} so a plain
 * nether star will NOT satisfy them — only a genuine, tagged Power Core.
 */
public final class PowerCoreItem {

    /** PDC marker distinguishing a Power Core from a plain nether star. */
    public static final NamespacedKey POWER_CORE_KEY =
            new NamespacedKey("hexed", "power_core");

    private PowerCoreItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Power Core", NamedTextColor.RED, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.RED)
                .flavor("A netherite heart drowned in molten cream,", "humming with contained power.")
                .note("A crafting component for the deeper hexes.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                POWER_CORE_KEY, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    /** @return true if the item is a tagged Power Core (not just any nether star). */
    public static boolean isPowerCore(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(POWER_CORE_KEY, PersistentDataType.BOOLEAN);
    }
}
