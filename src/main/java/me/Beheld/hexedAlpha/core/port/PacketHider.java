package me.Beheld.hexedAlpha.core.port;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.wrappers.WrappedDataValue;
import com.comphenix.protocol.wrappers.WrappedDataWatcher;
import com.comphenix.protocol.wrappers.WrappedWatchableObject;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The shared, general packet-based "hide this player from other players" machinery. This is the
 * generalized form of the Sculk Hex's original invisibility manager: any ability can hide a player
 * (they still see themselves) through one instance, so the ProtocolLib packet code lives in exactly
 * one place. {@code SculkInvisibilityManager} routes
 * through the single instance owned by the plugin.
 *
 * <p>It is <b>guarded</b> like {@code RegionGuard}: if ProtocolLib is not installed (or the manager
 * can't link), every method is a safe no-op, so hiding simply doesn't happen and the ability still
 * runs (the vanilla INVISIBILITY potion the caller also applies still hides armor/held items
 * client-side). {@link #hide}/{@link #show} are the whole surface.
 *
 * <p>Because the server re-sends entity metadata constantly (sneak, sprint, item swap, damage) and
 * each packet clears the invisibility flag, a metadata-rewriting listener re-applies bit {@code 0x20}
 * to every outgoing metadata packet for a hidden player, and a spawn listener hides a player who
 * first comes into view — the same fix the Sculk manager carried.
 *
 * <p><b>Scope:</b> this sets the metadata invisibility flag and nothing more — exactly what a vanilla
 * Invisibility potion does, so worn armour, the nametag and the hitbox all remain. That is precisely
 * what Sculk wants: its wielder stays targetable. An ability wanting a <i>total</i> vanish should not
 * try to patch the gaps here; it should remove the entity from the viewer with Bukkit's
 * {@code hidePlayer}, as Ghost Mode does.
 */
public final class PacketHider {

    private final Plugin plugin;
    private final ProtocolManager protocolManager; // null when ProtocolLib is absent
    private final Set<UUID> hidden = new HashSet<>();
    /**
     * Per-viewer glow: target -> the only viewers allowed to see its outline.
     *
     * <p>Entirely separate from {@link #hidden}; the invisibility path below is untouched.
     */
    private final Map<UUID, Set<UUID>> glowAudience = new HashMap<>();
    private PacketAdapter packetListener;

    public PacketHider(Plugin plugin) {
        this.plugin = plugin;
        ProtocolManager pm = null;
        if (Bukkit.getPluginManager().getPlugin("ProtocolLib") != null) {
            try {
                pm = ProtocolLibrary.getProtocolManager();
            } catch (Throwable t) {
                plugin.getLogger().warning("ProtocolLib present but packet hider failed to link: " + t
                        + " (packet-hiding disabled; abilities still run)");
                pm = null;
            }
        }
        this.protocolManager = pm;
        if (protocolManager != null) registerPacketListener();
    }

    /** @return whether packet hiding is actually available (ProtocolLib linked). */
    public boolean isAvailable() {
        return protocolManager != null;
    }

    /** Hides {@code player} from all other players (they still see themselves). No-op without ProtocolLib. */
    public void hide(Player player) {
        if (protocolManager == null || player == null) return;
        UUID id = player.getUniqueId();
        if (hidden.add(id)) {
            for (Player viewer : plugin.getServer().getOnlinePlayers()) {
                if (!viewer.equals(player)) sendInvisibility(viewer, player, true);
            }
        }
    }

    /** Reveals a previously hidden {@code player}. No-op without ProtocolLib or if not hidden. */
    public void show(Player player) {
        if (protocolManager == null || player == null) return;
        UUID id = player.getUniqueId();
        if (hidden.remove(id)) {
            for (Player viewer : plugin.getServer().getOnlinePlayers()) {
                if (!viewer.equals(player)) sendInvisibility(viewer, player, false);
            }
        }
    }

    /**
     * Restricts an entity's glow to {@code viewers}.
     *
     * <p><b>This strips, it does not add.</b> The caller sets {@code setGlowing(true)} on the target
     * as normal, so the server emits correct metadata to everybody; this then removes bit
     * {@code 0x40} from the packets going to anyone outside the audience. Doing it that way round
     * means no packet is ever synthesised from a bare flags byte — which is what makes the
     * alternative (pushing a glow packet ourselves) dangerous, since a bare byte would also wipe the
     * target's real invisibility, sneaking and swimming flags for that viewer.
     *
     * <p>While a target is registered here, this class owns its glow bit for non-audience viewers:
     * a glow applied by anything else is stripped from them too until {@link #releaseGlow} is called.
     *
     * @return whether the restriction is actually enforceable (ProtocolLib linked)
     */
    public boolean restrictGlow(Player target, Set<UUID> viewers) {
        if (target == null) return false;
        if (protocolManager == null) return false;   // caller falls back to a global glow
        glowAudience.put(target.getUniqueId(), Set.copyOf(viewers));
        return true;
    }

    /** Lifts a glow restriction. Safe to call for a target that has none. */
    public void releaseGlow(Player target) {
        if (target != null) glowAudience.remove(target.getUniqueId());
    }

    /** Lifts every glow restriction. */
    public void releaseAllGlow() {
        glowAudience.clear();
    }

    public boolean isHidden(Player player) {
        return player != null && hidden.contains(player.getUniqueId());
    }

    /** Clears state and removes the packet listener (plugin disable). */
    public void cleanup() {
        hidden.clear();
        glowAudience.clear();
        if (packetListener != null && protocolManager != null) {
            protocolManager.removePacketListener(packetListener);
            packetListener = null;
        }
    }

    // --- Internals (verbatim from the Sculk invisibility manager) ------------------------------

    private void sendInvisibility(Player receiver, Player target, boolean invisible) {
        try {
            WrappedDataWatcher watcher = new WrappedDataWatcher();
            WrappedDataWatcher.Serializer serializer = WrappedDataWatcher.Registry.get(Byte.class);
            byte flags = invisible ? (byte) 0x20 : (byte) 0x00; // 0x20 = invisibility flag
            watcher.setObject(0, serializer, flags);

            var packet = protocolManager.createPacket(PacketType.Play.Server.ENTITY_METADATA);
            packet.getIntegers().write(0, target.getEntityId());

            List<WrappedDataValue> values = new ArrayList<>();
            for (WrappedWatchableObject o : watcher.getWatchableObjects()) {
                if (o == null) continue;
                WrappedDataWatcher.WrappedDataWatcherObject meta = o.getWatcherObject();
                values.add(new WrappedDataValue(meta.getIndex(), meta.getSerializer(), o.getRawValue()));
            }
            packet.getDataValueCollectionModifier().write(0, values);
            protocolManager.sendServerPacket(receiver, packet);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to send invisibility packet: " + e.getMessage());
        }
    }

    private void registerPacketListener() {
        if (packetListener != null) return;
        packetListener = new PacketAdapter(plugin, ListenerPriority.NORMAL,
                PacketType.Play.Server.SPAWN_ENTITY,
                PacketType.Play.Server.ENTITY_METADATA) {
            @Override
            public void onPacketSending(PacketEvent event) {
                if (event.getPacketType() == PacketType.Play.Server.SPAWN_ENTITY) {
                    onEntitySpawn(event);
                } else if (event.getPacketType() == PacketType.Play.Server.ENTITY_METADATA) {
                    onEntityMetadata(event);
                }
            }
        };
        protocolManager.addPacketListener(packetListener);
    }

    private void onEntitySpawn(PacketEvent event) {
        int entityId = event.getPacket().getIntegers().read(0);
        Player spawned = playerByEntityId(entityId);
        if (spawned == null || event.getPlayer().equals(spawned)) return;
        if (hidden.contains(spawned.getUniqueId())) {
            sendInvisibility(event.getPlayer(), spawned, true);
        }
    }

    private void onEntityMetadata(PacketEvent event) {
        if (hidden.isEmpty() && glowAudience.isEmpty()) return;
        int entityId = event.getPacket().getIntegers().read(0);
        Player target = playerByEntityId(entityId);
        if (target == null) return;
        if (event.getPlayer().equals(target)) return; // the player still sees themselves

        // Two independent rewrites of the same flags byte. The invisibility half is unchanged from
        // the original; the glow half was added later and must not alter it.
        boolean addInvis = hidden.contains(target.getUniqueId());
        Set<UUID> audience = glowAudience.get(target.getUniqueId());
        boolean stripGlow = audience != null && !audience.contains(event.getPlayer().getUniqueId());
        if (!addInvis && !stripGlow) return;

        try {
            List<WrappedDataValue> values =
                    new ArrayList<>(event.getPacket().getDataValueCollectionModifier().read(0));
            boolean changed = false;
            for (int i = 0; i < values.size(); i++) {
                WrappedDataValue v = values.get(i);
                if (v == null || v.getIndex() != 0) continue; // index 0 = entity-flags byte
                if (v.getValue() instanceof Byte flags) {
                    byte rewritten = flags;
                    if (addInvis) rewritten = (byte) (rewritten | 0x20);   // 0x20 = invisible
                    if (stripGlow) rewritten = (byte) (rewritten & ~0x40); // 0x40 = glowing
                    if (rewritten != flags) {
                        values.set(i, new WrappedDataValue(0, v.getSerializer(), rewritten));
                        changed = true;
                    }
                }
            }
            if (changed) event.getPacket().getDataValueCollectionModifier().write(0, values);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to rewrite entity metadata: " + e.getMessage());
        }
    }

    private Player playerByEntityId(int entityId) {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getEntityId() == entityId) return player;
        }
        return null;
    }
}
