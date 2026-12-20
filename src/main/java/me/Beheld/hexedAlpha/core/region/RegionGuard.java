package me.Beheld.hexedAlpha.core.region;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Soft WorldGuard hook. All WorldGuard types are isolated in {@link WorldGuardHook}, which is only
 * instantiated when WorldGuard is actually installed — so the plugin runs identically with or without
 * it. Every query fails <b>open</b> (allows the action) when WorldGuard is absent, region protection
 * is toggled off in config, or any error occurs, so this can never break an ability.
 *
 * <p>Gated by {@code general.region-protection}. Used to (a) block terrain-affecting effects where the
 * caster can't build (Ice Wall placement, Meteor crater), and (b) honour the custom
 * {@code hexedalpha-abilities} region flag so arenas can disable hex abilities entirely.
 */
public final class RegionGuard {

    private static RegionGuard instance;

    private WorldGuardHook hook; // null when WorldGuard is not present / failed to link

    public RegionGuard(JavaPlugin plugin) {
        instance = this;
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            try {
                hook = new WorldGuardHook();
                plugin.getLogger().info("WorldGuard detected — region protection available");
            } catch (Throwable t) {
                plugin.getLogger().warning("WorldGuard present but hook failed to link: " + t);
                hook = null;
            }
        }
    }

    public static RegionGuard get() {
        return instance;
    }

    /** Registers the custom flag if WorldGuard is present. Call from the plugin's {@code onLoad()}. */
    public static void registerFlagIfPresent(JavaPlugin plugin) {
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") == null) return;
        try {
            WorldGuardHook.registerFlag();
            plugin.getLogger().info("Registered WorldGuard flag: hexedalpha-abilities");
        } catch (Throwable t) {
            plugin.getLogger().warning("Failed to register WorldGuard flag: " + t);
        }
    }

    /** @return whether WorldGuard is hooked AND region protection is enabled in config. */
    public boolean isActive() {
        if (hook == null) return false;
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.general("region-protection", false);
    }

    /**
     * @return whether {@code player} may modify terrain at {@code loc}. Fails open (true) if the guard
     *         is inactive or any error occurs, so terrain effects are only blocked when WorldGuard
     *         positively denies building.
     */
    public boolean canModifyTerrain(Player player, Location loc) {
        if (!isActive()) return true;
        try {
            return hook.canBuild(player, loc);
        } catch (Throwable t) {
            return true;
        }
    }

    /** @return whether hex abilities are allowed at {@code loc} per the custom flag (default allow). */
    public boolean abilitiesAllowed(Location loc) {
        if (!isActive()) return true;
        try {
            return hook.abilitiesAllowed(loc);
        } catch (Throwable t) {
            return true;
        }
    }
}
