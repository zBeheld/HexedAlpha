package me.Beheld.hexedAlpha.core.lore;

/**
 * The normalized set of input triggers shown on ability headers. Every ability's real gesture maps
 * to exactly one of these tokens; the token text is the only thing that appears in lore, so the
 * wording is consistent across every item (no more "Sneak + Right-click" vs "Swap-hands (F)").
 */
public enum Trigger {
    RIGHT_CLICK("RIGHT CLICK"),
    LEFT_CLICK("LEFT CLICK"),
    SHIFT_RIGHT_CLICK("SHIFT RIGHT CLICK"),
    SHIFT_LEFT_CLICK("SHIFT LEFT CLICK"),
    SHIFT_DOUBLE_RIGHT_CLICK("SHIFT DOUBLE RIGHT CLICK"),
    DOUBLE_SNEAK("DOUBLE SNEAK"),
    DOUBLE_SHIFT_RIGHT_CLICK("DOUBLE SHIFT + RIGHT CLICK"),
    DOUBLE_SHIFT_LEFT_CLICK("DOUBLE SHIFT + LEFT CLICK"),
    /**
     * Sneak held, then two left clicks. <b>Not</b> {@link #DOUBLE_SHIFT_LEFT_CLICK}, which is two
     * crouches followed by one click: the two gestures read almost the same in writing and not at
     * all in the hand, so they get separate tokens.
     */
    SHIFT_DOUBLE_LEFT_CLICK("SHIFT + DOUBLE LEFT CLICK"),
    SWAP_HANDS("SWAP HANDS (F)"),
    SHIFT_SWAP_HANDS("SHIFT + SWAP HANDS (F)"),
    SHIFT_HIT("SHIFT + HIT"),
    REPEATED_SNEAK("CROUCH REPEATEDLY");

    private final String token;

    Trigger(String token) {
        this.token = token;
    }

    /** The exact keybind token text rendered in the ability header. */
    public String token() {
        return token;
    }
}
