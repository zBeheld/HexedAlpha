package me.Beheld.hexedAlpha.lore;

import me.Beheld.hexedAlpha.AltumHex.AltumHexListener;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexListener;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexListener;
import me.Beheld.hexedAlpha.IceHex.IceHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener;
import me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener;
import me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener;
import me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener;
import me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener;
import me.Beheld.hexedAlpha.HastaHex.HastaHexListener;
import me.Beheld.hexedAlpha.AegisHex.AegisHexListener;
import me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener;
import me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener;
import me.Beheld.hexedAlpha.PallorHex.PallorHexListener;
import me.Beheld.hexedAlpha.AurumHex.AurumHexListener;
import me.Beheld.hexedAlpha.TempusHex.TempusHexListener;
import me.Beheld.hexedAlpha.LuxHex.LuxHexListener;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexListener;
import me.Beheld.hexedAlpha.SculkHex.SculkBlackHoleListener;
import me.Beheld.hexedAlpha.SculkHex.SculkHexListener;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexListener;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexListener;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.lore.LoreBuilder;
import me.Beheld.hexedAlpha.core.lore.Trigger;
import net.kyori.adventure.text.Component;

import java.util.List;

import static me.Beheld.hexedAlpha.core.lore.LoreBuilder.bad;
import static me.Beheld.hexedAlpha.core.lore.LoreBuilder.good;
import static me.Beheld.hexedAlpha.core.lore.LoreBuilder.gray;
import static me.Beheld.hexedAlpha.core.lore.LoreBuilder.line;

/**
 * The single source of every hex's tooltip content — flavor, ability descriptions, passives, and
 * curses — laid out through {@link LoreBuilder}. Each hex exposes an {@code item(...)} variant (the
 * raw consumable) and a {@code blade(...)} variant (the forged weapon); they share the same ability
 * blocks and differ only in flavor (and a crafting note on the trident/weapon-fused hexes).
 *
 * Cooldown footers are generated from the ability listeners' own public cooldown constants, so lore
 * can never drift from the real cooldowns. Ability order matches each hex's action-bar order.
 */
public final class HexLore {

    private HexLore() {
    }

    // ============================ Strength ============================

    /**
     * The cooldown a lore line should quote: the <b>live config value</b>, falling back to the
     * ability's own constant when unset or before config loads.
     *
     * <p>Quoting the constant directly is what let a retuned {@code config.yml} disagree with the
     * tooltip — the item advertised the shipped default while the ability ran on the server's own
     * number. Reading the same source gameplay reads keeps the two honest.
     */
    private static long cd(String hexId, String abilityKey, long defaultMs) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? defaultMs : cfg.cooldownMs(hexId, abilityKey, defaultMs);
    }

    /**
     * A whole-number ability value from config, so a figure quoted in lore cannot drift from the
     * one the ability actually uses. The sibling of {@link #cd}, and the same contract: the default
     * stands in when config has not loaded, which is the case while the plugin is still enabling.
     */
    private static int n(String hexId, String abilityKey, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer(hexId, abilityKey, key, def);
    }

    /** A fractional ability value from config. */
    private static double d(String hexId, String abilityKey, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number(hexId, abilityKey, key, def);
    }

    /** A tick-valued ability duration from config, in whole seconds. */
    private static int secs(String hexId, String abilityKey, String key, int defTicks) {
        HexConfig cfg = HexConfig.get();
        int ticks = cfg == null ? defTicks : cfg.ticks(hexId, abilityKey, key, defTicks);
        return ticks / 20;
    }

    /** A 0-to-1 config fraction as a whole percentage: {@code 0.25} reads as {@code 25%}. */
    private static String pct(String hexId, String abilityKey, String key, double def) {
        return Math.round(d(hexId, abilityKey, key, def) * 100.0) + "%";
    }

    /**
     * Health points as the hearts a player actually sees, which is what every damage figure in lore
     * is quoted in. Halves render as {@code ½} rather than {@code 0.5}, since a pellet doing one
     * point of damage is half a heart on the bar and reads as nonsense written any other way.
     */
    private static String hearts(double health) {
        double h = health / 2.0;
        long whole = (long) h;
        if (Math.abs(h - whole - 0.5) < 1e-6) {
            return whole == 0 ? "\u00bd" : whole + "\u00bd";
        }
        return Math.abs(h - Math.rint(h)) < 1e-6
                ? String.valueOf(Math.round(h))
                : String.format("%.1f", h);
    }

    private static LoreBuilder strengthBody(LoreBuilder b, int stalkerCharges) {
        return b
                .ability("Bloodied", Trigger.SHIFT_SWAP_HANDS, cd("strength", "bloodied", StrengthHexListener.BLOODIED_COOLDOWN_MS),
                        line(gray("For "), good("10s"), gray(", your blows grow stronger as")),
                        line(gray("your health falls, up to "), good("+80%"), gray(" at the brink.")))
                .ability("Heavy Blow", Trigger.SWAP_HANDS, cd("strength", "heavy_blow", StrengthHexListener.HEAVY_BLOW_COOLDOWN_MS),
                        line(gray("Arm your next "), good("3 hits"), gray(": they execute foes at")),
                        line(good("1 heart"), gray(" or lower, else pierce "), good("45%"), gray(" of armor.")))
                .abilityNoCooldown("Stalker", Trigger.SHIFT_LEFT_CLICK, stalkerCharges,
                        line(gray("With a victim's head in your offhand, a trail")),
                        line(gray("points toward them for "), good("60s"), gray(".")),
                        line(gray("Sneaking or a masked face breaks the trail.")))
                .passives(
                        line(gray("Permanent "), good("Strength II"), gray(" while held.")),
                        line(gray("Every "), good("3rd"), gray(" hit deals "), good("+2"), gray(" damage.")),
                        line(gray("Any pickaxe you hold gains "), good("Efficiency X"), gray(".")),
                        line(gray("You survive one-shots at "), good("7+ hearts")))
                .curse(
                        line(bad("Totems cannot enter your inventory")),
                        line(gray("while you carry this weapon.")));
    }

    public static List<Component> strengthItem() {
        return strengthBody(LoreBuilder.hex(HexColors.STRENGTH)
                .flavor("Hidden in the depths of hell the wielder carries an eternal mark."),
                StrengthHexItem.MAX_STALKER_CHARGES).build();
    }

    public static List<Component> strengthBlade(int stalkerCharges) {
        return strengthBody(LoreBuilder.hex(HexColors.STRENGTH)
                .flavor("You carry the hex of a king that only cared for strength."),
                stalkerCharges).build();
    }

    // ============================ Ice ============================

    private static LoreBuilder iceBody(LoreBuilder b) {
        return b
                .ability("Freeze", Trigger.SHIFT_HIT, cd("ice", "ice_hex", IceHexListener.COOLDOWN_MS),
                        line(gray("Freeze the target you hit solid for "), good("5s"), gray(".")))
                .ability("Rimeguard", Trigger.SHIFT_SWAP_HANDS, cd("ice", "rimeguard", IceHexListener.RIMEGUARD_COOLDOWN_MS),
                        line(gray("Raise a frost ward for "), good("6s"), gray(".")),
                        line(gray("You take "), good("no damage at all"), gray(" while it holds.")),
                        line(gray("Foes within "), good("6 blocks"), gray(" are frozen for "), good("5s"), gray(".")),
                        line(good("Five"), gray(" hits shatter the ward.")))
                .passives(
                        line(gray("Chill nearby foes with a slowness aura.")))
                .section("/icecutter",
                        line(gray("Enchant the pickaxe you hold with "), good("Silk Touch"), gray(".")),
                        line(gray("Once every "), good("5 minutes"), gray(", while you carry the blade.")))
                .curse(
                        line(gray("Food gives "), bad("half its saturation"), gray(" while carried.")),
                        line(gray("You tire faster from the blade's frost")));
    }

    public static List<Component> iceItem() {
        return iceBody(LoreBuilder.hex(HexColors.ICE)
                .flavor("Forged in the heart of a frozen abyss, it binds all who dare approach.")).build();
    }

    public static List<Component> iceBlade() {
        return iceBody(LoreBuilder.hex(HexColors.ICE)
                .flavor("Forged in the heart of a frozen abyss.")).build();
    }

    // ============================ Sculk ============================

    private static LoreBuilder sculkBody(LoreBuilder b) {
        return b
                .ability("Scan", Trigger.SWAP_HANDS, cd("sculk", "scan", SculkHexListener.SCAN_COOLDOWN_MS),
                        line(gray("Light every foe within "), good("25 blocks"), gray(" for "), good("4s"), gray(".")),
                        line(gray("You and your allies see them and their health")),
                        line(gray("through walls, but "), bad("you light up as well"), gray(".")))
                .ability("Sculk Sphere", Trigger.SHIFT_LEFT_CLICK, cd("sculk", "sculk_sphere", SculkHexListener.COOLDOWN_MS),
                        line(gray("Arm your next hit to trap the target in a")),
                        line(gray("sculk dome for "), good("8s"), gray("; they suffer darkness")),
                        line(gray("and slowness while you crit inside it.")))
                .ability("Black Hole", Trigger.SHIFT_SWAP_HANDS, cd("sculk", "sculk_blackhole", SculkBlackHoleListener.COOLDOWN_MS),
                        line(gray("Tear open a black hole that drags nearby")),
                        line(gray("foes inward for several seconds.")))
                .passives(
                        line(gray("Permanent invisibility while held.")),
                        line(gray("Mobs cannot target you; you bypass totems.")),
                        line(gray("Every "), good("60s"), gray(" blind foes within "), good("3 blocks"), gray(".")))
                .curse(
                        line(gray("You burn while wearing no helmet.")),
                        line(gray("In the light your blade is dulled:")),
                        line(bad("-1.5 hearts"), gray(" on every melee hit.")));
    }

    public static List<Component> sculkItem() {
        return sculkBody(LoreBuilder.hex(HexColors.SCULK)
                .flavor("A shard of the deep dark, pulsing with ancient hunger.")).build();
    }

    public static List<Component> sculkBlade() {
        return sculkBody(LoreBuilder.hex(HexColors.SCULK)
                .flavor("The void whispers through this blade.")).build();
    }

    // ============================ Speed ============================

    private static LoreBuilder speedBody(LoreBuilder b) {
        return b
                .ability("Speed Dash", Trigger.SHIFT_DOUBLE_RIGHT_CLICK, cd("speed", "speed_dash", SpeedHexListener.DASH_COOLDOWN_MS),
                        line(gray("Launch forward and gain "), good("Speed V"), gray(" briefly.")))
                .ability("Ghost Mode", Trigger.SHIFT_SWAP_HANDS, cd("speed", "ghost_mode", SpeedHexListener.GHOST_COOLDOWN_MS),
                        line(gray("Vanish completely for "), good("3s"), gray(", armor and all.")),
                        line(gray("Gain "), good("Speed VII"), gray(", "), good("Jump Boost III"), gray(", and no fall damage.")))
                .ability("Backstab", Trigger.SWAP_HANDS, cd("speed", "backstab", SpeedHexListener.BACKSTAB_COOLDOWN_MS),
                        line(gray("Blink behind your target; your next hit deals")),
                        line(good("1.5x damage"), gray(" and inflicts Slowness and Poison.")))
                .passives(
                        line(gray("Permanent "), good("Speed I"), gray(" while held.")),
                        line(gray("Dodge every "), good("5th"), gray(" hit taken.")),
                        line(gray("Whatever you ride moves faster.")),
                        line(gray("Worn boots gain "), good("Depth Strider III"), gray(" and "), good("Soul Speed III"), gray(".")))
                .curse(
                        line(gray("Hunger II for "), bad("5s"), gray(" after each ability.")),
                        line(gray("Only "), bad("9 hearts"), gray(" while it is in your inventory.")));
    }

    public static List<Component> speedItem() {
        return speedBody(LoreBuilder.hex(HexColors.SPEED)
                .flavor("A restless gust bound in bone; it never stops running.")).build();
    }

    public static List<Component> speedBlade() {
        return speedBody(LoreBuilder.hex(HexColors.SPEED)
                .flavor("Stolen wind drives every step you take.")).build();
    }

    // ============================ Creeper ============================

    private static LoreBuilder creeperBody(LoreBuilder b) {
        return b
                .ability("Stab Shot", Trigger.SHIFT_RIGHT_CLICK, cd("creeper", "stab", CreeperHexListener.STAB_COOLDOWN_MS),
                        line(gray("Drive a stab of TNT into the ground you aim")),
                        line(gray("at, carving a trench down to bedrock.")))
                .ability("Detonation", Trigger.SHIFT_LEFT_CLICK, cd("creeper", "detonation", CreeperHexListener.DETONATION_COOLDOWN_MS),
                        line(gray("Explode with a creeper's force, dropping")),
                        line(gray("yourself to "), bad("1 heart"), gray(".")))
                .passives(
                        line(gray("Sculk and Wardens cannot hear your steps.")),
                        line(gray("Explosions cannot harm or knock you back.")));
    }

    public static List<Component> creeperItem() {
        return creeperBody(LoreBuilder.hex(HexColors.CREEPER)
                .flavor("A coiled hiss of green fire, always one breath from going off.")).build();
    }

    public static List<Component> creeperBlade() {
        return creeperBody(LoreBuilder.hex(HexColors.CREEPER)
                .flavor("The hiss of the deep green follows your every step.")).build();
    }

    // ============================ Fulminare ============================

    private static LoreBuilder fulminareBody(LoreBuilder b) {
        return b
                .ability("Eye of the Storm", Trigger.SHIFT_LEFT_CLICK, cd("fulminare", "eye_of_storm", FulminareHexListener.EYE_COOLDOWN_MS),
                        line(gray("Call a storm over a foe that hammers them")),
                        line(gray("with lightning and blinds them.")))
                .ability("Thundering Ascent", Trigger.SHIFT_RIGHT_CLICK, cd("fulminare", "thundering_ascent", FulminareHexListener.ASCENT_COOLDOWN_MS),
                        line(gray("Bounce a foe skyward, then slam them down")),
                        line(gray("for "), good("9 damage"), gray(".")))
                .passives(
                        line(gray("Conductor: chain hits to stack reach; at 5")),
                        line(gray("stacks gain "), good("+4 reach"), gray(" for 3s.")),
                        line(gray("A thrown trident calls down real lightning.")),
                        line(gray("Lightning "), good("heals you"), gray(" and mends the staff.")));
    }

    public static List<Component> fulminareItem() {
        return fulminareBody(LoreBuilder.hex(HexColors.FULMINARE)
                .flavor("To be struck is to be chosen.")
                .note("Infuse onto a trident in an anvil", "to forge a Fulminare Staff.")).build();
    }

    public static List<Component> fulminareBlade() {
        return fulminareBody(LoreBuilder.hex(HexColors.FULMINARE)
                .flavor("The storm answers to the one who holds the staff.")).build();
    }

    // ============================ Altum ============================

    private static LoreBuilder altumBody(LoreBuilder b) {
        return b
                .ability("Rising Tide", Trigger.SHIFT_SWAP_HANDS, cd("altum", "rising_tide", AltumHexListener.RISING_TIDE_COOLDOWN_MS),
                        line(gray("Heal yourself "), good("3 hearts"), gray(" at once.")),
                        line(gray("Allies gain "), good("Regeneration II"), gray("; foes are blinded.")))
                .ability("Lifeline", Trigger.SWAP_HANDS, cd("altum", "lifeline", AltumHexListener.LIFELINE_COOLDOWN_MS),
                        line(gray("Tether to an ally for "), good("12s"), gray(". You take")),
                        line(good("a third"), gray(" of their damage; they mend while it holds.")))
                .ability("Typhoon", Trigger.DOUBLE_SHIFT_LEFT_CLICK, cd("altum", "typhoon", AltumHexListener.TYPHOON_COOLDOWN_MS),
                        line(gray("Tear open a vortex that drags foes in,")),
                        line(gray("strips their "), good("Strength"), gray(", and hurls them skyward.")))
                .abilityNoCooldown("Quickening", Trigger.REPEATED_SNEAK, -1,
                        line(gray("Crouch "), good("3 times"), gray(" near crops to")),
                        line(gray("quicken them, as bone meal would.")))
                .passives(
                        line(gray("Projectiles cannot harm you.")),
                        line(gray("Regenerate while standing in water.")),
                        line(gray("Allies near you slowly mend.")),
                        line(gray("Breathe underwater. Beasts near you thrive.")))
                .curse(
                        line(gray("Away from water, "), bad("you weaken"), gray(".")));
    }

    public static List<Component> altumItem() {
        return altumBody(LoreBuilder.hex(HexColors.ALTUM)
                .flavor("A drowned hush pulled from the deep, patient and mending.")
                .note("Infuse onto a weapon in an anvil", "to forge Rising Tide.")).build();
    }

    public static List<Component> altumBlade() {
        return altumBody(LoreBuilder.hex(HexColors.ALTUM)
                .flavor("The tide rises wherever this blade is drawn.")).build();
    }

    // ============================ Sanguis ============================

    private static LoreBuilder sanguisBody(LoreBuilder b) {
        return b
                .ability("Blood Surge", Trigger.SWAP_HANDS,
                        cd("sanguis", "blood_surge", SanguisHexListener.BLOOD_SURGE_COOLDOWN_MS),
                        line(gray("Burst around you, piercing "), good("70%"), gray(" of armour.")),
                        line(gray("Spends every drop. Wider and harder with a full bank.")))
                .ability("Heal Channel", Trigger.SHIFT_SWAP_HANDS,
                        cd("sanguis", "heal_channel", SanguisHexListener.HEAL_CHANNEL_COOLDOWN_MS),
                        line(gray("Root yourself and turn blood to hearts.")),
                        line(gray("Blows cannot break it, but they "), bad("cost you"), gray(".")))
                .passives(
                        line(gray("Melee strikes return "), good("a sixth"), gray(" of their damage.")),
                        line(bad("Past 40 blood you glow"), gray(", and brighter as it fills.")),
                        line(gray("Wither, poison and magic cannot take your last half heart.")),
                        line(gray("Rot and raw flesh sit well with you.")),
                        line(gray("/bottle costs "), good("2.5 hearts"), gray(" for a "), good("Healing II"), gray(" splash.")))
                .curse(
                        line(bad("Only the blade heals you"), gray(". Food will not.")));
    }

    public static List<Component> sanguisItem() {
        return sanguisBody(LoreBuilder.hex(HexColors.SANGUIS)
                .flavor("A clot that never dried. It remembers every throat.")
                .note("Infuse onto a weapon in an anvil", "to forge the Bloodletter.")).build();
    }

    public static List<Component> sanguisBlade() {
        return sanguisBody(LoreBuilder.hex(HexColors.SANGUIS)
                .flavor("It only knows how to take.")).build();
    }

    // ============================ Lux ============================

    private static LoreBuilder luxBody(LoreBuilder b) {
        return b
                .ability("Sunlance", Trigger.SWAP_HANDS, cd("lux", "sunlance", LuxHexListener.SUNLANCE_COOLDOWN_MS),
                        line(gray("A lance of daylight for "), good("3 hearts"), gray(".")),
                        line(gray("Whoever it strikes is "), good("revealed for 8s"), gray(",")),
                        line(gray("however they were hiding. Costs "), good("40 Radiance"), gray(".")))
                .ability("Halo", Trigger.SHIFT_SWAP_HANDS, cd("lux", "halo", LuxHexListener.HALO_COOLDOWN_MS),
                        line(gray("Allies within "), good("8 blocks"), gray(" gain "), good("4 hearts")),
                        line(gray("of absorption. Foes inside it glow for "), good("8s"), gray(".")))
                .ability("Judgement", Trigger.DOUBLE_SNEAK, cd("lux", "judgement", LuxHexListener.JUDGEMENT_COOLDOWN_MS),
                        line(gray("Weigh a foe for "), good("10s"), gray(". Half of all they")),
                        line(gray("deal is returned to them, up to "), good("10 hearts"), gray(".")),
                        line(gray("Kill them first and nothing is owed.")))
                .section("Radiance",
                        line(gray("Fills in bright light, drains in the dark.")),
                        line(gray("Sunlance spends it.")))
                .section("/ Lanternbearer",
                        line(gray("Sneak in the dark to leave lanterns that ")),
                        line(good("ward off spawns"), gray(" and "), good("refuel Radiance"), gray(".")))
                .passives(
                        line(gray("Hostile creatures cannot rise within ")),
                        line(good("24 blocks"), gray(" of you.")),
                        line(gray("Melee sets the undead alight.")),
                        line(gray("A shot at you traces back to the shooter.")))
                .curse(
                        line(bad("Nothing can make you unseen.")),
                        line(bad("In darkness your blade is dulled: ")),
                        line(bad("-1.5 hearts"), gray(" on every melee hit.")));
    }

    public static List<Component> luxItem() {
        return luxBody(LoreBuilder.hex(HexColors.LUX)
                .flavor("It was forged at the first sunrise, and it has never let a sunrise pass unseen.")
                .note("Infuse onto a sword in an anvil", "to forge the Dawnbreaker.")).build();
    }

    public static List<Component> luxBlade() {
        return luxBody(LoreBuilder.hex(HexColors.LUX)
                .flavor("Nothing hides from the dawn.")).build();
    }

    // ============================ Vorax ============================

    private static LoreBuilder voraxBody(LoreBuilder b) {
        return b
                .ability("Feed", Trigger.SHIFT_SWAP_HANDS, cd("vorax", "feed", VoraxHexListener.FEED_COOLDOWN_MS),
                        line(gray("Swallows up to a "), good("stack"), gray(" from your")),
                        line(gray("off hand, "), good("128"), gray(" of each kind.")),
                        line(gray("It keeps "), good("three kinds"), gray(" at once. A fourth")),
                        line(gray("digests the oldest away.")))
                .ability("Regurgitate", Trigger.SWAP_HANDS, cd("vorax", "regurgitate", VoraxHexListener.REGURGITATE_COOLDOWN_MS),
                        line(gray("Brings back what it ate: "), good("six")),
                        line(gray("meals, each with its own power.")),
                        line(gray("Use "), good("/maw"), gray(" to see everything")),
                        line(gray("it can eat.")))
                .ability("Gorge", Trigger.DOUBLE_SNEAK, cd("vorax", "gorge", VoraxHexListener.GORGE_COOLDOWN_MS),
                        line(gray("For "), good("6s"), gray(", every hit carries "), good("everything")),
                        line(gray("in the Maw and spends nothing.")),
                        line(bad("It is empty afterwards"), gray(".")))
                .section("The Maw",
                        line(gray("Every hit spends one of each kind stored")),
                        line(gray("and carries what that kind does.")),
                        line(gray("Kills feed it a little back.")),
                        line(gray("Use "), good("/maw stomach"), gray(" to look inside.")))
                .section("/ Compost",
                        line(gray("Seeds and scraps you pick up become")),
                        line(gray("bone meal.")))
                .passives(
                        line(gray("What it has eaten is written on the axe,")),
                        line(gray("so it travels with the weapon.")))
                .curse(
                        line(bad("Leave it empty too long"), gray(" and it eats a")),
                        line(gray("stack of your stone or dirt. With none,")),
                        line(bad("it eats you"), gray(". It warns you first.")));
    }

    public static List<Component> voraxItem() {
        return voraxBody(LoreBuilder.hex(HexColors.VORAX)
                .flavor("It was hungry before it was forged. It has not stopped since.")
                .note("Infuse onto an axe in an anvil", "to forge The Maw.")).build();
    }

    public static List<Component> voraxBlade() {
        return voraxBody(LoreBuilder.hex(HexColors.VORAX)
                .flavor("It was hungry before it was forged. It has not stopped since.")).build();
    }

    // ============================ Persona ============================

    private static LoreBuilder personaBody(LoreBuilder b) {
        return b
                .section("Masks",
                        line(gray("Press "), good("F"), gray(" to change face: Tragedy,")),
                        line(gray("Comedy, Silence, and round again.")),
                        line(gray("Each face answers your two inputs")),
                        line(gray("differently. Everyone can see which")),
                        line(gray("one you are wearing.")))
                .ability("Lament", Trigger.SHIFT_SWAP_HANDS, cd("persona", "lament", PersonaHexListener.LAMENT_COOLDOWN_MS),
                        line(gray("Tragedy. Your next blow within "), good("6s")),
                        line(gray("strikes for "), good("+50%"), gray(".")),
                        line(bad("A quarter of what you deal"), gray(" comes")),
                        line(gray("back out of you.")))
                .ability("Final Act", Trigger.DOUBLE_SNEAK, cd("persona", "final_act", PersonaHexListener.FINAL_ACT_COOLDOWN_MS),
                        line(gray("Tragedy. Only below "), good("3 hearts"), gray(".")),
                        line(gray("For "), good("5s"), gray(", melee returns "), good("30%")),
                        line(gray("of its damage as health.")))
                .ability("Pratfall", Trigger.SHIFT_SWAP_HANDS, cd("persona", "pratfall", PersonaHexListener.PRATFALL_COOLDOWN_MS),
                        line(gray("Comedy. Trade places with whoever")),
                        line(gray("you are looking at within "), good("12")),
                        line(gray("blocks, and turn you both around.")))
                .ability("Punchline", Trigger.DOUBLE_SNEAK, cd("persona", "punchline", PersonaHexListener.PUNCHLINE_COOLDOWN_MS),
                        line(gray("Comedy. Mark a target within "), good("16"), gray(".")),
                        line(gray("Their next hex ability costs them")),
                        line(good("5s"), gray(" more. If they carry no hex,")),
                        line(gray("they are slowed instead.")))
                .ability("Hush", Trigger.SHIFT_SWAP_HANDS, cd("persona", "hush", PersonaHexListener.HUSH_COOLDOWN_MS),
                        line(gray("Silence. A "), good("4 block"), gray(" quiet at your")),
                        line(gray("feet for "), good("3s"), gray(". No enemy inside it")),
                        line(gray("can cast anything, and the attempt")),
                        line(gray("costs them nothing.")))
                .ability("Stillness", Trigger.DOUBLE_SNEAK, cd("persona", "stillness", PersonaHexListener.STILLNESS_COOLDOWN_MS),
                        line(gray("Silence. For "), good("1s"), gray(", nothing")),
                        line(gray("touches you, and anyone who swings")),
                        line(gray("is thrown back.")))
                .section("Applause",
                        line(gray("Landing hits fills it. Change face")),
                        line(gray("with "), good("30"), gray(" or more and the change")),
                        line(gray("itself becomes a move: a certain")),
                        line(gray("crit, a mend, speed, a guard, an")),
                        line(gray("armour pierce, or a cleanse.")))
                .section("/ Costume Box",
                        line(gray("Sneak and right-click out of combat")),
                        line(gray("to keep "), good("3 sets"), gray(" of armour on the")),
                        line(gray("blade. Clicking a set trades it for")),
                        line(gray("what you have on.")))
                .passives(
                        line(gray("Tragedy: "), good("+10%"), gray(" damage dealt and")),
                        line(bad("+10%"), gray(" taken.")),
                        line(gray("Comedy: "), good("Speed I"), gray(".")),
                        line(gray("Silence: "), good("+2 armour"), gray(" and footing.")))
                .curse(
                        line(bad("Wear one face for a minute"), gray(" and it")),
                        line(gray("sets. You keep it for "), bad("20s"), gray(" more,")),
                        line(gray("whatever the fight needs.")));
    }

    public static List<Component> personaItem() {
        return personaBody(LoreBuilder.hex(HexColors.PERSONA)
                .flavor("Every face it gives you is true. That is the problem.")
                .note("Infuse onto a sword in an anvil", "to forge The Masks.")).build();
    }

    public static List<Component> personaBlade() {
        return personaBody(LoreBuilder.hex(HexColors.PERSONA)
                .flavor("Every face it gives you is true. That is the problem.")).build();
    }

    // ============================ Augurium ============================

    private static LoreBuilder auguriumBody(LoreBuilder b) {
        return b
                .ability("Shadow Daggers", Trigger.SWAP_HANDS, cd("augurium", "shadow_daggers", AuguriumHexListener.SHADOW_DAGGERS_COOLDOWN_MS),
                        line(gray("Hurl "), good("three"), gray(" blades that "), good("hunt"), gray(",")),
                        line(gray("slowing and blinding. "), good("All")),
                        line(good("three"), gray(" in one foe deal "), good("2.5")),
                        line(good("hearts"), gray(" "), good("through armour"), gray(".")))
                .ability("Hubris", Trigger.SHIFT_SWAP_HANDS, cd("augurium", "hubris", AuguriumHexListener.HUBRIS_COOLDOWN_MS),
                        line(gray("Mark a foe for "), good("20s"), gray(". Their next")),
                        line(gray("ability or golden apple deals")),
                        line(good("3 hearts"), gray(" to them instead.")),
                        line(gray("They will know.")))
                .ability("Doom", Trigger.SHIFT_DOUBLE_LEFT_CLICK, cd("augurium", "doom", AuguriumHexListener.DOOM_COOLDOWN_MS),
                        line(gray("Bind a foe's fate to yours for")),
                        line(good("60s"), gray(". "), bad("If you die, they die"), gray(".")),
                        line(gray("Distance will not save them,")),
                        line(gray("and neither will leaving.")))
                .passives(
                        line(gray("Foes you have slowed, blinded or")),
                        line(gray("marked take "), good("10%"), gray(" more damage")),
                        line(gray("from "), good("every source"), gray(", not just you.")))
                .curse(
                        line(bad("While you carry it"), gray(", wind")),
                        line(gray("charges "), bad("will not answer you"), gray(".")));
    }

    public static List<Component> auguriumItem() {
        return auguriumBody(LoreBuilder.hex(HexColors.AUGURIUM)
                .flavor("It has already seen how this ends. It is only waiting for you to agree.")
                .note("Infuse onto a sword in an anvil", "to forge The Omen.")).build();
    }

    public static List<Component> auguriumBlade() {
        return auguriumBody(LoreBuilder.hex(HexColors.AUGURIUM)
                .flavor("It has already seen how this ends. It is only waiting for you to agree."))
                .build();
    }

    // ============================ Hasta ============================

    private static LoreBuilder hastaBody(LoreBuilder b) {
        return b
                .ability("Bank", Trigger.SWAP_HANDS, cd("hasta", "bank", HastaHexListener.BANK_COOLDOWN_MS),
                        line(gray("Press once while moving to hold your")),
                        line(gray("speed. Press again within "), good("10s"), gray(" to")),
                        line(gray("spend it where you look.")),
                        line(gray("The faster you were, the further you")),
                        line(gray("go. No fall damage for "), good("3s"), gray(" after.")))
                .ability("Harpoon", Trigger.SHIFT_SWAP_HANDS, cd("hasta", "harpoon", HastaHexListener.HARPOON_COOLDOWN_MS),
                        line(gray("Hook a foe up to "), good("24 blocks"), gray(" away")),
                        line(gray("and drag them onto your point for")),
                        line(good("2.5 hearts"), gray(". Riders are thrown off.")),
                        line(gray("A miss gives half the wait back.")))
                .ability("Skewer", Trigger.DOUBLE_SNEAK, cd("hasta", "skewer", HastaHexListener.SKEWER_COOLDOWN_MS),
                        line(gray("One thrust runs through everything")),
                        line(gray("in a "), good("6 block"), gray(" line, up to "), good("4 foes"), gray(",")),
                        line(gray("for "), good("3 hearts"), gray(" each.")),
                        line(gray("A wall stops it.")))
                .curse(
                        line(bad("Stand still for 3s"), gray(" and you lose")),
                        line(bad("2 armour"), gray(" until you move again.")));
    }

    public static List<Component> hastaItem() {
        return hastaBody(LoreBuilder.hex(HexColors.HASTA)
                .flavor("It was never meant to be held still.")
                .note("Infuse onto a spear in an anvil", "to forge The Lance.")).build();
    }

    public static List<Component> hastaBlade() {
        return hastaBody(LoreBuilder.hex(HexColors.HASTA)
                .flavor("It was never meant to be held still.",
                        "Close the distance. Then close it again.")).build();
    }

    // ============================ Aegis ============================

    private static LoreBuilder aegisBody(LoreBuilder b) {
        return b
                .section("Bulwark",
                        line(gray("Damage your shield actually stops")),
                        line(gray("charges it. Every ability below needs")),
                        line(good("the shield raised"), gray(".")),
                        line(gray("It drains if you stop blocking.")))
                .ability("Plant", Trigger.SWAP_HANDS, cd("aegis", "plant", AegisHexListener.PLANT_COOLDOWN_MS),
                        line(gray("Sets a wall "), good("3 wide"), gray(" two blocks")),
                        line(gray("ahead for "), good("10s"), gray(", or until it has")),
                        line(gray("soaked "), good("20 hearts"), gray(" of punishment.")),
                        line(gray("Only ever fills empty air.")))
                .ability("Release", Trigger.SHIFT_SWAP_HANDS, cd("aegis", "release", AegisHexListener.RELEASE_COOLDOWN_MS),
                        line(gray("Spends the whole charge in a "), good("60")),
                        line(gray("degree arc "), good("6 blocks"), gray(" deep, up to")),
                        line(good("7 hearts"), gray(" and a hard shove.")),
                        line(bad("Needs 30 charge"), gray(" to fire.")))
                .ability("Taunt", Trigger.DOUBLE_SNEAK, cd("aegis", "taunt", AegisHexListener.TAUNT_COOLDOWN_MS),
                        line(gray("For "), good("5s"), gray(", every hostile within")),
                        line(good("12"), gray(" turns on you, and foes within")),
                        line(good("8"), gray(" hit "), good("30%"), gray(" softer at anyone")),
                        line(gray("who is not you.")))
                .section("/ Shieldwall",
                        line(gray("An axe only puts your guard down")),
                        line(gray("for "), good("2s"), gray(" instead of five.")),
                        line(gray("The shield never wears out.")))
                .passives(
                        line(gray("Held in "), good("either hand"), gray(", so it rides")),
                        line(gray("beside another hex.")),
                        line(gray("While blocking: nothing moves you,")),
                        line(gray("and allies "), good("behind"), gray(" you take "), good("30%")),
                        line(gray("less from arrows.")))
                .curse(
                        line(bad("Carrying it costs you 20%"), gray(" of your")),
                        line(gray("melee damage, raised or not.")));
    }

    public static List<Component> aegisItem() {
        return aegisBody(LoreBuilder.hex(HexColors.AEGIS)
                .flavor("It has stood in front of better men than you. It will stand in front of you too.")
                .note("Infuse onto a shield in an anvil", "to forge The Bulwark.")).build();
    }

    public static List<Component> aegisBlade() {
        return aegisBody(LoreBuilder.hex(HexColors.AEGIS)
                .flavor("It has stood in front of better men than you. It will stand in front of you too.")).build();
    }

    // ============================ Vinculum ============================

    private static LoreBuilder vinculumBody(LoreBuilder b) {
        return b
                .section("The Bond",
                        line(gray("Bind yourself to one ally, at ")),
                        line(good("any distance"), gray(". Sneak and right-click")),
                        line(gray("them, or "), good("/hexpact invite"), gray(".")),
                        line(gray("They choose. Only you need the")),
                        line(gray("sword. It holds through death,")),
                        line(gray("restart and every dimension.")))
                .ability("Swap", Trigger.SWAP_HANDS, cd("vinculum", "swap", VinculumHexListener.SWAP_COOLDOWN_MS),
                        line(gray("Trade places with your partner,")),
                        line(good("wherever they are"), gray(". Both of")),
                        line(gray("you land braced for a moment.")))
                .ability("Transfusion", Trigger.SHIFT_SWAP_HANDS, cd("vinculum", "transfusion", VinculumHexListener.TRANSFUSION_COOLDOWN_MS),
                        line(gray("Take your partner's blessings and")),
                        line(gray("wear them "), good("one level stronger")),
                        line(gray("for "), good("30s"), gray(". They lose them.")),
                        line(gray("Afflictions are left where they are.")))
                .ability("Last Stand", Trigger.DOUBLE_SNEAK, cd("vinculum", "last_stand", VinculumHexListener.LAST_STAND_COOLDOWN_MS),
                        line(gray("For "), good("6s"), gray(", whatever either of you")),
                        line(gray("takes is "), bad("split evenly"), gray(" between you.")),
                        line(gray("It ends if you are parted.")))
                .ability("Hearth", Trigger.SHIFT_RIGHT_CLICK, cd("vinculum", "hearth", VinculumHexListener.HEARTH_COOLDOWN_MS),
                        line(gray("Looking at nothing, stand still for")),
                        line(good("5s"), gray(" and the pact walks you to them,")),
                        line(gray("wherever they are.")),
                        line(bad("A hit or a step ends it"), gray(".")))
                .section("Borrowed",
                        line(gray("While bonded, you share your")),
                        line(gray("partner's "), good("hex passives"), gray(", in full.")),
                        line(gray("They change when they do. Their")),
                        line(gray("abilities stay theirs.")))
                .passives(
                        line(gray("Within "), good("12"), gray(" blocks of each other,")),
                        line(gray("you both strike "), good("10%"), gray(" harder.")),
                        line(gray("A bearing and a distance to them")),
                        line(gray("sits on your bar.")))
                .curse(
                        line(bad("When your partner dies"), gray(", you lose")),
                        line(bad("1 heart"), gray(" for "), bad("30 minutes"), gray(".")),
                        line(gray("It does not forget when you leave.")),
                        line(gray("The pact itself holds.")));
    }

    public static List<Component> vinculumItem() {
        return vinculumBody(LoreBuilder.hex(HexColors.VINCULUM)
                .flavor("Two hands, one grip. It will not let go first.")
                .note("Infuse onto a sword in an anvil", "to forge The Pact.")).build();
    }

    public static List<Component> vinculumBlade() {
        return vinculumBody(LoreBuilder.hex(HexColors.VINCULUM)
                .flavor("Two hands, one grip. It will not let go first.")).build();
    }

    // ============================ Speculum ============================

    private static LoreBuilder speculumBody(LoreBuilder b) {
        return b
                .ability("Reflect", Trigger.SWAP_HANDS, cd("speculum", "reflect", SpeculumHexListener.REFLECT_COOLDOWN_MS),
                        line(gray("Guard for "), good("1.2s"), gray(". The first blow to land")),
                        line(gray("is sent back whole: a swing, an arrow,")),
                        line(gray("or another hex's own power.")))
                .ability("Mimic", Trigger.DOUBLE_SNEAK, cd("speculum", "mimic", SpeculumHexListener.MIMIC_COOLDOWN_MS),
                        line(gray("Do what the nearest foe within "), good("32")),
                        line(gray("just did, at once and at "), good("full strength"), gray(".")),
                        line(gray("Their cooldown is their own.")))
                .ability("Doppelganger", Trigger.SHIFT_SWAP_HANDS, cd("speculum", "doppelganger", SpeculumHexListener.DOPPELGANGER_COOLDOWN_MS),
                        line(gray("A reflection in your skin and gear")),
                        line(gray("hunts your foes for "), good("30s"), gray(" at "), good("60%")),
                        line(gray("of your strength. Its kills are yours.")),
                        line(gray("You fade for "), good("3s"), gray(" as it leaves.")))
                .section("/ Pocket Mirror",
                        line(good("/pm"), gray(" takes you home after a "), good("60s"), gray(" cast")),
                        line(gray("within "), good("3000"), gray(" blocks. Trusted allies")),
                        line(gray("standing on you come too.")),
                        line(bad("Struck by a player"), gray(", the glass cracks:")),
                        line(gray("you stay marked for "), bad("3 minutes"), gray(".")))
                .passives(
                        line(gray("Every "), good("fourth arrow"), gray(" that hits you is")),
                        line(gray("answered with one of its own.")))
                .curse(
                        line(bad("One blow of 6 hearts cracks the glass"), gray(":")),
                        line(gray("every ability locks for "), bad("20s"), gray(" and")),
                        line(gray("anything held is lost.")));
    }

    public static List<Component> speculumItem() {
        return speculumBody(LoreBuilder.hex(HexColors.SPECULUM)
                .flavor("It has never once shown its wielder's true face.")
                .note("Infuse onto a sword in an anvil", "to forge Mirrorglass.")).build();
    }

    public static List<Component> speculumBlade() {
        return speculumBody(LoreBuilder.hex(HexColors.SPECULUM)
                .flavor("It has never once shown its wielder's true face.")).build();
    }

    // ============================ Pallor ============================

    private static LoreBuilder pallorBody(LoreBuilder b) {
        return b
                .ability("Rootbound", Trigger.SWAP_HANDS, cd("pallor", "rootbound", PallorHexListener.ROOTBOUND_COOLDOWN_MS),
                        line(gray("Pale roots hold a foe for "), good("3s"), gray(".")),
                        line(gray("Every blow "), good("you"), gray(" land adds "), good("1s"), gray(",")),
                        line(gray("up to "), good("five"), gray(", so "), good("8s"), gray(" in all.")))
                .ability("Resin Heart", Trigger.SHIFT_SWAP_HANDS, cd("pallor", "resin_heart", PallorHexListener.RESIN_HEART_COOLDOWN_MS),
                        line(gray("Grow a heart over "), good("25s"), gray(": take no")),
                        line(gray("hit, land none, cast nothing, and")),
                        line(gray("stand still. For "), good("2m"), gray(" after, the")),
                        line(gray("blow that would kill you sends you")),
                        line(gray("to it at "), good("4 hearts"), gray(" instead.")))
                .ability("Stare-down", Trigger.DOUBLE_SNEAK, cd("pallor", "stare_down", PallorHexListener.STARE_DOWN_COOLDOWN_MS),
                        line(gray("Lock eyes for up to "), good("10s"), gray(".")),
                        line(bad("Neither of you can move"), gray(", and")),
                        line(gray("both take "), good("half damage"), gray(".")),
                        line(gray("Look away to end it.")))
                .section("/ Pale Grove",
                        line(gray("Right-click a pale oak sapling to grow it.")),
                        line(gray("On pale moss your steps make no sound")),
                        line(gray("that sculk can hear.")))
                .passives(
                        line(good("Hostile mobs cannot see you"), gray(",")),
                        line(gray("and your potion effects show")),
                        line(good("no particles"), gray(" at all.")))
                .curse(
                        line(bad("Being watched slows you"), gray(". Unseen,")),
                        line(gray("or "), good("invisible"), gray(", you gain "), good("Speed II"), gray(".")));
    }

    public static List<Component> pallorItem() {
        return pallorBody(LoreBuilder.hex(HexColors.PALLOR)
                .flavor("It moves only when no one is watching. Neither, now, do you.")
                .note("Infuse onto an axe in an anvil", "to forge the Heart of the Creaking.")).build();
    }

    public static List<Component> pallorBlade() {
        return pallorBody(LoreBuilder.hex(HexColors.PALLOR)
                .flavor("It moves only when no one is watching. Neither, now, do you.")).build();
    }

    // ============================ Aurum ============================

    /**
     * Avarice's tooltip, deliberately terse.
     *
     * <p>Every figure is read from {@code hexes.aurum.abilities.*} rather than written out, so a
     * retuned cost or duration cannot leave the lore quoting the old one. The two exceptions are
     * Jackpot's payouts: {@code stake * 2} on a triple and {@code stake / 2} on a pair are literals
     * in {@code AurumHexListener}, not config keys, so there is nothing to read.
     *
     * <p>Lines are kept under roughly forty characters because the tooltip has to fit a 1080p
     * screen at GUI scale 3 with the ability headers and blank separators between blocks. Edge
     * cases belong in {@code /hexes}, not here.
     */
    private static LoreBuilder aurumBody(LoreBuilder b) {
        String pelletHeart = hearts(d("aurum", "fistful", "pellet-damage", 1.0));
        String fistfulCap = hearts(n("aurum", "fistful", "max-pellets-per-target", 8)
                * d("aurum", "fistful", "pellet-damage", 1.0));

        return b
                .ability("Midas Touch", Trigger.SWAP_HANDS, cd("aurum", "midas_touch", AurumHexListener.MIDAS_COOLDOWN_MS),
                        line(gray("Hit one foe "), good(String.valueOf(n("aurum", "midas_touch", "hits", 3))),
                                gray(" times to gild them")),
                        line(gray("for "), good(n("aurum", "midas_touch", "gilded-seconds", 3) + "s"),
                                gray(": slowed, take "), good("+" + pct("aurum", "midas_touch", "damage-taken-bonus", 0.25)),
                                gray(" damage.")),
                        line(gray("Costs "), good(n("aurum", "midas_touch", "coin-cost", 10) + " Coin"), gray(".")))
                .ability("Fistful of Gold", Trigger.SHIFT_SWAP_HANDS, cd("aurum", "fistful", AurumHexListener.FISTFUL_COOLDOWN_MS),
                        line(gray("Fire up to "), good(n("aurum", "fistful", "max-coins", 20) + " Coin"), gray(" as shot.")),
                        line(good(pelletHeart + " heart"), gray(" each, max "), good(fistfulCap + " hearts"),
                                gray(" a foe.")),
                        line(good(pct("aurum", "fistful", "return-fraction", 0.5)),
                                gray(" of the coins drop back for you.")))
                .ability("Repossess", Trigger.SHIFT_HIT, cd("aurum", "repossess", AurumHexListener.REPOSSESS_COOLDOWN_MS),
                        line(gray("Lock a foe's hand for "), good(secs("aurum", "repossess", "duration-ticks", 80) + "s"),
                                gray(".")),
                        line(gray("They can't hit, shoot, or use items.")))
                .ability("Jackpot", Trigger.DOUBLE_SNEAK, cd("aurum", "jackpot", AurumHexListener.JACKPOT_COOLDOWN_MS),
                        line(gray("Bet all your Coin on a spin.")),
                        line(good("Triple"), gray(": "), good(hearts(d("aurum", "jackpot", "blast-damage", 8.0)) + " heart"),
                                gray(" blast, "), good("2x"), gray(" back.")),
                        line(good("Pair"), gray(": Strength + Speed, "), good("half"), gray(" back.")),
                        line(gray("Miss: you lose it all.")))
                .section("Coin",
                        line(gray("Earned by hitting and killing.")),
                        line(good("Grows"), gray(" while you're out of combat.")),
                        line(gray("Lost hearts "), bad("drop coins"), gray(" (yours for "),
                                good(n("aurum", "spill", "reclaim-seconds", 10) + "s"), gray(").")))
                .passives(
                        line(good("Gold armour"), gray(": tougher, and "),
                                good("+" + pct("aurum", "gilded", "coin-gain-per-piece", 0.25) + " Coin"), gray(".")),
                        line(gray("Piglins won't attack you.")))
                .curse(
                        line(bad("More Coin = slower."), gray(" Up to "),
                                bad("-" + pct("aurum", "weighed_down", "max-slow", 0.15) + " speed"), gray(".")),
                        line(gray("Can't be put in an ender chest.")));
    }

    public static List<Component> aurumItem() {
        return aurumBody(LoreBuilder.hex(HexColors.AURUM)
                .flavor("It was never its first owner's, and it will never be its last's.")
                .note("Infuse onto a sword in an anvil", "to forge Avarice.")).build();
    }

    public static List<Component> aurumBlade() {
        return aurumBody(LoreBuilder.hex(HexColors.AURUM)
                .flavor("Fortune favours the bold, and robs the careful.")).build();
    }

    // ============================ Tempus ============================

    private static LoreBuilder tempusBody(LoreBuilder b) {
        return b
                .ability("Rewind", Trigger.SWAP_HANDS, cd("tempus", "rewind", TempusHexListener.REWIND_COOLDOWN_MS),
                        line(gray("Return to where you stood "), good("5s"), gray(" ago,")),
                        line(gray("with the health and the flames you had then.")),
                        line(bad("Even if you were worse off"), gray(".")))
                .ability("Stasis", Trigger.SHIFT_HIT, cd("tempus", "stasis", TempusHexListener.STASIS_COOLDOWN_MS),
                        line(gray("Hold a foe still for "), good("3s"), gray(". They cannot")),
                        line(gray("move, strike, shoot, or be harmed.")),
                        line(gray("On release they take "), good("70%"), gray(" of all they")),
                        line(gray("were spared, up to "), good("12 hearts"), gray(".")))
                .ability("Quicken / Dilate", Trigger.DOUBLE_SNEAK, cd("tempus", "time_aura", TempusHexListener.TIME_AURA_COOLDOWN_MS),
                        line(gray("Alternates each cast, for "), good("12s"), gray(" within "), good("6 blocks"), gray(".")),
                        line(gray("Quicken: allies gain "), good("Haste II"), gray(".")),
                        line(gray("Dilate: foes are slowed and tire.")))
                .section("/ Clockwork",
                        line(gray("Nearby brewing stands run twice as fast,")),
                        line(gray("and young animals grow quicker.")))
                .passives(
                        line(gray("Every "), good("other"), gray(" hex ability you use comes")),
                        line(gray("back "), good("10% sooner"), gray(".")))
                .curse(
                        line(bad("Each Rewind costs a heart"), gray(" for "), good("5m"), gray(",")),
                        line(gray("stacking to "), bad("5"), gray(". The debt survives logout.")));
    }

    public static List<Component> tempusItem() {
        return tempusBody(LoreBuilder.hex(HexColors.TEMPUS)
                .flavor("Every second it gives back, it keeps a second for itself.")
                .note("Infuse onto a sword in an anvil", "to forge the Hourglass Edge.")).build();
    }

    public static List<Component> tempusBlade() {
        return tempusBody(LoreBuilder.hex(HexColors.TEMPUS)
                .flavor("Every second it gives back, it keeps a second for itself.")).build();
    }

    // ============================ Gravitas ============================

    private static LoreBuilder gravitasBody(LoreBuilder b) {
        return b
                .ability("Gravity Well", Trigger.SWAP_HANDS, cd("gravitas", "gravity_well", GravitasHexListener.WELL_COOLDOWN_MS),
                        line(gray("Throw a lodestone: a "),
                                good(n("gravitas", "gravity_well", "radius", 4) + "-block"),
                                gray(" field")),
                        line(gray("for "),
                                good(n("gravitas", "gravity_well", "duration-seconds", 5) + "s"),
                                gray(". Arrows inside drop.")),
                        line(gray("Foes slow, can't jump, "), good("+1 Weight"), gray("/s.")))
                .ability("Meteor", Trigger.SHIFT_SWAP_HANDS, cd("gravitas", "meteor", GravitasHexListener.METEOR_COOLDOWN_MS),
                        line(gray("Leap up, then slam where you aim")),
                        line(gray("(up to "),
                                good(n("gravitas", "meteor", "max-range", 12) + " blocks"),
                                gray(").")),
                        line(gray("Hits harder for fall height and Mass.")),
                        line(gray("Adds "), good("2 Weight"), gray(". "),
                                good("No fall damage"), gray(".")))
                .ability("Crush", Trigger.SHIFT_HIT, cd("gravitas", "crush", GravitasHexListener.CRUSH_COOLDOWN_MS),
                        line(gray("Add "),
                                good(n("gravitas", "crush", "weight-applied", 3) + " Weight"),
                                gray(" and drag them down.")),
                        line(gray("Airborne foes take "),
                                good(hearts(d("gravitas", "crush", "airborne-damage", 4.0)) + " hearts"),
                                gray(".")))
                .section("Mass",
                        line(gray("Builds from falling, hits, smashes.")),
                        line(gray("Makes smashes heavier. Fades idle.")))
                .section("Weight",
                        line(gray("Your hits stack it. At "),
                                good(String.valueOf(n("gravitas", "weight", "grounded-at", 5))),
                                gray(", they're")),
                        line(bad("Grounded"), gray(" for "),
                                good(n("gravitas", "weight", "grounded-seconds", 4) + "s"),
                                gray(": no jumping,")),
                        line(gray("sprinting, gliding or pearls.")),
                        line(gray("Next smash on them: "),
                                good("+" + hearts(d("gravitas", "weight", "grounded-smash-bonus", 6.0)) + " hearts"),
                                gray(".")))
                .passives(
                        line(gray("Knockback resistance.")),
                        line(gray("Smashes pull foes in ("),
                                good(n("gravitas", "passives", "pull-cost", 25) + " Mass"),
                                gray(").")),
                        line(gray("Mine faster while held.")))
                .curse(
                        line(gray("While held: "), bad("no gliding"), gray(", and you")),
                        line(bad("sink"), gray(" in water.")));
    }

    public static List<Component> gravitasItem() {
        return gravitasBody(LoreBuilder.hex(HexColors.GRAVITAS)
                .flavor("It remembers every height it has ever been dropped from.")
                .note("Infuse onto a mace in an anvil", "to forge The Lodestone.")).build();
    }

    public static List<Component> gravitasBlade() {
        return gravitasBody(LoreBuilder.hex(HexColors.GRAVITAS)
                .flavor("What falls with it does not get up.")).build();
    }

    // ============================ Aranea ============================

    private static LoreBuilder araneaBody(LoreBuilder b) {
        return b
                .abilityNoCooldown("Mode", Trigger.SWAP_HANDS, -1,
                        line(gray("Cycle the thread: Grappler, Snare,")),
                        line(gray("Silk Step, Infestation.")))
                .section("Grappler",
                        line(gray("Land "), good("three arrows"), gray(" to draw the silk taut.")),
                        line(gray("The next shot pulls you to where it strikes.")),
                        line(gray("A shot that finds nothing "), bad("wastes the thread"), gray(".")))
                .section("Snare",
                        line(gray("The next shot roots a foe in silk for "), good("4s"), gray(".")))
                .section("Silk Step",
                        line(gray("The next shot leaves a mark for "), good("8s"), gray(".")),
                        line(gray("Press F to step to it, momentum and all.")))
                .section("Infestation",
                        line(gray("The next shot hatches "), good("three spiders"), gray(" where it")),
                        line(gray("strikes. They hunt your foes for "), good("30s"), gray(".")))
                .curse(
                        line(gray("Hollow bones. Blows throw you ")),
                        line(bad("far further"), gray(" than they should.")));
    }

    public static List<Component> araneaItem() {
        return araneaBody(LoreBuilder.hex(HexColors.ARANEA)
                .flavor("Something patient spun this, and left.")
                .note("Infuse onto a bow in an anvil", "to forge the Silkstring.")).build();
    }

    public static List<Component> araneaBow() {
        return araneaBody(LoreBuilder.hex(HexColors.ARANEA)
                .flavor("Every strand remembers the pull.")).build();
    }

    // ============================ Incendium ============================

    private static LoreBuilder incendiumBody(LoreBuilder b) {
        return b
                // NOTE: the Cinder figure below is INTENTIONALLY not what the ability does. Fireball
                // applies 2 (see IncendiumHexListener.FIREBALL_CINDER_STACKS); the tooltip claims 3, at
                // the owner's request. Every other number in this file is generated from or matched to
                // the code, so this is the one line that will look like a bug to anyone auditing it.
                // Leave both sides alone unless asked to realign them.
                .ability("Fireball", Trigger.SHIFT_SWAP_HANDS, cd("incendium", "fireball", IncendiumHexListener.FIREBALL_COOLDOWN_MS),
                        line(gray("Hurl a fireball for "), good("2 hearts"), gray(" through armor.")),
                        line(gray("Adds "), good("3 Cinder"), gray(" and a quarter of your Heat.")))
                .ability("Detonate", Trigger.SHIFT_DOUBLE_RIGHT_CLICK, cd("incendium", "detonate", IncendiumHexListener.DETONATE_COOLDOWN_MS),
                        line(gray("Pop all nearby burning foes: ")),
                        line(good("3 Cinder"), gray(" per heart, up to "), good("3.3 hearts"), gray(".")))
                .ability("Meteor Strike", Trigger.SWAP_HANDS, cd("incendium", "meteor_strike", IncendiumHexListener.METEOR_COOLDOWN_MS),
                        line(gray("Requires Wildfire. Call down a meteor onto")),
                        line(gray("your target for "), good("3 hearts"), gray(" plus aftershocks.")))
                .passives(
                        line(gray("Swim through lava instead of sinking.")),
                        line(gray("Immune to fire and lava while held.")),
                        line(gray("Fire hits build Heat and stack Cinder; at max")),
                        line(gray("Heat you enter "), good("Wildfire"), gray(": halved cooldowns.")),
                        line(gray("Ore you break drops smelted.")),
                        line(gray("Nearby furnaces burn without fuel.")))
                .curse(
                        line(gray("Water "), bad("burns you"), gray(" and quenches your Heat.")),
                        line(gray("Rain corrodes your helmet.")));
    }

    public static List<Component> incendiumItem() {
        return incendiumBody(LoreBuilder.hex(HexColors.INCENDIUM)
                .flavor("A captured ember that never cools, hungry for kindling.")
                .note("Infuse onto a weapon in an anvil", "to forge an Incendium Blade.")).build();
    }

    public static List<Component> incendiumBlade() {
        return incendiumBody(LoreBuilder.hex(HexColors.INCENDIUM)
                .flavor("Embers cling to this blade and never die.")).build();
    }
}
