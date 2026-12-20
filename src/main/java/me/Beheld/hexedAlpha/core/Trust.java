package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Per-player trust lists so friendly players can opt out of each other's hex <b>ability</b> effects
 * (AoE damage, freeze, trap, pull, knockback) — normal melee is unaffected. Consulted by every hex
 * ability through {@link #canHarm(Player, Entity)}.
 *
 * <p><b>Semantics are one-way:</b> {@code canHarm(attacker, victim)} returns false only when the
 * <i>attacker</i> trusts the <i>victim</i>. So trusting someone protects them from <i>your</i>
 * abilities; it does not protect you from theirs unless they also trust you (mutual trust). The whole
 * system is gated by {@code general.trust-system} — when off, {@link #canHarm} always returns true.
 *
 * <p>Persisted to {@code trust.yml} in the plugin data folder, loaded on enable, and saved
 * asynchronously with an atomic temp-file-then-move so a crash mid-write can't corrupt it.
 */
public final class Trust {

    private static Trust instance;

    private final JavaPlugin plugin;
    private final File file;
    /** truster UUID -> set of trusted UUIDs. */
    private final Map<UUID, Set<UUID>> trusted = new HashMap<>();

    public Trust(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "trust.yml");
        instance = this;
    }

    public static Trust get() {
        return instance;
    }

    // --- Core check ---------------------------------------------------------------------------

    /**
     * @return whether {@code attacker}'s hex ability may affect {@code victim}. False only when the
     *         trust system is on, the victim is a player, and the attacker trusts that player.
     *         Non-player victims (mobs) are always harmable.
     */
    public boolean canHarm(Player attacker, Entity victim) {
        return canHarm(attacker == null ? null : attacker.getUniqueId(), victim);
    }

    /**
     * UUID-keyed variant for task-driven abilities (Rising Tide, black hole, aftershocks) whose caster
     * may be offline mid-effect — trust is still honoured because it's stored by UUID.
     */
    public boolean canHarm(UUID attackerId, Entity victim) {
        if (attackerId == null || victim == null) return true;
        HexConfig cfg = HexConfig.get();
        if (cfg != null && !cfg.general("trust-system", false)) return true;
        if (!(victim instanceof Player victimPlayer)) return true;
        Set<UUID> set = trusted.get(attackerId);
        return set == null || !set.contains(victimPlayer.getUniqueId());
    }

    /**
     * @return whether {@code truster} has {@code target} on their trust list.
     *
     * <p>Deliberately <b>not</b> gated on the {@code trust-system} general flag, unlike
     * {@link #canHarm}. The two answer different questions: {@code canHarm} asks "is friendly fire
     * disabled?", which a server may well want left on, while this asks "is this person on my list?".
     * Altum's support abilities need the second one — with {@code trust-system: false} the first is
     * hard-wired to "everyone is a valid target", which would mean nobody is ever an ally.
     *
     * <p>One-directional, matching how {@code /hextrust} reads: trusting someone lets you heal them
     * whether or not they trust you back, so a healer picks who they support.
     */
    public boolean trusts(UUID truster, UUID target) {
        if (truster == null || target == null) return false;
        Set<UUID> set = trusted.get(truster);
        return set != null && set.contains(target);
    }

    /** Player-keyed convenience for {@link #trusts(UUID, UUID)}. */
    public boolean trusts(Player truster, Player target) {
        return truster != null && target != null
                && trusts(truster.getUniqueId(), target.getUniqueId());
    }

    // --- Mutation -----------------------------------------------------------------------------

    /** @return true if the trust was newly added (false if already trusted or self). */
    public boolean add(UUID truster, UUID target) {
        if (truster.equals(target)) return false;
        boolean added = trusted.computeIfAbsent(truster, k -> new HashSet<>()).add(target);
        if (added) saveAsync();
        return added;
    }

    /** @return true if the trust existed and was removed. */
    public boolean remove(UUID truster, UUID target) {
        Set<UUID> set = trusted.get(truster);
        boolean removed = set != null && set.remove(target);
        if (removed) saveAsync();
        return removed;
    }

    /** @return an immutable snapshot of who {@code truster} trusts. */
    public Set<UUID> list(UUID truster) {
        Set<UUID> set = trusted.get(truster);
        return set == null ? Set.of() : Set.copyOf(set);
    }

    // --- Persistence --------------------------------------------------------------------------

    public void load() {
        trusted.clear();
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(false)) {
            try {
                UUID truster = UUID.fromString(key);
                Set<UUID> set = new HashSet<>();
                for (String s : yaml.getStringList(key)) {
                    try {
                        set.add(UUID.fromString(s));
                    } catch (IllegalArgumentException ignored) {
                        // skip a malformed entry
                    }
                }
                if (!set.isEmpty()) trusted.put(truster, set);
            } catch (IllegalArgumentException ignored) {
                // skip a malformed truster key
            }
        }
    }

    /** Snapshots the map on the current (main) thread, then writes it off-thread, atomically. */
    public void saveAsync() {
        final String data = snapshotToYaml();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> writeAtomic(data));
    }

    /** Synchronous save (used on disable so it completes before shutdown). */
    public void saveNow() {
        writeAtomic(snapshotToYaml());
    }

    private String snapshotToYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Set<UUID>> e : trusted.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            List<String> ids = e.getValue().stream().map(UUID::toString).toList();
            yaml.set(e.getKey().toString(), ids);
        }
        return yaml.saveToString();
    }

    private synchronized void writeAtomic(String data) {
        try {
            if (!file.getParentFile().exists()) {
                file.getParentFile().mkdirs();
            }
            Path target = file.toPath();
            Path tmp = target.resolveSibling(file.getName() + ".tmp");
            Files.writeString(tmp, data, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicUnsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save trust.yml", e);
        }
    }
}
