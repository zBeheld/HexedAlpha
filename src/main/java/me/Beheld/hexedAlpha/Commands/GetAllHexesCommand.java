package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.AltumHex.AltumHexItem;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexItem;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexItem;
import me.Beheld.hexedAlpha.IceHex.IceHexItem;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexItem;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexItem;
import me.Beheld.hexedAlpha.MythicAnvil.HexForge;
import me.Beheld.hexedAlpha.SculkHex.SculkHexItem;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexItem;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * {@code /getallhexes [player]} — gives one <b>fully forged</b> weapon of every enabled hex: the exact
 * finished item a Mythic Anvil ritual produces, not the loose hex item. Item construction is delegated
 * to {@link HexForge#forge(ItemStack, ItemStack)} — the same method the ritual uses — so command-given
 * weapons are byte-identical to ritual-forged ones and never drift when forging logic changes.
 *
 * <p>Permission {@code HexedAlpha.GetAllHexes}. Console must specify a player.
 */
public final class GetAllHexesCommand implements CommandExecutor, TabCompleter {

    /** One hex's base weapon + loose-hex-item factory (fed to {@link HexForge#forge}). */
    /**
     * @param base the weapon this hex forges onto, or {@code null} for "the configured sword".
     *             Was a {@code boolean trident} until Aranea arrived needing a third base type.
     */
    private record HexDef(String id, Material base, Supplier<ItemStack> hexItem) {
    }

    private static final List<HexDef> HEXES = List.of(
            new HexDef("strength", null, StrengthHexItem::createSHex),
            new HexDef("ice", null, IceHexItem::createIceHex),
            new HexDef("sculk", null, SculkHexItem::createSculkHex),
            new HexDef("speed", null, SpeedHexItem::createSpeedHex),
            new HexDef("creeper", null, CreeperHexItem::createCreeperHex),
            new HexDef("fulminare", Material.TRIDENT, FulminareHexItem::createFulminareHex),
            new HexDef("altum", null, AltumHexItem::createAltumHex),
            new HexDef("incendium", null, IncendiumHexItem::createIncendiumHex),
            new HexDef("sanguis", null, SanguisHexItem::createSanguisHex),
            new HexDef("aranea", Material.BOW,
                    me.Beheld.hexedAlpha.AraneaHex.AraneaHexItem::createAraneaHex),
            new HexDef("lux", null, me.Beheld.hexedAlpha.LuxHex.LuxHexItem::createLuxHex),
            // Gravitas is the only MACE hex, so it cannot take the default sword base.
            new HexDef("gravitas", Material.MACE,
                    me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem::createGravitasHex),
            new HexDef("tempus", null,
                    me.Beheld.hexedAlpha.TempusHex.TempusHexItem::createTempusHex),
            // Pallor is the only AXE hex, so it cannot take the default sword base.
            new HexDef("pallor", Material.NETHERITE_AXE,
                    me.Beheld.hexedAlpha.PallorHex.PallorHexItem::createPallorHex),
            new HexDef("aurum", null,
                    me.Beheld.hexedAlpha.AurumHex.AurumHexItem::createAurumHex),
            new HexDef("speculum", null,
                    me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexItem::createSpeculumHex),
            // Vorax is an AXE hex, like Pallor.
            new HexDef("vorax", Material.NETHERITE_AXE,
                    me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem::createVoraxHex),
            new HexDef("persona", null,
                    me.Beheld.hexedAlpha.PersonaHex.PersonaHexItem::createPersonaHex),
            new HexDef("augurium", null,
                    me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexItem::createAuguriumHex),
            // Hasta is the only SPEAR hex. The tier is adjusted by baseFor() to match the
            // configured default weapon, so a netherite server is not handed an iron spear.
            new HexDef("hasta", Material.IRON_SPEAR,
                    me.Beheld.hexedAlpha.HastaHex.HastaHexItem::createHastaHex),
            // Aegis is the only SHIELD hex, and the only base that is not a weapon.
            new HexDef("aegis", Material.SHIELD,
                    me.Beheld.hexedAlpha.AegisHex.AegisHexItem::createAegisHex),
            new HexDef("vinculum", null,
                    me.Beheld.hexedAlpha.VinculumHex.VinculumHexItem::createVinculumHex));

    /**
     * Forges every registered hex onto its base weapon and reports anything that comes back null.
     *
     * <p><b>Why this exists.</b> {@link HexForge#forge} has silently refused a hex twice now, both
     * times because the hex was present in its own branch but missing from a separate guard. Nothing
     * surfaced it: the anvil just said no, and this command skipped the hex with a warning nobody was
     * reading. Sanguis shipped that way, and so did Tempus. A boot-time assertion turns a silent
     * refusal into one line in the console on the very first start after the mistake.
     *
     * <p>Reuses this class's own base-weapon table rather than keeping a second copy, so the test
     * cannot drift from what the command actually does.
     *
     * @return the number of hexes that failed to forge (0 is a pass)
     */
    public static int selfTest(java.util.logging.Logger log) {
        HexConfig config = HexConfig.get();
        Material sword = swordMaterial(config);
        int failures = 0;

        for (HexDef def : HEXES) {
            if (config != null && !config.isEnabled(def.id())) continue;
            try {
                ItemStack base = new ItemStack(baseFor(def, sword));
                ItemStack forged = HexForge.forge(base, def.hexItem().get());
                if (forged == null) {
                    failures++;
                    log.warning("[forge self-test] FAILED: hex '" + def.id() + "' will not forge onto "
                            + base.getType() + ". It is unobtainable until this is fixed.");
                }
            } catch (Exception e) {
                failures++;
                log.warning("[forge self-test] FAILED: hex '" + def.id() + "' threw "
                        + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }

        if (failures == 0) {
            log.fine("[forge self-test] all " + HEXES.size() + " hexes forge correctly");
        }
        return failures;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.GetAllHexes")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }

        Player target;
        if (args.length >= 1) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage(Component.text("Player not found: " + args[0], NamedTextColor.RED));
                return true;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(Component.text("Console must specify a player: /getallhexes <player>", NamedTextColor.RED));
            return true;
        }

        HexConfig config = HexConfig.get();
        Material sword = swordMaterial(config);

        int given = 0;
        int dropped = 0;
        for (HexDef def : HEXES) {
            if (config != null && !config.isEnabled(def.id())) continue; // skip disabled hexes

            // Isolate each hex so a single failing forge can't 500 the whole command; the console
            // names the culprit (defensive "(ignored)" style used elsewhere in the plugin).
            try {
                ItemStack base = new ItemStack(baseFor(def, sword));
                ItemStack forged = HexForge.forge(base, def.hexItem().get());
                if (forged == null) {
                    Bukkit.getLogger().warning("[getallhexes] forge returned null for hex '" + def.id()
                            + "' (base " + base.getType() + ") — skipped");
                    continue;
                }

                // Scarcity mode: /getallhexes bypasses uniqueness but warns when it duplicates a claim.
                me.Beheld.hexedAlpha.core.UniqueHexRegistry unique = me.Beheld.hexedAlpha.core.UniqueHexRegistry.get();
                if (unique != null && unique.isEnabled() && unique.isClaimed(def.id())) {
                    sender.sendMessage(net.kyori.adventure.text.Component.text(
                            "Note: the " + def.id() + " Hex is already claimed; this is a duplicate.",
                            NamedTextColor.YELLOW));
                }

                Map<Integer, ItemStack> leftover = target.getInventory().addItem(forged);
                given++;
                for (ItemStack extra : leftover.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), extra);
                    dropped++;
                }
            } catch (Exception ex) {
                Bukkit.getLogger().warning("[getallhexes] failed to forge hex '" + def.id() + "': " + ex);
                ex.printStackTrace();
            }
        }

        // Summary + a single forge-complete cue. Guarded so a message/format problem can't turn a
        // successful give into an "unexpected error"; falls back to plain text and logs the cause.
        try {
            Messages m = Messages.get();
            Component summary = m != null
                    ? m.msg("getallhexes-summary", "<green>Gave {count} hexed weapons to {player}.</green>",
                    Map.of("count", String.valueOf(given), "player", target.getName()))
                    : Component.text("Gave " + given + " hexed weapons to " + target.getName() + ".", NamedTextColor.GREEN);
            sender.sendMessage(summary);

            if (dropped > 0) {
                Component drop = m != null
                        ? m.msg("getallhexes-dropped", "<yellow>{count} weapon(s) didn't fit and were dropped at your feet.</yellow>",
                        "count", String.valueOf(dropped))
                        : Component.text(dropped + " weapon(s) didn't fit and were dropped at your feet.", NamedTextColor.YELLOW);
                target.sendMessage(drop);
            }
        } catch (Exception ex) {
            Bukkit.getLogger().warning("[getallhexes] summary message failed: " + ex);
            sender.sendMessage(Component.text("Gave " + given + " hexed weapons to " + target.getName() + ".", NamedTextColor.GREEN));
        }

        target.playSound(target.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
        return true;
    }

    /**
     * @return the base weapon to forge this hex onto.
     *
     * <p>A {@code null} base means "the configured default sword". Hasta is the one hex whose base
     * has a tier of its own: it is handed the spear matching the configured sword tier, so a
     * netherite server does not get an iron spear alongside netherite everything else.
     */
    private static Material baseFor(HexDef def, Material sword) {
        if (def.base() == null) return sword;
        if (def.base() == Material.IRON_SPEAR && sword == Material.NETHERITE_SWORD) {
            return Material.NETHERITE_SPEAR;
        }
        return def.base();
    }

    private static Material swordMaterial(HexConfig config) {
        String name = config != null ? config.generalString("getallhexes.default-weapon", "NETHERITE_SWORD") : "NETHERITE_SWORD";
        Material mat = Material.matchMaterial(name);
        return mat != null ? mat : Material.NETHERITE_SWORD;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase();
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(prefix)) names.add(p.getName());
            }
            return names;
        }
        return List.of();
    }
}
