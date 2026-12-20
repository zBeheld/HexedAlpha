package me.Beheld.hexedAlpha.SpeculumHex;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The register of live mirror-clones, and the one place anything asks "is that a real player".
 *
 * <p><b>This exists because a VexBot clone IS a player.</b> It joins, it appears in the player list,
 * it can be targeted, and every "for each online player" loop in the plugin would otherwise treat it
 * as a hex user: it would be offered passives, counted as a bond partner, swept by Pallor's watch
 * pass and handed an action bar. {@link #isClone(Entity)} is the gate those loops need, and it is
 * static and cheap because it is called from inside them.
 *
 * <p><b>Gear copies are tagged and stripped.</b> A copy of a hex weapon with its PDC intact would
 * make the clone a hex holder, which is both absurd and a route to a clone casting abilities. Copies
 * carry {@link #MIRROR_COPY} instead, so they are recognisable if one ever escapes into the world.
 */
public final class MirrorClones {

    /** Marks an item that is a clone's copy of something, never the original. */
    public static final NamespacedKey MIRROR_COPY =
            new NamespacedKey("hexedalpha", "mirror_copy");

    /** Clone id -> the holder it belongs to. */
    private static final Map<UUID, UUID> OWNERS = new HashMap<>();
    /** Clone name -> its id, because VexBot's API speaks in names. */
    private static final Map<String, UUID> BY_NAME = new HashMap<>();

    private MirrorClones() {
    }

    // ==============================================================================================
    //  The register
    // ==============================================================================================

    static void register(UUID cloneId, String cloneName, UUID ownerId) {
        if (cloneId == null || ownerId == null) return;
        OWNERS.put(cloneId, ownerId);
        if (cloneName != null) BY_NAME.put(cloneName, cloneId);
    }

    static void forget(UUID cloneId, String cloneName) {
        if (cloneId != null) OWNERS.remove(cloneId);
        if (cloneName != null) BY_NAME.remove(cloneName);
    }

    static void forgetAll() {
        OWNERS.clear();
        BY_NAME.clear();
    }

    /** @return whether this entity is one of the plugin's mirror-clones. */
    public static boolean isClone(Entity entity) {
        return entity != null && OWNERS.containsKey(entity.getUniqueId());
    }

    /** @return the holder a clone belongs to, or {@code null} if it is not a clone. */
    public static UUID ownerOf(Entity entity) {
        return entity == null ? null : OWNERS.get(entity.getUniqueId());
    }

    /** @return whether these two are clones of the same holder, or a holder and their own clone. */
    public static boolean related(Entity a, Entity b) {
        if (a == null || b == null) return false;
        UUID ownerA = OWNERS.get(a.getUniqueId());
        UUID ownerB = OWNERS.get(b.getUniqueId());
        if (ownerA != null && ownerA.equals(b.getUniqueId())) return true;
        if (ownerB != null && ownerB.equals(a.getUniqueId())) return true;
        return ownerA != null && ownerA.equals(ownerB);
    }

    /** @return every live clone's id. */
    public static Set<UUID> all() {
        return Collections.unmodifiableSet(OWNERS.keySet());
    }

    public static int count() {
        return OWNERS.size();
    }

    /** @return how many clones this holder currently has out. */
    static int countFor(UUID ownerId) {
        int count = 0;
        for (UUID owner : OWNERS.values()) {
            if (owner.equals(ownerId)) count++;
        }
        return count;
    }

    // ==============================================================================================
    //  Gear
    // ==============================================================================================

    /**
     * @return a copy of {@code original} fit for a clone to wear, or {@code null} for nothing
     *
     * <p><b>Every HexedAlpha key and all lore are stripped.</b> A copied hex weapon that kept its
     * PDC would make the clone a hex holder; the clone is meant to fight with the <i>shape</i> of
     * your gear, not with your hexes. Enchantments and the item type are kept, because those are
     * what make it fight like you.
     */
    static ItemStack copyForClone(ItemStack original) {
        if (original == null || original.getType().isAir()) return null;
        try {
            ItemStack copy = original.clone();
            copy.setAmount(1);
            ItemMeta meta = copy.getItemMeta();
            if (meta != null) {
                // Wholesale, not key by key: a hex's keys live under several namespaces and a new
                // one added later must not quietly start travelling to clones.
                meta.getPersistentDataContainer().getKeys()
                        .forEach(meta.getPersistentDataContainer()::remove);
                meta.lore(null);
                meta.getPersistentDataContainer()
                        .set(MIRROR_COPY, PersistentDataType.BYTE, (byte) 1);
                copy.setItemMeta(meta);
            }
            return copy;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** @return whether this item is a clone's copy, so it can be recognised and never dropped. */
    public static boolean isCopy(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(MIRROR_COPY, PersistentDataType.BYTE);
    }

    /** @return whether this player should be left out of the plugin's own player loops. */
    public static boolean skip(Player player) {
        return isClone(player);
    }
}
