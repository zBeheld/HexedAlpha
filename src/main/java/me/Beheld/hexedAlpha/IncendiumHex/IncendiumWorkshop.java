package me.Beheld.hexedAlpha.IncendiumHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Furnace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Incendium's out-of-combat perks: <b>Smelter</b> and <b>Forge Heat</b>.
 *
 * <p>Both are held-only — they are perks for actively wielding the blade, not ambient effects of
 * owning it — and both are gated behind their own {@code enabled} flag so either can be switched off
 * with {@code /hexreload} if it misbehaves on the live server.
 *
 * <p>Kept out of {@code IncendiumHexListener} because neither touches Heat, Cinder or any of that
 * class's state; they deal only in blocks.
 */
public final class IncendiumWorkshop implements Listener {

    /** The smelting map used when the config supplies none. */
    private static final Map<String, String> DEFAULT_RECIPES = Map.ofEntries(
            Map.entry("IRON_ORE", "IRON_INGOT"),
            Map.entry("DEEPSLATE_IRON_ORE", "IRON_INGOT"),
            Map.entry("GOLD_ORE", "GOLD_INGOT"),
            Map.entry("DEEPSLATE_GOLD_ORE", "GOLD_INGOT"),
            Map.entry("COPPER_ORE", "COPPER_INGOT"),
            Map.entry("DEEPSLATE_COPPER_ORE", "COPPER_INGOT"),
            Map.entry("ANCIENT_DEBRIS", "NETHERITE_SCRAP"),
            Map.entry("SAND", "GLASS"),
            Map.entry("RED_SAND", "GLASS"),
            Map.entry("COBBLESTONE", "STONE"),
            Map.entry("STONE", "SMOOTH_STONE"),
            Map.entry("NETHERRACK", "NETHER_BRICK"),
            Map.entry("CLAY", "BRICK"));

    /** Furnace burn time topped up to this, in ticks — one coal's worth, never consumed. */
    private static final short FORGE_BURN_TIME = 200;
    /** Vertical reach of the furnace scan. Furnaces sit at hand height, not in a column. */
    private static final int FORGE_VERTICAL_REACH = 3;
    /** How far a holder may drift before their cached furnace list is re-scanned. */
    private static final double FORGE_RESCAN_DISTANCE_SQ = 4.0;

    private final JavaPlugin plugin;
    private final IncendiumHexListener owner;

    /** Parsed smelting map, rebuilt only when the configured section actually changes. */
    private Map<String, String> recipesRaw;
    private Map<Material, Material> recipeCache = Map.of();

    /** Cached furnace positions per holder, and where they were standing when it was built. */
    private final Map<UUID, List<Location>> furnaceCache = new HashMap<>();
    private final Map<UUID, Location> furnaceScanOrigin = new HashMap<>();

    public IncendiumWorkshop(JavaPlugin plugin, IncendiumHexListener owner) {
        this.plugin = plugin;
        this.owner = owner;
        // Stated once at enable rather than left for someone to discover by experiment.
        plugin.getLogger().info("Incendium Smelter: smelted drops do NOT interact with Fortune — "
                + "one block yields one smelted item. Silk Touch takes precedence and disables it.");
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean featureOn(String feature) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null || !cfg.isEnabled("incendium")) return false;
        return cfg.flag("incendium", feature, "enabled", true);
    }

    // ==============================================================================================
    //  Smelter
    // ==============================================================================================

    /**
     * Ore and blocks broken with the blade in hand drop their smelted result.
     *
     * <p>Silk Touch wins outright: a player who has gone to the trouble of enchanting for the raw
     * block clearly wants the raw block, and having a held weapon silently override that would be
     * infuriating.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (!owner.holdsIncendium(player)) return;
        if (!featureOn("smelter")) return;

        try {
            Block block = event.getBlock();
            Material smelted = recipes().get(block.getType());
            if (smelted == null) return;

            ItemStack tool = player.getInventory().getItemInMainHand();
            if (tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0) return;

            // The only place Incendium changes what the world produces, so the region gets asked.
            // Denied means: do nothing at all and let vanilla handle the break normally.
            RegionGuard guard = RegionGuard.get();
            if (guard != null && !guard.abilitiesAllowed(block.getLocation())) return;

            event.setDropItems(false);
            Location at = block.getLocation().add(0.5, 0.5, 0.5);
            // One block, one smelted item: Fortune is deliberately not rolled here (see the enable
            // log). Rolling it would mean re-implementing per-ore vanilla drop tables, and getting
            // that subtly wrong is a worse outcome than not stacking with Fortune at all.
            block.getWorld().dropItemNaturally(at, new ItemStack(smelted, 1));

            owner.safeVfxPublic(() -> {
                World world = at.getWorld();
                world.spawnParticle(Particle.FLAME, at, 5, 0.2, 0.2, 0.2, 0.01);
                AbilitySounds.note(at, Sound.BLOCK_FIRE_EXTINGUISH, 0.3f, 1.8f);
            });
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Incendium 'smelter' failed for " + player.getName(), e);
        }
    }

    /**
     * The smelting map, parsed from config and cached.
     *
     * <p>Rebuilt only when the configured section differs from the one last parsed, so a reload is
     * picked up without re-parsing on every block broken — and blocks are broken a lot. Unknown
     * names are skipped with a WARNING naming the bad entry.
     */
    private Map<Material, Material> recipes() {
        Map<String, String> raw = readRecipeSection();
        if (raw.equals(recipesRaw)) return recipeCache;

        Map<Material, Material> parsed = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            Material from = matchBlock(entry.getKey(), true);
            Material to = matchBlock(entry.getValue(), false);
            if (from == null || to == null) continue;
            parsed.put(from, to);
        }

        recipesRaw = Map.copyOf(raw);
        recipeCache = Map.copyOf(parsed);
        return recipeCache;
    }

    private Material matchBlock(String name, boolean mustBeBlock) {
        if (name == null || name.isBlank()) return null;
        Material material = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        if (material == null || (mustBeBlock && !material.isBlock())) {
            plugin.getLogger().warning("Incendium Smelter: '" + name
                    + "' is not a valid " + (mustBeBlock ? "block" : "item") + " — recipe skipped.");
            return null;
        }
        return material;
    }

    private Map<String, String> readRecipeSection() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return DEFAULT_RECIPES;
        ConfigurationSection section =
                cfg.section("hexes.incendium.abilities.smelter.recipes");
        if (section == null) return DEFAULT_RECIPES;

        Map<String, String> raw = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            String value = section.getString(key);
            if (value != null) raw.put(key, value);
        }
        return raw.isEmpty() ? DEFAULT_RECIPES : raw;
    }

    // ==============================================================================================
    //  Forge Heat
    // ==============================================================================================

    /**
     * Furnaces near the holder run without fuel and at double speed.
     *
     * <p>Called from the listener's existing per-tick pass, but only acts on its own interval — the
     * scan is far too expensive to run every tick.
     *
     * <p>The scan is also skipped entirely while the holder has not moved: standing at a furnace bank
     * is the overwhelmingly common case for this perk, and re-scanning a thousand blocks a second to
     * rediscover the same four furnaces is pure waste.
     */
    void tickForgeHeat(Player player) {
        if (!featureOn("forge-heat")) {
            furnaceCache.remove(player.getUniqueId());
            furnaceScanOrigin.remove(player.getUniqueId());
            return;
        }
        try {
            HexConfig cfg = HexConfig.get();
            double speed = cfg == null ? 0.5
                    : cfg.number("incendium", "forge-heat", "speed-multiplier", 0.5);

            for (Location at : furnacesNear(player)) {
                Block block = at.getBlock();
                if (!(block.getState() instanceof Furnace furnace)) continue;
                // Re-checked per furnace, not once per scan: a claim boundary can run through a
                // furnace bank, and the cached list outlives the region check that built it.
                RegionGuard guard = RegionGuard.get();
                if (guard != null && !guard.abilitiesAllowed(at)) continue;

                furnace.setBurnTime((short) Math.max(furnace.getBurnTime(), FORGE_BURN_TIME));
                int total = furnace.getCookTimeTotal();
                int quickened = (int) (total * speed);
                if (quickened > 0 && quickened < total) furnace.setCookTimeTotal(quickened);
                furnace.update();
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Incendium 'forge-heat' failed for " + player.getName(), e);
        }
    }

    /** @return the cached furnace positions near this holder, re-scanning only when they have moved. */
    private List<Location> furnacesNear(Player player) {
        UUID id = player.getUniqueId();
        Location now = player.getLocation();
        Location origin = furnaceScanOrigin.get(id);

        boolean stale = origin == null
                || origin.getWorld() == null
                || !origin.getWorld().equals(now.getWorld())
                || origin.distanceSquared(now) > FORGE_RESCAN_DISTANCE_SQ;
        if (!stale) {
            return furnaceCache.getOrDefault(id, List.of());
        }

        HexConfig cfg = HexConfig.get();
        int radius = cfg == null ? 5 : cfg.integer("incendium", "forge-heat", "radius", 5);
        List<Location> found = new ArrayList<>();
        World world = now.getWorld();

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -FORGE_VERTICAL_REACH; dy <= FORGE_VERTICAL_REACH; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block block = world.getBlockAt(now.getBlockX() + dx, now.getBlockY() + dy,
                            now.getBlockZ() + dz);
                    Material type = block.getType();
                    if (type == Material.FURNACE || type == Material.BLAST_FURNACE
                            || type == Material.SMOKER) {
                        found.add(block.getLocation());
                    }
                }
            }
        }

        furnaceCache.put(id, found);
        furnaceScanOrigin.put(id, now.clone());
        return found;
    }

    /** @return the interval, in ticks, between furnace scans. */
    int scanIntervalTicks() {
        HexConfig cfg = HexConfig.get();
        return Math.max(1, cfg == null ? 40
                : cfg.integer("incendium", "forge-heat", "scan-interval-ticks", 40));
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    void clear(UUID id) {
        furnaceCache.remove(id);
        furnaceScanOrigin.remove(id);
    }

    public void clearAll() {
        furnaceCache.clear();
        furnaceScanOrigin.clear();
    }
}
