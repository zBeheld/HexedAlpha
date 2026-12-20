package me.Beheld.hexedAlpha.SpeedHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Trust;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Speed hex's scout kit: <b>first to arrive, impossible to pin down.</b>
 *
 * <p>One passive, Wayfarer, which is not an ability. Nothing
 * here has a cooldown, an action-bar slot or a cast; they are all either always-on while the blade is
 * held or purely out-of-combat utility.
 *
 * <p>Everything hangs off {@code SpeedHexListener}'s existing 20-tick passive task. A timer per
 * passive would multiply the per-player iteration for no gain, and multiply the number of things that
 * can leak.
 *
 * <p><b>Attribute modifiers outlive the session that applied them.</b> A leaked movement modifier
 * survives relogs and a leaked vehicle modifier survives forever, on an entity nobody will connect
 * back to this plugin. So every modifier here is keyed, stripped on every exit path, and swept at
 * enable — see {@link #sweepOnEnable}.
 */
final class ScoutPassives {

    /** Keyed so a leaked modifier can always be found and stripped, whatever left it behind. */
    /**
     * The key the removed Step Assist passive used.
     *
     * <p><b>Retained purely to clean up after it</b>, exactly as {@link #LEGACY_SURE_FOOTING_KEY} is.
     * A step-height modifier is written into player data and survives relogs and restarts, so every
     * player who ever held this blade is carrying one that nothing else in the server will remove.
     * Deleting this constant along with the feature would strand them permanently, on an attribute
     * nobody would think to connect back here. Safe to delete once every player has been through one
     * restart with this build.
     */
    private static final NamespacedKey LEGACY_STEP_ASSIST_KEY =
            new NamespacedKey("hexed", "step_assist");
    private static final NamespacedKey WAYFARER_KEY = new NamespacedKey("hexed", "wayfarer");

    /**
     * The key the removed Sure Footing passive used.
     *
     * <p>Retained purely to clean up after it. A movement modifier is written into player data and
     * survives relogs and restarts, so any build of this plugin that ever applied it left one behind
     * that nothing else will ever remove — deleting the feature without this would strand it
     * permanently, on players nobody would think to connect back here. Safe to delete once every
     * player has been through one restart.
     */
    private static final NamespacedKey LEGACY_SURE_FOOTING_KEY =
            new NamespacedKey("hexed", "sure_footing");

    private final JavaPlugin plugin;
    private final SpeedHexListener owner;

    /** Rider -> the vehicle currently carrying a Wayfarer modifier, so it can always be found again. */
    private final Map<UUID, UUID> boostedVehicles = new HashMap<>();

    ScoutPassives(JavaPlugin plugin, SpeedHexListener owner) {
        this.plugin = plugin;
        this.owner = owner;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    // HexConfig's accessors build "hexes.<hex>.abilities.<ability>.<key>", so a dotted key reaches
    // the nested per-feature blocks without needing a new accessor.

    private boolean featureOn(String feature) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null || !cfg.isEnabled("speed")) return false;
        if (!cfg.flag("speed", "passives", "enabled", true)) return false;
        return cfg.flag("speed", "passives", feature + ".enabled", true);
    }

    private double num(String feature, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("speed", "passives", feature + "." + key, def);
    }

    private int integer(String feature, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("speed", "passives", feature + "." + key, def);
    }

    // ==============================================================================================
    //  The per-player pass, called from SpeedHexListener's existing task
    // ==============================================================================================

    /**
     * One pass for one player.
     *
     * @param holding whether the blade is in their main hand. Everything here is paid for by the
     *                grip, so a false value is the signal to strip, not merely to skip.
     */
    void tick(Player player, boolean holding) {
        guard("wayfarer", player, () -> tickWayfarer(player, holding));
    }

    private void guard(String feature, Player player, Runnable body) {
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Speed passive '" + feature + "' failed for " + player.getName(), e);
        }
    }

    // ==============================================================================================
    //  3. Wayfarer
    // ==============================================================================================

    /**
     * Whatever the wielder rides moves faster.
     *
     * <p>Two paths again. A living mount has attributes, so it gets a keyed
     * {@code MULTIPLY_SCALAR_1} modifier — and that modifier is the dangerous one in this whole
     * file: a horse left permanently fast outlives the session, the player and probably the
     * investigation. It is therefore stripped the instant the rider changes or dismounts, on quit,
     * on death, on disable, and swept at enable.
     *
     * <p>A boat or minecart has no attributes at all, so it is nudged by velocity instead — with a
     * hard magnitude cap, because multiplying velocity every pass without one compounds into orbit.
     */
    private void tickWayfarer(Player player, boolean holding) {
        UUID id = player.getUniqueId();
        Entity vehicle = player.getVehicle();

        if (!holding || !featureOn("wayfarer") || vehicle == null) {
            releaseVehicle(id);
            return;
        }

        // Swapped mounts without a dismount event reaching us: strip the old one first.
        UUID tracked = boostedVehicles.get(id);
        if (tracked != null && !tracked.equals(vehicle.getUniqueId())) {
            releaseVehicle(id);
        }

        double bonus = num("wayfarer", "vehicle-bonus", 0.3);

        if (vehicle instanceof LivingEntity mount) {
            AttributeInstance inst = mount.getAttribute(Attribute.MOVEMENT_SPEED);
            if (inst == null) return;
            if (findModifier(inst, WAYFARER_KEY) == null) {
                inst.addModifier(new AttributeModifier(
                        WAYFARER_KEY, bonus, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
            boostedVehicles.put(id, mount.getUniqueId());
            return;
        }

        if (vehicle instanceof Vehicle craft) {
            double cap = num("wayfarer", "max-velocity", 2.0);
            Vector velocity = craft.getVelocity();
            if (velocity.lengthSquared() < 1.0E-6) return;
            Vector boosted = velocity.multiply(1 + bonus);
            double length = boosted.length();
            if (length > cap) boosted.multiply(cap / length);
            craft.setVelocity(boosted);
        }
    }

    /** Strips the Wayfarer modifier from whatever this rider was last boosting. */
    private void releaseVehicle(UUID riderId) {
        UUID vehicleId = boostedVehicles.remove(riderId);
        if (vehicleId == null) return;
        Entity entity = Bukkit.getEntity(vehicleId);
        if (entity instanceof LivingEntity mount) {
            removeModifier(mount, Attribute.MOVEMENT_SPEED, WAYFARER_KEY);
        }
    }

    /** Called from the listener's {@code VehicleExitEvent} handler. */
    void onVehicleExit(Entity exited) {
        if (exited instanceof Player player) releaseVehicle(player.getUniqueId());
    }

    // ==============================================================================================
    //  Modifier plumbing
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
            // attribute needlessly, and a config change is the only reason the value ever moves.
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
    void clear(Player player) {
        UUID id = player.getUniqueId();
        releaseVehicle(id);
        // Both of these are removed passives. The strips stay so their modifiers do not outlive
        // the features that applied them.
        removeModifier(player, Attribute.STEP_HEIGHT, LEGACY_STEP_ASSIST_KEY);
        removeModifier(player, Attribute.MOVEMENT_EFFICIENCY, LEGACY_SURE_FOOTING_KEY);
    }

    /** Plugin shutdown: strip every modifier this class ever applied. */
    void clearAll() {
        for (UUID riderId : new java.util.ArrayList<>(boostedVehicles.keySet())) {
            releaseVehicle(riderId);
        }
        boostedVehicles.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeModifier(player, Attribute.STEP_HEIGHT, LEGACY_STEP_ASSIST_KEY);
            removeModifier(player, Attribute.MOVEMENT_EFFICIENCY, LEGACY_SURE_FOOTING_KEY);
        }
    }

    /**
     * Crash recovery at enable.
     *
     * <p>A modifier applied before a hard crash is still on the entity when the server comes back,
     * and nothing else will ever remove it — the player relogs with permanently altered movement, or
     * a horse stays fast forever. Sweeping online players and loaded chunks once at startup is the
     * only place that can be caught.
     */
    void sweepOnEnable(Server server) {
        int stripped = 0;
        try {
            for (Player player : server.getOnlinePlayers()) {
                if (findAndStrip(player, Attribute.STEP_HEIGHT, LEGACY_STEP_ASSIST_KEY)) stripped++;
                if (findAndStrip(player, Attribute.MOVEMENT_EFFICIENCY, LEGACY_SURE_FOOTING_KEY)) stripped++;
            }
            for (World world : server.getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    for (Entity entity : chunk.getEntities()) {
                        if (entity instanceof LivingEntity living
                                && findAndStrip(living, Attribute.MOVEMENT_SPEED, WAYFARER_KEY)) {
                            stripped++;
                        }
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Speed scout enable sweep failed: " + e.getMessage());
        }
        if (stripped > 0) {
            plugin.getLogger().info("Speed scout enable sweep: stripped " + stripped
                    + " leaked attribute modifier(s) left by a previous run.");
        }
    }

    private boolean findAndStrip(LivingEntity entity, Attribute attribute, NamespacedKey key) {
        if (attribute == null) return false;
        AttributeInstance inst = entity.getAttribute(attribute);
        if (inst == null) return false;
        // Collected first rather than removed mid-iteration: whether getModifiers() hands back a
        // copy or a live view is an implementation detail, and this works either way.
        java.util.List<AttributeModifier> doomed = new java.util.ArrayList<>();
        for (AttributeModifier modifier : inst.getModifiers()) {
            if (key.equals(modifier.getKey())) doomed.add(modifier);
        }
        for (AttributeModifier modifier : doomed) {
            inst.removeModifier(modifier);
        }
        return !doomed.isEmpty();
    }
}
