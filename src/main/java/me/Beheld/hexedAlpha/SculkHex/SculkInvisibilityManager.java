package me.Beheld.hexedAlpha.SculkHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.port.PacketHider;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Manages packet-based invisibility for Sculk Hex wielders (players appear invisible to others but
 * still see themselves).
 *
 * <p>The ProtocolLib packet machinery it used to own was generalized into the shared
 * {@link PacketHider} (so the Speed Hex's Death Bloom vanish and any future port can reuse it instead
 * of duplicating the packet code). This class is now a thin, behaviour-preserving delegate over the
 * single plugin-owned hider — the Sculk Hex's observable behaviour is unchanged.
 */
public class SculkInvisibilityManager {

    private final PacketHider hider;

    public SculkInvisibilityManager(Plugin plugin) {
        PacketHider shared = HexedAlpha.getInstance() != null ? HexedAlpha.getInstance().getPacketHider() : null;
        // Fall back to a private hider only if the shared one isn't up yet (it always is at listener
        // registration), so Sculk invisibility works regardless of init ordering.
        this.hider = shared != null ? shared : new PacketHider(plugin);
    }

    /** Makes a player invisible to other players while remaining visible to themselves. */
    public void makeInvisible(Player player) {
        hider.hide(player);
    }

    /** Removes invisibility from a player. */
    public void removeInvisibility(Player player) {
        hider.show(player);
    }

    /** Checks if a player is currently invisible. */
    public boolean isInvisible(Player player) {
        return hider.isHidden(player);
    }

    /**
     * Cleanup hook (kept for API compatibility). The shared {@link PacketHider} is owned and torn down
     * by the plugin on disable, so this no longer removes the packet listener itself.
     */
    public void cleanup() {
        // no-op: the shared hider's lifecycle is managed centrally by HexedAlpha.
    }
}
