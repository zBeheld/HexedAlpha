package me.Beheld.hexedAlpha.AuguriumHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.Locale;

/**
 * The two prophecies, and what each one is waiting for.
 *
 * <p><b>Both are told to their target in plain words, and that is deliberate.</b> Hubris is a
 * conditional: it never fires at all if the marked player simply stops doing the thing they are
 * about to be punished for, so hiding the condition would remove the counterplay rather than add
 * suspense. Doom is not a conditional and cannot be played around at all, which is exactly why its
 * target has to know: the only answer to it is to keep the caster alive, and nobody does that by
 * accident.
 *
 * <p>Flight was removed with the rest of the old kit. Three omens with a shared limit was a hex
 * about managing a hand of marks; two is a hex about picking the right one.
 */
public enum AuguriumOmen {

    /** Punishes using your kit, or eating a god apple. Never fires if they do neither. */
    HUBRIS("hubris", "Hubris", "☿", NamedTextColor.LIGHT_PURPLE,
            "casting an ability, or eating a golden apple"),
    /** Binds their fate to the caster's. Cannot be played around, only outlived. */
    DOOM("doom", "Doom", "☠", NamedTextColor.DARK_RED,
            "the one who marked you dying: you go with them");

    private final String id;
    private final String displayName;
    private final String defaultGlyph;
    private final TextColor colour;
    private final String triggerText;

    AuguriumOmen(String id, String displayName, String defaultGlyph, TextColor colour,
                 String triggerText) {
        this.id = id;
        this.displayName = displayName;
        this.defaultGlyph = defaultGlyph;
        this.colour = colour;
        this.triggerText = triggerText;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public TextColor colour() {
        return colour;
    }

    /** What the target is told to avoid. The omen is useless as counterplay if this is a secret. */
    public String triggerText() {
        return triggerText;
    }

    /**
     * The mark drawn above the target's head.
     *
     * <p>Read from config at call time, because not every font has every symbol and a server with
     * a resource pack may want its own. An empty value falls back to the built-in character rather
     * than drawing nothing: an omen with no visible mark is an omen with no counterplay.
     */
    public String glyph() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return defaultGlyph;
        String raw = cfg.string("augurium", id, "glyph", defaultGlyph);
        return raw == null || raw.isBlank() ? defaultGlyph : raw;
    }

    public static AuguriumOmen fromId(String raw) {
        if (raw == null) return null;
        String want = raw.trim().toLowerCase(Locale.ROOT);
        for (AuguriumOmen omen : values()) {
            if (omen.id.equals(want)) return omen;
        }
        return null;
    }
}
