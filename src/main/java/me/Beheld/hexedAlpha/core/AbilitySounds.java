package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.HexedAlpha;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The per-ability sound table, upgraded to <b>layered</b> cues. A {@link Cue} is now a list of
 * {@link Layer}s — (sound id, volume, pitch, delay ticks) — following the reference pack's recipe of
 * stacking 5–9 quiet sounds per action: a thematic base from the hex's identity family, a physical
 * hit layer, a universal whoosh accent ({@code entity.wither.shoot} ~1.8 pitch), and a texture
 * oddball or two. Layers with a delay are scheduled; delay-0 layers fire immediately.
 *
 * <p><b>Denial cues</b> stay grouped by hex so each hex keeps one recognizable "can't do that yet"
 * identity, and the <b>ready cue</b> stays a single clean bell for every ability. Both are simply
 * single-layer cues now, so the existing {@link #playDeny}/{@link #playReady} API is unchanged.
 * Sound ids are vanilla sound-event keys; an unknown id plays nothing rather than erroring.
 */
public final class AbilitySounds {

    /** One sound in a layered cue. */
    public record Layer(String sound, float volume, float pitch, int delayTicks) {
        public Layer(String sound, float volume, float pitch) {
            this(sound, volume, pitch, 0);
        }
    }

    /** A layered sound cue. Play it at a location (area-audible) or to one player (client-local). */
    public static final class Cue {
        private final List<Layer> layers;

        public Cue(List<Layer> layers) {
            this.layers = List.copyOf(layers);
        }

        public Cue(Layer... layers) {
            this.layers = List.of(layers);
        }

        /** Backward-compatible single-sound cue (used by the deny/ready identities). */
        public Cue(String sound, float volume, float pitch) {
            this(new Layer(sound, volume, pitch, 0));
        }

        /**
         * @return this cue's layers, unmodifiable.
         *
         * <p>Exposed so {@link me.Beheld.hexedAlpha.core.vfx.SoundStack} can re-emit a cue with
         * per-play pitch jitter and level attenuation without duplicating the cue tables.
         */
        public List<Layer> layers() {
            return layers;
        }

        /** Plays every layer at a world location (audible to nearby players). */
        public void playAt(Location loc) {
            if (loc.getWorld() == null) return;
            for (Layer l : layers) {
                if (l.delayTicks() <= 0) {
                    loc.getWorld().playSound(loc, l.sound(), l.volume(), l.pitch());
                } else {
                    schedule(() -> loc.getWorld().playSound(loc, l.sound(), l.volume(), l.pitch()), l.delayTicks());
                }
            }
        }

        /** Plays every layer to a single player (client-local, at the player's position). */
        public void playTo(Player player) {
            for (Layer l : layers) {
                if (l.delayTicks() <= 0) {
                    player.playSound(player.getLocation(), l.sound(), l.volume(), l.pitch());
                } else {
                    schedule(() -> {
                        if (player.isOnline()) player.playSound(player.getLocation(), l.sound(), l.volume(), l.pitch());
                    }, l.delayTicks());
                }
            }
        }

        private static void schedule(Runnable r, int delay) {
            HexedAlpha plugin = HexedAlpha.getInstance();
            if (plugin == null) {
                r.run(); // no scheduler (tests) — collapse to immediate
                return;
            }
            Bukkit.getScheduler().runTaskLater(plugin, r, delay);
        }
    }

    // --- Universal accents (shared across every hex, per the reference recipe) -----------------

    /** The universal whoosh/swish — a high, quiet wither shot layered under most actions. */
    public static final Layer WHOOSH = new Layer("entity.wither.shoot", 0.3f, 1.8f, 0);
    /** A soft physical sweep, the "a blade moved" layer. */
    public static final Layer SWEEP = new Layer("entity.player.attack.sweep", 0.4f, 0.6f, 0);
    /** A soft physical connect, the "it hit something" layer. */
    public static final Layer WEAK = new Layer("entity.player.attack.weak", 0.6f, 0.8f, 0);

    // --- Per-hex base families (thematic identity sounds, 2–3 per hex) -------------------------

    private static final Map<String, List<Layer>> FAMILIES = new HashMap<>();

    static {
        FAMILIES.put("incendium", List.of(
                new Layer("entity.blaze.shoot", 0.6f, 0.9f),
                new Layer("entity.blaze.ambient", 0.4f, 1.2f),
                new Layer("entity.ghast.shoot", 0.3f, 1.4f)));
        FAMILIES.put("sculk", List.of(
                new Layer("entity.warden.heartbeat", 0.7f, 1.0f),
                new Layer("block.sculk_sensor.clicking", 0.6f, 1.2f),
                new Layer("block.sculk_shrieker.shriek", 0.35f, 1.4f)));
        FAMILIES.put("ice", List.of(
                new Layer("block.glass.break", 0.5f, 1.2f),
                new Layer("block.powder_snow.break", 0.6f, 0.9f),
                new Layer("entity.player.hurt_freeze", 0.4f, 1.3f)));
        FAMILIES.put("fulminare", List.of(
                new Layer("item.trident.throw", 0.6f, 1.0f),
                new Layer("entity.lightning_bolt.impact", 0.3f, 1.5f),
                new Layer("entity.breeze.wind_burst", 0.5f, 0.8f)));
        FAMILIES.put("altum", List.of(
                new Layer("item.bucket.empty_fish", 0.6f, 0.9f),
                new Layer("entity.player.splash", 0.6f, 0.8f),
                new Layer("block.conduit.ambient", 0.4f, 1.2f)));
        FAMILIES.put("strength", List.of(
                new Layer("block.anvil.land", 0.5f, 0.6f),
                new Layer("entity.player.attack.strong", 0.7f, 0.7f),
                new Layer("block.ancient_debris.hit", 0.3f, 0.6f)));
        FAMILIES.put("speed", List.of(
                new Layer("entity.breeze.slide", 0.8f, 1.1f),
                new Layer("entity.bat.takeoff", 0.4f, 1.9f),
                new Layer("entity.phantom.flap", 0.5f, 1.6f)));
        FAMILIES.put("creeper", List.of(
                new Layer("entity.creeper.primed", 0.7f, 1.0f),
                new Layer("entity.tnt.primed", 0.5f, 1.2f)));
    }

    /** Texture "oddball" accents that make a cue feel crafted (one is picked per themed action). */
    private static final Layer[] ODDBALLS = {
            new Layer("block.ancient_debris.hit", 0.2f, 1.6f),
            new Layer("block.amethyst_block.place", 0.25f, 2.0f),
            new Layer("entity.allay.item_taken", 0.3f, 1.4f),
            new Layer("block.copper.step", 0.3f, 1.5f),
    };

    /**
     * The reference pack's big-landing impact stack, copied nearly verbatim — use for Meteor and
     * other ult-scale hits so they read as heavy.
     */
    public static final Cue IMPACT = new Cue(
            new Layer("entity.zombie.break_wooden_door", 0.7f, 1.2f),
            new Layer("block.glass.break", 0.7f, 0.4f),
            new Layer("entity.warden.attack_impact", 0.75f, 0.4f),
            new Layer("entity.dragon_fireball.explode", 0.5f, 0.7f),
            new Layer("entity.warden.death", 0.6f, 0.65f));

    // Fallback deny cue for any ability key not explicitly listed.
    private static final Cue DEFAULT_DENY = new Cue("block.note_block.bass", 0.7f, 0.5f);

    /** The one clean "ability ready" ding, shared by every ability. */
    private static final Cue READY_DING = new Cue("block.note_block.bell", 0.7f, 1.4f);

    private static final Map<String, Cue> DENY = new HashMap<>();

    // Each hex's single denial identity, applied to all of that hex's ability keys below.
    private static final Cue STRENGTH_DENY = new Cue("block.anvil.land", 0.7f, 0.5f);
    private static final Cue ICE_DENY = new Cue("block.glass.break", 0.7f, 0.8f);
    private static final Cue SCULK_DENY = new Cue("block.sculk_shrieker.shriek", 0.5f, 1.2f);
    private static final Cue SPEED_DENY = new Cue("entity.breeze.deflate", 0.7f, 0.8f);
    private static final Cue CREEPER_DENY = new Cue("entity.creeper.hurt", 0.7f, 0.8f);
    private static final Cue FULMINARE_DENY = new Cue("item.trident.thunder", 0.6f, 1.0f);
    private static final Cue ALTUM_DENY = new Cue("block.conduit.deactivate", 0.6f, 0.8f);
    private static final Cue SANGUIS_DENY = new Cue("block.note_block.bass", 0.6f, 0.5f);
    private static final Cue INCENDIUM_DENY = new Cue("block.fire.extinguish", 0.7f, 0.8f);
    private static final Cue LUX_DENY = new Cue("block.beacon.deactivate", 0.6f, 1.4f);
    private static final Cue GRAVITAS_DENY = new Cue("block.anvil.land", 0.6f, 0.4f);
    private static final Cue TEMPUS_DENY = new Cue("block.note_block.bass", 0.6f, 0.4f);
    private static final Cue PALLOR_DENY = new Cue("entity.creaking.deactivate", 0.7f, 0.9f);
    private static final Cue AURUM_DENY = new Cue("block.chest.locked", 0.7f, 0.9f);
    private static final Cue SPECULUM_DENY = new Cue("block.glass.break", 0.6f, 0.7f);
    private static final Cue VORAX_DENY = new Cue("entity.player.burp", 0.7f, 0.6f);
    /** A pact that would not take. */
    private static final Cue VINCULUM_DENY =
            new Cue("block.beacon.deactivate", 0.6f, 1.4f);
    /** A shield that was not ready. */
    private static final Cue AEGIS_DENY =
            new Cue("item.shield.block", 0.6f, 0.5f);
    /** A lance that found nothing. */
    private static final Cue HASTA_DENY =
            new Cue("entity.horse.breathe", 0.6f, 0.7f);
    /** A failed reading. */
    private static final Cue AUGURIUM_DENY =
            new Cue("entity.witch.hurt", 0.6f, 0.8f);
    /** A dropped note: the audience did not laugh. */
    private static final Cue PERSONA_DENY =
            new Cue("block.note_block.bass", 0.7f, 0.5f);

    static {
        // Strength: heavy, brutal anvil.
        DENY.put("sunlance", LUX_DENY);
        DENY.put("halo", LUX_DENY);
        DENY.put("judgement", LUX_DENY);
        DENY.put("meteor", GRAVITAS_DENY);
        DENY.put("gravity_well", GRAVITAS_DENY);
        DENY.put("crush", GRAVITAS_DENY);
        DENY.put("rewind", TEMPUS_DENY);
        DENY.put("stasis", TEMPUS_DENY);
        DENY.put("time_aura", TEMPUS_DENY);
        DENY.put("rootbound", PALLOR_DENY);
        DENY.put("resin_heart", PALLOR_DENY);
        DENY.put("stare_down", PALLOR_DENY);
        DENY.put("midas_touch", AURUM_DENY);
        DENY.put("fistful", AURUM_DENY);
        DENY.put("repossess", AURUM_DENY);
        DENY.put("jackpot", AURUM_DENY);
        DENY.put("reflect", SPECULUM_DENY);
        DENY.put("mimic", SPECULUM_DENY);
        DENY.put("doppelganger", SPECULUM_DENY);
        DENY.put("swap", VINCULUM_DENY);
        DENY.put("transfusion", VINCULUM_DENY);
        DENY.put("last_stand", VINCULUM_DENY);
        DENY.put("hearth", VINCULUM_DENY);

        DENY.put("plant", AEGIS_DENY);
        DENY.put("release", AEGIS_DENY);
        DENY.put("taunt", AEGIS_DENY);

        DENY.put("bank", HASTA_DENY);
        DENY.put("harpoon", HASTA_DENY);
        DENY.put("skewer", HASTA_DENY);

        DENY.put("shadow_daggers", AUGURIUM_DENY);
        DENY.put("hubris", AUGURIUM_DENY);
        DENY.put("doom", AUGURIUM_DENY);

        DENY.put("mask", PERSONA_DENY);
        DENY.put("lament", PERSONA_DENY);
        DENY.put("final_act", PERSONA_DENY);
        DENY.put("pratfall", PERSONA_DENY);
        DENY.put("punchline", PERSONA_DENY);
        DENY.put("hush", PERSONA_DENY);
        DENY.put("stillness", PERSONA_DENY);
        DENY.put("costume_box", PERSONA_DENY);

        DENY.put("feed", VORAX_DENY);
        DENY.put("regurgitate", VORAX_DENY);
        DENY.put("gorge", VORAX_DENY);

        DENY.put("heavy_blow", STRENGTH_DENY);
        DENY.put("bloodied", STRENGTH_DENY);
        DENY.put("strength_hex", STRENGTH_DENY); // Stalker

        // Ice / Frost: brittle glass.
        DENY.put("ice_hex", ICE_DENY);
        DENY.put("rimeguard", ICE_DENY);

        // Sculk: the sculk shrieker signature.
        DENY.put("scan", SCULK_DENY);
        DENY.put("sculk_sphere", SCULK_DENY);
        DENY.put("sculk_blackhole", SCULK_DENY);

        // Speed: breeze deflate.
        DENY.put("speed_dash", SPEED_DENY);
        DENY.put("backstab", SPEED_DENY);
        DENY.put("ghost_mode", SPEED_DENY);

        // Creeper: creeper hurt.
        DENY.put("stab", CREEPER_DENY);
        DENY.put("detonation", CREEPER_DENY);

        // Fulminare: trident thunder.
        DENY.put("eye_of_storm", FULMINARE_DENY);
        DENY.put("thundering_ascent", FULMINARE_DENY);

        // Altum: conduit deactivate.
        DENY.put("rising_tide", ALTUM_DENY);
        DENY.put("lifeline", ALTUM_DENY);
        DENY.put("typhoon", ALTUM_DENY);

        // Incendium: fire extinguish.
        DENY.put("fireball", INCENDIUM_DENY);
        DENY.put("blood_surge", SANGUIS_DENY);
        DENY.put("heal_channel", SANGUIS_DENY);
        DENY.put("detonate", INCENDIUM_DENY);
        DENY.put("meteor_strike", INCENDIUM_DENY);
    }

    private AbilitySounds() {
    }

    // --- Public API ---------------------------------------------------------------------------

    /** Plays the ability's hex-identity deny cue (attempted while on cooldown). */
    public static void playDeny(Player player, String abilityKey) {
        DENY.getOrDefault(abilityKey, DEFAULT_DENY).playTo(player);
    }

    /** Plays the single clean ready ding (the moment any ability comes off cooldown). */
    public static void playReady(Player player) {
        READY_DING.playTo(player);
    }

    /** Plays the big-landing impact stack at a location (Meteor / ult-scale hits). */
    public static void impact(Location loc) {
        IMPACT.playAt(loc);
    }

    /**
     * Builds and plays a layered themed action cue at a location: the hex's leading family sound, a
     * physical sweep, the universal whoosh, and one rotating texture oddball. {@code seed} chooses
     * the oddball so repeated casts vary a little; pass any stable per-cast int (e.g. a tick).
     */
    public static void action(Location loc, String hexId, int seed) {
        themedAction(hexId, seed).playAt(loc);
    }

    /** Composes (does not play) a hex's themed action cue, for callers that want to layer more in. */
    public static Cue themedAction(String hexId, int seed) {
        List<Layer> layers = new ArrayList<>();
        List<Layer> family = FAMILIES.get(hexId);
        if (family != null && !family.isEmpty()) {
            layers.add(family.get(0));                          // leading thematic sound
            if (family.size() > 1) layers.add(family.get(1));   // a second identity layer
        }
        layers.add(SWEEP);
        layers.add(WHOOSH);
        layers.add(ODDBALLS[Math.floorMod(seed, ODDBALLS.length)]);
        return new Cue(layers);
    }

    /** @return the raw thematic family layers for a hex (for callers composing custom cues). */
    public static List<Layer> family(String hexId) {
        return FAMILIES.getOrDefault(hexId, List.of());
    }

    // --- Named cues + one-shot notes (listener migration surface) -------------------------------
    //
    // Listeners must never call world/player.playSound directly (that inline pattern is what B2
    // replaced). Instead they either play a registered layered {@link Cue} by key via {@link #play},
    // or, for incidental / dynamically-pitched one-shots (charge ramps, per-tick loop ticks), route a
    // single sound through {@link #note}. Both funnel through the same playSound sink that lives here
    // in AbilitySounds, keeping every ability's audio in one table.

    private static final Map<String, Cue> CUES = new HashMap<>();

    /** Registers (or overrides) a named layered cue. Called from each hex's cue static block. */
    public static void putCue(String key, Cue cue) {
        CUES.put(key, cue);
    }

    /** @return the registered cue for {@code key}, or {@code null} if none is registered. */
    public static Cue cue(String key) {
        return CUES.get(key);
    }

    /** Plays a registered named cue at a location. No-op (silent) if the key is unregistered. */
    public static void play(Location loc, String key) {
        Cue c = CUES.get(key);
        if (c != null) c.playAt(loc);
    }

    /** Plays a registered named cue to a single player. No-op if the key is unregistered. */
    public static void play(Player player, String key) {
        Cue c = CUES.get(key);
        if (c != null) c.playTo(player);
    }

    // One-shot notes: the single sink every incidental/dynamic listener sound routes through.

    /** Plays one sound at a world location (area-audible). The playSound sink for listeners. */
    public static void note(Location loc, org.bukkit.Sound sound, float volume, float pitch) {
        if (loc != null && loc.getWorld() != null) loc.getWorld().playSound(loc, sound, volume, pitch);
    }

    /** Plays one sound (by vanilla sound-event id) at a world location. */
    public static void note(Location loc, String sound, float volume, float pitch) {
        if (loc != null && loc.getWorld() != null) loc.getWorld().playSound(loc, sound, volume, pitch);
    }

    /** Plays one sound to a single player (client-local, at the player's position). */
    public static void note(Player player, org.bukkit.Sound sound, float volume, float pitch) {
        if (player != null) player.playSound(player.getLocation(), sound, volume, pitch);
    }

    /** Plays one sound (by vanilla sound-event id) to a single player. */
    public static void note(Player player, String sound, float volume, float pitch) {
        if (player != null) player.playSound(player.getLocation(), sound, volume, pitch);
    }
}
