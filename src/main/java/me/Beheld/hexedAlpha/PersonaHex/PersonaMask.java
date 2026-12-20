package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;

/**
 * The three faces of Persona, and the weapon state that remembers which one you are wearing.
 *
 * <p><b>Why the mask lives on the weapon and not on the player.</b> The mask is the weapon's
 * identity, not the wielder's: hand the sword over and the new owner picks up mid-performance. It
 * also means the state survives a relog, a death and a restart for free, with no save file.
 *
 * <p><b>Why {@code wornSince} is stored too.</b> The Typecast curse locks you into a mask you have
 * worn for a minute. Keeping that timestamp in memory would let a player dodge the lock by
 * reconnecting, which turns a curse into a formality. It rides the same item.
 */
public enum PersonaMask {

    /** Hurt more, hurt worse. */
    TRAGEDY("tragedy", "Tragedy", Material.WITHER_SKELETON_SKULL, NamedTextColor.DARK_RED, "\uD83D\uDDFF"),
    /** Fast and humiliating. */
    COMEDY("comedy", "Comedy", Material.JACK_O_LANTERN, NamedTextColor.GOLD, "\u263A"),
    /** Immovable, and it will not let you speak. */
    SILENCE("silence", "Silence", Material.CARVED_PUMPKIN, HexColors.PERSONA, "\u2014");

    private final String id;
    private final String displayName;
    private final Material fallbackItem;
    private final TextColor colour;
    private final String glyph;

    PersonaMask(String id, String displayName, Material fallbackItem, TextColor colour, String glyph) {
        this.id = id;
        this.displayName = displayName;
        this.fallbackItem = fallbackItem;
        this.colour = colour;
        this.glyph = glyph;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** The vanilla item the mask display shows when no resource-pack model is configured. */
    public Material fallbackItem() {
        return fallbackItem;
    }

    public TextColor colour() {
        return colour;
    }

    /** A one-character stand-in, used by the action bar and the TextDisplay fallback. */
    public String glyph() {
        return glyph;
    }

    /** The next mask in the cycle: Tragedy to Comedy to Silence and round again. */
    public PersonaMask next() {
        return switch (this) {
            case TRAGEDY -> COMEDY;
            case COMEDY -> SILENCE;
            case SILENCE -> TRAGEDY;
        };
    }

    /** The ability bound to this mask's primary input (shift + F). */
    public String primaryAbility() {
        return switch (this) {
            case TRAGEDY -> "lament";
            case COMEDY -> "pratfall";
            case SILENCE -> "hush";
        };
    }

    /** The ability bound to this mask's secondary input (double sneak). */
    public String secondaryAbility() {
        return switch (this) {
            case TRAGEDY -> "final_act";
            case COMEDY -> "punchline";
            case SILENCE -> "stillness";
        };
    }

    public static PersonaMask fromId(String raw) {
        if (raw == null) return null;
        String want = raw.trim().toLowerCase(Locale.ROOT);
        for (PersonaMask mask : values()) {
            if (mask.id.equals(want)) return mask;
        }
        return null;
    }

    // ==============================================================================================
    //  Weapon state
    // ==============================================================================================

    private static final NamespacedKey MASK_KEY = new NamespacedKey("hexed", "persona_mask");
    private static final NamespacedKey SINCE_KEY = new NamespacedKey("hexed", "persona_mask_since");
    private static final NamespacedKey LOCK_KEY = new NamespacedKey("hexed", "persona_mask_lock");

    /** @return the mask the weapon is wearing. Never null: an unset weapon is in Tragedy. */
    public static PersonaMask read(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return TRAGEDY;
        String raw = weapon.getItemMeta().getPersistentDataContainer()
                .get(MASK_KEY, PersistentDataType.STRING);
        PersonaMask mask = fromId(raw);
        return mask == null ? TRAGEDY : mask;
    }

    /**
     * Writes the mask and stamps the moment it went on.
     *
     * <p>Both are written together on purpose. They are two halves of one fact, and a mask whose
     * timestamp belonged to the previous one would make Typecast fire early or never.
     */
    public static void write(ItemStack weapon, PersonaMask mask) {
        if (weapon == null || mask == null) return;
        ItemMeta meta = weapon.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(MASK_KEY, PersistentDataType.STRING, mask.id);
        meta.getPersistentDataContainer().set(SINCE_KEY, PersistentDataType.LONG,
                System.currentTimeMillis());
        weapon.setItemMeta(meta);
    }

    /** @return how long the current mask has been worn, in milliseconds. */
    public static long wornMillis(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return 0L;
        Long since = weapon.getItemMeta().getPersistentDataContainer()
                .get(SINCE_KEY, PersistentDataType.LONG);
        if (since == null) return 0L;
        long worn = System.currentTimeMillis() - since;
        // A clock that moved backwards (system time change, or an item from another machine) would
        // otherwise read as a mask worn for a negative age and never trip the curse.
        return worn < 0 ? 0L : worn;
    }

    /** Locks the weapon out of mask changes until {@code untilMillis} (epoch). */
    public static void lockUntil(ItemStack weapon, long untilMillis) {
        if (weapon == null) return;
        ItemMeta meta = weapon.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(LOCK_KEY, PersistentDataType.LONG, untilMillis);
        weapon.setItemMeta(meta);
    }

    /** @return milliseconds of Typecast lock left, or 0 when the wielder is free to switch. */
    public static long lockRemaining(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return 0L;
        Long until = weapon.getItemMeta().getPersistentDataContainer()
                .get(LOCK_KEY, PersistentDataType.LONG);
        if (until == null) return 0L;
        long left = until - System.currentTimeMillis();
        return left < 0 ? 0L : left;
    }
}
