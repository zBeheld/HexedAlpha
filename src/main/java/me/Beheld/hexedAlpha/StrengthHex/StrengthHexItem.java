package me.Beheld.hexedAlpha.StrengthHex;
import me.Beheld.hexedAlpha.lore.HexLore;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import java.util.List;
import java.util.UUID;


public class StrengthHexItem {
    /** Marks the consumable Strength Hex item (the blaze powder). */
    public static final NamespacedKey SHexKey =
            new NamespacedKey("hexed", "shex_key");

    /**
     * Marks a weapon that has absorbed the Strength Hex. This is the single
     * source of truth for "is this a hexed weapon" — the anvil that mints the
     * weapon and the listener that powers its abilities both reference it, so
     * they can never drift onto different key names. Persisted string kept as
     * "hashex" so weapons created before this consolidation still match.
     */
    public static final NamespacedKey strengthHexWeaponKey =
            new NamespacedKey("hexed", "hashex");

    public static final NamespacedKey trackedPlayerKey =
            new NamespacedKey("hexed", "tracked_player");

    public static final NamespacedKey stalkerChargesKey =
            new NamespacedKey("hexed", "stalker_charges");

    /** Number of times the Stalker ability can be used per hexed weapon. */
    public static final int MAX_STALKER_CHARGES = 3;

    public static ItemStack createSHex() {
        ItemStack item = new ItemStack(Material.BLAZE_POWDER);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text("Strength Hex", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD));
        meta.lore(HexLore.strengthItem());

        meta.getPersistentDataContainer().set(
                SHexKey,
                PersistentDataType.BOOLEAN,
                true
        );

        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;

        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(SHexKey, PersistentDataType.BOOLEAN);
    }

    /**
     * Tags an item with a player's UUID for tracking
     */
    public static void tagItemWithPlayer(ItemStack item, UUID playerUUID) {
        if (item == null || !item.hasItemMeta()) return;

        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(
                trackedPlayerKey,
                PersistentDataType.STRING,
                playerUUID.toString()
        );
        item.setItemMeta(meta);
    }

    /**
     * Gets the tracked player UUID from an item
     */
    public static UUID getTrackedPlayer(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;

        ItemMeta meta = item.getItemMeta();
        String uuidString = meta.getPersistentDataContainer()
                .get(trackedPlayerKey, PersistentDataType.STRING);

        if (uuidString == null) return null;

        try {
            return UUID.fromString(uuidString);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Checks if an item is a player head with owner data
     */
    public static UUID getPlayerHeadOwner(ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD) return null;
        if (!(item.getItemMeta() instanceof SkullMeta skullMeta)) return null;

        if (skullMeta.hasOwner() && skullMeta.getOwningPlayer() != null) {
            return skullMeta.getOwningPlayer().getUniqueId();
        }

        return null;
    }

    /**
     * Reads the remaining Stalker charges on a hexed weapon.
     * Weapons crafted before charges existed are treated as fully charged.
     */
    public static int getStalkerCharges(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;

        Integer charges = item.getItemMeta()
                .getPersistentDataContainer()
                .get(stalkerChargesKey, PersistentDataType.INTEGER);

        return charges == null ? MAX_STALKER_CHARGES : charges;
    }

    /**
     * Spends a single Stalker charge on a hexed weapon and refreshes its lore
     * to match. Returns the number of charges remaining afterwards.
     */
    public static int consumeStalkerCharge(ItemStack item) {
        int remaining = Math.max(0, getStalkerCharges(item) - 1);

        if (item == null || !item.hasItemMeta()) return remaining;

        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(
                stalkerChargesKey,
                PersistentDataType.INTEGER,
                remaining
        );
        meta.lore(buildHexedWeaponLore(remaining));
        item.setItemMeta(meta);

        return remaining;
    }

    /**
     * Builds the full lore for a Strength Hex weapon, including the Stalker
     * ability section with its remaining charge count.
     */
    public static List<Component> buildHexedWeaponLore(int stalkerCharges) {
        return HexLore.strengthBlade(stalkerCharges);
    }
}
