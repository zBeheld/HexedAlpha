package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The one table mapping an ability's <b>cooldown key</b> to how it is presented: display name and hex
 * accent colour. Every renderer — {@link AbilityFeedback}, the action bar, item lore — looks up here
 * rather than carrying its own switch, so presentation for an ability is declared once.
 *
 * <p>Cooldown displays carry <b>no per-ability symbol</b>: an ability is identified by its name, in
 * its hex's accent, and nothing else.
 *
 * <p><b>A new ability needs no entry.</b> {@link #get(String)} never returns null: an unregistered
 * key falls back to a humanized display name ({@code sculk_blackhole} -> {@code "Sculk Blackhole"}),
 * so it renders correctly styled from the moment its cooldown first ticks. Add an entry only to give
 * it a curated name or a hex accent.
 *
 * <h2>Keys are not display text</h2>
 * The {@code abilityKey} is an identifier: it keys {@link CooldownManager}'s map, and it must stay
 * plain ASCII. Nothing here mutates it — the key is the lookup, and the {@link Entry} is the display
 * text. The two are never the same string.
 */
public final class AbilityCatalog {

    /**
     * How one ability presents itself.
     *
     * @param displayName the player-facing name (plain ASCII here; styled at the render boundary)
     * @param accent      the owning hex's accent, used for the name wherever the ability is shown
     */
    public record Entry(String displayName, TextColor accent) {
    }

    /**
     * Declaration-ordered so iterating this table can never vary between JVM runs. Nothing currently
     * orders anything by it — the action bar's slot order comes from {@link Hex#abilityKeys()} — but
     * a metadata table with nondeterministic iteration is a hazard waiting to be depended on.
     */
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        // Strength
        put("strength_hex", "Stalker", HexColors.STRENGTH);
        put("bloodied", "Bloodied", HexColors.STRENGTH);
        put("heavy_blow", "Heavy Blow", HexColors.STRENGTH);
        // Ice / Frost
        put("ice_hex", "Freeze", HexColors.ICE);
        put("rimeguard", "Rimeguard", HexColors.ICE);
        // Sculk
        put("scan", "Scan", HexColors.SCULK);
        put("sculk_sphere", "Sculk Sphere", HexColors.SCULK);
        put("sculk_blackhole", "Black Hole", HexColors.SCULK);
        // Speed
        put("speed_dash", "Speed Dash", HexColors.SPEED);
        put("backstab", "Backstab", HexColors.SPEED);
        put("ghost_mode", "Ghost Mode", HexColors.SPEED);
        // Creeper
        put("stab", "Stab Shot", HexColors.CREEPER);
        put("detonation", "Detonation", HexColors.CREEPER);
        // Fulminare
        put("eye_of_storm", "Eye of the Storm", HexColors.FULMINARE);
        put("thundering_ascent", "Thundering Ascent", HexColors.FULMINARE);
        // Altum
        put("rising_tide", "Rising Tide", HexColors.ALTUM);
        put("lifeline", "Lifeline", HexColors.ALTUM);
        put("typhoon", "Typhoon", HexColors.ALTUM);
        // Incendium
        put("fireball", "Fireball", HexColors.INCENDIUM);
        put("blood_surge", "Blood Surge", HexColors.SANGUIS);
        put("heal_channel", "Heal Channel", HexColors.SANGUIS);
        // Not an ability and deliberately absent from SanguisHex.abilityKeys() — registered here only
        // so its cooldown refusal renders as "Coagulate" in Sanguis red rather than a humanized key.
        put("coagulate", "Coagulate", HexColors.SANGUIS);
        // Not abilities either, registered only so their cooldown refusals render properly.
        put("icecutter", "Icecutter", HexColors.ICE);

        put("sunlance", "Sunlance", HexColors.LUX);
        put("halo", "Halo", HexColors.LUX);
        put("judgement", "Judgement", HexColors.LUX);

        put("meteor", "Meteor", HexColors.GRAVITAS);
        put("gravity_well", "Gravity Well", HexColors.GRAVITAS);
        put("crush", "Crush", HexColors.GRAVITAS);

        put("rewind", "Rewind", HexColors.TEMPUS);
        put("stasis", "Stasis", HexColors.TEMPUS);
        put("time_aura", "Time Aura", HexColors.TEMPUS);

        put("rootbound", "Rootbound", HexColors.PALLOR);
        put("resin_heart", "Resin Heart", HexColors.PALLOR);
        put("stare_down", "Stare-down", HexColors.PALLOR);

        put("midas_touch", "Midas Touch", HexColors.AURUM);
        put("fistful", "Fistful of Gold", HexColors.AURUM);
        put("repossess", "Repossess", HexColors.AURUM);
        put("jackpot", "Jackpot", HexColors.AURUM);

        put("reflect", "Reflect", HexColors.SPECULUM);
        put("mimic", "Mimic", HexColors.SPECULUM);
        put("doppelganger", "Doppelganger", HexColors.SPECULUM);

        put("swap", "Swap", HexColors.VINCULUM);
        put("transfusion", "Transfusion", HexColors.VINCULUM);
        put("last_stand", "Last Stand", HexColors.VINCULUM);
        put("hearth", "Hearth", HexColors.VINCULUM);

        put("plant", "Plant", HexColors.AEGIS);
        put("release", "Release", HexColors.AEGIS);
        put("taunt", "Taunt", HexColors.AEGIS);

        put("bank", "Bank", HexColors.HASTA);
        put("harpoon", "Harpoon", HexColors.HASTA);
        put("skewer", "Skewer", HexColors.HASTA);

        put("shadow_daggers", "Shadow Daggers", HexColors.AUGURIUM);
        put("hubris", "Hubris", HexColors.AUGURIUM);
        put("doom", "Doom", HexColors.AUGURIUM);

        put("lament", "Lament", HexColors.PERSONA);
        put("final_act", "Final Act", HexColors.PERSONA);
        put("pratfall", "Pratfall", HexColors.PERSONA);
        put("punchline", "Punchline", HexColors.PERSONA);
        put("hush", "Hush", HexColors.PERSONA);
        put("stillness", "Stillness", HexColors.PERSONA);

        put("feed", "Feed", HexColors.VORAX);
        put("regurgitate", "Regurgitate", HexColors.VORAX);
        put("gorge", "Gorge", HexColors.VORAX);
        put("detonate", "Detonate", HexColors.INCENDIUM);
        put("meteor_strike", "Meteor Strike", HexColors.INCENDIUM);
    }

    private AbilityCatalog() {
    }

    private static void put(String key, String name, TextColor accent) {
        ENTRIES.put(key, new Entry(name, accent));
    }

    /**
     * @return whether this key is a <b>registered</b> ability, rather than an internal step name
     *
     * <p>Needed because {@link #get} deliberately never returns {@code null}: it synthesizes a
     * humanized fallback so a new ability still renders as a proper name. That makes {@code get}
     * useless as a membership test, which is a trap worth naming, since {@code get(key) != null} is
     * the obvious-looking check and is always true.
     *
     * <p>{@code AbilityGate} depends on this to tell a real ability key from an internal
     * {@code guarded(...)} step like {@code "anchor-impact"}, so that a silence effect can cancel a
     * cast without also cancelling an impact the caster had already paid for.
     */
    public static boolean isRegistered(String abilityKey) {
        return abilityKey != null && ENTRIES.containsKey(abilityKey);
    }

    /**
     * @param abilityKey the ability's cooldown key
     * @return its presentation, never {@code null} — an unregistered key yields a humanized
     *         fallback so a brand-new ability still renders as a proper name, not a raw key
     */
    public static Entry get(String abilityKey) {
        Entry entry = ENTRIES.get(abilityKey);
        if (entry != null) return entry;
        return new Entry(humanize(abilityKey), NamedTextColor.WHITE);
    }

    /** @return the ability's player-facing name. Never the raw key. */
    public static String displayName(String abilityKey) {
        return get(abilityKey).displayName();
    }

    /** @return the ability's hex accent colour. */
    public static TextColor accent(String abilityKey) {
        return get(abilityKey).accent();
    }

    /**
     * Turns a cooldown key into a readable name as a last resort: underscores become spaces and each
     * word is capitalized, so {@code sculk_blackhole} reads {@code "Sculk Blackhole"}.
     */
    public static String humanize(String abilityKey) {
        if (abilityKey == null || abilityKey.isBlank()) return "Ability";
        StringBuilder out = new StringBuilder(abilityKey.length());
        for (String word : abilityKey.split("[_\\-]+")) {
            if (word.isEmpty()) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0)));
            out.append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return out.isEmpty() ? "Ability" : out.toString();
    }
}
