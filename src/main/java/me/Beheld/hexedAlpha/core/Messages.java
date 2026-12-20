package me.Beheld.hexedAlpha.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads, caches, and deserializes player-facing strings from {@code config.yml}'s {@code messages.*}
 * block using MiniMessage. Every getter takes the current wording as its default, so a missing key
 * yields identical text to the pre-config plugin. Static (placeholder-free) messages are cached;
 * placeholder messages are resolved fresh each call.
 */
public final class Messages {

    private static Messages instance;

    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Map<String, Component> cache = new HashMap<>();
    private FileConfiguration cfg;

    public Messages(FileConfiguration cfg) {
        this.cfg = cfg;
        instance = this;
    }

    public static Messages get() {
        return instance;
    }

    /** Swaps in a freshly reloaded config and drops the cache. */
    public void reload(FileConfiguration cfg) {
        this.cfg = cfg;
        cache.clear();
    }

    /** A static message (no placeholders), cached after first deserialize. */
    public Component msg(String key, String def) {
        return cache.computeIfAbsent(key, k -> mm.deserialize(raw(k, def)));
    }

    /** A message with {@code {name}} placeholders substituted before deserialize (never cached). */
    public Component msg(String key, String def, Map<String, String> placeholders) {
        String raw = raw(key, def);
        for (Map.Entry<String, String> e : placeholders.entrySet()) {
            raw = raw.replace("{" + e.getKey() + "}", e.getValue());
        }
        return mm.deserialize(raw);
    }

    /** Convenience for a single-placeholder message. */
    public Component msg(String key, String def, String placeholder, String value) {
        return msg(key, def, Map.of(placeholder, value));
    }

    /** The raw (undeserialized) string for a key, or its default. */
    public String raw(String key, String def) {
        return cfg.getString("messages." + key, def);
    }

    /** The configured message prefix as a component (cached). */
    public Component prefix() {
        return msg("prefix", "<gray>[<dark_purple>Hexed</dark_purple>]</gray> ");
    }
}
