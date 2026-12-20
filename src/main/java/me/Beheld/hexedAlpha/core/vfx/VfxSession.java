package me.Beheld.hexedAlpha.core.vfx;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tracks every live VFX display entity so it can be reliably cleaned up on owner-quit, plugin
 * disable, or expiry, and so orphans (from a crash) can be swept by {@link VfxCleanup}.
 *
 * <p>Every VFX entity is PDC-tagged {@code hexedalpha:vfx} (+ the owning hex id under
 * {@code hexedalpha:vfx_hex}); {@link VfxCleanup} removes any tagged entity that this registry does
 * not know about, which is exactly the set left behind by an unclean shutdown.
 */
public final class VfxSession {

    /** Marks an entity as a HexedAlpha VFX display (for orphan sweeping). */
    public static final NamespacedKey VFX_TAG = new NamespacedKey("hexedalpha", "vfx");
    /** Stores the owning hex id on a VFX display. */
    public static final NamespacedKey VFX_HEX = new NamespacedKey("hexedalpha", "vfx_hex");

    /** All entities we currently know are ours. */
    private static final Set<UUID> tracked = new HashSet<>();
    /** Owner player UUID -> their live VFX entity UUIDs (for quit cleanup). */
    private static final Map<UUID, Set<UUID>> byOwner = new HashMap<>();

    private VfxSession() {
    }

    /** Tags an entity as VFX for a hex, makes it non-persistent, and registers it for cleanup. */
    public static void register(Entity entity, String hexId, UUID owner) {
        entity.getPersistentDataContainer().set(VFX_TAG, PersistentDataType.BYTE, (byte) 1);
        if (hexId != null) {
            entity.getPersistentDataContainer().set(VFX_HEX, PersistentDataType.STRING, hexId);
        }
        entity.setPersistent(false);
        tracked.add(entity.getUniqueId());
        if (owner != null) {
            byOwner.computeIfAbsent(owner, k -> new HashSet<>()).add(entity.getUniqueId());
        }
    }

    /** @return whether this entity is registered (known live) VFX. */
    public static boolean isTracked(UUID entityId) {
        return tracked.contains(entityId);
    }

    /** @return whether this entity carries the VFX PDC tag. */
    public static boolean isTagged(Entity entity) {
        return entity.getPersistentDataContainer().has(VFX_TAG, PersistentDataType.BYTE);
    }

    /** Stops tracking an entity (call when its own task removes it). */
    public static void unregister(Entity entity) {
        if (entity != null) untrack(entity.getUniqueId());
    }

    /**
     * Stops tracking an entity by its UUID. Use this when a display is removed and only its id is
     * on hand (e.g. after {@code entity.remove()}), or from bookkeeping that stores UUIDs. Safe to
     * call for an id that was never tracked.
     */
    public static void untrack(UUID id) {
        if (id == null) return;
        tracked.remove(id);
        for (Set<UUID> set : byOwner.values()) {
            set.remove(id);
        }
    }

    /** @return the current number of tracked VFX entities (surfaced by {@code /hexvfx budget}). */
    public static int trackedCount() {
        return tracked.size();
    }

    /**
     * @return how many live VFX entities one player owns, for the per-player display cap.
     *
     * <p>The cap matters because display entities are the one VFX resource a single player can
     * exhaust on their own: particles expire by themselves, whereas a display lives until something
     * removes it.
     */
    public static int ownedCount(UUID owner) {
        if (owner == null) return 0;
        Set<UUID> ids = byOwner.get(owner);
        return ids == null ? 0 : ids.size();
    }

    /** Removes all live VFX entities belonging to an owner (call on quit). */
    public static void removeOwned(org.bukkit.Server server, UUID owner) {
        Set<UUID> ids = byOwner.remove(owner);
        if (ids == null) return;
        for (UUID id : ids) {
            Entity e = server.getEntity(id);
            if (e != null && e.isValid()) e.remove();
            tracked.remove(id);
        }
    }

    /** Removes every tracked VFX entity (plugin disable). */
    public static void disableAll(org.bukkit.Server server) {
        for (UUID id : new HashSet<>(tracked)) {
            Entity e = server.getEntity(id);
            if (e != null && e.isValid()) e.remove();
        }
        tracked.clear();
        byOwner.clear();
    }
}
