package me.Beheld.hexedAlpha.core.text;

import me.Beheld.hexedAlpha.core.HexConfig;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * Builds a resource meter for the action bar, in the same form every other meter in the plugin uses.
 *
 * <p><b>The one shape that matters.</b> Every meter draws a single glyph from a cinder-style font,
 * indexed {@code U+E000 + level} with level running
 * <b>0 to 20</b>, one step per 5%, optionally tinted. That is the system, and
 * {@code HexCooldownDisplay} is built around it: it lays out a fixed 182px line and cancels the
 * glyph's single-pixel advance by hand, which only works for a bar that is exactly one character
 * wide. Lux's Radiance and Gravitas's Mass must look and measure identically, so this class produces
 * that same component.
 *
 * <p>Two bugs this consolidates away:
 * <ul>
 *   <li>Gravitas's Mass indexed {@code 0..182}. 182 is the bar texture's <i>pixel width</i>, not a
 *       glyph index, so it asked for codepoints up to {@code U+E0B6} that the font does not define.
 *       The index is clamped to {@link #GLYPH_STEPS} here, in one place, for every meter.</li>
 *   <li>Both bars hard-coded their colour. It is now read from config, so a server owner can retune
 *       a meter's tint with {@code /hexreload} instead of a rebuild.</li>
 * </ul>
 *
 * <p><b>On colour.</b> A text colour <i>multiplies</i> over the glyph texture, so a tint shifts what
 * the texture already is rather than replacing it. Sanguis tints the shared glyph red and reads
 * clearly, so a warm yellow for Radiance sits well within what the texture supports; a neutral grey
 * for Mass is the one that depends most on how light the underlying texture is. If Mass reads too
 * warm in game, that is a texture limit, not a code one: supply a white meter glyph in the pack and
 * point {@code mass.bar-font} at it.
 *
 * <p>Setting {@code bar-font} to an empty string is an explicit escape hatch that draws a pack-free
 * {@code U+25AE}/{@code U+25AF} bar instead. It is <b>not</b> the default, because it is a different
 * width and so rides the slot line rather than the fixed meter line, which is exactly the
 * inconsistency this class exists to avoid. Incendium and Sanguis keep their own inlined builders.
 */
public final class MeterBar {

    /** Glyph steps in the cinder-style fonts: {@code U+E000 + level}, level 0..20. */
    public static final int GLYPH_STEPS = 20;
    /**
     * The font the tintable meters use.
     *
     * <p><b>Not</b> {@code hexedalpha:cinder}. That glyph is Incendium's: its fill is orange, and a
     * text colour <i>multiplies</i> over a glyph texture, so tinting it grey or yellow lands
     * somewhere between the two rather than on the requested colour. Pack v1.7 adds
     * {@code hexedalpha:meter}, a white copy over the same codepoints with the same height and
     * ascent, whose fill tints cleanly to any colour while the empty part stays black.
     *
     * <p>Incendium and Sanguis keep {@code cinder} deliberately: Incendium's bar is meant to be
     * orange, and Sanguis's red tint over orange already reads correctly.
     */
    public static final String DEFAULT_FONT = "hexedalpha:meter";
    /** Cells drawn in text mode. Ten is readable without crowding the slot line. */
    private static final int TEXT_CELLS = 10;

    private static final char FILLED = '▮';
    private static final char EMPTY = '▯';

    private MeterBar() {
    }

    /**
     * Builds a meter.
     *
     * @param hexId   the owning hex, for config lookups
     * @param ability the config block holding {@code bar-color} and {@code bar-font}
     * @param value   current amount
     * @param max     maximum amount; {@code <= 0} renders an empty meter
     * @param defColor fallback colour when config is absent or unparseable
     * @param defFont  fallback font key, or {@code null}/empty for text mode
     */
    public static Component build(String hexId, String ability, double value, double max,
                                  TextColor defColor, String defFont) {
        double fraction = max <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, value / max));
        TextColor colour = colour(hexId, ability, defColor);
        String font = font(hexId, ability, defFont);

        if (font == null || font.isBlank()) {
            return text(fraction, colour);
        }
        // An unparseable font key falls back to TEXT mode rather than to an untinted glyph. Emitting
        // the glyph character without its font would render one undisplayable box, which looks
        // exactly like the bug this class was written to fix.
        Key key = parseKey(font);
        if (key == null) {
            return text(fraction, colour);
        }
        return glyph(fraction, colour, key);
    }

    /**
     * One font glyph, tinted.
     *
     * <p>Exactly one character wide and carrying a font, so <b>nothing may be appended to it</b>:
     * font is an inherited style in Adventure, and the layout code cancels this glyph's single-pixel
     * advance by hand.
     */
    private static Component glyph(double fraction, TextColor colour, Key font) {
        int level = (int) Math.round(fraction * GLYPH_STEPS);
        level = Math.max(0, Math.min(GLYPH_STEPS, level));
        char ch = (char) (0xE000 + level);
        return Component.text(String.valueOf(ch)).font(font).color(colour);
    }

    /** A pack-free bar of filled and empty cells, in the requested colour. */
    private static Component text(double fraction, TextColor colour) {
        int filled = (int) Math.round(fraction * TEXT_CELLS);
        filled = Math.max(0, Math.min(TEXT_CELLS, filled));

        StringBuilder sb = new StringBuilder(TEXT_CELLS);
        sb.append(String.valueOf(FILLED).repeat(filled));
        sb.append(String.valueOf(EMPTY).repeat(TEXT_CELLS - filled));
        // No font set, so this is safe to append to and safe to measure.
        return Component.text(sb.toString(), colour);
    }

    /** @return {@code <hexId>.<ability>.bar-color}, or {@code def} if unset or unparseable. */
    public static TextColor colour(String hexId, String ability, TextColor def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def == null ? NamedTextColor.WHITE : def;
        String raw = cfg.string(hexId, ability, "bar-color", null);
        if (raw == null || raw.isBlank()) return def == null ? NamedTextColor.WHITE : def;

        TextColor parsed = TextColor.fromHexString(raw.startsWith("#") ? raw : "#" + raw);
        // A typo in a colour must not blank the meter, so a bad value falls back rather than throwing.
        return parsed != null ? parsed : (def == null ? NamedTextColor.WHITE : def);
    }

    /** @return {@code <hexId>.<ability>.bar-font}, or {@code def}. Empty string means text mode. */
    private static String font(String hexId, String ability, String def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        return cfg.string(hexId, ability, "bar-font", def);
    }

    /** @return the parsed font key, or {@code null} if it is not a valid {@code namespace:path}. */
    private static Key parseKey(String raw) {
        try {
            int colon = raw.indexOf(':');
            if (colon <= 0 || colon == raw.length() - 1) return null;
            return Key.key(raw.substring(0, colon), raw.substring(colon + 1));
        } catch (Exception ignored) {
            return null;   // an unparseable key renders unstyled rather than breaking the bar
        }
    }
}
