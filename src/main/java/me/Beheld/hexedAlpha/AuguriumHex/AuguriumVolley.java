package me.Beheld.hexedAlpha.AuguriumHex;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One throw of Shadow Daggers, counted per target.
 *
 * <p><b>The whole point of the ability lives here.</b> A single dagger does nothing but slow and
 * blind; the damage is a payoff for landing <b>every</b> blade of one throw on one target, and this
 * is what knows whether that happened. Shared by every dagger in the throw, so each one reports its
 * hit into the same tally.
 *
 * <p>A count rather than a set, because the question is no longer "has this target been hit" (which
 * used to cap a point-blank fan at one dagger each) but "how many of my blades have reached them".
 *
 * <p><b>The payoff fires once.</b> {@link #isComplete} is true on exactly the hit that brings a
 * target's tally up to the throw's size, and there are only ever that many daggers, so no target can
 * be paid twice and no caster can be paid twice on the same target.
 *
 * <p>Main thread only, like every dagger that writes to it. Two volleys never share an instance, so
 * a caster who throws again before the first lands has two tallies and must complete one of them;
 * that is deliberate, and with a 30 second cooldown it takes two people to arrange.
 */
final class AuguriumVolley {

    /** How many daggers were thrown, which is also how many it takes to pay out. */
    private final int size;
    private final Map<UUID, Integer> hits = new HashMap<>();

    /** Who the first blade to lock on decided this throw is about. */
    private UUID focus;

    AuguriumVolley(int size) {
        this.size = Math.max(1, size);
    }

    int size() {
        return size;
    }

    /**
     * Records one dagger landing on {@code targetId}.
     *
     * @return how many of this volley's daggers have now hit that target
     */
    int record(UUID targetId) {
        if (targetId == null) return 0;
        return hits.merge(targetId, 1, Integer::sum);
    }

    /** @return whether {@code landed} is the hit that completes the volley on one target. */
    boolean isComplete(int landed) {
        return landed >= size;
    }

    /**
     * @return the target this throw has committed to, or {@code null} while none has been picked
     *
     * <p><b>Why a throw commits at all.</b> Letting each blade chase whatever is nearest to itself
     * sounds better than it measures. Simulated against two foes 2 to 14 blocks apart, the blades
     * converged on the aimed one regardless, so independence bought nothing; against two foes
     * standing about a block apart it cost everything, because a side blade took the wrong body and
     * the payoff needs all three in one. A conditional worth nothing at 2 of 3 cannot be left to
     * who happens to walk between you.
     *
     * <p>The caster's aim still picks the target: the focus is whatever the first blade to lock on
     * found, and a blade only honours it while that target is inside its own radius and cone.
     *
     * <p><b>One rough edge, stated rather than hidden.</b> Two foes about a block apart now take a
     * full volley instead of splitting one, but it lands on whichever of them the first blade
     * reached, which need not be the one under the crosshair. Paying the wrong body of two standing
     * on each other is a far smaller loss than paying neither, and at that separation the caster can
     * hardly tell them apart either.
     */
    UUID focus() {
        return focus;
    }

    /** Records the first blade's choice. Later calls are ignored, so the throw cannot drift. */
    void focusOn(UUID targetId) {
        if (focus == null) focus = targetId;
    }
}
