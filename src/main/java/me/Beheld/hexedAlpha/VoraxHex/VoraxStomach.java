package me.Beheld.hexedAlpha.VoraxHex;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the Maw is currently digesting, stored on the weapon itself.
 *
 * <p><b>On the weapon, not the player.</b> Vorax's whole identity is that your inventory decides your
 * build, so the build has to travel with the axe: hand it to someone else and they inherit what you
 * fed it. Keeping it on the player would make the weapon interchangeable and the mechanic cosmetic.
 *
 * <p>Serialised as one string, {@code MATERIAL:charges} comma-separated, in <b>feed order</b>:
 * oldest first, most recently fed last. That ordering is load-bearing twice over. Feeding a fourth
 * type digests the oldest, which is the head of the list; and Regurgitate fires the most recent,
 * which is the tail.
 *
 * <p>A {@link LinkedHashMap} preserves that order on read. An unknown or malformed entry is dropped
 * rather than failing the whole parse, so a hand-edited or future-version weapon degrades to a
 * smaller stomach instead of an unusable one.
 */
public final class VoraxStomach {

    /** The serialised stomach, on the weapon's PDC. */
    public static final NamespacedKey STOMACH_KEY = new NamespacedKey("hexedalpha", "vorax_stomach");
    /** Leftover compost items that have not yet made a whole bone meal. */
    public static final NamespacedKey COMPOST_KEY = new NamespacedKey("hexedalpha", "vorax_compost");
    /** When the stomach last had something in it, for the starvation curse. */
    public static final NamespacedKey FED_AT_KEY = new NamespacedKey("hexedalpha", "vorax_fed_at");

    private VoraxStomach() {
    }

    // ==============================================================================================
    //  Reading and writing
    // ==============================================================================================

    /** @return the stomach contents in feed order; never {@code null}. */
    public static Map<Material, Integer> read(ItemStack weapon) {
        Map<Material, Integer> out = new LinkedHashMap<>();
        if (weapon == null || !weapon.hasItemMeta()) return out;

        String raw = weapon.getItemMeta().getPersistentDataContainer()
                .get(STOMACH_KEY, PersistentDataType.STRING);
        if (raw == null || raw.isBlank()) return out;

        for (String part : raw.split(",")) {
            if (part.isBlank()) continue;
            int colon = part.lastIndexOf(':');
            if (colon <= 0) continue;
            try {
                Material type = Material.valueOf(part.substring(0, colon).trim());
                int charges = Integer.parseInt(part.substring(colon + 1).trim());
                if (charges > 0) out.put(type, charges);
            } catch (Exception ignored) {
                // A single bad entry is skipped. A future material name or a hand-edited weapon
                // should cost one slot, not the whole stomach.
            }
        }
        return out;
    }

    /** Writes the stomach back, dropping anything at zero charges. */
    public static void write(ItemStack weapon, Map<Material, Integer> stomach) {
        if (weapon == null || !weapon.hasItemMeta()) return;
        ItemMeta meta = weapon.getItemMeta();

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Material, Integer> e : stomach.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getKey().name()).append(':').append(e.getValue());
        }

        if (sb.length() == 0) {
            meta.getPersistentDataContainer().remove(STOMACH_KEY);
        } else {
            meta.getPersistentDataContainer().set(STOMACH_KEY, PersistentDataType.STRING,
                    sb.toString());
        }
        weapon.setItemMeta(meta);
    }

    /** @return the stored types in feed order, oldest first. */
    public static List<Material> types(ItemStack weapon) {
        return new ArrayList<>(read(weapon).keySet());
    }

    /** @return the most recently fed type, or {@code null} if the stomach is empty. */
    public static Material newest(ItemStack weapon) {
        List<Material> types = types(weapon);
        return types.isEmpty() ? null : types.get(types.size() - 1);
    }

    /** @return the oldest type, which is what a fourth feeding digests. */
    public static Material oldest(ItemStack weapon) {
        List<Material> types = types(weapon);
        return types.isEmpty() ? null : types.get(0);
    }

    public static boolean isEmpty(ItemStack weapon) {
        return read(weapon).isEmpty();
    }

    // ==============================================================================================
    //  Mutating
    // ==============================================================================================

    /**
     * Adds charges of one type, evicting the oldest type if a new one would exceed {@code maxTypes}.
     *
     * <p>Re-feeding a type already present <b>keeps its original position</b> rather than promoting
     * it to newest. Otherwise topping up your oldest type would silently change which type
     * Regurgitate fires and which one the next feeding digests, and neither is something the player
     * asked for.
     *
     * @return the type that was digested to make room, or {@code null}
     */
    public static Material feed(ItemStack weapon, Material type, int charges, int maxTypes,
                                int maxCharges) {
        if (weapon == null || type == null || charges <= 0) return null;
        Map<Material, Integer> stomach = read(weapon);
        Material evicted = null;

        if (!stomach.containsKey(type)) {
            while (stomach.size() >= Math.max(1, maxTypes)) {
                Material oldest = stomach.keySet().iterator().next();
                stomach.remove(oldest);
                evicted = oldest;
            }
        }

        int now = stomach.getOrDefault(type, 0);
        stomach.put(type, Math.min(Math.max(1, maxCharges), now + charges));
        write(weapon, stomach);
        touchFed(weapon);
        return evicted;
    }

    /**
     * Spends one charge from <b>every</b> stored type.
     *
     * @return the types that still had a charge to spend, so only those apply their effect
     */
    public static List<Material> spendOneFromEach(ItemStack weapon) {
        Map<Material, Integer> stomach = read(weapon);
        List<Material> spent = new ArrayList<>();
        if (stomach.isEmpty()) return spent;

        Map<Material, Integer> next = new LinkedHashMap<>();
        for (Map.Entry<Material, Integer> e : stomach.entrySet()) {
            int left = e.getValue() - 1;
            if (e.getValue() > 0) spent.add(e.getKey());
            if (left > 0) next.put(e.getKey(), left);
        }
        write(weapon, next);
        return spent;
    }

    /** Spends {@code amount} charges of one type. @return whether there were enough. */
    public static boolean spend(ItemStack weapon, Material type, int amount) {
        Map<Material, Integer> stomach = read(weapon);
        int have = stomach.getOrDefault(type, 0);
        if (have < amount) return false;

        int left = have - amount;
        if (left > 0) {
            stomach.put(type, left);
        } else {
            stomach.remove(type);
        }
        write(weapon, stomach);
        return true;
    }

    /** Adds charges to every stored type, capped. Used by the Scavenger passive. */
    public static void refillAll(ItemStack weapon, int amount, int maxCharges) {
        if (amount <= 0) return;
        Map<Material, Integer> stomach = read(weapon);
        if (stomach.isEmpty()) return;
        stomach.replaceAll((type, charges) ->
                Math.min(Math.max(1, maxCharges), charges + amount));
        write(weapon, stomach);
    }

    /** Empties the stomach. Gorge ends this way. */
    public static void clear(ItemStack weapon) {
        write(weapon, new LinkedHashMap<>());
    }

    // ==============================================================================================
    //  Starvation clock and compost counter
    // ==============================================================================================

    /** Records that the weapon has just been fed, resetting the starvation clock. */
    public static void touchFed(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return;
        ItemMeta meta = weapon.getItemMeta();
        meta.getPersistentDataContainer().set(FED_AT_KEY, PersistentDataType.LONG,
                System.currentTimeMillis());
        weapon.setItemMeta(meta);
    }

    /** @return when the weapon was last fed, or 0 if it never has been. */
    public static long lastFed(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return 0L;
        Long at = weapon.getItemMeta().getPersistentDataContainer()
                .get(FED_AT_KEY, PersistentDataType.LONG);
        return at == null ? 0L : at;
    }

    public static int compost(ItemStack weapon) {
        if (weapon == null || !weapon.hasItemMeta()) return 0;
        Integer count = weapon.getItemMeta().getPersistentDataContainer()
                .get(COMPOST_KEY, PersistentDataType.INTEGER);
        return count == null ? 0 : count;
    }

    public static void setCompost(ItemStack weapon, int count) {
        if (weapon == null || !weapon.hasItemMeta()) return;
        ItemMeta meta = weapon.getItemMeta();
        if (count <= 0) {
            meta.getPersistentDataContainer().remove(COMPOST_KEY);
        } else {
            meta.getPersistentDataContainer().set(COMPOST_KEY, PersistentDataType.INTEGER, count);
        }
        weapon.setItemMeta(meta);
    }

    /**
     * @return the configured ceiling per stored type
     *
     * <p>Here rather than on the listener because the screens and the stomach both need it, and a
     * second copy of the default is a second thing to forget when it changes.
     */
    public static int maxCharges() {
        me.Beheld.hexedAlpha.core.HexConfig cfg = me.Beheld.hexedAlpha.core.HexConfig.get();
        return cfg == null ? 128 : cfg.integer("vorax", "stomach", "max-charges", 128);
    }

    /**
     * @return the item's own name, as the client would print it
     *
     * <p><b>This replaced a last-word-only abbreviation</b>, which turned Fermented Spider Eye into
     * "Eye", Blaze Rod into "Rod" and Pointed Dripstone into "Dripstone". Three of the six things
     * that can now be brought back up were indistinguishable from something else in the table, on an
     * ability whose whole interface is knowing what is in your stomach.
     *
     * <p>Translatable rather than a string built from the enum, so it reads correctly in whatever
     * language the viewer's client is set to, and so it tracks any rename Mojang makes.
     */
    public static net.kyori.adventure.text.Component displayName(Material type) {
        if (type == null) return net.kyori.adventure.text.Component.empty();
        return net.kyori.adventure.text.Component.translatable(type.translationKey());
    }

    /**
     * @return the full name as plain text, title-cased from the enum
     *
     * <p>For the few places that genuinely need a {@link String}: log lines, and the command's
     * sorting. Everything a player reads should use {@link #displayName} instead.
     */
    public static String fullName(Material type) {
        if (type == null) return "";
        StringBuilder out = new StringBuilder();
        for (String word : type.name().toLowerCase(java.util.Locale.ROOT).split("_")) {
            if (word.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }
}
