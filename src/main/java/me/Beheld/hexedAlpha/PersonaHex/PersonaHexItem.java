package me.Beheld.hexedAlpha.PersonaHex;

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

public class PersonaHexItem {

    /** Marks the consumable Persona Hex item. */
    public static final NamespacedKey PersonaHexKey = new NamespacedKey("hexed", "personahex_key");

    public static ItemStack createPersonaHex() {
        ItemStack item = new ItemStack(Material.CARVED_PUMPKIN);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Persona Hex", HexColors.PERSONA, TextDecoration.BOLD));
        meta.lore(HexLore.personaItem());

        meta.getPersistentDataContainer().set(PersonaHexKey, PersistentDataType.BOOLEAN, true);

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isPersonaHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(PersonaHexKey, PersistentDataType.BOOLEAN);
    }

    /** Builds the full lore for a Persona Hex weapon (the sword the hex is fused onto). */
    public static List<Component> buildHexedWeaponLore() {
        return HexLore.personaBlade();
    }
}
