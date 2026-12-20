package me.Beheld.hexedAlpha.AraneaHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Aranea's always-on kit: the <b>Hollow Bones</b> curse.
 *
 * <p>Not an ability — no cooldown, no action-bar slot, no cast. Aranea has no passives; this class is
 * the curse alone.
 *
 * <p>One 20-tick pass, which is all the curse needs: its attribute modifier only changes when a player
 * picks the bow up or puts it down.
 *
 * <p><b>Attribute modifiers outlive the session that applied them.</b> A leaked movement or knockback
 * modifier is written into player data and survives relogs and restarts, on a player nobody would
 * connect back to this plugin. So every modifier here is keyed, stripped on every exit path, and swept
 * at enable — see {@link #sweepOnEnable}.
 */
final class AraneaPassives {

    /** Keyed so a leaked modifier can always be found and stripped, whatever left it behind. */
    private static final NamespacedKey HOLLOW_BONES_KEY = new NamespacedKey("hexed", "aranea_hollow_bones");

    private static final double KNOCKBACK_MULTIPLIER = 1.6;
    private static final double KNOCKBACK_RESISTANCE = 0.6;

    private final JavaPlugin plugin;

    private BukkitTask slowTask;

    AraneaPassives(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean featureOn(String feature) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("aranea")) return false;
        return cfg.flag("aranea", feature, "enabled", true);
    }

    private double num(String feature, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("aranea", feature, key, def);
    }

    private boolean flag(String feature, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("aranea", feature, key, def);
    }

    // ==============================================================================================
    //  Tasks
    // ==============================================================================================

    void start() {
        slowTask = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                try {
                    tickModifiers(player);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Aranea passive 'modifiers' failed for " + player.getName(), e);
                }
            }
        }, 20L, 20L);
    }

    // ==============================================================================================
    //  Attribute modifiers
    // ==============================================================================================

    private void tickModifiers(Player player) {
        // The curse follows the WEAPON, not the hand — same gating as Ice's Preserved and Strength's
        // Unbowed. Stowing the bow does not shake it off.
        boolean carried = AraneaHexListener.carriesAranea(player);
        if (carried && featureOn("hollow_bones") && flag("hollow_bones", "use-attribute", false)) {
            addModifier(player, Attribute.KNOCKBACK_RESISTANCE, HOLLOW_BONES_KEY,
                    -Math.abs(num("hollow_bones", "resistance", KNOCKBACK_RESISTANCE)),
                    AttributeModifier.Operation.ADD_NUMBER);
        } else {
            removeModifier(player, Attribute.KNOCKBACK_RESISTANCE, HOLLOW_BONES_KEY);
        }
    }

    // ==============================================================================================
    //  Hollow Bones
    // ==============================================================================================

    /**
     * @return the factor to scale incoming knockback by, or 1.0 to leave it alone.
     *
     * @param explosion whether this knockback came from a blast. Explosions already throw players a
     *                  long way, so they get their own factor rather than compounding the melee one.
     */
    double knockbackMultiplier(Player player, boolean explosion) {
        if (!featureOn("hollow_bones")) return 1.0;
        if (flag("hollow_bones", "use-attribute", false)) return 1.0;   // the attribute path owns it
        if (!AraneaHexListener.carriesAranea(player)) return 1.0;
        return explosion
                ? num("hollow_bones", "explosion-multiplier", 1.0)
                : num("hollow_bones", "multiplier", KNOCKBACK_MULTIPLIER);
    }

    // ==============================================================================================
    //  Modifier plumbing  (mirrors SpeedHex's ScoutPassives)
    // ==============================================================================================

    private static AttributeModifier findModifier(AttributeInstance inst, NamespacedKey key) {
        for (AttributeModifier modifier : inst.getModifiers()) {
            if (key.equals(modifier.getKey())) return modifier;
        }
        return null;
    }

    private void addModifier(LivingEntity entity, Attribute attribute, NamespacedKey key,
                             double amount, AttributeModifier.Operation operation) {
        if (attribute == null) return;
        AttributeInstance inst = entity.getAttribute(attribute);
        if (inst == null) return;

        AttributeModifier existing = findModifier(inst, key);
        if (existing != null) {
            // Already applied at the right value: leave it. Re-adding every pass would churn the
            // attribute for nothing, and only a config change ever moves the number.
            if (Math.abs(existing.getAmount() - amount) < 1.0E-9) return;
            inst.removeModifier(existing);
        }
        inst.addModifier(new AttributeModifier(key, amount, operation));
    }

    private void removeModifier(LivingEntity entity, Attribute attribute, NamespacedKey key) {
        if (attribute == null) return;
        AttributeInstance inst = entity.getAttribute(attribute);
        if (inst == null) return;
        AttributeModifier existing = findModifier(inst, key);
        if (existing != null) inst.removeModifier(existing);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    /** Everything keyed to one player: quit, death, world change. */
    void clearPlayer(UUID id) {
        Player player = Bukkit.getPlayer(id);
        if (player != null) strip(player);
    }

    private void strip(Player player) {
        removeModifier(player, Attribute.KNOCKBACK_RESISTANCE, HOLLOW_BONES_KEY);
    }

    /**
     * Strips modifiers a previous run left behind.
     *
     * <p>A crash between applying a modifier and stripping it leaves one written into player data with
     * nothing in the server that will ever remove it. This is the only thing that can.
     */
    void sweepOnEnable(Server server) {
        try {
            for (Player player : server.getOnlinePlayers()) {
                strip(player);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea passive sweep failed", e);
        }
    }

    /** Cancels both tasks and strips every live modifier. Called from {@code AraneaHex.onDisable()}. */
    void shutdown(Server server) {
        try {
            if (slowTask != null) {
                slowTask.cancel();
                slowTask = null;
            }
            for (Player player : server.getOnlinePlayers()) {
                strip(player);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Aranea passive shutdown failed", e);
        }
    }
}
