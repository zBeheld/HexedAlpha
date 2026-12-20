package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Modifiers;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Severed: the curse that outlives the session it was earned in.
 *
 * <p>When a bonded partner dies the survivor loses a heart of maximum health for half an hour. Each
 * death adds its own stack with its own timer, and the whole thing has to survive a logout, a
 * restart and a {@code /hexreload}.
 *
 * <p><b>Stored as remaining time plus the moment it was written, not as an expiry timestamp.</b>
 * That one representation serves both modes of {@code count-offline}, which is the reason for it:
 *
 * <ul>
 *   <li>{@code count-offline: false} (the default) ignores the saved moment entirely, so the clock
 *       simply stops while the player is away and logging out cannot wait the curse out.
 *   <li>{@code count-offline: true} subtracts the time since it was written, so the clock runs
 *       whether or not anyone is watching.
 * </ul>
 *
 * <p>Storing an expiry timestamp instead would make the second mode trivial and the first
 * impossible, and a server owner who flips the flag would be reinterpreting numbers that no longer
 * mean what they did. Remaining-plus-written reads correctly under either setting, and a flip costs
 * at most the time since the last save.
 *
 * <p><b>It never deals damage.</b> Maximum health is reduced through one namespaced
 * {@code MAX_HEALTH} modifier and current health is clamped down to fit. Being killed outright by a
 * partner's death somewhere else in the world is not something the survivor could have played
 * around, and {@code docs/DESIGN_RULES.md} puts curses as situational costs rather than kills.
 */
final class VinculumSevered {

    /** The single modifier carrying every stack, so there is only ever one thing to leak. */
    private static final NamespacedKey SEVERED_KEY =
            new NamespacedKey("hexedalpha", "vinculum_severed");

    /** Remaining milliseconds per stack, comma separated. */
    private static final NamespacedKey STACKS_KEY =
            new NamespacedKey("hexedalpha", "vinculum_severed_stacks");
    /** When those remainders were last written, as epoch millis. */
    private static final NamespacedKey SAVED_KEY =
            new NamespacedKey("hexedalpha", "vinculum_severed_saved");

    private static final double HEARTS_PER_STACK = 1.0;
    private static final int DURATION_MINUTES = 30;
    private static final int MAX_STACKS = 5;

    private VinculumSevered() {
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private static boolean enabled() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.flag("vinculum", "severed", "enabled", true);
    }

    private static double heartsPerStack() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? HEARTS_PER_STACK
                : cfg.number("vinculum", "severed", "hearts-per-stack", HEARTS_PER_STACK);
    }

    private static long durationMs() {
        HexConfig cfg = HexConfig.get();
        int minutes = cfg == null ? DURATION_MINUTES
                : cfg.integer("vinculum", "severed", "duration-minutes", DURATION_MINUTES);
        return Math.max(1L, minutes) * 60_000L;
    }

    private static int maxStacks() {
        HexConfig cfg = HexConfig.get();
        int max = cfg == null ? MAX_STACKS
                : cfg.integer("vinculum", "severed", "max-stacks", MAX_STACKS);
        return Math.max(1, max);
    }

    private static boolean countOffline() {
        HexConfig cfg = HexConfig.get();
        return cfg != null && cfg.flag("vinculum", "severed", "count-offline", false);
    }

    // ==============================================================================================
    //  Reading and writing the stacks
    // ==============================================================================================

    /**
     * @return each stack's remaining milliseconds, soonest first, already aged and pruned
     *
     * <p>Ageing happens here rather than on a timer so that every reader sees the same answer, and
     * so a player whose stacks expired while they were offline is correct on the first read after
     * they join rather than on the first sweep after that.
     */
    static List<Long> remaining(Player player) {
        if (player == null) return List.of();
        try {
            PersistentDataContainer pdc = player.getPersistentDataContainer();
            String raw = pdc.get(STACKS_KEY, PersistentDataType.STRING);
            if (raw == null || raw.isBlank()) return List.of();

            long elapsed = 0L;
            if (countOffline()) {
                Long saved = pdc.get(SAVED_KEY, PersistentDataType.LONG);
                if (saved != null) elapsed = Math.max(0L, System.currentTimeMillis() - saved);
            }

            List<Long> out = new ArrayList<>();
            for (String part : raw.split(",")) {
                if (part.isBlank()) continue;
                try {
                    long left = Long.parseLong(part.trim()) - elapsed;
                    if (left > 0) out.add(left);
                } catch (NumberFormatException ignored) {
                    // One unreadable stack is dropped; the rest of the curse still stands.
                }
            }
            Collections.sort(out);
            return out;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /** Writes the stacks back, stamping the moment so {@code count-offline} can age them. */
    private static void write(Player player, List<Long> stacks) {
        try {
            PersistentDataContainer pdc = player.getPersistentDataContainer();
            if (stacks == null || stacks.isEmpty()) {
                pdc.remove(STACKS_KEY);
                pdc.remove(SAVED_KEY);
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (long left : stacks) {
                if (sb.length() > 0) sb.append(',');
                sb.append(Math.max(1L, left));
            }
            pdc.set(STACKS_KEY, PersistentDataType.STRING, sb.toString());
            pdc.set(SAVED_KEY, PersistentDataType.LONG, System.currentTimeMillis());
        } catch (Exception ignored) {
            // The modifier for this session is still correct; only persistence is lost.
        }
    }

    // ==============================================================================================
    //  The curse
    // ==============================================================================================

    /**
     * Adds a stack for a partner's death.
     *
     * <p>At the cap the <b>oldest</b> stack is refreshed instead of a sixth being added, which is
     * the stack with the least time left: a pair who keep dying stay at the cap rather than banking
     * an ever longer tail.
     *
     * @return the stack count after the death, or 0 when the curse is switched off
     */
    static int addStack(Player survivor) {
        if (survivor == null || !enabled()) return 0;

        List<Long> stacks = new ArrayList<>(remaining(survivor));
        long full = durationMs();
        int max = maxStacks();

        if (stacks.size() >= max) {
            // remaining() sorted them soonest-first, so index 0 is the oldest.
            stacks.set(0, full);
        } else {
            stacks.add(full);
        }
        Collections.sort(stacks);
        write(survivor, stacks);
        apply(survivor, stacks.size());
        return stacks.size();
    }

    /**
     * Re-applies the curse on join, and discards the time spent offline.
     *
     * <p><b>This has to run before the first sweep, and that is the whole reason it exists.</b> The
     * sweep advances the clock by the time since the last write, which after a login includes the
     * entire logout. Re-stamping here throws that gap away, so {@code count-offline: false} means
     * what it says and a player cannot wait the curse out by leaving. Under
     * {@code count-offline: true} the read has already aged the stacks, so the gap is kept.
     */
    static void onJoin(Player player) {
        if (player == null) return;
        if (!enabled()) {
            clear(player);
            return;
        }
        List<Long> stacks = new ArrayList<>(remaining(player));
        write(player, stacks);
        apply(player, stacks.size());
    }

    /**
     * Brings the modifier in line with the stored stacks, pruning any that have expired.
     *
     * <p>Called from Vinculum's sweep. Decrementing happens by writing the aged values back, so the
     * sweep interval never needs to match the stack timer. Requires {@link #onJoin} to have run
     * first, or the first pass would charge the player for being offline.
     */
    static void refresh(Player player) {
        if (player == null) return;
        if (!enabled()) {
            // Switched off mid-session: give the health back rather than stranding it.
            clear(player);
            return;
        }
        List<Long> stacks = new ArrayList<>(remaining(player));
        if (!countOffline()) {
            // The clock only runs while they are here, so the sweep is what advances it.
            long since = sinceLastSave(player);
            if (since > 0) {
                List<Long> aged = new ArrayList<>();
                for (long left : stacks) {
                    long next = left - since;
                    if (next > 0) aged.add(next);
                }
                stacks = aged;
            }
        }
        write(player, stacks);
        apply(player, stacks.size());
    }

    /** @return milliseconds since the stacks were last written, or 0 when there is no stamp. */
    private static long sinceLastSave(Player player) {
        try {
            Long saved = player.getPersistentDataContainer().get(SAVED_KEY, PersistentDataType.LONG);
            if (saved == null) return 0L;
            return Math.max(0L, System.currentTimeMillis() - saved);
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /**
     * Sizes the one modifier to the stack count and clamps health to fit.
     *
     * <p>Clamping is necessary rather than cosmetic: lowering maximum health below current health
     * leaves a player displaying more hearts than they have, and the first tick of regeneration
     * reads as a loss.
     */
    private static void apply(Player player, int stacks) {
        try {
            if (stacks <= 0) {
                clear(player);
                return;
            }
            double penalty = -Math.abs(heartsPerStack()) * 2.0 * stacks;
            Modifiers.add(player, Attribute.MAX_HEALTH, SEVERED_KEY, penalty);

            var instance = player.getAttribute(Attribute.MAX_HEALTH);
            if (instance != null) {
                double max = instance.getValue();
                // Never to zero: the curse is a cost, not a second death.
                if (max < 1.0) max = 1.0;
                if (player.getHealth() > max) player.setHealth(max);
            }
        } catch (Exception ignored) {
            // A dead or removed player; the sweep will try again.
        }
    }

    /** Removes the modifier. Safe for a player who never had one. */
    static void clear(Player player) {
        Modifiers.clear(player, Attribute.MAX_HEALTH, SEVERED_KEY);
    }

    /**
     * Wipes the curse entirely, stacks and modifier both.
     *
     * <p>Not called by the curse itself. It exists for an operator unwinding a mistake, and so that
     * disabling the hex does not leave a permanent debuff on a player with no way to read it.
     */
    static void wipe(Player player) {
        if (player == null) return;
        write(player, List.of());
        clear(player);
    }

    // ==============================================================================================
    //  Display
    // ==============================================================================================

    static int stackCount(Player player) {
        return remaining(player).size();
    }

    /** @return seconds left on the soonest-expiring stack, or 0 when there are none. */
    static long soonestSeconds(Player player) {
        List<Long> stacks = remaining(player);
        if (stacks.isEmpty()) return 0L;
        return (stacks.get(0) + 999L) / 1000L;
    }

    /** @return a compact "4m" or "28m" for the action bar. Minutes, because the curse is in them. */
    static String soonestLabel(Player player) {
        long seconds = soonestSeconds(player);
        if (seconds <= 0) return "";
        if (seconds < 60) return seconds + "s";
        return (seconds / 60) + "m";
    }
}
