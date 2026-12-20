package me.Beheld.hexedAlpha.core.text;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.lore.Trigger;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import java.util.List;

/**
 * The single source of truth for how cooldown state is presented to a player. Every renderer —
 * item lore, the action bar, the deny/ready/disabled feedback — composes its line from the helpers
 * here, so restyling the plugin is a {@code config.yml} edit rather than a code change, and a new
 * ability inherits the styling with no work at all.
 *
 * <h2>Configuration</h2>
 * Values come from the {@code style:} block and are read <b>fresh on every call</b> through
 * {@link HexConfig}, so {@code /hexreload} re-applies them with no cache to invalidate. Every value
 * falls back to the shipped default, so a {@code config.yml} predating this section keeps working.
 *
 * <h2>Small caps and MiniMessage safety</h2>
 * Small caps are applied to <b>code-supplied display text only</b> — ability names, trigger tokens —
 * and that text is inserted through {@link Placeholder#unparsed}, so it is never parsed as markup.
 * A raw MiniMessage template is <b>never</b> converted: doing so would rewrite {@code <red>} into
 * {@code <ʀᴇᴅ>} and {@code {seconds}} into {@code {ꜱᴇᴄᴏɴᴅꜱ}}. The literal words inside a configured
 * template therefore render exactly as the server owner typed them (see {@code config.yml} for how
 * to type the small-cap forms directly).
 *
 * <p>Small-cap characters are display glyphs and must never reach an identifier: cooldown keys,
 * config paths, permission nodes, command arguments and PDC keys all stay plain ASCII. Conversion
 * happens here, at the render boundary, and nowhere else.
 */
public final class Glyphs {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    // --- Shipped defaults (mirrored in config.yml) ---------------------------------------------

    private static final String DEF_FONT = "";

    // --- Inline icons (resource pack v1.8, font hexedalpha:icons) -----------------------------
    //
    // 8px glyphs sitting on the text baseline, one per input. They PREFIX the words rather than
    // replacing them, which is what makes the feature safe to ship ahead of the pack: a player
    // without it sees one box followed by the readable token, not a tooltip made of boxes.
    // style.trigger-icons: false drops them entirely for a server that will never ship the pack.

    private static final Key ICON_FONT = Key.key("hexedalpha", "icons");
    /** The fallback pinned on siblings when no style.font is configured. */
    private static final Key DEFAULT_FONT_KEY = Key.key("minecraft", "default");

    private static final String ICON_LEFT_CLICK = "\ue100";
    private static final String ICON_RIGHT_CLICK = "\ue101";
    private static final String ICON_SWAP_HANDS = "\ue102";
    private static final String ICON_SNEAK = "\ue103";
    private static final String ICON_COOLDOWN = "\ue104";

    private static final boolean DEF_TRIGGER_ICONS = true;
    private static final boolean DEF_SMALL_CAPS = true;
    private static final String DEF_DIVIDER = "<dark_gray>┃</dark_gray>";
    private static final String DEF_READY = "<green>ʀᴇᴀᴅʏ</green>";
    private static final String DEF_COOLDOWN = "<white><b>{duration}</b></white>";
    private static final String DEF_COOLDOWN_LIVE = "<red><b>{timer}</b></red>";
    private static final String DEF_CHARGES = "<dark_gray>Charges: {count}</dark_gray>";

    /** Ability names in a composed line use the lore header's gold. */
    private static final TextColor NAME_COLOR = NamedTextColor.GOLD;
    /** Trigger tokens keep the lore header's bold yellow keybind styling. */
    private static final TextColor TRIGGER_COLOR = NamedTextColor.YELLOW;

    // --- Small-caps table ---------------------------------------------------------------------

    /**
     * ASCII letter -> Unicode small-cap codepoint. {@code q} and {@code x} have no true small-cap
     * form, so they use the conventional substitutes {@code ǫ} (U+01EB) and a plain {@code x}.
     */
    private static final String[] SMALL_CAPS = {
            "ᴀ", "ʙ", "ᴄ", "ᴅ", "ᴇ", "ꜰ", "ɢ", "ʜ", "ɪ",
            "ᴊ", "ᴋ", "ʟ", "ᴍ", "ɴ", "ᴏ", "ᴘ", "ǫ", "ʀ",
            "ꜱ", "ᴛ", "ᴜ", "ᴠ", "ᴡ", "x", "ʏ", "ᴢ"};

    private Glyphs() {
    }

    // --- Small caps ---------------------------------------------------------------------------

    /**
     * Maps the ASCII letters in {@code input} to their small-cap codepoints. Both cases map to the
     * same glyph, since small caps read as uppercase — {@code "Ice Shield"} and {@code "ICE SHIELD"}
     * both become {@code "ɪᴄᴇ ꜱʜɪᴇʟᴅ"}.
     *
     * <p>Digits, spaces, punctuation and any character already outside ASCII pass through untouched,
     * which makes the function <b>idempotent</b>: the small-cap glyphs it emits are themselves
     * outside ASCII, so re-running it on converted text cannot corrupt it.
     *
     * <p>Returns {@code input} unchanged when {@code style.small-caps} is false, or when it is null.
     */
    public static String smallCaps(String input) {
        if (input == null || input.isEmpty() || !smallCapsEnabled()) return input;

        StringBuilder out = new StringBuilder(input.length());
        input.codePoints().forEach(cp -> {
            if (cp >= 'a' && cp <= 'z') {
                out.append(SMALL_CAPS[cp - 'a']);
            } else if (cp >= 'A' && cp <= 'Z') {
                out.append(SMALL_CAPS[cp - 'A']);
            } else {
                out.appendCodePoint(cp);
            }
        });
        return out.toString();
    }

    // --- Individual elements ------------------------------------------------------------------

    /** The configured separator placed between the parts of a composed line. */
    public static Component divider() {
        return render(style("divider", DEF_DIVIDER));
    }

    /** The "ability is available" indicator. */
    public static Component ready() {
        return render(style("ready", DEF_READY));
    }

    /**
     * The <b>documentation</b> cooldown indicator, used by item lore: {@code style.cooldown}, which
     * ships as the compact {@code 15s} / {@code 2m} form.
     */
    public static Component cooldown(int secondsRemaining) {
        Component text = render(fill(style("cooldown", DEF_COOLDOWN), secondsRemaining));
        if (!triggerIconsEnabled()) return text;
        return Component.empty()
                .decoration(TextDecoration.ITALIC, false)
                .append(icon(ICON_COOLDOWN))
                .append(Component.text(" ").font(baseFont()))
                .append(text.font(baseFont()));
    }

    /**
     * The <b>live countdown</b> indicator, used by the action bar's slots: {@code style.cooldown-live},
     * which ships as {@code M:SS} so a long cooldown visibly ticks every second rather than sitting on
     * a compacted "1m" for a full minute.
     */
    public static Component cooldownLive(int secondsRemaining) {
        // NO icon here, and not an oversight. The action-bar slot line is centred by pixel
        // arithmetic in HexCooldownDisplay: width() sums charAdvance() over the line to place the
        // hexedalpha:space shifts either side of it. An 8px glyph from another font has no entry in
        // that table, so it would be mismeasured and drag the whole bar off centre. Icons belong on
        // item lore, which is laid out by the client.
        return render(fill(style("cooldown-live", DEF_COOLDOWN_LIVE), secondsRemaining));
    }

    /** Substitutes every duration placeholder, so either template may use any of the three forms. */
    private static String fill(String template, int secondsRemaining) {
        int seconds = Math.max(0, secondsRemaining);
        return template
                .replace("{seconds}", Integer.toString(seconds))
                .replace("{duration}", duration(seconds))
                .replace("{timer}", timer(seconds));
    }

    /** The remaining-charges indicator, with {@code {count}} filled in. */
    public static Component charges(int count) {
        return render(style("charges", DEF_CHARGES).replace("{count}", Integer.toString(count)));
    }

    /** An ability's display name, small-capped, in the shared header gold. */
    public static Component name(String abilityName) {
        return name(abilityName, NAME_COLOR);
    }

    /** An ability's display name, small-capped, in an explicit colour (e.g. its hex accent). */
    public static Component name(String abilityName, TextColor color) {
        return render("<value>", "value", abilityName).color(color);
    }

    /**
     * A trigger's keybind token, small-capped, in the shared bold yellow, with its input icon.
     *
     * <p><b>The icon is a sibling, never a parent.</b> Font is an inherited style in Adventure, so
     * appending the token to a component carrying {@code hexedalpha:icons} would render the words
     * in the icon font as boxes. The two go side by side under an empty parent, and the token half
     * pins {@code minecraft:default} explicitly rather than trusting what it inherits.
     */
    public static Component trigger(Trigger trigger) {
        if (trigger == null) return Component.empty();
        Component token = render("<value>", "value", trigger.token())
                .color(TRIGGER_COLOR)
                .decorate(TextDecoration.BOLD);

        String icon = iconFor(trigger);
        if (icon == null) return token;
        return Component.empty()
                .decoration(TextDecoration.ITALIC, false)
                .append(icon(icon).color(TRIGGER_COLOR))
                .append(Component.text(" ").font(baseFont()))
                .append(token.font(baseFont()));
    }

    /**
     * @return the icon for this trigger's input, or {@code null} when icons are off or unmapped
     *
     * <p>Mapped by what the player's hand does, not by the enum's name: every shift gesture gets the
     * sneak arrow, both double-click gestures get their mouse button, and a gesture with no obvious
     * single input (repeated crouching) is left as words.
     */
    private static String iconFor(Trigger trigger) {
        if (!triggerIconsEnabled()) return null;
        return switch (trigger) {
            case RIGHT_CLICK, SHIFT_RIGHT_CLICK, SHIFT_DOUBLE_RIGHT_CLICK,
                 DOUBLE_SHIFT_RIGHT_CLICK -> ICON_RIGHT_CLICK;
            case LEFT_CLICK, SHIFT_LEFT_CLICK, DOUBLE_SHIFT_LEFT_CLICK,
                 SHIFT_DOUBLE_LEFT_CLICK -> ICON_LEFT_CLICK;
            case SWAP_HANDS, SHIFT_SWAP_HANDS -> ICON_SWAP_HANDS;
            case DOUBLE_SNEAK, SHIFT_HIT -> ICON_SNEAK;
            // CROUCH REPEATEDLY has no single input to draw, so it stays as words.
            case REPEATED_SNEAK -> null;
        };
    }

    /**
     * @return the font the text beside an icon should carry
     *
     * <p>Pinned explicitly, because font is an INHERITED style in Adventure: text appended beside a
     * component carrying {@code hexedalpha:icons} would render in the icon font as boxes.
     *
     * <p>It pins the <b>configured</b> {@code style.font} when there is one, not a hard
     * {@code minecraft:default}. A server shipping its own lore font sets that font on the whole
     * ability line, and hard-coding the vanilla font here would silently strip it from exactly the
     * two segments this touches while leaving the rest of the line alone.
     */
    private static Key baseFont() {
        String font = style("font", DEF_FONT);
        if (font == null || font.isBlank()) return DEFAULT_FONT_KEY;
        try {
            return Key.key(font);
        } catch (Exception invalidKey) {
            return DEFAULT_FONT_KEY;
        }
    }

    /** One glyph in the icon font, with italics off and nothing appended to it. */
    private static Component icon(String glyph) {
        return Component.text(glyph).font(ICON_FONT).decoration(TextDecoration.ITALIC, false);
    }

    private static boolean triggerIconsEnabled() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? DEF_TRIGGER_ICONS
                : cfg.styleFlag("trigger-icons", DEF_TRIGGER_ICONS);
    }

    // --- Composed lines -----------------------------------------------------------------------

    /**
     * The composed ability line used by item lore:
     * {@code <name> ┃ <trigger> ┃ <ready|cooldown>}. Pass {@code isReady} true to show the ready
     * indicator instead of the cooldown; static item lore passes false, since it documents the
     * ability's configured cooldown rather than a live countdown.
     */
    public static Component abilityLine(String abilityName, Trigger trigger, int cooldownSeconds, boolean isReady) {
        Component line = plain()
                .append(name(abilityName))
                .append(spaced(divider()))
                .append(trigger(trigger))
                .append(spaced(divider()))
                .append(isReady ? ready() : cooldown(cooldownSeconds));
        return applyFont(line);
    }

    /**
     * The ability header for an ability that <b>has</b> no cooldown — {@code <name> ┃ <trigger>},
     * with nothing where the cooldown would sit.
     *
     * <p>Distinct from {@code abilityLine(name, trigger, 0, ...)}: a zero would render as "0s" or
     * "ʀᴇᴀᴅʏ", both of which claim there is a timer. Here the segment is simply absent.
     */
    public static Component abilityLine(String abilityName, Trigger trigger) {
        return applyFont(plain()
                .append(name(abilityName))
                .append(spaced(divider()))
                .append(trigger(trigger)));
    }

    /**
     * Joins {@code parts} with the configured divider, padded with a space either side. The divider
     * only ever appears <b>between</b> parts, so a single part is returned bare and an empty list
     * yields {@link Component#empty()} — no dangling separator at either end.
     */
    public static Component join(List<Component> parts) {
        if (parts == null || parts.isEmpty()) return Component.empty();
        if (parts.size() == 1) return parts.get(0);

        Component out = plain();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) out = out.append(spaced(divider()));
            out = out.append(parts.get(i));
        }
        return out;
    }

    /**
     * A two-part status line — {@code <name> ┃ <status>} — for contexts with no trigger to show:
     * the deny action bar, the ready notification, the disabled alert.
     *
     * @param abilityName the ability's display name (small-capped here; never a cooldown key)
     * @param color       the colour for the name, typically the owning hex's accent
     * @param status      one of {@link #ready()}, {@link #cooldown(int)}, {@link #disabled()}
     */
    public static Component statusLine(String abilityName, TextColor color, Component status) {
        Component line = plain()
                .append(name(abilityName, color))
                .append(spaced(divider()))
                .append(status);
        return applyFont(line);
    }

    // --- Internals ----------------------------------------------------------------------------

    /** A non-italic empty root, so nothing built here inherits Minecraft's default lore italics. */
    private static Component plain() {
        return Component.empty().decoration(TextDecoration.ITALIC, false);
    }

    /** Pads a separator with a space either side. */
    private static Component spaced(Component separator) {
        return plain().append(Component.text(" ")).append(separator).append(Component.text(" "));
    }

    /** Deserializes a template with no placeholders. */
    private static Component render(String template) {
        return applyFont(MM.deserialize(template).decoration(TextDecoration.ITALIC, false));
    }

    /**
     * Deserializes a template, inserting {@code value} small-capped and <b>unparsed</b> — it can
     * never be read as markup, so a display name is safe even if it somehow contained a {@code <}.
     */
    private static Component render(String template, String placeholder, String value) {
        return applyFont(MM
                .deserialize(template, Placeholder.unparsed(placeholder, smallCaps(value)))
                .decoration(TextDecoration.ITALIC, false));
    }

    /** Wraps in the configured font, or returns {@code c} untouched when no font is configured. */
    private static Component applyFont(Component c) {
        String font = style("font", DEF_FONT);
        if (font == null || font.isBlank()) return c;
        try {
            return c.font(Key.key(font));
        } catch (Exception invalidKey) {
            return c; // a malformed font key must never break a tooltip or the action bar
        }
    }

    /**
     * The compact duration form: {@code 45s} under a minute, then {@code 1m30s} above it, with
     * {@code 2m} only when the seconds divide out exactly. Truncating to whole minutes dropped the
     * remainder, so a 90s cooldown read as "1m" in lore and on the bar alike.
     */
    private static String duration(int seconds) {
        if (seconds < 60) return seconds + "s";
        int minutes = seconds / 60;
        int rest = seconds % 60;
        return rest == 0 ? minutes + "m" : minutes + "m" + rest + "s";
    }

    /** The stopwatch form {@code M:SS} — {@code 0:26}, {@code 1:05}, {@code 2:00}. */
    private static String timer(int seconds) {
        return (seconds / 60) + ":" + (seconds % 60 < 10 ? "0" : "") + (seconds % 60);
    }

    /** Reads {@code style.<key>} fresh, so {@code /hexreload} takes effect with no cache to clear. */
    private static String style(String key, String def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.styleString(key, def);
    }

    private static boolean smallCapsEnabled() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? DEF_SMALL_CAPS : cfg.styleFlag("small-caps", DEF_SMALL_CAPS);
    }
}
