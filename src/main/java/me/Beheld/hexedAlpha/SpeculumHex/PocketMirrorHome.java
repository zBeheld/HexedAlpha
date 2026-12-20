package me.Beheld.hexedAlpha.SpeculumHex;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/**
 * Where a player's mirror leads: one home, stored on the player.
 *
 * <p><b>In the player's own PDC, as one string.</b> Six separate keys would be six chances to read a
 * half-written home after a crash between writes; one string is written and read atomically, and a
 * malformed one is treated as no home at all.
 *
 * <p><b>The world is stored by name, not by UUID.</b> A name survives the world being reloaded and is
 * readable by an admin looking at player data, and the failure mode is the honest one: a world that
 * has been deleted or renamed reads as "no home" rather than as a location in the wrong place.
 */
final class PocketMirrorHome {

    private static final NamespacedKey HOME_KEY = new NamespacedKey("hexedalpha", "pocket_home");

    private PocketMirrorHome() {
    }

    /** @return the stored home, or {@code null} if there is none or it cannot be resolved. */
    static Location of(Player player) {
        try {
            String raw = player.getPersistentDataContainer()
                    .get(HOME_KEY, PersistentDataType.STRING);
            if (raw == null || raw.isBlank()) return null;

            String[] parts = raw.split(";");
            if (parts.length < 4) return null;
            World world = Bukkit.getWorld(parts[0]);
            if (world == null) return null;   // deleted or renamed: no home, rather than a guess

            double x = Double.parseDouble(parts[1]);
            double y = Double.parseDouble(parts[2]);
            double z = Double.parseDouble(parts[3]);
            float yaw = parts.length > 4 ? Float.parseFloat(parts[4]) : 0f;
            float pitch = parts.length > 5 ? Float.parseFloat(parts[5]) : 0f;
            return new Location(world, x, y, z, yaw, pitch);
        } catch (Exception ignored) {
            return null;
        }
    }

    static void set(Player player, Location where) {
        if (where == null || where.getWorld() == null) return;
        String raw = where.getWorld().getName() + ";" + where.getX() + ";" + where.getY() + ";"
                + where.getZ() + ";" + where.getYaw() + ";" + where.getPitch();
        player.getPersistentDataContainer().set(HOME_KEY, PersistentDataType.STRING, raw);
    }

    static void clear(Player player) {
        player.getPersistentDataContainer().remove(HOME_KEY);
    }

    static boolean has(Player player) {
        return of(player) != null;
    }
}
