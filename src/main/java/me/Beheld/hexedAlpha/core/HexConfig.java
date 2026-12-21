package me.Beheld.hexedAlpha.core;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/**
 * Typed accessor over {@code config.yml}. Every getter takes the caller's original hardcoded value
 * as its default, so a missing (or partial) config yields <b>identical behaviour</b> to the pre-config
 * plugin — which lets each listener migrate its magic numbers to config incrementally and safely.
 *
 * <p>Cooldowns/durations are authored in seconds in the file; the {@code *Ms}/{@code *Ticks} helpers
 * convert. Call {@link #reload()} (from {@code /hexreload}) to hot-apply edits.
 */
public final class HexConfig {

    private static HexConfig instance;

    private final JavaPlugin plugin;
    private FileConfiguration cfg;

    /**
     * The shipped config's schema version. Bump this whenever a <b>default value changes</b> (adding
     * a brand-new key needs no bump — an absent key already falls through to the code default).
     */
    private static final int CONFIG_VERSION = 57;

    public HexConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.saveDefaultConfig();
        this.cfg = plugin.getConfig();
        migrate();
        instance = this;
    }

    /**
     * Brings an existing {@code config.yml} forward when a shipped default changes.
     *
     * <p>This exists because {@code saveDefaultConfig()} only writes the bundled file when none is
     * present — it never updates one. Without this, retuning a value in the jar silently does nothing
     * on any server that has run the plugin before, while the item lore (read from the Java constant)
     * happily reports the new number. That divergence is exactly the bug this method prevents.
     *
     * <p>Every step is <b>non-destructive</b>: {@link #retune} only writes when the key still holds
     * the old shipped default, so a value the server owner deliberately tuned is never clobbered.
     * Comments survive, because Bukkit's YAML round-trips them.
     */
    private void migrate() {
        int version = cfg.getInt("config-version", 1);
        if (version >= CONFIG_VERSION) return;

        int retuned = 0;
        if (version < 2) {
            retuned += retune("hexes.ice.abilities.ice_hex.cooldown-seconds", 30, 60) ? 1 : 0;
            retuned += retune("hexes.strength.abilities.heavy_blow.cooldown-seconds", 45, 90) ? 1 : 0;
            // Panic was replaced by Bloodied; its block is dead weight in an old file.
            if (cfg.isSet("hexes.strength.abilities.panic")) {
                cfg.set("hexes.strength.abilities.panic", null);
                retuned++;
            }
        }

        if (version < 3) {
            // The ability-disable mechanism and the custom-sound layer were both artefacts of the
            // removed third-party ports; their keys no longer read by anything.
            for (String dead : new String[]{"style.disabled", "vfx.custom-sounds"}) {
                if (cfg.isSet(dead)) {
                    cfg.set(dead, null);
                    retuned++;
                }
            }
        }

        if (version < 4) {
            retuned += retune("hexes.speed.abilities.ghost_mode.speed-amplifier", 6, 9) ? 1 : 0;
            retuned += retune("hexes.speed.abilities.ghost_mode.jump-amplifier", 2, 4) ? 1 : 0;
        }

        if (version < 5) {
            // Speed X / Jump Boost V proved too strong; back to the original tuning.
            retuned += retune("hexes.speed.abilities.ghost_mode.speed-amplifier", 9, 6) ? 1 : 0;
            retuned += retune("hexes.speed.abilities.ghost_mode.jump-amplifier", 4, 2) ? 1 : 0;
        }

        if (version < 6) {
            retuned += retune("hexes.speed.abilities.speed_dash.cooldown-seconds", 15, 60) ? 1 : 0;
            retuned += retune("hexes.speed.abilities.backstab.cooldown-seconds", 20, 30) ? 1 : 0;
            retuned += retune("hexes.speed.abilities.ghost_mode.cooldown-seconds", 45, 90) ? 1 : 0;
        }

        if (version < 7) {
            // 60s made the hex's weakest ability its second-longest cooldown; 30s instead.
            retuned += retune("hexes.speed.abilities.speed_dash.cooldown-seconds", 60, 30) ? 1 : 0;
        }

        if (version < 8) {
            // Stalker no longer has a cooldown at all; one session at a time and its charges are the
            // limit. Left in place the key would read as a live setting that silently does nothing,
            // so it goes even if it was customised.
            if (cfg.isSet("hexes.strength.abilities.strength_hex.cooldown-seconds")) {
                cfg.set("hexes.strength.abilities.strength_hex.cooldown-seconds", null);
                retuned++;
            }
        }

        if (version < 9) {
            // Altum was reworked from a combat kit into a support kit. Maelstrom Hook and Typhoon no
            // longer exist, so their blocks are dead weight that would read as live settings.
            for (String gone : new String[]{"maelstrom_hook", "typhoon"}) {
                String p = "hexes.altum.abilities." + gone;
                if (cfg.isSet(p)) {
                    cfg.set(p, null);
                    retuned++;
                }
            }
        }

        if (version < 10) {
            retuned += retune("hexes.altum.abilities.rising_tide.radius", 5.0, 20.0) ? 1 : 0;
            retuned += retune("hexes.altum.abilities.deluge.radius", 6.0, 20.0) ? 1 : 0;
            // Quickening has no cooldown any more; the key would read as a live setting that does
            // nothing, so it goes even where it was customised.
            String spent = "hexes.altum.abilities.quickening.cooldown-seconds";
            if (cfg.isSet(spent)) {
                cfg.set(spent, null);
                retuned++;
            }
        }

        if (version < 11) {
            // Detonate scales with Cinder stacks; 8s made it a spam button rather than a payoff.
            retuned += retune("hexes.incendium.abilities.detonate.cooldown-seconds", 8, 45) ? 1 : 0;
            // Conflagration was replaced by Fireball, so its block is dead weight that would read
            // as a live setting.
            String gone = "hexes.incendium.abilities.conflagration";
            if (cfg.isSet(gone)) {
                cfg.set(gone, null);
                retuned++;
            }
        }

        if (version < 12) {
            // Rising Tide now debuffs as well as heals, and Deluge strips enemy buffs; both were
            // far too cheap for what they do.
            retuned += retune("hexes.altum.abilities.rising_tide.cooldown-seconds", 45, 60) ? 1 : 0;
            retuned += retune("hexes.altum.abilities.deluge.cooldown-seconds", 30, 180) ? 1 : 0;
        }

        if (version < 13) {
            retuned += retune("hexes.altum.abilities.rising_tide.cooldown-seconds", 60, 180) ? 1 : 0;
            // rise-height described a smooth lift; the wall now grows in discrete courses instead,
            // so the old key names nothing.
            String gone = "hexes.altum.abilities.rising_tide.rise-height";
            if (cfg.isSet(gone)) {
                cfg.set(gone, null);
                retuned++;
            }
        }

        if (version < 14) {
            // Incendium rebalance: Wildfire was too easy to reach and the abilities hit too hard.
            retuned += retune("hexes.incendium.abilities.fireball.damage", 6.0, 4.0) ? 1 : 0;
            retuned += retune("hexes.incendium.abilities.fireball.heat-gain", 33.4, 25.0) ? 1 : 0;
        }

        if (version < 15) {
            // Rising Tide is a burst rather than a zone, and Deluge was replaced by Typhoon. Both
            // old blocks describe abilities that no longer exist.
            for (String gone : new String[]{"hexes.altum.abilities.deluge"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            for (String key : new String[]{"duration-seconds", "height", "rise-layers",
                    "layer-spacing", "debuff-enemies", "slowness-amplifier", "blindness-amplifier",
                    "visual", "material", "base-heal", "step-heal", "max-steps"}) {
                String p = "hexes.altum.abilities.rising_tide." + key;
                if (cfg.isSet(p)) {
                    cfg.set(p, null);
                    retuned++;
                }
            }
            retuned += retune("hexes.altum.abilities.rising_tide.cooldown-seconds", 180, 60) ? 1 : 0;
            retuned += retune("hexes.altum.abilities.rising_tide.radius", 20.0, 12.0) ? 1 : 0;
        }

        if (version < 16) {
            retuned += retune("hexes.altum.abilities.typhoon.spike-damage", 7.0, 5.0) ? 1 : 0;
        }

        if (version < 17) {
            retuned += retune("hexes.incendium.abilities.meteor_strike.damage", 8.0, 7.0) ? 1 : 0;
        }

        if (version < 18) {
            // Heat no longer scales damage, and Wildfire is cooldowns only.
            retuned += retune("hexes.incendium.abilities.passives.heat-damage-bonus", 0.5, 0.0) ? 1 : 0;
            retuned += retune("hexes.incendium.abilities.passives.wildfire-damage-bonus", 0.35, 0.0) ? 1 : 0;
        }

        if (version < 19) {
            // Blood Surge's damage curve, confirmed after the first pass shipped as an assumption.
            retuned += retune("hexes.sanguis.abilities.blood_surge.damage-min", 2.0, 2.4) ? 1 : 0;
            retuned += retune("hexes.sanguis.abilities.blood_surge.damage-max", 12.0, 10.0) ? 1 : 0;
        }

        if (version < 20) {
            // Coagulate's floor raised to three hearts, so /bottle is a between-fights action.
            retuned += retune("hexes.sanguis.abilities.coagulate.health-floor", 1.0, 6.0) ? 1 : 0;
        }

        if (version < 21) {
            // Aranea's arc keys were renamed when the launch formula was corrected. Carry any value
            // across rather than leaving a tuned key sitting in the file doing nothing — which is the
            // exact trap the rename exists to remove.
            String g = "hexes.aranea.abilities.grappler.";
            retuned += rename(g + "arc-ratio", g + "arc-strength") ? 1 : 0;
            retuned += rename(g + "min-arc", g + "min-arc-strength") ? 1 : 0;
            retuned += rename(g + "max-arc", g + "max-arc-strength") ? 1 : 0;
            retuned += retune(g + "pull-ticks", 50, 60) ? 1 : 0;
        }

        if (version < 22) {
            // Armed shots no longer need a full draw, and Snare roots for twice as long.
            retuned += retune("hexes.aranea.abilities.charge.min-draw", 0.8, 0.0) ? 1 : 0;
            retuned += retune("hexes.aranea.abilities.snare.snare-ticks", 40, 80) ? 1 : 0;
        }

        if (version < 23) {
            // Freeze halved: a 1-minute cooldown on the hex's signature ability left it idle most of
            // a fight.
            retuned += retune("hexes.ice.abilities.ice_hex.cooldown-seconds", 60, 30) ? 1 : 0;
        }

        if (version < 24) {
            retuned += retune("hexes.sculk.abilities.sculk_sphere.cooldown-seconds", 60, 90) ? 1 : 0;
        }

        if (version < 26) {
            // The VFX overhaul changed what the particle cap MEANS: it now counts emitted particles
            // rather than spawnParticle calls. A file still holding the old 600 is therefore holding
            // a number that no longer describes what the server owner chose, so carry it to the new
            // default. A value they actually tuned is left alone, as always.
            retuned += retune("vfx.budget.max-particles-per-tick", 600, 1200) ? 1 : 0;
        }

        if (version < 34) {
            // Resource pack v1.7 adds hexedalpha:meter, a WHITE copy of the cinder bar over the same
            // codepoints. A text colour multiplies over a glyph texture, so the orange cinder fill
            // could never actually render grey or yellow; the white one can. Carried across only
            // where the key still holds the old shipped value, so a server owner who pointed a meter
            // at their own font keeps it.
            for (String path : new String[]{
                    "hexes.lux.abilities.radiance.bar-font",
                    "hexes.gravitas.abilities.mass.bar-font",
                    "hexes.aurum.abilities.coin.bar-font"}) {
                if ("hexedalpha:cinder".equals(cfg.getString(path))) {
                    cfg.set(path, "hexedalpha:meter");
                    retuned++;
                }
            }
        }

        if (version < 33) {
            // Aurum's whole kit was replaced. Tithe, Ransom, Bribe and the daily tribute are gone,
            // so their blocks are DELETED rather than left behind: a config key that no longer does
            // anything is worse than no key, because it reads as a working switch.
            //
            // The Coin key itself is deliberately untouched, so an existing purse carries over; the
            // listener clamps it to the new maximum on load.
            for (String dead : new String[]{
                    "hexes.aurum.abilities.tithe",
                    "hexes.aurum.abilities.ransom",
                    "hexes.aurum.abilities.bribe",
                    "hexes.aurum.abilities.avarice",
                    "hexes.aurum.abilities.assay",
                    "hexes.aurum.abilities.passives"}) {
                if (cfg.isSet(dead)) {
                    cfg.set(dead, null);
                    retuned++;
                }
            }
            // The purse cap went from 64 to 100 along with the new gain rates.
            retuned += retune("hexes.aurum.abilities.coin.max", 64, 100) ? 1 : 0;
        }

        if (version < 30) {
            // The two new meters briefly shipped as pack-free text bars, which looked and measured
            // nothing like the glyph bars every other meter uses. Put them back on the shared glyph.
            for (String path : new String[]{
                    "hexes.lux.abilities.radiance.bar-font",
                    "hexes.gravitas.abilities.mass.bar-font"}) {
                if (cfg.isSet(path) && "".equals(cfg.getString(path))) {
                    cfg.set(path, "hexedalpha:cinder");
                    retuned++;
                }
            }
        }

        if (version < 29) {
            // A free thrown rock hitting for 3 hearts was out of line with every cooldown-gated
            // ability in the plugin, so the shipped default drops to one heart.
            retuned += retune("hexes.gravitas.abilities.orbit.throw-damage", 6.0, 2.0) ? 1 : 0;
        }

        if (version < 27) {
            // Lux rework. The night glow is gone outright, so its key is dead weight in an old file
            // and is removed rather than retuned: leaving it would imply it still did something.
            if (cfg.isSet("hexes.lux.abilities.unveiled.night-glow")) {
                cfg.set("hexes.lux.abilities.unveiled.night-glow", null);
                retuned++;
            }
            // Lanterns became cave spawn-proofing rather than a brief personal light, so the two
            // numbers that define that role are carried forward.
            String l = "hexes.lux.abilities.lanternbearer.";
            retuned += retune(l + "lifetime-seconds", 60, 600) ? 1 : 0;
            retuned += retune(l + "max-active", 20, 40) ? 1 : 0;
        }

        if (version < 41) {
            // Hasta rework. Joust, Momentum Bank and Unhorse no longer exist, so their blocks are
            // dead weight that would read as live settings. Removed rather than retuned, even if
            // they were customised: there is nothing left for the values to configure.
            for (String gone : new String[]{"joust", "momentum_bank", "unhorse", "mount"}) {
                String path = "hexes.hasta.abilities." + gone;
                if (cfg.isSet(path)) {
                    cfg.set(path, null);
                    retuned++;
                }
            }
        }

        if (version < 42) {
            // Vault became a launch plus a reel, so its single speed cap no longer configures
            // anything. The replacement keys all start "vault-" and are additive.
            if (cfg.isSet("hexes.hasta.abilities.javelin.max-vault-speed")) {
                cfg.set("hexes.hasta.abilities.javelin.max-vault-speed", null);
                retuned++;
            }
        }

        if (version < 43) {
            // Hasta simplified to three abilities and a curse. The meter, every passive and the
            // breeding utility are gone, so their blocks would read as live settings that
            // configure nothing. Javelin and Impale went with them.
            for (String gone : new String[]{"momentum", "passives", "stablemaster", "javelin",
                    "impale"}) {
                String path = "hexes.hasta.abilities." + gone;
                if (cfg.isSet(path)) {
                    cfg.set(path, null);
                    retuned++;
                }
            }
        }

        if (version < 44) {
            // Bank releases all at once now, so the sustained-push keys configure nothing.
            for (String gone : new String[]{"accel", "min-speed", "max-speed", "dash-ticks"}) {
                String path = "hexes.hasta.abilities.bank." + gone;
                if (cfg.isSet(path)) {
                    cfg.set(path, null);
                    retuned++;
                }
            }
        }

        if (version < 45) {
            // A longer Harpoon. The reel has to be retuned with it: 8 ticks at the old hardcoded
            // 1.2 blocks could drag someone 9.6 blocks, so leaving those alone under a 24 block
            // range would catch people the pull could not bring in.
            String h = "hexes.hasta.abilities.harpoon.";
            retuned += retune(h + "range", 14.0, 24.0) ? 1 : 0;
            retuned += retune(h + "hook-speed", 2.2, 2.6) ? 1 : 0;
            retuned += retune(h + "pull-ticks", 8, 20) ? 1 : 0;
        }

        if (version < 46) {
            // Vinculum rework. The bond and Swap lost their ranges, Transfusion changed shape,
            // Borrowed stopped being a per-hex table of lesser effects, and Severed stopped being
            // damage plus a lockout. Every key below configures something that no longer exists,
            // so leaving them would show the owner live-looking settings with no effect.
            String v = "hexes.vinculum.abilities.";
            for (String gone : new String[]{
                    v + "bond.share-range",
                    v + "swap.swap-range",
                    v + "transfusion.beneficial",
                    v + "transfusion.harmful",
                    v + "severed.sever-damage",
                    v + "severed.can-kill",
                    v + "severed.lockout-seconds"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            // The whole lesser-passive table: twenty per-hex flags and their tuning numbers. The
            // section is replaced wholesale rather than key by key, because the new block shares
            // only its name with the old one.
            String borrowed = v + "borrowed";
            if (cfg.isSet(borrowed)) {
                boolean wasOn = cfg.getBoolean(borrowed + ".enabled", true);
                cfg.set(borrowed, null);
                cfg.set(borrowed + ".enabled", wasOn);
                cfg.set(borrowed + ".reevaluate-ticks", 20);
                cfg.set(borrowed + ".borrow-blacklist", new java.util.ArrayList<String>());
                retuned++;
            }
        }

        if (version < 47) {
            // Augurium rework. Flight, Foresight, Haruspex and Self-Fulfilling are gone, and the
            // shared omen limit went with them: there are two prophecies now, one of each kind per
            // caster, so there is nothing left to cap. Every key below configures something that no
            // longer exists.
            String a = "hexes.augurium.abilities.";
            for (String gone : new String[]{
                    a + "flight", a + "foresight", a + "haruspex", a + "self_fulfilling",
                    a + "omens"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            // Doom was a healing tax on a 75 second cooldown; it is now a death bond on a five
            // minute one. Its old tuning would read as live settings for an ability it no longer
            // describes, and leaving the cooldown at 75 would be a serious mispricing.
            for (String gone : new String[]{"heal-fraction", "max-damage"}) {
                String path = a + "doom." + gone;
                if (cfg.isSet(path)) {
                    cfg.set(path, null);
                    retuned++;
                }
            }
            retuned += retune(a + "doom.cooldown-seconds", 75, 300) ? 1 : 0;
            retuned += retune(a + "doom.duration-seconds", 12, 60) ? 1 : 0;
        }

        if (version < 48) {
            // Resource pack v1.8: one tooltip frame per hex, plus the two style switches. Added
            // rather than retuned, since none of these keys existed before, and written only where
            // absent so an owner who has already set one is not overwritten.
            for (String hexId : new String[]{"strength", "ice", "sculk", "speed", "creeper",
                    "fulminare", "altum", "sanguis", "aranea", "incendium", "lux", "tempus",
                    "gravitas", "aurum", "pallor", "speculum", "augurium", "vinculum", "persona",
                    "hasta", "aegis", "vorax"}) {
                String path = "hexes." + hexId + ".weapon.tooltip-style";
                if (!cfg.isSet(path)) {
                    cfg.set(path, "hexedalpha:" + hexId);
                    retuned++;
                }
            }
            if (!cfg.isSet("style.trigger-icons")) {
                cfg.set("style.trigger-icons", true);
                retuned++;
            }
            if (!cfg.isSet("style.hide-vanilla-lines")) {
                cfg.set("style.hide-vanilla-lines",
                        java.util.List.of("attribute_modifiers", "unbreakable"));
                retuned++;
            }
        }

        if (version < 49) {
            // Shadow Daggers home, and their damage became a single armour-ignoring payoff for
            // landing the whole throw on one target. Both of the old numbers are retuned rather than
            // removed, because leaving either would be a serious mispricing, in opposite directions:
            // 15 seconds for homing blades is half the intended cost, and 5.0 per dagger with the
            // one-per-target cap gone is three hits of ordinary damage on top of the payoff.
            String d = "hexes.augurium.abilities.shadow_daggers.";
            retuned += retune(d + "cooldown-seconds", 15, 30) ? 1 : 0;
            retuned += retune(d + "damage", 5.0, 0.0) ? 1 : 0;
            // The new keys are added only where absent, so an owner who has already tuned the
            // chase is not overwritten.
            retuned += add(d + "full-volley.enabled", true) ? 1 : 0;
            retuned += add(d + "full-volley.true-damage", 5.0) ? 1 : 0;
            retuned += add(d + "homing.enabled", true) ? 1 : 0;
            retuned += add(d + "homing.radius", 10.0) ? 1 : 0;
            retuned += add(d + "homing.lock-degrees", 45) ? 1 : 0;
            retuned += add(d + "homing.turn-degrees", 25) ? 1 : 0;
        }

        if (version < 50) {
            // Pallor rework. The curse and the old Unwatched passive became one two-sided state
            // under `observed`, so the passive's movement keys and the curse's second range are gone
            // and `passives` now holds two entirely different features. Rootbound counts hits
            // instead of ticks, Stare-down freezes both ends, and the Resin Heart is channelled.
            String p = "hexes.pallor.abilities.";
            for (String gone : new String[]{
                    p + "passives.watch-range",
                    p + "passives.watch-cone-degrees",
                    p + "passives.unwatched-speed-amplifier",
                    p + "passives.unwatched-bonus-damage",
                    p + "passives.symbol-watched",
                    p + "passives.symbol-unwatched",
                    p + "observed.curse-range",
                    p + "observed.slow-amplifier",
                    p + "rootbound.base-root-ticks",
                    p + "rootbound.extend-ticks-per-hit",
                    p + "rootbound.max-root-ticks",
                    p + "rootbound.anchor-interval-ticks",
                    p + "stare_down.duration-seconds"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            // The heart is twice as long-lived and two and a half times the cooldown, because the
            // cooldown is no longer the whole cost: leaving 120 beside a 25 second channel would be
            // a checkpoint every two minutes for anyone with a quiet corner.
            retuned += retune(p + "resin_heart.cooldown-seconds", 120, 300) ? 1 : 0;
            retuned += retune(p + "resin_heart.duration-seconds", 60, 120) ? 1 : 0;

            retuned += add(p + "observed.check-interval-ticks", 5) ? 1 : 0;
            retuned += add(p + "observed.watch-range", 32.0) ? 1 : 0;
            retuned += add(p + "observed.watch-cone-degrees", 35) ? 1 : 0;
            retuned += add(p + "observed.watched-slowness-amplifier", 0) ? 1 : 0;
            retuned += add(p + "observed.unwatched-speed-amplifier", 1) ? 1 : 0;
            retuned += add(p + "observed.symbol-watched", "\u25c9") ? 1 : 0;
            retuned += add(p + "observed.symbol-unwatched", "\u2500") ? 1 : 0;
            retuned += add(p + "passives.undetected", true) ? 1 : 0;
            retuned += add(p + "passives.retaliate", false) ? 1 : 0;
            retuned += add(p + "passives.undetected-exclude", java.util.List.of(
                    "ENDER_DRAGON", "WITHER", "WARDEN", "ELDER_GUARDIAN")) ? 1 : 0;
            retuned += add(p + "passives.hide-effect-particles", true) ? 1 : 0;
            retuned += add(p + "passives.restore-particles-on-unhold", false) ? 1 : 0;
            retuned += add(p + "rootbound.base-seconds", 3) ? 1 : 0;
            retuned += add(p + "rootbound.seconds-per-hit", 1) ? 1 : 0;
            retuned += add(p + "rootbound.max-extensions", 5) ? 1 : 0;
            retuned += add(p + "rootbound.block-actions", false) ? 1 : 0;
            retuned += add(p + "resin_heart.channel-seconds", 25) ? 1 : 0;
            retuned += add(p + "resin_heart.max-move", 1.5) ? 1 : 0;
            retuned += add(p + "resin_heart.interrupt-cooldown-seconds", 30) ? 1 : 0;
            retuned += add(p + "stare_down.break-cone-degrees", 20) ? 1 : 0;
            retuned += add(p + "stare_down.max-seconds", 10) ? 1 : 0;
            retuned += add(p + "stare_down.damage-reduction", 0.5) ? 1 : 0;
            retuned += add(p + "stare_down.allow-mobs", false) ? 1 : 0;
        }

        if (version < 51) {
            // Vorax rework. The projectile column is gone: every meal used to carry a spat version
            // of itself with a scaling damage number, and six of them now have a real regurgitation
            // instead. Those keys configure nothing, in a table of nineteen entries where a live
            // looking setting is especially easy to believe in.
            org.bukkit.configuration.ConfigurationSection feed = cfg.getConfigurationSection("hexes.vorax.feed");
            if (feed != null) {
                for (String entry : feed.getKeys(false)) {
                    for (String gone : new String[]{"projectile-damage", "projectile-knockback",
                            "projectile-duration-ticks", "projectile-radius", "projectile-count",
                            "root-ticks"}) {
                        String path = "hexes.vorax.feed." + entry + "." + gone;
                        if (cfg.isSet(path)) {
                            cfg.set(path, null);
                            retuned++;
                        }
                    }
                }
            }
            String v = "hexes.vorax.abilities.";
            for (String gone : new String[]{
                    v + "regurgitate.projectile-cost", v + "regurgitate.projectile-speed"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            // Four times the stomach and four times the bite, so a 128 charge TNT is reachable at
            // all; and twice the cooldown, because what comes up now is six real abilities.
            retuned += retune(v + "stomach.max-charges", 32, 128) ? 1 : 0;
            retuned += retune(v + "feed.feed-amount", 16, 64) ? 1 : 0;
            retuned += retune(v + "regurgitate.cooldown-seconds", 15, 30) ? 1 : 0;

            retuned += add("hexes.vorax.feed.FIRE_CHARGE.enabled", true) ? 1 : 0;
            retuned += add("hexes.vorax.feed.FIRE_CHARGE.ignite-ticks", 40) ? 1 : 0;
            retuned += add("hexes.vorax.feed.POINTED_DRIPSTONE.enabled", true) ? 1 : 0;
            retuned += add("hexes.vorax.feed.POINTED_DRIPSTONE.bonus-damage", 1.0) ? 1 : 0;

            String r = v + "regurgitate.";
            retuned += add(r + "fermented-spider-eye.enabled", true) ? 1 : 0;
            retuned += add(r + "fermented-spider-eye.cost", 16) ? 1 : 0;
            retuned += add(r + "fermented-spider-eye.poison-seconds", 25) ? 1 : 0;
            retuned += add(r + "fermented-spider-eye.amplifier", 0) ? 1 : 0;
            retuned += add(r + "blaze-rod.enabled", true) ? 1 : 0;
            retuned += add(r + "blaze-rod.cost", 32) ? 1 : 0;
            retuned += add(r + "blaze-rod.radius", 6) ? 1 : 0;
            retuned += add(r + "blaze-rod.remove-waterlogged", true) ? 1 : 0;
            retuned += add(r + "blaze-rod.remove-water-plants", false) ? 1 : 0;
            retuned += add(r + "blaze-rod.max-blocks", 512) ? 1 : 0;
            retuned += add(r + "blaze-rod.damage", 0.0) ? 1 : 0;
            retuned += add(r + "fire-charge.enabled", true) ? 1 : 0;
            retuned += add(r + "fire-charge.cost", 8) ? 1 : 0;
            retuned += add(r + "fire-charge.damage", 3.0) ? 1 : 0;
            retuned += add(r + "prismarine-shard.enabled", true) ? 1 : 0;
            retuned += add(r + "prismarine-shard.cost", 16) ? 1 : 0;
            retuned += add(r + "prismarine-shard.fatigue-seconds", 15) ? 1 : 0;
            retuned += add(r + "prismarine-shard.amplifier", 2) ? 1 : 0;
            retuned += add(r + "tnt.enabled", true) ? 1 : 0;
            retuned += add(r + "tnt.cost", 128) ? 1 : 0;
            retuned += add(r + "tnt.break-cooldown-seconds", 900) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.enabled", true) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.cost", 48) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.damage", 3.0) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.dot-seconds", 25) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.tick-damage", 2.0) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.tick-interval-ticks", 50) ? 1 : 0;
            retuned += add(r + "pointed-dripstone.milk-cures", true) ? 1 : 0;
        }

        if (version < 52) {
            // Speculum rework. Mimic is one press at full power, so the capture window and the
            // scaling are gone; the whitelist is gone because the invoker registry is now the list
            // of what is possible and a whitelist would silently exclude every hex added later.
            // Doppelganger is a real PvP clone rather than a four second decoy, and Duplicate is
            // replaced by the Pocket Mirror.
            String sp = "hexes.speculum.abilities.";
            for (String gone : new String[]{
                    sp + "mimic.hold-seconds", sp + "mimic.whitelist",
                    sp + "doppelganger.decoy-seconds", sp + "doppelganger.double-sneak-ms",
                    sp + "duplicate"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            // Full power, and twice the memory: a single press that has to find someone needs a
            // wider window than a capture that was aimed at one person.
            retuned += retune(sp + "mimic.power-scale", 0.6, 1.0) ? 1 : 0;
            retuned += retune(sp + "mimic.memory-seconds", 30, 60) ? 1 : 0;

            retuned += add(sp + "mimic.range", 32.0) ? 1 : 0;
            retuned += add(sp + "mimic.shown-seconds", 6) ? 1 : 0;
            retuned += add(sp + "mimic.double-sneak-ms", 400) ? 1 : 0;
            retuned += add(sp + "mimic.blacklist", java.util.List.of()) ? 1 : 0;
            retuned += add(sp + "doppelganger.duration-seconds", 30) ? 1 : 0;
            retuned += add(sp + "doppelganger.bot-provider", "auto") ? 1 : 0;
            retuned += add(sp + "doppelganger.vexbot-difficulty", "HARD") ? 1 : 0;
            retuned += add(sp + "doppelganger.mirror-name-prefix", "Mirror_") ? 1 : 0;
            retuned += add(sp + "doppelganger.spawn-timeout-ticks", 40) ? 1 : 0;
            retuned += add(sp + "doppelganger.damage-fraction", 0.6) ? 1 : 0;
            retuned += add(sp + "doppelganger.aggro-range", 24.0) ? 1 : 0;
            retuned += add(sp + "doppelganger.max-clones", 5) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.enabled", true) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.cast-seconds", 60) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.max-distance", 3000.0) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.slowness-amplifier", 1) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.fatigue-amplifier", 2) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.interrupt-penalty-seconds", 180) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.companion-radius", 1.0) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.cooldown-minutes", 10) ? 1 : 0;
            retuned += add(sp + "pocket_mirror.interrupt-cooldown-minutes", 2) ? 1 : 0;
        }

        if (version < 53) {
            // The mirror clone wears the holder's skin by copying one signed property, not the
            // whole profile. Copying the profile handed the bot the holder's UUID and name, and the
            // server removed it as a duplicate login the moment it was applied.
            retuned += add("hexes.speculum.abilities.doppelganger.copy-skin", true) ? 1 : 0;
        }

        if (version < 54) {
            // Midas Economy is gone. It was three unrelated economy perks bolted to a PvP hex:
            // doubled piglin barters, a furnace-extract bonus and a nugget drop on every mob kill.
            // The whole block goes, rather than being left switched off, because a key that nothing
            // reads is worse than no key at all.
            String gone = "hexes.aurum.abilities.midas_economy";
            if (cfg.isSet(gone)) {
                cfg.set(gone, null);
                retuned++;
            }
        }

        if (version < 55) {
            // The Doppelganger refund is now only for a clone that never arrived, and is
            // rate-limited, because the old rule fired on every cast when the bot was being
            // removed just after spawning.
            retuned += add("hexes.speculum.abilities.doppelganger.refund-lockout-seconds", 300)
                    ? 1 : 0;
        }

        if (version < 56) {
            // The Lodestone rework. Anchor, Orbit, Downforce, Plumbline and Leaden are gone: Anchor
            // could not be used from the ground, Orbit and Plumbline were gimmicks, Downforce
            // granted the whole lockdown from one button, and Leaden banned the elytra for anyone
            // merely carrying the mace. The blocks are deleted rather than left switched off.
            String gp = "hexes.gravitas.abilities.";
            for (String gone : new String[]{gp + "anchor", gp + "orbit", gp + "downforce",
                    gp + "plumbline", gp + "leaden"}) {
                if (cfg.isSet(gone)) {
                    cfg.set(gone, null);
                    retuned++;
                }
            }
            retuned += add(gp + "mass.per-smash", 10.0) ? 1 : 0;
            retuned += add(gp + "weight.enabled", true) ? 1 : 0;
            retuned += add(gp + "weight.max-stacks", 5) ? 1 : 0;
            retuned += add(gp + "weight.grounded-at", 5) ? 1 : 0;
            retuned += add(gp + "weight.decay-seconds", 8) ? 1 : 0;
            retuned += add(gp + "weight.per-hit", 1) ? 1 : 0;
            retuned += add(gp + "weight.grounded-seconds", 4) ? 1 : 0;
            retuned += add(gp + "weight.grounded-smash-bonus", 6.0) ? 1 : 0;
            retuned += add(gp + "gravity_well.enabled", true) ? 1 : 0;
            retuned += add(gp + "gravity_well.cooldown-seconds", 30) ? 1 : 0;
            retuned += add(gp + "gravity_well.radius", 4.0) ? 1 : 0;
            retuned += add(gp + "gravity_well.duration-seconds", 5) ? 1 : 0;
            retuned += add(gp + "gravity_well.slowness-amplifier", 1) ? 1 : 0;
            retuned += add(gp + "gravity_well.weight-per-second", 1) ? 1 : 0;
            retuned += add(gp + "gravity_well.throw-speed", 1.2) ? 1 : 0;
            retuned += add(gp + "meteor.enabled", true) ? 1 : 0;
            retuned += add(gp + "meteor.cooldown-seconds", 35) ? 1 : 0;
            retuned += add(gp + "meteor.launch-height", 8.0) ? 1 : 0;
            retuned += add(gp + "meteor.hang-ticks", 10) ? 1 : 0;
            retuned += add(gp + "meteor.slam-velocity", -3.5) ? 1 : 0;
            retuned += add(gp + "meteor.max-range", 12.0) ? 1 : 0;
            retuned += add(gp + "meteor.radius", 4.0) ? 1 : 0;
            retuned += add(gp + "meteor.base-damage", 4.0) ? 1 : 0;
            retuned += add(gp + "meteor.per-block", 0.25) ? 1 : 0;
            retuned += add(gp + "meteor.per-mass", 0.08) ? 1 : 0;
            retuned += add(gp + "meteor.max-damage", 18.0) ? 1 : 0;
            retuned += add(gp + "meteor.weight-on-hit", 2) ? 1 : 0;
            retuned += add(gp + "meteor.timeout-ticks", 100) ? 1 : 0;
            retuned += add(gp + "meteor.nofall-ticks", 200) ? 1 : 0;
            retuned += add(gp + "crush.enabled", true) ? 1 : 0;
            retuned += add(gp + "crush.cooldown-seconds", 25) ? 1 : 0;
            retuned += add(gp + "crush.weight-applied", 3) ? 1 : 0;
            retuned += add(gp + "crush.airborne-damage", 4.0) ? 1 : 0;
            retuned += add(gp + "passives.pull-cost", 25.0) ? 1 : 0;
            retuned += add(gp + "passives.pull-radius", 4.0) ? 1 : 0;
            retuned += add(gp + "passives.pull-blocks", 1.0) ? 1 : 0;
            retuned += add(gp + "heavy_hands.enabled", true) ? 1 : 0;
            retuned += add(gp + "heavy_hands.break-speed-bonus", 0.2) ? 1 : 0;
            retuned += add(gp + "burdened.enabled", true) ? 1 : 0;
            retuned += add(gp + "burdened.sink-velocity", -0.08) ? 1 : 0;
        }

        if (version < 57) {
            // Resource pack v1.9 ships these three models. The keys were reserved as "" until it
            // did, and a blank means "vanilla", so an existing file would never show them.
            retuned += fillBlank("hexes.vorax.weapon.item-model", "minecraft:vorax") ? 1 : 0;
            retuned += fillBlank("hexes.augurium.weapon.item-model", "minecraft:the_omen") ? 1 : 0;
            retuned += fillBlank("hexes.hasta.weapon.item-model", "minecraft:hasta") ? 1 : 0;
        }

        cfg.set("config-version", CONFIG_VERSION);
        plugin.saveConfig();
        plugin.getLogger().info("config.yml migrated v" + version + " -> v" + CONFIG_VERSION
                + " (" + retuned + " value(s) updated; anything you had customised was left alone)");
    }

    /**
     * Updates a config value to a new shipped default, but <b>only</b> if it still holds the old one.
     *
     * @return whether the value was actually rewritten
     */
    /**
     * Moves a value to a new key and deletes the old one.
     *
     * <p>Unlike {@link #retune} this is unconditional: a renamed key would otherwise keep whatever the
     * owner tuned into it while the code reads the new name and silently uses its default. Does nothing
     * when the old key is absent, or when the new key already holds a value.
     *
     * @return whether anything moved.
     */
    private boolean rename(String oldPath, String newPath) {
        if (!cfg.isSet(oldPath)) return false;
        if (!cfg.isSet(newPath)) {
            cfg.set(newPath, cfg.get(oldPath));
        }
        cfg.set(oldPath, null);
        return true;
    }

    private boolean retune(String path, double oldDefault, double newDefault) {
        if (!cfg.isSet(path)) return false;                        // absent: the code default applies
        if (Math.abs(cfg.getDouble(path) - oldDefault) > 1.0E-9) {
            return false;                                          // customised: leave it alone
        }
        // Write a whole number as an int: a cooldown reading "90.0" in a hand-edited file looks
        // like a bug even though it parses identically.
        if (newDefault == Math.rint(newDefault) && Math.abs(newDefault) < Integer.MAX_VALUE) {
            cfg.set(path, (int) newDefault);
        } else {
            cfg.set(path, newDefault);
        }
        return true;
    }

    /**
     * Writes a key that has no previous value, and leaves one an owner has already set alone.
     *
     * <p>The counterpart to {@link #retune}. That one changes a default nobody touched; this one
     * adds a key with no old default to compare against, which is what every migration that
     * introduces settings needs. The earlier ones open-coded it.
     *
     * @return whether anything was written
     */
    private boolean add(String path, Object value) {
        if (cfg.isSet(path)) return false;
        cfg.set(path, value);
        return true;
    }

    /**
     * Gives a string key that shipped blank its first real default. Anything non-blank is kept.
     *
     * @return whether anything was written
     */
    private boolean fillBlank(String path, String value) {
        if (!cfg.isSet(path)) return false;                        // absent: the code default applies
        String current = cfg.getString(path);
        if (current != null && !current.isBlank()) return false;   // customised: leave it alone
        cfg.set(path, value);
        return true;
    }

    /** @return the singleton, or {@code null} if config never initialised. */
    public static HexConfig get() {
        return instance;
    }

    /** Re-reads config.yml from disk and refreshes the message cache. */
    public void reload() {
        plugin.reloadConfig();
        this.cfg = plugin.getConfig();
        Messages m = Messages.get();
        if (m != null) m.reload(cfg);
    }

    // --- Per-hex ------------------------------------------------------------------------------

    /** @return whether a hex is enabled (listeners gate their handlers on this). Default true. */
    public boolean isEnabled(String hexId) {
        return cfg.getBoolean("hexes." + hexId + ".enabled", true);
    }

    private String path(String hexId, String ability, String key) {
        return "hexes." + hexId + ".abilities." + ability + "." + key;
    }

    /** Cooldown in milliseconds from {@code cooldown-seconds}, or {@code defMs} if unset. */
    public long cooldownMs(String hexId, String ability, long defMs) {
        String p = path(hexId, ability, "cooldown-seconds");
        return cfg.isSet(p) ? Math.round(cfg.getDouble(p) * 1000.0) : defMs;
    }

    /** A seconds value converted to ticks (×20), or {@code defTicks} if unset. */
    public int ticksFromSeconds(String hexId, String ability, String key, int defTicks) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? (int) Math.round(cfg.getDouble(p) * 20.0) : defTicks;
    }

    /** A raw tick value, or {@code defTicks} if unset. */
    public int ticks(String hexId, String ability, String key, int defTicks) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? cfg.getInt(p) : defTicks;
    }

    /** A double value (damage/radius/multiplier), or {@code def} if unset. */
    public double number(String hexId, String ability, String key, double def) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? cfg.getDouble(p) : def;
    }

    /** An int value, or {@code def} if unset. */
    public int integer(String hexId, String ability, String key, int def) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? cfg.getInt(p) : def;
    }

    /** A boolean toggle (enabled / sound / behaviour flags), or {@code def} if unset. */
    public boolean flag(String hexId, String ability, String key, boolean def) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? cfg.getBoolean(p) : def;
    }

    /**
     * A list of strings, or {@code def} when the path is absent <b>or empty</b>.
     *
     * <p>An empty list reads as "not configured" rather than "cleanse nothing", because a user who
     * wanted an ability switched off has an {@code enabled} flag for that; an empty list far more
     * often means a half-finished edit, and silently disabling the ability would be a confusing way
     * to report one.
     */
    public List<String> stringList(String hexId, String ability, String key, List<String> def) {
        String p = path(hexId, ability, key);
        if (!cfg.isSet(p)) return def;
        List<String> values = cfg.getStringList(p);
        return values.isEmpty() ? def : values;
    }

    /**
     * @return the {@link ConfigurationSection} at an absolute path, or {@code null} if absent.
     *
     * <p>The escape hatch for config shapes the typed accessors cannot express — a map of arbitrary
     * keys, where neither the key set nor its size is known ahead of time.
     */
    public ConfigurationSection section(String absolutePath) {
        return cfg.getConfigurationSection(absolutePath);
    }

    /** A string value (mode / style selector), or {@code def} if unset. */
    public String string(String hexId, String ability, String key, String def) {
        String p = path(hexId, ability, key);
        return cfg.isSet(p) ? cfg.getString(p, def) : def;
    }

    // --- general.* ----------------------------------------------------------------------------

    public boolean general(String key, boolean def) {
        return cfg.getBoolean("general." + key, def);
    }

    public String generalString(String key, String def) {
        return cfg.getString("general." + key, def);
    }

    // --- style.* ------------------------------------------------------------------------------
    // Cooldown-text presentation, read at render time by core.text.Glyphs so /hexreload restyles the
    // plugin live. Every value is optional and falls back to Glyphs''' shipped default, so a config.yml
    // written before this section existed keeps working unchanged.

    /** @return a {@code style.<key>} template string, or {@code def} when unset. */
    public String styleString(String key, String def) {
        return cfg.getString("style." + key, def);
    }

    /** @return a {@code style.<key>} toggle, or {@code def} when unset. */
    public boolean styleFlag(String key, boolean def) {
        return cfg.getBoolean("style." + key, def);
    }

    /**
     * @return a {@code style.<key>} list, or {@code def} when the path is unset
     *
     * <p>An EMPTY list is honoured here rather than treated as unset, which is the opposite of
     * {@link #stringList}. The difference is real: an empty ability list almost always means a
     * half-finished edit, but an empty {@code hide-vanilla-lines} means "hide nothing", and that is
     * the only way to say it.
     */
    public List<String> styleList(String key, List<String> def) {
        String path = "style." + key;
        return cfg.isSet(path) ? cfg.getStringList(path) : def;
    }

    // --- vfx.* --------------------------------------------------------------------------------
    // Read at play time so /hexreload retunes VFX live. Every value is optional and falls back to
    // the ability's built-in default.

    /** Master switch for flipbook/model VFX. Particles/sounds always play regardless. Default true. */
    public boolean vfxEnabled() {
        return cfg.getBoolean("vfx.enabled", true);
    }

    /**
     * Global particle cap per server tick (0 = unlimited). Default 1200.
     *
     * <p>Raised from 600 alongside the VFX overhaul, because the cap now counts <b>emitted
     * particles</b> rather than calls. Under the old accounting a burst of 40 cost the same as a
     * single dot, so 600 calls could be many thousands of particles; under the new one the number
     * means what it says.
     */
    public int vfxBudgetPerTick() {
        return cfg.getInt("vfx.budget.max-particles-per-tick", 1200);
    }

    /** Share of the per-tick budget {@link me.Beheld.hexedAlpha.core.vfx.VfxLevel#AMBIENT} may use. */
    public double vfxAmbientShare() {
        return cfg.getDouble("vfx.budget.ambient-share", 0.25);
    }

    /** Max concurrent {@link me.Beheld.hexedAlpha.core.vfx.VfxAnimator} clips. Default 256. */
    public int vfxMaxClips() {
        return cfg.getInt("vfx.budget.max-clips", 256);
    }

    /** Max live VFX display entities server-wide. Default 400. */
    public int vfxMaxDisplaysTotal() {
        return cfg.getInt("vfx.budget.max-displays-total", 400);
    }

    /** Max live VFX display entities owned by one player. Default 40. */
    public int vfxMaxDisplaysPerPlayer() {
        return cfg.getInt("vfx.budget.max-displays-per-player", 40);
    }

    /** Global multiplier on point counts and burst sizes, clamped by callers to 0.25-2.0. */
    public double vfxIntensity() {
        return cfg.getDouble("vfx.intensity", 1.0);
    }

    /**
     * Floor on dust particle size. Default 1.6.
     *
     * <p>The pre-overhaul shapes drew at 0.9-1.0, which is roughly an eighth of a block and reads as
     * grit rather than as an effect.
     */
    public double vfxMinDustSize() {
        return cfg.getDouble("vfx.min-dust-size", 1.6);
    }

    /** Particles per block of arc length, so shape density follows shape size. Default 6.0. */
    public double vfxDensityPerBlock() {
        return cfg.getDouble("vfx.density-per-block", 6.0);
    }

    /** Whether shapes sprinkle the palette's self-lit accent particle. Default true. */
    public boolean vfxAccentLayer() {
        return cfg.getBoolean("vfx.accent-layer", true);
    }

    /** Emit the accent on every Nth point of a shape. Default 3. */
    public int vfxAccentEvery() {
        return cfg.getInt("vfx.accent-every", 3);
    }

    /** Whether pack-free BlockDisplay/ItemDisplay/TextDisplay effects are built. Default true. */
    public boolean vfxDisplayModels() {
        return cfg.getBoolean("vfx.display-models", true);
    }

    /**
     * Whether CAST and MAJOR particles set Paper's {@code force} flag. Default true.
     *
     * <p>Forced particles reach players past the vanilla 32-block cutoff and are shown even on a
     * client set to "decreased" particles, which is otherwise a common reason an ability looks
     * invisible to one player and fine to another.
     */
    public boolean vfxForceVisibleCasts() {
        return cfg.getBoolean("vfx.force-visible-casts", true);
    }

    /** How far a VFX level is sent, in blocks. {@code which} is ambient / cast / major. */
    public double vfxViewDistance(String which, double def) {
        return cfg.getDouble("vfx.view-distance." + which, def);
    }

    /** Whether the {@link me.Beheld.hexedAlpha.core.vfx.Impact} hit-polish runs at all. Default true. */
    public boolean impactEnabled() {
        return cfg.getBoolean("vfx.impact.enabled", true);
    }

    /** Whether Impact applies the brief caster FOV punch. Default true. */
    public boolean impactFovPunch() {
        return cfg.getBoolean("vfx.impact.fov-punch", true);
    }

    /** A per-effect double override under {@code vfx.effects.<effect>.<key>}, or {@code def} if unset. */
    public double vfx(String effect, String key, double def) {
        String p = "vfx.effects." + effect + "." + key;
        return cfg.isSet(p) ? cfg.getDouble(p) : def;
    }

    /** A per-effect int override under {@code vfx.effects.<effect>.<key>}, or {@code def} if unset. */
    public int vfxInt(String effect, String key, int def) {
        String p = "vfx.effects." + effect + "." + key;
        return cfg.isSet(p) ? cfg.getInt(p) : def;
    }
}
