package me.Beheld.hexedAlpha.core.region;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * The only class that touches WorldGuard types. It is instantiated (and its static flag registered)
 * strictly behind a "is WorldGuard loaded?" check in {@link RegionGuard}, so on a server without
 * WorldGuard this class is never linked and the plugin loads normally.
 */
final class WorldGuardHook {

    /** Custom region flag: arenas can set {@code hexedalpha-abilities: deny} to disable hex abilities. */
    static StateFlag abilitiesFlag;

    /**
     * Registers the custom flag. MUST be called from the plugin's {@code onLoad()} (before WorldGuard
     * finishes initialising), or WorldGuard rejects late registration.
     */
    static void registerFlag() {
        FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
        try {
            StateFlag flag = new StateFlag("hexedalpha-abilities", true); // default: abilities allowed
            registry.register(flag);
            abilitiesFlag = flag;
        } catch (FlagConflictException conflict) {
            // Already registered (e.g. plugin reload) — reuse the existing flag if it's a StateFlag.
            var existing = registry.get("hexedalpha-abilities");
            if (existing instanceof StateFlag sf) {
                abilitiesFlag = sf;
            }
        }
    }

    /** @return whether the player may build/modify terrain at the location (WorldGuard BUILD flag). */
    boolean canBuild(Player player, Location loc) {
        LocalPlayer local = WorldGuardPlugin.inst().wrapPlayer(player);
        var wgWorld = BukkitAdapter.adapt(loc.getWorld());
        if (WorldGuard.getInstance().getPlatform().getSessionManager().hasBypass(local, wgWorld)) {
            return true; // bypass permission / op
        }
        RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
        return query.testState(BukkitAdapter.adapt(loc), local, Flags.BUILD);
    }

    /** @return whether hex abilities are allowed at the location per the custom flag (default allow). */
    boolean abilitiesAllowed(Location loc) {
        if (abilitiesFlag == null) return true;
        RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
        StateFlag.State state = query.queryState(BukkitAdapter.adapt(loc), (LocalPlayer) null, abilitiesFlag);
        return state != StateFlag.State.DENY;
    }
}
