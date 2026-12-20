package me.Beheld.hexedAlpha.core.lore;

import me.Beheld.hexedAlpha.core.text.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.ArrayList;
import java.util.List;

/**
 * The single code path that formats every hex item and blade tooltip. Item classes and the anvil
 * never assemble lore lists by hand — they describe their content through this builder, which lays
 * it out with the shared template:
 *
 * <pre>
 *   flavor (dark gray italic, the one allowed italic)
 *   [optional note]
 *   &lt;blank&gt;
 *   &lt;Name&gt; ┃ &lt;TRIGGER&gt; ┃ &lt;cooldown&gt;  (the shared Glyphs ability line)
 *   description lines               (gray, with GREEN benefits / RED self-costs)
 *   [charges: N]                    (styled footer, only when the ability has charges)
 *   &lt;blank&gt;  ... one block per ability ...
 *   Passives                        (accent header)
 *   passive lines                   (gray)
 *   Curse                           (red header)
 *   curse lines                     (gray)
 * </pre>
 *
 * The ability header and its cooldown/charges footers are rendered by {@link Glyphs}, the single
 * formatter for every cooldown display in the plugin, so restyling them is a {@code config.yml} edit
 * and a newly added ability inherits the styling automatically. Every line except the flavor is
 * explicitly non-italic (Minecraft italicizes lore by default otherwise).
 */
public final class LoreBuilder {

    private final TextColor accent;
    private final List<Component> lines = new ArrayList<>();

    private LoreBuilder(TextColor accent) {
        this.accent = accent;
    }

    /** Starts a tooltip whose section headers use the given hex accent color. */
    public static LoreBuilder hex(TextColor accent) {
        return new LoreBuilder(accent);
    }

    // --- Line-content helpers (static so content classes can compose colored description lines) ---

    /** Gray body text (the default description color). */
    public static Component gray(String text) {
        return Component.text(text, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false);
    }

    /** A benefit number/stat — damage dealt, range, buff duration. Green. */
    public static Component good(String text) {
        return Component.text(text, NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false);
    }

    /** A self-cost or debuff applied to the wielder. Red. */
    public static Component bad(String text) {
        return Component.text(text, NamedTextColor.RED).decoration(TextDecoration.ITALIC, false);
    }

    /** Joins mixed-color fragments into one non-italic line. */
    public static Component line(Component... parts) {
        Component c = Component.empty().decoration(TextDecoration.ITALIC, false);
        for (Component part : parts) {
            c = c.append(part);
        }
        return c;
    }

    // --- Section builders ---

    /** Flavor line(s): dark gray, italic (the only italic allowed). */
    public LoreBuilder flavor(String... flavorLines) {
        for (String s : flavorLines) {
            lines.add(Component.text(s, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, true));
        }
        return this;
    }

    /** An optional dark-gray note (e.g. crafting guidance), separated by a blank line. */
    public LoreBuilder note(String... noteLines) {
        lines.add(Component.empty());
        for (String s : noteLines) {
            lines.add(Component.text(s, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        }
        return this;
    }

    /** An ability block with no charges. */
    public LoreBuilder ability(String name, Trigger trigger, long cooldownMs, Component... description) {
        return ability(name, trigger, cooldownMs, -1, description);
    }

    /**
     * An ability block: blank line, the shared {@link Glyphs#abilityLine} header (name, trigger and
     * cooldown), gray description lines, then a styled charges footer when {@code charges >= 0}.
     *
     * <p>The header always shows the ability's <b>configured</b> cooldown — item lore documents the
     * ability rather than tracking a live countdown — so {@code isReady} is false.
     */
    public LoreBuilder ability(String name, Trigger trigger, long cooldownMs, int charges, Component... description) {
        lines.add(Component.empty());
        lines.add(Glyphs.abilityLine(name, trigger, (int) (cooldownMs / 1000L), false));
        for (Component d : description) {
            lines.add(d);
        }
        if (charges >= 0) {
            lines.add(Glyphs.charges(charges));
        }
        return this;
    }

    /**
     * An ability block for an ability with <b>no cooldown</b>: the header carries only the name and
     * the trigger. Charges still render when {@code charges >= 0} — an ability can be limited by
     * charges alone, which is exactly why it needs no timer.
     */
    public LoreBuilder abilityNoCooldown(String name, Trigger trigger, int charges, Component... description) {
        lines.add(Component.empty());
        lines.add(Glyphs.abilityLine(name, trigger));
        for (Component d : description) {
            lines.add(d);
        }
        if (charges >= 0) {
            lines.add(Glyphs.charges(charges));
        }
        return this;
    }

    /**
     * A titled block with <b>no</b> trigger and no cooldown footer.
     *
     * <p>For abilities that are not keybound and not timed — Aranea's Grappler fires when an armed
     * arrow lands, which is neither a {@link Trigger} nor a cooldown, so {@code ability(...)} would
     * have to be handed a trigger that lies about how it is used.
     */
    public LoreBuilder section(String title, Component... body) {
        lines.add(Component.empty());
        lines.add(Component.text(title, accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        for (Component b : body) {
            lines.add(b);
        }
        return this;
    }

    /** The Passives section: accent header followed by one gray line per passive. */
    public LoreBuilder passives(Component... passiveLines) {
        lines.add(Component.empty());
        lines.add(Component.text("Passives", accent, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        for (Component p : passiveLines) {
            lines.add(p);
        }
        return this;
    }

    /** The Curse section: red header followed by one gray line per downside. */
    public LoreBuilder curse(Component... curseLines) {
        lines.add(Component.empty());
        lines.add(Component.text("Curse", NamedTextColor.RED, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        for (Component c : curseLines) {
            lines.add(c);
        }
        return this;
    }

    /** @return the assembled lore lines. */
    public List<Component> build() {
        return lines;
    }

    /**
     * Formats a cooldown from its millisecond value: {@code 15s} under a minute, then {@code 1m30s}
     * form above it — {@code 2m} only when the seconds divide out exactly. Integer-truncating to
     * whole minutes silently dropped the remainder, rendering a 90s cooldown as "1m".
     * Generated from the real ability constants so lore can never drift.
     *
     * <p>Lore itself no longer calls this — {@link Glyphs#cooldown(int)} renders the configured
     * template — but it remains the plugin's plain-text duration format for any caller that needs a
     * bare {@code String} rather than a styled {@link Component}.
     */
    public static String formatCooldown(long cooldownMs) {
        long totalSeconds = cooldownMs / 1000L;
        if (totalSeconds < 60) return totalSeconds + "s";
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return seconds == 0 ? minutes + "m" : minutes + "m" + seconds + "s";
    }
}
