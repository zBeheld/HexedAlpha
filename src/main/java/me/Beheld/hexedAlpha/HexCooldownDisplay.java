package me.Beheld.hexedAlpha;

import me.Beheld.hexedAlpha.IceHex.IceHexListener;
import me.Beheld.hexedAlpha.AltumHex.AltumHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexListener;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexListener;
import me.Beheld.hexedAlpha.LuxHex.LuxHexListener;
import me.Beheld.hexedAlpha.SculkHex.SculkHexListener;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.Hex;
import me.Beheld.hexedAlpha.core.HexRegistry;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Renders the hex cooldown action bar above the hotbar. This class is a pure renderer:
 * the cooldown data lives in {@link CooldownManager} and the set of abilities per hex comes
 * from {@link HexRegistry}.
 *
 * <p><b>Behaviour: fixed slots.</b> A player holding a hex always sees one slot per ability of that
 * hex — a live {@code M:SS} countdown while on cooldown, the configured {@code ready} indicator
 * otherwise — joined by the configured divider. Slots are never omitted and never reordered, so a
 * given ability keeps the same position on the bar and <b>position alone identifies it</b>; the bar
 * carries no names or symbols. A player holding no hex is sent nothing at all.
 *
 * <p>Slot order is {@link Hex#abilityKeys()}, which each hex returns as an immutable
 * {@code List.of(...)} in declaration order — deterministic across runs, and the same order the
 * ability's lore block uses. No ordering here depends on map iteration.
 *
 * <p>Every piece of styling — the countdown format, the ready text, the divider — comes from
 * {@link Glyphs}, so an ability added later gets its slot with no change to this class.
 */
public class HexCooldownDisplay implements Listener {

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;
    private final HexRegistry registry;
    private BukkitTask displayTask;
    /** Per player, the ability keys that were on cooldown on the previous tick (for ready cues). */
    private final Map<UUID, Set<String>> activePrev = new HashMap<>();

    public HexCooldownDisplay(JavaPlugin plugin, CooldownManager cooldowns, HexRegistry registry) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        this.registry = registry;
        startDisplayTask();
    }

    /**
     * Starts the display task that updates the action bar
     */
    private void startDisplayTask() {
        displayTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                updateDisplay(player);
            }
        }, 0L, 2L); // Update ~10x/second so Heat / cooldowns reflect changes promptly
    }

    /**
     * Forces an immediate action-bar refresh for one player, instead of waiting for the next
     * scheduled tick. Used so a fresh Incendium hit (which raises Heat) shows on the cinder bar
     * the instant it lands. Main thread only; keeps HexCooldownDisplay the sole action-bar writer.
     */
    public void refresh(Player player) {
        updateDisplay(player);
    }

    /**
     * Updates the action bar display for a player
     * @param player The player to update
     */
    private void updateDisplay(Player player) {
        UUID uuid = player.getUniqueId();

        // Record which abilities are on cooldown right now, across EVERY hex — the ready cue below
        // must still fire for a hex the player has stopped holding. Iterating the registry's ability
        // keys (rather than the raw store) keeps internal rate-limits like "thunder_heal" out of it.
        Set<String> nowActive = new HashSet<>();
        for (Hex hex : registry.all()) {
            for (String ability : hex.abilityKeys()) {
                if (cooldowns.isActive(player, ability)) nowActive.add(ability);
            }
        }

        // Ready notification: any ability that was on cooldown last tick but isn't now has just
        // become available — fire the shared ready ding + "… is ready." message once, gated on the
        // player still carrying that hex (handled inside notifyReady).
        Set<String> prevActive = activePrev.get(uuid);
        if (prevActive != null) {
            for (String ability : prevActive) {
                if (!nowActive.contains(ability)) {
                    AbilityFeedback.notifyReady(player, hexForAbility(ability), ability);
                }
            }
        }
        if (nowActive.isEmpty()) {
            activePrev.remove(uuid);
        } else {
            activePrev.put(uuid, nowActive);
        }

        // Augurium's marks are the one thing shown to someone who holds nothing themselves.
        // Being marked is information the TARGET needs, and they may well not be a hex user at all,
        // so this is the single exception to "nothing is sent to a non-holder". It is composed here
        // rather than sent by Augurium because this method is the only action-bar writer in the
        // plugin: a second one would race it and the two lines would flicker against each other.
        Component marks = Component.empty();
        me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener omenMarks =
                me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener.getInstance();
        if (omenMarks != null) marks = omenMarks.buildMarkIndicator(player);

        // Pallor's roots and stares take the same route, and for the same reason: whoever is being
        // held still needs to see how long for, and need not hold a hex themselves. If both a mark
        // and a restraint are live, the restraint is the more urgent of the two and wins the line.
        me.Beheld.hexedAlpha.PallorHex.PallorHexListener pallorHold =
                me.Beheld.hexedAlpha.PallorHex.PallorHexListener.getInstance();
        if (pallorHold != null) {
            Component restraint = pallorHold.buildRestraintIndicator(player);
            if (!restraint.equals(Component.empty())) marks = restraint;
        }

        // Nothing is sent to a player holding no hex — not an empty bar, no packet at all — unless
        // they are marked, in which case the mark is the whole line.
        List<Hex> held = registry.heldAll(player);
        if (held.isEmpty()) {
            if (!marks.equals(Component.empty())) player.sendActionBar(marks);
            return;
        }

        // One slot per ability of every held hex, MAIN HAND FIRST, in abilityKeys() order, always:
        // ready or counting down. Glyphs.join places the divider strictly BETWEEN slots, so neither
        // end dangles and the two hexes' runs of slots read as one continuous line.
        //
        // Since Aegis, a player can hold two hexes at once (a main-hand weapon plus the shield), so
        // this is a list rather than a single hex. Position still identifies an ability, and the
        // order is deterministic: registration order within each hand, main hand before off hand.
        List<Component> slots = new ArrayList<>();
        for (Hex hex : held) {
            for (String ability : hex.abilityKeys()) {
                slots.add(cooldowns.isActive(player, ability)
                        ? Glyphs.cooldownLive(cooldowns.remainingSeconds(player, ability))
                        : Glyphs.ready());
            }
        }
        Component display = Glyphs.join(slots);

        // THE RESOURCE BAR. There is room for exactly ONE on the line, and since Aegis a player
        // genuinely can hold two hexes that each want it (a sword hex in the main hand and the
        // shield in the other). The chain below resolves that by first-come: each branch only runs
        // while the bar is still empty, so the earlier branch wins and the later hex falls back to
        // its numeric readout on the slot line. Aegis is placed LAST on purpose, because the
        // main-hand weapon is the hex a player is actively spending and its meter is the one they
        // are watching.
        //
        // Every bar is the same one-glyph, 182px resource-pack meter differing only in font and
        // tint, so all of them go through the identical fixed-width composition at the bottom of
        // this method rather than being appended to the slot line.
        Component resourceBar = Component.empty();
        IncendiumHexListener incendium = IncendiumHexListener.getInstance();
        if (incendium != null) resourceBar = incendium.buildHeatBar(player);

        if (resourceBar.equals(Component.empty())) {
            SanguisHexListener sanguis = SanguisHexListener.getInstance();
            if (sanguis != null) resourceBar = sanguis.buildBloodBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            // Lux's Radiance. Only one meter can ever want the 182px line, because heldHex() returns
            // a single hex, but each branch checks for itself rather than trusting that to hold.
            LuxHexListener lux = LuxHexListener.getInstance();
            if (lux != null) resourceBar = lux.buildRadianceBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            // Aurum's Coin meter. The numeric balance is a SEPARATE slot-line component below,
            // because this one carries a font and nothing may be appended to it.
            me.Beheld.hexedAlpha.AurumHex.AurumHexListener aurumBar =
                    me.Beheld.hexedAlpha.AurumHex.AurumHexListener.getInstance();
            if (aurumBar != null) resourceBar = aurumBar.buildCoinBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            // Gravitas's Mass. Same single-meter reasoning as the Radiance branch above.
            me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener gravitas =
                    me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener.getInstance();
            if (gravitas != null) resourceBar = gravitas.buildMassBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            // Persona's Applause. Same single-meter reasoning as the Radiance branch above.
            me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener persona =
                    me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener.getInstance();
            if (persona != null) resourceBar = persona.buildApplauseBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            // Aegis's Bulwark, deliberately last: see the note above the chain.
            me.Beheld.hexedAlpha.AegisHex.AegisHexListener aegisBar =
                    me.Beheld.hexedAlpha.AegisHex.AegisHexListener.getInstance();
            if (aegisBar != null) resourceBar = aegisBar.buildBulwarkBar(player);
        }

        if (resourceBar.equals(Component.empty())) {
            IceHexListener ice = IceHexListener.getInstance();
            if (ice != null) {
                Component preserved = ice.buildPreservedIndicator(player);
                if (!preserved.equals(Component.empty())) {
                    display = display.append(Component.text("  ")).append(preserved);
                }
            }
            // Altum's Parched curse, on the same footing as Ice's Preserved. Only one can want the
            // space — heldHex() returns a single hex — but each branch checks for itself rather
            // than trusting that to keep holding.
            AltumHexListener altum = AltumHexListener.getInstance();
            if (altum != null) {
                Component parched = altum.buildParchedIndicator(player);
                if (!parched.equals(Component.empty())) {
                    display = display.append(Component.text("  ")).append(parched);
                }
            }
        }

        // Incendium's Doused indicator rides the SLOT line, not the heat bar. Appending it to the
        // bar would inherit hexedalpha:cinder (font is an inherited style) and render as boxes, and
        // would break the fixed-width arithmetic below, which assumes the bar is exactly one glyph.
        // Appended before the font pin so it is covered by it, and before width() so the centering
        // accounts for it.
        if (incendium != null) {
            Component doused = incendium.buildDousedIndicator(player);
            if (!doused.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(doused);
            }
        }

        // Sculk's Lightbound curse rides the slot line on the same footing as Doused. Sculk has no
        // resource bar of its own, so this sits outside the resourceBar-empty branch above; the
        // builder returns empty for anyone not holding the blade, so no other hex is affected.
        SculkHexListener sculk = SculkHexListener.getInstance();
        if (sculk != null) {
            Component lightbound = sculk.buildLightboundIndicator(player);
            if (!lightbound.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(lightbound);
            }
        }

        // Lux's Sunbound curse, on the same footing as Doused and Lightbound. Lux DOES have a
        // resource bar, but the curse marker rides the slot line rather than the bar for the same
        // reason Doused does: appending it to the bar would inherit the hexedalpha:cinder font (font
        // is an inherited style) and render as boxes, and would break the fixed-width arithmetic
        // below, which assumes the bar is exactly one glyph.
        LuxHexListener luxCurse = LuxHexListener.getInstance();
        if (luxCurse != null) {
            Component sunbound = luxCurse.buildSunboundIndicator(player);
            if (!sunbound.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(sunbound);
            }
        }

        // Vorax's stomach: three independent counts, so a readout rather than a meter.
        me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener vorax =
                me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener.getInstance();
        if (vorax != null) {
            Component maw = vorax.buildStomachIndicator(player);
            if (!maw.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(maw);
            }
        }

        // Persona's mask and Applause count, on the slot line. The bar shows the proportion;
        // the number is what tells a holder whether a face change will buy them a transition.
        me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener personaMask =
                me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener.getInstance();
        if (personaMask != null) {
            Component face = personaMask.buildMaskIndicator(player);
            if (!face.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(face);
            }
        }

        // Vinculum's bearing and distance to its partner, plus what it is borrowing. Server-side
        // information about a player who AGREED to be tracked, which is why it does not fall foul
        // of the rule that nothing may reveal a position: the only person who sees it is the one
        // their partner consented to.
        me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener vinculum =
                me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener.getInstance();
        if (vinculum != null) {
            Component pact = vinculum.buildPactIndicator(player);
            if (!pact.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(pact);
            }
        }

        // Aegis's numeric charge, its wall's remaining strength and the Taunted marker. Release
        // has a minimum cost, so the number is what tells a holder whether they can afford it.
        me.Beheld.hexedAlpha.AegisHex.AegisHexListener aegis =
                me.Beheld.hexedAlpha.AegisHex.AegisHexListener.getInstance();
        if (aegis != null) {
            Component bulwark = aegis.buildBulwarkCount(player);
            if (!bulwark.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(bulwark);
            }
        }

        // Hasta's banked speed and its countdown, plus the Inertia marker. Deliberately NOT a
        // meter: a banked store is one figure with a deadline, not a resource that fills, so a bar
        // would be inventing a scale that does not exist.
        me.Beheld.hexedAlpha.HastaHex.HastaHexListener hasta =
                me.Beheld.hexedAlpha.HastaHex.HastaHexListener.getInstance();
        if (hasta != null) {
            Component bank = hasta.buildBankIndicator(player);
            if (!bank.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(bank);
            }
        }

        // Augurium's live prophecies and swallowed omens. Two independent counts, so a readout
        // rather than a meter, and it rides the slot line.
        me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener augurium =
                me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener.getInstance();
        if (augurium != null) {
            Component prophecies = augurium.buildOmenIndicator(player);
            if (!prophecies.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(prophecies);
            }
        }

        // Speculum's borrowed ability, shown in the ORIGINAL hex's accent so a player can see
        // whose trick they are holding, or the cracked marker when the mirror has broken.
        me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener speculum =
                me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener.getInstance();
        if (speculum != null) {
            Component mirror = speculum.buildMimicIndicator(player);
            if (!mirror.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(mirror);
            }
        }

        // Pallor's watched/unwatched eye. Rides the slot line: it is a state marker, not a meter.
        me.Beheld.hexedAlpha.PallorHex.PallorHexListener pallor =
                me.Beheld.hexedAlpha.PallorHex.PallorHexListener.getInstance();
        if (pallor != null) {
            Component watch = pallor.buildWatchIndicator(player);
            if (!watch.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(watch);
            }
        }

        // Aurum's numeric balance, beside the meter. A bar shows a proportion; "31/100" is what
        // tells a player whether they can afford a 32-coin Jackpot, which a filled bar cannot.
        me.Beheld.hexedAlpha.AurumHex.AurumHexListener aurum =
                me.Beheld.hexedAlpha.AurumHex.AurumHexListener.getInstance();
        if (aurum != null) {
            Component purse = aurum.buildCoinCount(player);
            if (!purse.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(purse);
            }
        }

        // Tempus rides the slot line twice: the debt marker, which shows whether or not the blade
        // is in hand, and the aura mode, which only matters while it is. Neither is a 182px meter,
        // so neither competes for the resource-bar line.
        me.Beheld.hexedAlpha.TempusHex.TempusHexListener tempus =
                me.Beheld.hexedAlpha.TempusHex.TempusHexListener.getInstance();
        if (tempus != null) {
            Component borrowed = tempus.buildBorrowedIndicator(player);
            if (!borrowed.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(borrowed);
            }
            Component auraMode = tempus.buildAuraIndicator(player);
            if (!auraMode.equals(Component.empty())) {
                display = display.append(Component.text("  ")).append(auraMode);
            }
        }

        // Aranea's mode-and-charge readout. It REPLACES the slot line rather than riding beside it:
        // abilityKeys() is empty for this hex, so Glyphs.join returned Component.empty() above and
        // there are no slots to sit next to. Appending the usual two-space separator onto an empty
        // component would push the whole line off-centre by two characters.
        AraneaHexListener aranea = AraneaHexListener.getInstance();
        if (aranea != null) {
            Component araneaMode = aranea.buildModeIndicator(player);
            if (!araneaMode.equals(Component.empty())) {
                display = display.equals(Component.empty())
                        ? araneaMode
                        : display.append(Component.text("  ")).append(araneaMode);
            }
        }

        // Pin the cooldown text to the vanilla default font so its icon/letter glyphs always
        // resolve, no matter what font its eventual parent carries. The Incendium branch below
        // nests this text beneath the cinder-font bar; without this explicit font the fontless
        // icon components would inherit hexedalpha:cinder and render as "tofu". Applied to both
        // paths so the icons carry minecraft:default whether or not the heat bar is shown. The
        // pixel-shift components keep their own hexedalpha:space font (set inside shift()).
        display = display.font(DEFAULT_FONT);

        // Compose the resource bar onto the line for hex holders. Both builders return
        // Component.empty() for non-holders, so hexes without a bar are untouched. This is the
        // single action-bar writer — no listener sends the bar itself.
        //
        // Both the bar and the cooldown text share ONE centered action-bar line, so naively
        // appending them centers their combined width and they drag each other. Instead we build
        // a FIXED 182px-wide line (= the cinder bar texture width) using hexedalpha:space pixel
        // shifts: the bar is drawn from the line's left edge (landing above the hunger bar) and
        // the cooldown text is positioned within that fixed width so it stays screen-centered.
        Component line = display;
        if (!resourceBar.equals(Component.empty())) {
            // Which layout to use is decided by whether the bar carries a FONT, not by which hex
            // produced it. A glyph bar is exactly one character wide with a known 183px advance, so
            // it gets the fixed-width treatment below. A plain-text bar (see
            // {@link me.Beheld.hexedAlpha.core.text.MeterBar}, used where no pack glyph exists) is
            // many characters wide and has no fixed advance, so running it through that arithmetic
            // would drag the cooldown text off centre. It rides the slot line instead, like the
            // curse indicators.
            if (resourceBar.style().font() != null) {
                int wc = width(display); // slot-line width, for centering inside the fixed 182px
                line = resourceBar
                        .append(shift(-1))            // cancel the bar glyph's +1 advance -> 182
                        .append(shift(-91 - wc / 2))  // cursor to text start (screen-centered)
                        .append(display)              // cooldown text, centered on screen
                        .append(shift(91 - wc / 2));  // return so total line width stays 182
            } else {
                line = display.equals(Component.empty())
                        ? resourceBar
                        : display.append(Component.text("  ")).append(resourceBar);
            }
        }

        // Appended, never substituted: a marked player who also holds a hex keeps their own bar
        // and gains the countdown on the end of it.
        if (!marks.equals(Component.empty())) {
            line = line.append(Component.text("  ")).append(marks);
        }

        // The player holds a hex, so the slot line always exists and is always sent.
        player.sendActionBar(line);
    }

    /** Forgets a player's cooldown snapshot on quit so relogging never triggers stale ready cues. */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        activePrev.remove(event.getPlayer().getUniqueId());
        AbilityFeedback.forget(event.getPlayer());
    }

    /** @return the hex that owns the given ability key, or null if none (used to gate ready cues). */
    private Hex hexForAbility(String abilityKey) {
        for (Hex hex : registry.all()) {
            if (hex.abilityKeys().contains(abilityKey)) {
                return hex;
            }
        }
        return null;
    }

    /** The hexedalpha:space "negative/positive space" provider used for pixel-precise shifts. */
    private static final Key SPACE_FONT = Key.key("hexedalpha", "space");
    /**
     * The vanilla default font, pinned onto the cooldown text so its icon/letter glyphs always
     * resolve. Without it, when the text is nested under a custom-font parent (the Incendium path
     * appends it beneath the hexedalpha:cinder heat bar) the fontless icon components would inherit
     * that custom font, which has no letter/symbol glyphs, and render as missing-glyph "tofu".
     */
    private static final Key DEFAULT_FONT = Key.key("minecraft", "default");
    // Power-of-two advances available in the space font, largest first.
    private static final int[] SHIFT_POWERS = {256, 128, 64, 32, 16, 8, 4, 2, 1};
    // Positive glyphs: U+F001..U+F009 = +1,+2,+4,+8,+16,+32,+64,+128,+256 (here largest-first).
    private static final char[] SHIFT_POS = {
            0xF009, 0xF008, 0xF007, 0xF006, 0xF005, 0xF004, 0xF003, 0xF002, 0xF001};
    // Negative glyphs: U+F801..U+F809 = the same magnitudes negated (largest-first).
    private static final char[] SHIFT_NEG = {
            0xF809, 0xF808, 0xF807, 0xF806, 0xF805, 0xF804, 0xF803, 0xF802, 0xF801};

    /**
     * Returns a component in the hexedalpha:space font that moves the text cursor by {@code px}
     * pixels (positive = right, negative = left). |px| is decomposed into the available powers of
     * two; shift(0) is {@link Component#empty()}.
     */
    private Component shift(int px) {
        if (px == 0) return Component.empty();
        boolean negative = px < 0;
        int remaining = Math.abs(px);
        char[] glyphs = negative ? SHIFT_NEG : SHIFT_POS;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < SHIFT_POWERS.length; i++) {
            while (remaining >= SHIFT_POWERS[i]) {
                sb.append(glyphs[i]);
                remaining -= SHIFT_POWERS[i];
            }
        }
        return Component.text(sb.toString()).font(SPACE_FONT);
    }

    /**
     * Pixel width of a component's plain text using the vanilla default-font advance table,
     * honoring per-segment bold (inherited from parent style). Approximate — only needs to be
     * close enough for centering.
     */
    private int width(Component component) {
        return width(component, false);
    }

    private int width(Component component, boolean parentBold) {
        boolean bold = switch (component.decoration(TextDecoration.BOLD)) {
            case TRUE -> true;
            case FALSE -> false;
            case NOT_SET -> parentBold;
        };
        int total = 0;
        if (component instanceof TextComponent tc) {
            total += width(tc.content(), bold);
        }
        for (Component child : component.children()) {
            total += width(child, bold);
        }
        return total;
    }

    /** Pixel width of a raw string: each char's default-font advance, +1 per char when bold. */
    private int width(String text, boolean bold) {
        int total = 0;
        for (int i = 0; i < text.length(); i++) {
            total += charAdvance(text.charAt(i));
            if (bold) total += 1;
        }
        return total;
    }

    /** Default-font advance (glyph width + 1) for a single character; default 6 for unknowns. */
    private static int charAdvance(char c) {
        return switch (c) {
            case ' ' -> 4;
            case 'i', '!', '\'', '.', ',', ':', ';', '|' -> 2;
            case 'l', '`' -> 3;
            case 'I', 't', '[', ']', '(', ')', '{', '}', '"', '*' -> 4;
            case 'f', 'k', '<', '>' -> 5;
            default -> 6;
        };
    }

    /**
     * Shuts down the display task
     */
    public void shutdown() {
        if (displayTask != null) {
            displayTask.cancel();
        }
    }
}
