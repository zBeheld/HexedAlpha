package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Scarcity mode: when {@code general.unique-hexes} is on, each hex may have only ONE forged instance
 * in existence. This tracks {@code hex id -> (owner, timestamp)}, persisted to {@code unique_hexes.yml}
 * with an atomic temp-then-move write. The Mythic Anvil refuses to bind an already-claimed hex;
 * {@code /hexadmin release} frees a claim (for lost items).
 */
public final class UniqueHexRegistry {

    private static UniqueHexRegistry instance;

    /** A single hex's claim: who forged it and when. */
    public record Claim(UUID owner, String ownerName, long timestamp) {
    }

    private final JavaPlugin plugin;
    private final File file;
    private final Map<String, Claim> claims = new HashMap<>();
    /** Cumulative count of weapons forged via ritual per hex (never auto-decremented). */
    private final Map<String, Integer> forgedCounts = new HashMap<>();

    public UniqueHexRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "unique_hexes.yml");
        instance = this;
    }

    public static UniqueHexRegistry get() {
        return instance;
    }

    /** @return whether scarcity mode is enabled in config. */
    public boolean isEnabled() {
        HexConfig cfg = HexConfig.get();
        return cfg != null && cfg.general("unique-hexes", false);
    }

    public boolean isClaimed(String hexId) {
        return hexId != null && claims.containsKey(hexId);
    }

    public Claim claimOf(String hexId) {
        return claims.get(hexId);
    }

    public Map<String, Claim> all() {
        return Map.copyOf(claims);
    }

    /** Records a forged hex's claim (overwrites any prior claim for that hex). */
    public void claim(String hexId, UUID owner, String ownerName) {
        if (hexId == null) return;
        claims.put(hexId, new Claim(owner, ownerName, System.currentTimeMillis()));
        saveAsync();
    }

    /** Frees a claim so the hex can be forged again. @return true if a claim existed. */
    public boolean release(String hexId) {
        boolean removed = claims.remove(hexId) != null;
        if (removed) saveAsync();
        return removed;
    }

    /**
     * Frees every claim at once, so no currently-forged blade reserves its hex's unique slot any more.
     * Existing weapons keep working; they just stop showing as "Claimed by" and stop blocking re-forges.
     *
     * @return how many claims were freed.
     */
    public int releaseAllClaims() {
        int freed = claims.size();
        if (freed > 0) {
            claims.clear();
            saveAsync();
        }
        return freed;
    }

    // --- Forge tally (incremented every time a ritual completes) ------------------------------

    /** Records that a hex weapon was forged via ritual, bumping its persistent count. */
    public void recordForge(String hexId) {
        if (hexId == null) return;
        forgedCounts.merge(hexId, 1, Integer::sum);
        saveAsync();
    }

    /** @return how many of this hex's weapon have been forged via ritual (0 if none). */
    public int forgedCount(String hexId) {
        return forgedCounts.getOrDefault(hexId, 0);
    }

    /** Sets a hex's forge count directly (admin correction / seeding pre-existing weapons). */
    public void setForgedCount(String hexId, int count) {
        if (hexId == null) return;
        if (count <= 0) {
            forgedCounts.remove(hexId);
        } else {
            forgedCounts.put(hexId, count);
        }
        saveAsync();
    }

    /**
     * Resets the forge tally for every hex to zero, so no currently-forged blade counts toward the
     * counter any more. Existing weapons keep working; only the cumulative "forged via ritual" count
     * (shown in the Codex) is cleared.
     *
     * @return how many hexes had a non-zero count before the reset.
     */
    public int resetAllForgeCounts() {
        int cleared = forgedCounts.size();
        if (cleared > 0) {
            forgedCounts.clear();
            saveAsync();
        }
        return cleared;
    }

    /** @return an immutable snapshot of all forge counts. */
    public Map<String, Integer> allCounts() {
        return Map.copyOf(forgedCounts);
    }

    // --- Persistence --------------------------------------------------------------------------

    public void load() {
        claims.clear();
        forgedCounts.clear();
        if (!file.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String hexId : yaml.getKeys(false)) {
            if (hexId.equals("counts")) continue; // reserved section (forge tally), read below
            ConfigurationSection sec = yaml.getConfigurationSection(hexId);
            if (sec == null) continue;
            try {
                UUID owner = UUID.fromString(sec.getString("owner", ""));
                String name = sec.getString("name", "unknown");
                long time = sec.getLong("time");
                claims.put(hexId, new Claim(owner, name, time));
            } catch (IllegalArgumentException ignored) {
                // skip a malformed entry
            }
        }
        ConfigurationSection counts = yaml.getConfigurationSection("counts");
        if (counts != null) {
            for (String hexId : counts.getKeys(false)) {
                int n = counts.getInt(hexId, 0);
                if (n > 0) forgedCounts.put(hexId, n);
            }
        }
    }

    public void saveAsync() {
        final String data = snapshotToYaml();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> writeAtomic(data));
    }

    public void saveNow() {
        writeAtomic(snapshotToYaml());
    }

    private String snapshotToYaml() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Claim> e : claims.entrySet()) {
            Claim c = e.getValue();
            yaml.set(e.getKey() + ".owner", c.owner().toString());
            yaml.set(e.getKey() + ".name", c.ownerName());
            yaml.set(e.getKey() + ".time", c.timestamp());
        }
        for (Map.Entry<String, Integer> e : forgedCounts.entrySet()) {
            yaml.set("counts." + e.getKey(), e.getValue());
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
            plugin.getLogger().log(Level.WARNING, "Failed to save unique_hexes.yml", e);
        }
    }
}
