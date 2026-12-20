package me.Beheld.hexedAlpha.MythicAnvil;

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
 * The Mythic Anvil item: a plain {@link Material#ANVIL} stack tagged in the {@code hexed} namespace
 * so the plugin can tell it apart from a vanilla anvil. Placing it lays down a normal anvil block
 * whose location is registered as a Mythic Anvil (see {@link MythicAnvilManager}); breaking a Mythic
 * Anvil (with no ritual running) returns this exact item rather than a vanilla anvil.
 *
 * <p>Accent is dark purple to match the mythic theme; lore is assembled through {@link LoreBuilder}
 * like every other item in the plugin (no emojis or decorative symbols).
 */
public final class MythicAnvilItem {

    /** Marks an anvil stack / placed-anvil identity as the Mythic Anvil. */
    public static final NamespacedKey mythicAnvilKey =
            new NamespacedKey("hexed", "mythic_anvil");

    private MythicAnvilItem() {
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.ANVIL);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Mythic Anvil", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD));
        meta.lore(LoreBuilder.hex(NamedTextColor.DARK_PURPLE)
                .flavor(
                        "The only forge that can bind",
                        "a hex to a blade. Place it,",
                        "then lay hex and weapon upon it.")
                .build());
        meta.setEnchantmentGlintOverride(true);

        meta.getPersistentDataContainer().set(
                mythicAnvilKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    /** @return whether the stack is a Mythic Anvil item (carries the {@code mythic_anvil} PDC tag). */
    public static boolean isMythicAnvilItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(mythicAnvilKey, PersistentDataType.BOOLEAN);
    }
}
