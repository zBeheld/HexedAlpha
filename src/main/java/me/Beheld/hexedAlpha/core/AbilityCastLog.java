package me.Beheld.hexedAlpha.core;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Remembers the last ability each player cast, and knows how to cast a few of them on someone's
 * behalf.
 *
 * <p>Built for Speculum's Mimic, which has to answer two questions no other hex asks: what did that
 * player just do, and can I do it too.
 *
 * <p><b>How casts get recorded.</b> Not by a {@code record(...)} call added at every ability's
 * success point. There are around thirty of those spread across thirteen listeners, it is the single
 * largest edit anyone could make to shipped hex code, and a hex added later would silently stop being
 * recorded. Instead {@link CooldownManager#start(Player, String, long)} reports here, because
 * <b>starting a cooldown is what every ability does on success</b> and nothing else does it. One hook,
 * no edits to any hex, and automatic coverage for anything added in future.
 *
 * <p>The tradeoff is explicit: an ability with no cooldown is never recorded. The only ones in the
 * plugin are Aranea's mode cycle and a few utilities, none of which are mimicable anyway.
 *
 * <p><b>Invokers</b> are separate and opt-in. A hex registers one for each ability it is willing to
 * have borrowed; anything without one cannot be mimicked, which is a safer default than reflection
 * into private cast methods.
 */
public final class AbilityCastLog {

    /** One remembered cast. */
    public record Cast(String abilityKey, long atMillis) {
    }

    /**
     * What a hex offers Speculum: cast this for someone else, and say whether it actually fired.
     *
     * <p><b>The return value is the point.</b> Mimic casts immediately now, and an ability with a
     * requirement the borrower does not meet has to be able to say so, so that Mimic can deny
     * without charging its cooldown. A void invoker could only ever report "existed and did not
     * throw", which would make a borrowed Final Act at full health indistinguishable from a
     * successful cast that happened to do nothing.
     */
    @FunctionalInterface
    public interface Invoker {

        /**
         * @param borrower   who is casting it
         * @param powerScale 1.0 for a full-power copy; kept in the signature because
         *                   {@code MimicContext} still scales damage for anything that opts in
         * @return whether the ability actually fired
         */
        boolean cast(Player borrower, double powerScale);
    }

    private static final Map<UUID, Cast> LAST = new HashMap<>();
    private static final Map<String, Invoker> INVOKERS = new HashMap<>();

    private AbilityCastLog() {
    }

    // ==============================================================================================
    //  Recording
    // ==============================================================================================

    /**
     * Notes that {@code player} just cast {@code abilityKey}.
     *
     * <p>Called from {@link CooldownManager}, not from the hexes. See the class note.
     */
    public static void record(Player player, String abilityKey) {
        if (player == null || abilityKey == null || abilityKey.isBlank()) return;
        LAST.put(player.getUniqueId(),
                new Cast(abilityKey.toLowerCase(Locale.ROOT), System.currentTimeMillis()));
    }

    /**
     * @return the player's most recent cast if it happened within {@code withinMillis}, else
     *         {@code null}
     */
    public static Cast lastCast(UUID id, long withinMillis) {
        if (id == null) return null;
        Cast cast = LAST.get(id);
        if (cast == null) return null;
        if (System.currentTimeMillis() - cast.atMillis() > withinMillis) return null;
        return cast;
    }

    // ==============================================================================================
    //  Invokers
    // ==============================================================================================

    /**
     * Registers a way to cast {@code abilityKey} on a player's behalf.
     *
     * <p>The invoker receives the borrower and a power scale, and must perform the cast
     * <b>without</b> starting that ability's own cooldown for them: a borrowed ability is paid for by
     * Mimic's cooldown, not by the original's.
     *
     * <p><b>Return false rather than refusing silently.</b> Two kinds of ability should: one whose
     * requirement the borrower does not meet (airborne, blocking, bonded, below a health threshold),
     * and one that found no target. Returning false is what makes Mimic deny and keep its cooldown.
     *
     * <p><b>A resource cost is not a reason to refuse.</b> An ability that spends its own hex's bank
     * is cast as though the bank were full and must not read or write the borrower's real values:
     * they have no such bank, and charging them one they cannot see is indistinguishable from the
     * ability being broken.
     */
    public static void registerInvoker(String abilityKey, Invoker invoker) {
        if (abilityKey == null || invoker == null) return;
        INVOKERS.put(abilityKey.toLowerCase(Locale.ROOT), invoker);
    }

    public static boolean hasInvoker(String abilityKey) {
        return abilityKey != null && INVOKERS.containsKey(abilityKey.toLowerCase(Locale.ROOT));
    }

    /** @return the ability keys that can currently be borrowed. For {@code /hexdebug}. */
    public static List<String> invokable() {
        return new ArrayList<>(INVOKERS.keySet());
    }

    /**
     * Casts a borrowed ability.
     *
     * @return whether an invoker existed and ran without throwing
     */
    public static boolean invoke(String abilityKey, Player borrower, double powerScale) {
        if (abilityKey == null || borrower == null) return false;
        Invoker invoker = INVOKERS.get(abilityKey.toLowerCase(Locale.ROOT));
        if (invoker == null) return false;
        try {
            return invoker.cast(borrower, powerScale);
        } catch (Exception ignored) {
            // A borrowed cast that throws must not take down the borrowing ability, and must not
            // report success either.
            return false;
        }
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    public static void clear(UUID id) {
        if (id != null) LAST.remove(id);
    }

    /**
     * Clears the cast history. Invokers are kept, because they are registered once at enable by each
     * hex's listener and a reload does not re-register them.
     */
    public static void clearAll() {
        LAST.clear();
    }

    public static int trackedCount() {
        return LAST.size();
    }
}
