package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.Hex;
import me.Beheld.hexedAlpha.core.HexRegistry;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.VfxAnimator;
import me.Beheld.hexedAlpha.core.vfx.VfxBudget;
import me.Beheld.hexedAlpha.core.vfx.VfxDemo;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /hexvfx} — admin tooling for the VFX system. Permission {@code HexedAlpha.Vfx}.
 *
 * <ul>
 *   <li>{@code demo <hexId> [ability] [level]} — replay an ability's VFX on yourself with no
 *       gameplay: no damage, no cooldown, no resource cost.</li>
 *   <li>{@code demo all} — cycle every hex and ability with a gap between each, labelled in chat.</li>
 *   <li>{@code budget} — live particle, display and clip usage, plus drops by level.</li>
 *   <li>{@code dummy} — spawn an invulnerable, non-persistent target to aim demos at.</li>
 * </ul>
 *
 * <p>Hex and ability names come from {@link HexRegistry} and {@link Hex#abilityKeys()} rather than
 * from a list kept here, so the command cannot drift out of step with the hexes that actually exist.
 */
public final class HexVfxCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("demo", "budget", "dummy");
    private static final int DEMO_GAP_TICKS = 40; // 2s, per the brief
    /**
     * Hex id the dummy is registered under, which doubles as how a previous one is found.
     *
     * <p>Matching on the PDC tag rather than on a display name keeps this working whatever a server
     * does to entity names, and avoids the deprecated string-name accessors entirely.
     */
    private static final String DUMMY_TAG = "demo";

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Vfx")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }
        String sub = args.length >= 1 ? args[0].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "budget" -> doBudget(sender);
            case "demo" -> doDemo(sender, args);
            case "dummy" -> doDummy(sender);
            default -> sender.sendMessage(Component.text(
                    "Usage: /hexvfx <demo <hexid|all> [ability] [level] | budget | dummy>",
                    NamedTextColor.RED));
        }
        return true;
    }

    // ==============================================================================================
    //  budget
    // ==============================================================================================

    private void doBudget(CommandSender sender) {
        int cap = VfxBudget.globalCap();
        sender.sendMessage(Component.text("VFX budget:", NamedTextColor.AQUA));
        sender.sendMessage(Component.text(
                " particles/tick    : " + VfxBudget.globalSpentThisTick() + " / "
                        + (cap <= 0 ? "unlimited" : cap)
                        + "   peak " + VfxBudget.peakPerTick(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text(
                " displays live     : " + VfxSession.trackedCount()
                        + "   (baseline 0 when nothing is active)", NamedTextColor.GRAY));
        sender.sendMessage(Component.text(
                " clips live        : " + VfxAnimator.clipCount(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text(
                " emitted total     : " + VfxBudget.emittedTotal(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text(
                " dropped (ambient) : " + VfxBudget.droppedAmbient(), NamedTextColor.GRAY));
        sender.sendMessage(Component.text(
                " dropped (cast)    : " + VfxBudget.droppedCast(), NamedTextColor.GRAY));
        // A non-zero value here means the never-drop guarantee has been broken somewhere.
        long major = VfxBudget.droppedMajor();
        sender.sendMessage(Component.text(
                " dropped (major)   : " + major + (major == 0 ? "  (expected)" : "  <- BUG"),
                major == 0 ? NamedTextColor.GRAY : NamedTextColor.RED));
    }

    // ==============================================================================================
    //  dummy
    // ==============================================================================================

    private void doDummy(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can spawn a dummy.", NamedTextColor.RED));
            return;
        }
        Location at = player.getLocation();
        if (at.getWorld() == null) return;

        // Clear any previous dummy first, so repeated use cannot litter the world.
        int cleared = 0;
        for (ArmorStand existing : at.getWorld().getEntitiesByClass(ArmorStand.class)) {
            String tag = existing.getPersistentDataContainer().get(
                    VfxSession.VFX_HEX, org.bukkit.persistence.PersistentDataType.STRING);
            if (DUMMY_TAG.equals(tag)) {
                VfxSession.untrack(existing.getUniqueId());
                existing.remove();
                cleared++;
            }
        }

        try {
            ArmorStand stand = at.getWorld().spawn(at, ArmorStand.class, s -> {
                s.customName(Component.text("VFX dummy", NamedTextColor.AQUA));
                s.setCustomNameVisible(true);
                s.setInvulnerable(true);
                s.setGravity(false);
                s.setPersistent(false);
                s.setBasePlate(true);
                s.setArms(true);
            });
            // Registered as VFX so /hexreload, disable and the orphan sweep all clean it up.
            VfxSession.register(stand, DUMMY_TAG, player.getUniqueId());
            sender.sendMessage(Component.text("Dummy spawned"
                    + (cleared > 0 ? " (" + cleared + " old one(s) removed)." : "."),
                    NamedTextColor.GREEN));
        } catch (Exception e) {
            sender.sendMessage(Component.text("Could not spawn a dummy: " + e.getMessage(),
                    NamedTextColor.RED));
        }
    }

    // ==============================================================================================
    //  demo
    // ==============================================================================================

    private void doDemo(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can run a demo.", NamedTextColor.RED));
            return;
        }
        HexRegistry registry = HexedAlpha.getInstance().getHexRegistry();
        if (registry == null) {
            sender.sendMessage(Component.text("Hex registry not initialised.", NamedTextColor.RED));
            return;
        }

        String target = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (target.isEmpty()) {
            sender.sendMessage(Component.text("Usage: /hexvfx demo <"
                    + String.join("|", hexIds(registry)) + "|all> [ability] [level]",
                    NamedTextColor.RED));
            return;
        }

        if (target.equals("all")) {
            demoAll(player, registry);
            return;
        }

        Hex hex = byId(registry, target);
        if (hex == null) {
            sender.sendMessage(Component.text("Unknown hex: " + target, NamedTextColor.RED));
            return;
        }

        String ability = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : null;
        if (ability == null) {
            // No ability named: walk this hex's whole ability list.
            demoSequence(player, buildQueue(List.of(hex)), 0);
            return;
        }
        playOne(player, hex.id(), ability);
    }

    /** Queues every ability of every registered hex, then plays them with a gap between each. */
    private void demoAll(Player player, HexRegistry registry) {
        List<String[]> queue = buildQueue(registry.all());
        player.sendMessage(Component.text("Demoing " + queue.size()
                + " ability effect(s), one every " + (DEMO_GAP_TICKS / 20.0) + "s.",
                NamedTextColor.GREEN));
        demoSequence(player, queue, 0);
    }

    private List<String[]> buildQueue(List<Hex> hexes) {
        List<String[]> queue = new ArrayList<>();
        for (Hex hex : hexes) {
            List<String> keys = hex.abilityKeys();
            if (keys == null || keys.isEmpty()) {
                queue.add(new String[]{hex.id(), ""}); // palette showcase only
                continue;
            }
            for (String key : keys) {
                queue.add(new String[]{hex.id(), key});
            }
        }
        return queue;
    }

    /**
     * Plays a queue one entry at a time.
     *
     * <p>Re-schedules itself rather than scheduling the whole queue up front, so it stops as soon as
     * the player leaves instead of continuing to fire into an empty world.
     */
    private void demoSequence(Player player, List<String[]> queue, int index) {
        if (index >= queue.size()) return;
        HexedAlpha plugin = HexedAlpha.getInstance();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline() || !player.isValid()) return;
            String[] entry = queue.get(index);
            playOne(player, entry[0], entry[1]);
            demoSequence(player, queue, index + 1);
        }, index == 0 ? 1L : DEMO_GAP_TICKS);
    }

    /** Plays one hex/ability effect on the player and reports what it used. */
    private void playOne(Player player, String hexId, String abilityKey) {
        HexPalette palette = HexPalette.fromId(hexId);
        if (palette == null) {
            player.sendMessage(Component.text("No palette for hex: " + hexId, NamedTextColor.RED));
            return;
        }
        Location at = player.getLocation();
        boolean dedicated = VfxDemo.play(hexId, abilityKey, at, player);

        player.sendMessage(Component.text(hexId
                + (abilityKey == null || abilityKey.isEmpty() ? "" : " / " + abilityKey)
                + (dedicated ? "" : "  (shared-layer showcase, no dedicated routine yet)"),
                dedicated ? NamedTextColor.AQUA : NamedTextColor.DARK_AQUA));
    }

    // ==============================================================================================
    //  Helpers + completion
    // ==============================================================================================

    private static Hex byId(HexRegistry registry, String id) {
        for (Hex hex : registry.all()) {
            if (hex.id().equalsIgnoreCase(id)) return hex;
        }
        return null;
    }

    private static List<String> hexIds(HexRegistry registry) {
        List<String> out = new ArrayList<>();
        for (Hex hex : registry.all()) out.add(hex.id());
        return out;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        HexRegistry registry = HexedAlpha.getInstance() == null
                ? null : HexedAlpha.getInstance().getHexRegistry();

        if (args.length == 1) {
            return prefixed(SUBCOMMANDS, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("demo")) {
            List<String> options = new ArrayList<>();
            options.add("all");
            if (registry != null) options.addAll(hexIds(registry));
            return prefixed(options, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("demo") && registry != null) {
            Hex hex = byId(registry, args[1]);
            if (hex != null && hex.abilityKeys() != null) {
                return prefixed(hex.abilityKeys(), args[2]);
            }
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("demo")) {
            List<String> levels = new ArrayList<>();
            for (VfxLevel l : VfxLevel.values()) levels.add(l.name().toLowerCase(Locale.ROOT));
            return prefixed(levels, args[3]);
        }
        return List.of();
    }

    private static List<String> prefixed(List<String> options, String arg) {
        String p = arg.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(p)) out.add(o);
        }
        return out;
    }
}
