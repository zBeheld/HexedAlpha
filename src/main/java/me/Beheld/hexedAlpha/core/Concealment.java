package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.port.PacketHider;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The single answer to "is this player currently hidden from other players?", for anything that
 * would otherwise draw VFX on top of them.
 *
 * <p>It exists because concealment has three unrelated mechanisms and a renderer must not have to
 * know which one an ability picked:
 *
 * <ul>
 *   <li><b>Entity hiding</b> — Bukkit {@code hidePlayer}, which removes the player from the viewer
 *       entirely. Ghost Mode uses this. It leaves no server-side flag a renderer can read, which is
 *       exactly why abilities have to {@link #mark} themselves.</li>
 *   <li><b>Packet-level metadata hiding</b> — {@link PacketHider}, used by Sculk.</li>
 *   <li><b>The vanilla Invisibility potion.</b></li>
 * </ul>
 *
 * <p>Getting this wrong is not cosmetic: a rotating identity ring orbiting the feet of an invisible
 * player is a perfect position tracker and quietly defeats whatever concealed them.
 */
public final class Concealment {

    /** Players an ability has explicitly concealed. Concurrent: read from the aura tick. */
    private static final Set<UUID> marked = ConcurrentHashMap.newKeySet();

    private Concealment() {
    }

    /** Declares a player concealed. Pair with {@link #unmark} on every exit path. */
    public static void mark(Player player) {
        if (player != null) marked.add(player.getUniqueId());
    }

    /** Declares a player no longer concealed. Safe for a player who was never marked. */
    public static void unmark(Player player) {
        if (player != null) marked.remove(player.getUniqueId());
    }

    /** As {@link #unmark}, by id, for cleanup paths that only hold a UUID. */
    public static void unmark(UUID playerId) {
        if (playerId != null) marked.remove(playerId);
    }

    /** Drops every mark (plugin disable). */
    public static void clear() {
        marked.clear();
    }

    /**
     * @return whether anything is currently hiding this player — an explicit {@link #mark}, the
     *         packet hider, or a vanilla Invisibility effect
     */
    public static boolean isConcealed(Player player) {
        if (player == null) return false;
        if (marked.contains(player.getUniqueId())) return true;
        if (player.hasPotionEffect(PotionEffectType.INVISIBILITY)) return true;
        HexedAlpha plugin = HexedAlpha.getInstance();
        if (plugin == null) return false;
        PacketHider hider = plugin.getPacketHider();
        return hider != null && hider.isHidden(player);
    }
}
