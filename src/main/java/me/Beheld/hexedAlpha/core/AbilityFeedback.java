package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.core.text.Glyphs;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The single feedback path for ability cooldowns. Every hex routes its "still on cooldown" branch and
 * its "just came off cooldown" transition through here, so the response is identical for every hex.
 * Presentation comes from {@link Glyphs} (styled by {@code config.yml}'s {@code style:} block) and the
 * ability's name/accent from {@link AbilityCatalog}, so a newly added ability needs no work here:
 *
 * <ul>
 *   <li><b>Denial</b> — the styled "<i>Ability</i> ┃ Ns" action bar plus the hex's themed deny sound
 *       (see {@link AbilitySounds}). A per-player, per-ability <b>debounce</b> suppresses repeat
 *       denials fired within {@link #DENY_DEBOUNCE_MS}, so mashing an ability on cooldown does not
 *       spam the chat/audio. This is the ONLY denial debounce in the plugin.</li>
 *   <li><b>Ready</b> — one clean bell ding plus one styled chat line, fired exactly once when the
 *       cooldown ends, and only while the player is online and still carrying the relevant hex
 *       weapon.</li>
 * </ul>
 */
public final class AbilityFeedback {

    /** Repeat denials for the same player+ability inside this window are suppressed. */
    private static final long DENY_DEBOUNCE_MS = 1000L;

    /** Per player -> (ability key -> epoch-millis of the last denial shown). */
    private static final Map<UUID, Map<String, Long>> lastDeny = new HashMap<>();

    private AbilityFeedback() {
    }

    /**
     * Denies an on-cooldown ability: sends the standard red cooldown message and plays the
     * ability's deny cue. Debounced per player+ability so repeated attempts within
     * {@link #DENY_DEBOUNCE_MS} produce no extra message or sound.
     *
     * @param player           the player attempting the ability
     * @param abilityName      the ability's display name (e.g. "Ice Hex", "Sonic boom"); pass
     *                         {@code null} to take the name from {@link AbilityCatalog}
     * @param abilityKey       the ability's cooldown key (e.g. "ice_hex"), used to pick the sound
     * @param remainingSeconds seconds left on the cooldown
     */
    public static void denyCooldown(Player player, String abilityName, String abilityKey, int remainingSeconds) {
        if (isDebounced(player.getUniqueId(), abilityKey)) return;

        // CHAT, not the action bar. HexCooldownDisplay rewrites the action bar every tick for anyone
        // holding a hex weapon, so a refusal posted there was overwritten within a tick or two and the
        // player saw nothing at all. The per-ability debounce below is what keeps chat from flooding.
        player.sendMessage(Glyphs.statusLine(
                displayName(abilityName, abilityKey),
                AbilityCatalog.accent(abilityKey),
                Glyphs.cooldown(remainingSeconds)));
        AbilitySounds.playDeny(player, abilityKey);
    }

    /**
     * As {@link #denyCooldown}, but the refusal goes to <b>chat</b> instead of the action bar.
     *
     * <p>For the handful of features that are invoked by typing a command rather than by a keybind.
     * Two reasons the action bar is wrong for those:
     *
     * <ul>
     *   <li>{@code HexCooldownDisplay} rewrites the action bar every tick for anyone holding a hex
     *       weapon, so an action-bar denial is overwritten within a tick or two and is easy to miss
     *       entirely. A player who typed a command and saw nothing happen will read that as a bug.</li>
     *   <li>The chat-flooding worry that put ability denials on the action bar does not apply: you
     *       cannot mash a typed command the way you can mash a keybind, and the debounce below still
     *       covers the case where someone tries.</li>
     * </ul>
     *
     * <p>Same debounce, same deny cue, same styling as {@link #denyCooldown} — only the channel differs.
     */
    public static void denyCooldownChat(Player player, String abilityName, String abilityKey, int remainingSeconds) {
        // Retained as an alias: every refusal goes to chat now, so this is exactly denyCooldown.
        denyCooldown(player, abilityName, abilityKey, remainingSeconds);
    }

    /**
     * Notifies a player that an ability just came off cooldown: one clean bell ding plus one chat
     * line. Called exactly once per cooldown from the display tick. No-ops if the player is offline
     * or is no longer carrying the relevant hex weapon (so players who dropped the item aren't
     * pinged); {@code hex} may be null, in which case the carry check is skipped.
     */
    public static void notifyReady(Player player, Hex hex, String abilityKey) {
        if (player == null || !player.isOnline()) return;
        if (hex != null && !hex.carries(player)) return;

        AbilitySounds.playReady(player);

        AbilityCatalog.Entry entry = AbilityCatalog.get(abilityKey);
        player.sendMessage(Glyphs.statusLine(entry.displayName(), entry.accent(), Glyphs.ready()));
    }

    /**
     * Resolves the name to display for an ability. A caller-supplied name wins; otherwise the
     * {@link AbilityCatalog} entry (or its humanized fallback) is used. The {@code abilityKey} is an
     * identifier and is never shown to the player.
     */
    private static String displayName(String abilityName, String abilityKey) {
        return abilityName != null && !abilityName.isBlank()
                ? abilityName
                : AbilityCatalog.displayName(abilityKey);
    }

    /** Drops a player's debounce timestamps (call on quit to keep the map from growing unbounded). */
    public static void forget(Player player) {
        lastDeny.remove(player.getUniqueId());
    }

    /** @return true if a denial for this player+ability was already shown within the debounce window. */
    private static boolean isDebounced(UUID playerId, String abilityKey) {
        long now = System.currentTimeMillis();
        Map<String, Long> perAbility = lastDeny.computeIfAbsent(playerId, k -> new HashMap<>());
        Long last = perAbility.get(abilityKey);
        if (last != null && now - last < DENY_DEBOUNCE_MS) {
            return true;
        }
        perAbility.put(abilityKey, now);
        return false;
    }
}
