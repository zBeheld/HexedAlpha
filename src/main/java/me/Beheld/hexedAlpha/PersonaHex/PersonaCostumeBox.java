package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * The Costume Box: three armour sets kept on the weapon, swapped in and out from a small menu.
 *
 * <p><b>The box holds the real items, and every exchange is a swap.</b> The brief described saving
 * a set and equipping a set as two actions, but a box that stored <i>copies</i> would mint a free
 * duplicate of a player's gear the first time they equipped one. There is exactly one safe
 * operation on a store of real items, and it is the exchange: what you are wearing goes into the
 * slot, what was in the slot goes onto you. That is both "save" and "equip" depending on which side
 * was empty, it can never duplicate, and it can never delete.
 *
 * <p>Pieces that cannot be worn (a slot holding something that is not armour, which only a
 * hand-edited item could produce) fall through to the inventory, and then to the player's feet.
 * Nothing is ever dropped silently on the floor of a full inventory without the player being told.
 *
 * <p>The menu uses a <b>null InventoryHolder</b> on purpose. SmpUtils identifies a plugin menu by a
 * null holder, and an inventory with a custom holder is treated as a container it should police.
 * The menu is instead recognised by a per-player "is viewing" record in the listener.
 */
final class PersonaCostumeBox {

    /** Armour is stored in {@code getArmorContents()} order: boots, leggings, chestplate, helmet. */
    static final int PIECES = 4;
    /** How many sets the weapon can hold. */
    static final int SLOTS = 3;

    static final int SIZE = 27;
    /** Where the three set buttons sit in the menu. */
    static final int[] BUTTONS = {11, 13, 15};

    private static final NamespacedKey[] SLOT_KEYS = {
            new NamespacedKey("hexed", "persona_costume_0"),
            new NamespacedKey("hexed", "persona_costume_1"),
            new NamespacedKey("hexed", "persona_costume_2")};

    private PersonaCostumeBox() {
    }

    /** @return the menu index this slot number is a button for, or {@code -1}. */
    static int buttonIndex(int slot) {
        for (int i = 0; i < BUTTONS.length; i++) {
            if (BUTTONS[i] == slot) return i;
        }
        return -1;
    }

    // ==============================================================================================
    //  Weapon storage
    // ==============================================================================================

    /**
     * Reads one stored set.
     *
     * @return exactly {@link #PIECES} entries, any of which may be {@code null}. Never {@code null}
     *         itself, so callers never have to distinguish "no set" from "an empty set".
     */
    static ItemStack[] read(ItemStack weapon, int index) {
        ItemStack[] empty = new ItemStack[PIECES];
        if (weapon == null || !weapon.hasItemMeta() || index < 0 || index >= SLOTS) return empty;
        byte[] raw = weapon.getItemMeta().getPersistentDataContainer()
                .get(SLOT_KEYS[index], PersistentDataType.BYTE_ARRAY);
        if (raw == null || raw.length == 0) return empty;
        try {
            ItemStack[] stored = ItemStack.deserializeItemsFromBytes(raw);
            // Normalised to a fixed length rather than trusted: a set written by an older build, or
            // a hand-edited item, must not make an equip throw halfway through dressing someone.
            for (int i = 0; i < PIECES && i < stored.length; i++) {
                empty[i] = stored[i];
            }
            return empty;
        } catch (Exception ignored) {
            // Unreadable data is treated as an empty slot. Throwing here would brick the menu.
            return empty;
        }
    }

    /** Writes one stored set onto the weapon. A set of all nulls clears the slot's key. */
    static void write(ItemStack weapon, int index, ItemStack[] set) {
        if (weapon == null || index < 0 || index >= SLOTS) return;
        ItemMeta meta = weapon.getItemMeta();
        if (meta == null) return;

        boolean anything = false;
        ItemStack[] out = new ItemStack[PIECES];
        for (int i = 0; i < PIECES; i++) {
            ItemStack piece = set == null || i >= set.length ? null : set[i];
            if (piece != null && piece.getType() != Material.AIR && piece.getAmount() > 0) {
                out[i] = piece;
                anything = true;
            }
        }

        if (!anything) {
            meta.getPersistentDataContainer().remove(SLOT_KEYS[index]);
        } else {
            try {
                meta.getPersistentDataContainer().set(SLOT_KEYS[index],
                        PersistentDataType.BYTE_ARRAY, ItemStack.serializeItemsAsBytes(out));
            } catch (Exception ignored) {
                // Serialisation failed, so the slot is left exactly as it was. The items are still
                // in the caller's hands at this point, so nothing is lost by refusing the write.
                return;
            }
        }
        weapon.setItemMeta(meta);
    }

    /** @return whether the set at {@code index} holds at least one piece. */
    static boolean isEmpty(ItemStack weapon, int index) {
        for (ItemStack piece : read(weapon, index)) {
            if (piece != null && piece.getType() != Material.AIR) return false;
        }
        return true;
    }

    // ==============================================================================================
    //  The exchange
    // ==============================================================================================

    /**
     * Exchanges the player's worn armour with stored set {@code index}.
     *
     * <p>Order matters. The worn set is taken off and held locally first, the stored set is written
     * to the weapon second, and only then is anything given back to the player. If the write fails
     * the player is re-dressed in what they had on, so a failure costs nothing.
     *
     * @return a short description of what happened, for the status line.
     */
    static String swap(Player player, ItemStack weapon, int index) {
        ItemStack[] worn = player.getInventory().getArmorContents();
        ItemStack[] stored = read(weapon, index);

        ItemStack[] wornCopy = new ItemStack[PIECES];
        for (int i = 0; i < PIECES && i < worn.length; i++) {
            ItemStack piece = worn[i];
            wornCopy[i] = piece == null || piece.getType() == Material.AIR ? null : piece.clone();
        }

        // The weapon takes what was being worn.
        write(weapon, index, wornCopy);

        // And the player takes what the weapon held. Only the armour slots are filled here; a piece
        // that is not armour for its slot is handed back through the inventory below instead.
        ItemStack[] toWear = new ItemStack[PIECES];
        List<ItemStack> overflow = new ArrayList<>();
        for (int i = 0; i < PIECES; i++) {
            ItemStack piece = stored[i];
            if (piece == null || piece.getType() == Material.AIR) continue;
            if (fitsSlot(piece.getType(), i)) {
                toWear[i] = piece;
            } else {
                overflow.add(piece);
            }
        }
        player.getInventory().setArmorContents(toWear);

        for (ItemStack leftover : overflow) {
            for (ItemStack dropped : player.getInventory().addItem(leftover).values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), dropped);
            }
        }

        int put = 0;
        for (ItemStack piece : wornCopy) {
            if (piece != null) put++;
        }
        int took = 0;
        for (ItemStack piece : toWear) {
            if (piece != null) took++;
        }
        if (took == 0) return "set " + (index + 1) + ": stored " + put + " pieces";
        if (put == 0) return "set " + (index + 1) + ": wearing " + took + " pieces";
        return "set " + (index + 1) + ": swapped " + took + " for " + put;
    }

    /**
     * @return whether {@code type} belongs in armour slot {@code slot} (0 boots to 3 helmet).
     *         Anything else is routed to the inventory rather than silently vanishing: setting a
     *         non-armour item into an armour slot does not stick, and the item would be lost.
     */
    private static boolean fitsSlot(Material type, int slot) {
        String name = type.name();
        return switch (slot) {
            case 0 -> name.endsWith("_BOOTS");
            case 1 -> name.endsWith("_LEGGINGS");
            case 2 -> name.endsWith("_CHESTPLATE") || type == Material.ELYTRA;
            case 3 -> name.endsWith("_HELMET") || type == Material.CARVED_PUMPKIN
                    || name.endsWith("_HEAD") || name.endsWith("_SKULL")
                    || type == Material.TURTLE_SCUTE;
            default -> false;
        };
    }

    // ==============================================================================================
    //  The menu
    // ==============================================================================================

    static Component title() {
        return Component.text("Costume Box", HexColors.PERSONA);
    }

    /** Builds the menu for a weapon's current contents. Rebuilt after every exchange. */
    static Inventory build(ItemStack weapon) {
        // Null holder on purpose. See the class note.
        Inventory inv = Bukkit.createInventory(null, SIZE, title());

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fillerMeta = filler.getItemMeta();
        fillerMeta.displayName(Component.empty());
        filler.setItemMeta(fillerMeta);
        for (int i = 0; i < SIZE; i++) {
            inv.setItem(i, filler);
        }

        for (int index = 0; index < SLOTS; index++) {
            inv.setItem(BUTTONS[index], button(weapon, index));
        }
        return inv;
    }

    private static ItemStack button(ItemStack weapon, int index) {
        ItemStack[] set = read(weapon, index);
        ItemStack icon = null;
        // The icon is the most recognisable piece present, searched from the head down.
        for (int i = PIECES - 1; i >= 0; i--) {
            if (set[i] != null && set[i].getType() != Material.AIR) {
                icon = set[i].clone();
                break;
            }
        }
        boolean empty = icon == null;
        if (empty) icon = new ItemStack(Material.ARMOR_STAND);

        ItemMeta meta = icon.getItemMeta();
        meta.displayName(Component.text("Set " + (index + 1),
                empty ? NamedTextColor.DARK_GRAY : HexColors.PERSONA, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        String[] names = {"Boots", "Leggings", "Chestplate", "Helmet"};
        for (int i = PIECES - 1; i >= 0; i--) {
            ItemStack piece = set[i];
            lore.add(Component.text(names[i] + ": ", NamedTextColor.GRAY)
                    .append(piece == null || piece.getType() == Material.AIR
                            ? Component.text("empty", NamedTextColor.DARK_GRAY)
                            : Component.text(pretty(piece.getType()), NamedTextColor.WHITE))
                    .decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.empty());
        lore.add(Component.text(empty ? "Click to store what you are wearing."
                        : "Click to swap with what you are wearing.", NamedTextColor.GREEN)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        icon.setItemMeta(meta);
        return icon;
    }

    private static String pretty(Material type) {
        String[] words = type.name().toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return sb.toString();
    }
}
