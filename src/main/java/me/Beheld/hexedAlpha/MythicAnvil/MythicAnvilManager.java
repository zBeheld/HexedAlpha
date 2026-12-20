package me.Beheld.hexedAlpha.MythicAnvil;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The hub for every placed Mythic Anvil: it tracks their block locations, drives the pre-ritual
 * loading interaction, owns the active {@link MythicRitual}s, and persists all of it across restarts.
 *
 * <p><b>Persistence.</b> Anvil locations and any in-progress rituals (anvil location, both serialized
 * input items, absolute end timestamp) are written to {@code mythic_anvils.yml} in the plugin data
 * folder on disable and reloaded on enable. Remaining ritual time is always recomputed from the
 * stored end timestamp, never a restarted counter. Rituals whose world is not yet loaded stay
 * dormant until their {@code WorldLoadEvent}; if the anvil block is gone when a ritual would resume,
 * its inputs are dropped at the location rather than deleted.
 */
public final class MythicAnvilManager {

    /** Repeat break-denials for the same player inside this window are suppressed (AbilityFeedback style). */
    private static final long DENY_DEBOUNCE_MS = 1000L;

    private final JavaPlugin plugin;
    private final File dataFile;

    /** Registered Mythic Anvil block locations, keyed by {@code world;x;y;z} (world NAME for stability). */
    private final Map<String, Location> anvils = new HashMap<>();

    /** Pre-ritual loaded inputs per anvil (transient — dropped on disable, never persisted). */
    private final Map<String, LoadedAnvil> loaded = new HashMap<>();

    /** Authoritative record of every in-progress ritual (persisted); survives world unloads. */
    private final Map<String, RitualData> ritualData = new HashMap<>();

    /** Currently running rituals (with live visuals + task). A subset of {@link #ritualData}. */
    private final Map<String, MythicRitual> rituals = new HashMap<>();

    /** Per-player timestamp of the last break-denial shown, for debouncing. */
    private final Map<UUID, Long> lastBreakDeny = new HashMap<>();

    public MythicAnvilManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "mythic_anvils.yml");
    }

    // --- Location identity ---

    private static String key(Location loc) {
        return loc.getWorld().getName() + ";" + loc.getBlockX() + ";" + loc.getBlockY() + ";" + loc.getBlockZ();
    }

    private static String key(String world, int x, int y, int z) {
        return world + ";" + x + ";" + y + ";" + z;
    }

    /** @return whether the block at this location is a registered Mythic Anvil. */
    /** @return every live ritual, keyed by the anvil it sits on. For {@code /hexforge}. */
    public Map<Location, MythicRitual> activeRituals() {
        Map<Location, MythicRitual> out = new java.util.LinkedHashMap<>();
        for (MythicRitual ritual : rituals.values()) {
            if (ritual == null) continue;
            out.put(ritual.anvilLocation(), ritual);
        }
        return out;
    }

    /**
     * Completes the ritual on one anvil.
     *
     * @return whether a ritual was there to complete.
     */
    public boolean finishRitual(Location anvil) {
        if (anvil == null) return false;
        MythicRitual ritual = rituals.get(key(anvil));
        if (ritual == null) return false;
        return ritual.forceComplete();
    }

    /** @return how many rituals were completed. */
    public int finishAll() {
        int done = 0;
        for (MythicRitual ritual : new ArrayList<>(rituals.values())) {
            if (ritual != null && ritual.forceComplete()) done++;
        }
        return done;
    }

    public boolean isMythicAnvil(Location loc) {
        return loc.getWorld() != null && anvils.containsKey(key(loc));
    }

    /** @return whether a ritual is currently in progress at this anvil (blocking loading/breaking). */
    public boolean hasActiveRitual(Location loc) {
        return loc.getWorld() != null && ritualData.containsKey(key(loc));
    }

    // --- Registration ---

    public void registerAnvil(Location loc) {
        anvils.put(key(loc), loc.clone());
        save();
    }

    public void unregisterAnvil(Location loc) {
        anvils.remove(key(loc));
        save();
    }

    /** Removes registered Mythic Anvils from an explosion's block list so they cannot be blown up. */
    public void protectFromExplosion(List<Block> blocks) {
        blocks.removeIf(b -> anvils.containsKey(key(b.getLocation())));
    }

    // --- Pre-ritual interaction ---

    /**
     * Handles a right-click on a placed Mythic Anvil (the vanilla anvil GUI is cancelled by the
     * listener). Loads a hex or a weapon, hands the last input back on an empty-handed sneak-click,
     * and auto-starts the ritual once a valid hex+weapon pair is present.
     */
    public void handleRightClick(Player player, Location anvil) {
        String k = key(anvil);
        if (rituals.containsKey(k) || ritualData.containsKey(k)) {
            return; // inputs are locked in once the ritual starts
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        LoadedAnvil state = loaded.get(k);

        // Sneak + empty hand: hand back the most recently loaded input.
        if (player.isSneaking() && (hand == null || hand.getType().isAir())) {
            if (state == null) return;
            ItemStack back = state.retrieveLast();
            if (back != null) {
                giveOrDrop(player, back);
                player.playSound(anvil, Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.6f, 1.3f);
            }
            if (state.isEmpty()) {
                state.close();
                loaded.remove(k);
            }
            return;
        }

        boolean isHex = HexForge.isHexItem(hand);
        boolean isWeapon = HexForge.isForgeableWeapon(hand);
        if (!isHex && !isWeapon) return;

        if (state == null) {
            state = new LoadedAnvil(plugin, anvil);
            loaded.put(k, state);
        }

        if (isHex) {
            if (state.hasHex()) {
                sendNote(player, "A hex is already loaded.");
                return;
            }
            if (state.hasWeapon() && HexForge.forge(state.getWeapon(), singleOf(hand)) == null) {
                reject(player, anvil);
                return;
            }
            state.loadHex(consumeOne(player, hand));
        } else {
            if (state.hasWeapon()) {
                sendNote(player, "A weapon is already loaded.");
                return;
            }
            if (state.hasHex() && HexForge.forge(singleOf(hand), state.getHex()) == null) {
                reject(player, anvil);
                return;
            }
            state.loadWeapon(consumeOne(player, hand));
        }

        player.playSound(anvil, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.7f, 1.0f);

        if (state.hasHex() && state.hasWeapon()) {
            // Global single-ritual lock: only ONE ritual may run on the whole server at a time.
            if (!ritualData.isEmpty()) {
                player.sendMessage(Component.text(
                        "A ritual is already burning elsewhere. Only one Mythic Anvil may forge at a time.",
                        NamedTextColor.RED));
                giveOrDrop(player, state.getHex());
                giveOrDrop(player, state.getWeapon());
                state.close();
                loaded.remove(k);
                return;
            }

            // Scarcity mode: refuse to bind a hex that already has its one forged instance.
            me.Beheld.hexedAlpha.core.UniqueHexRegistry unique = me.Beheld.hexedAlpha.core.UniqueHexRegistry.get();
            String hexId = HexForge.hexIdOf(state.getHex());
            if (unique != null && unique.isEnabled() && hexId != null && unique.isClaimed(hexId)) {
                me.Beheld.hexedAlpha.core.UniqueHexRegistry.Claim claim = unique.claimOf(hexId);
                String holder = claim != null ? claim.ownerName() : "another";
                player.sendMessage(Component.text(
                        "The " + HexForge.displayName(hexId) + " Hex is already bound to " + holder
                                + ". Only one may exist.", NamedTextColor.RED));
                // Return both loaded inputs; this pair will not forge while the hex is claimed.
                giveOrDrop(player, state.getHex());
                giveOrDrop(player, state.getWeapon());
                state.close();
                loaded.remove(k);
                return;
            }
            startRitual(anvil, state, player);
        }
    }

    private void startRitual(Location anvil, LoadedAnvil state, Player starter) {
        String k = key(anvil);
        List<ItemDisplay> displays = state.detachDisplays();
        ItemStack hex = state.getHex();
        ItemStack weapon = state.getWeapon();
        loaded.remove(k);

        long endTime = System.currentTimeMillis() + MythicRitual.RITUAL_DURATION_MS;
        String starterId = starter != null ? starter.getUniqueId().toString() : null;
        String starterName = starter != null ? starter.getName() : null;
        ritualData.put(k, new RitualData(anvil.getWorld().getName(),
                anvil.getBlockX(), anvil.getBlockY(), anvil.getBlockZ(), hex, weapon, endTime, starterId, starterName));

        MythicRitual ritual = new MythicRitual(plugin, this, anvil, hex, weapon, endTime,
                starter != null ? starter.getUniqueId() : null, starterName);
        rituals.put(k, ritual);
        ritual.activate(true, displays);
        save();
    }

    /** Called by a ritual when it completes normally; drops its record and re-saves. */
    void onRitualFinished(MythicRitual ritual) {
        String k = key(ritual.getAnvil());
        rituals.remove(k);
        ritualData.remove(k);
        save();
    }

    // --- Breaking ---

    /**
     * Handles a break attempt on a Mythic Anvil. During a ritual the block is unbreakable (the event
     * is cancelled and the player gets a debounced denial). Otherwise the block is removed, the Mythic
     * Anvil item (not a vanilla anvil) is dropped, any loaded inputs are returned, and the location is
     * unregistered.
     */
    public void handleBreak(Player player, Location anvil, BlockBreakEvent event) {
        String k = key(anvil);
        if (rituals.containsKey(k) || ritualData.containsKey(k)) {
            event.setCancelled(true);
            denyBreak(player, anvil);
            return;
        }

        event.setDropItems(false); // no vanilla anvil drop
        World world = anvil.getWorld();
        if (world != null) {
            world.dropItemNaturally(anvil.clone().add(0.5, 0.5, 0.5), MythicAnvilItem.create());
        }
        LoadedAnvil state = loaded.remove(k);
        if (state != null) {
            state.dropInputsAndClose();
        }
        unregisterAnvil(anvil);
    }

    private void denyBreak(Player player, Location anvil) {
        long now = System.currentTimeMillis();
        Long last = lastBreakDeny.get(player.getUniqueId());
        if (last != null && now - last < DENY_DEBOUNCE_MS) return;
        lastBreakDeny.put(player.getUniqueId(), now);

        player.sendMessage(Component.text(
                "The Mythic Anvil is sealed while the ritual burns.", NamedTextColor.RED));
        player.playSound(anvil, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
    }

    // --- Join / world lifecycle ---

    /** Shows every active ritual's bossbar to a player who just joined. */
    public void onPlayerJoin(Player player) {
        for (MythicRitual ritual : rituals.values()) {
            ritual.showTo(player);
        }
    }

    /** Suspends visuals for rituals in an unloading world and closes idle inputs there (data kept). */
    public void onWorldUnload(World world) {
        String name = world.getName();
        List<String> toSuspend = new ArrayList<>();
        for (Map.Entry<String, MythicRitual> e : rituals.entrySet()) {
            if (e.getValue().getAnvil().getWorld() == world) {
                e.getValue().suspend();
                toSuspend.add(e.getKey());
            }
        }
        toSuspend.forEach(rituals::remove);

        List<String> loadedToClose = new ArrayList<>();
        for (Map.Entry<String, LoadedAnvil> e : loaded.entrySet()) {
            if (e.getKey().startsWith(name + ";")) {
                e.getValue().dropInputsAndClose();
                loadedToClose.add(e.getKey());
            }
        }
        loadedToClose.forEach(loaded::remove);
    }

    /** Resumes any dormant rituals whose world just finished loading. */
    public void onWorldLoad(World world) {
        for (RitualData d : new ArrayList<>(ritualData.values())) {
            if (d.world.equals(world.getName()) && !rituals.containsKey(key(d.world, d.x, d.y, d.z))) {
                resume(d);
            }
        }
    }

    // --- Persistence ---

    public void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(dataFile);

        for (String s : cfg.getStringList("anvils")) {
            String[] parts = s.split(";");
            if (parts.length != 4) continue;
            World w = Bukkit.getWorld(parts[0]);
            // Keep the registration keyed even if the world isn't loaded yet; resolve the Location lazily.
            int x = intOf(parts[1]), y = intOf(parts[2]), z = intOf(parts[3]);
            if (w != null) {
                anvils.put(s, new Location(w, x, y, z));
            } else {
                anvils.put(s, null); // placeholder; explosions/breaks only happen in loaded worlds
            }
        }

        ConfigurationSection rs = cfg.getConfigurationSection("rituals");
        if (rs != null) {
            for (String idx : rs.getKeys(false)) {
                ConfigurationSection r = rs.getConfigurationSection(idx);
                if (r == null) continue;
                String world = r.getString("world");
                int x = r.getInt("x"), y = r.getInt("y"), z = r.getInt("z");
                long end = r.getLong("end");
                ItemStack hex = r.getItemStack("hex");
                ItemStack weapon = r.getItemStack("weapon");
                if (world == null || hex == null || weapon == null) continue;
                String starterId = r.getString("starterId");
                String starterName = r.getString("starterName");
                ritualData.put(key(world, x, y, z),
                        new RitualData(world, x, y, z, hex, weapon, end, starterId, starterName));
            }
        }

        // Resume any ritual whose world is already loaded; the rest wait for onWorldLoad.
        for (RitualData d : new ArrayList<>(ritualData.values())) {
            if (Bukkit.getWorld(d.world) != null) {
                resume(d);
            }
        }
    }

    /**
     * Brings a dormant ritual back to life. If the anvil block is gone, the inputs are dropped at the
     * location and the record discarded. If the timer has already elapsed, the reward is delivered
     * immediately. Otherwise it resumes with fresh visuals and its original end timestamp.
     */
    private void resume(RitualData d) {
        World world = Bukkit.getWorld(d.world);
        if (world == null) return;

        String k = key(d.world, d.x, d.y, d.z);
        Location anvil = new Location(world, d.x, d.y, d.z);

        if (anvil.getBlock().getType() != Material.ANVIL) {
            // Anvil is gone — never delete the inputs; drop them where it stood.
            world.dropItemNaturally(anvil.clone().add(0.5, 0.5, 0.5), d.hex);
            world.dropItemNaturally(anvil.clone().add(0.5, 0.5, 0.5), d.weapon);
            ritualData.remove(k);
            save();
            return;
        }

        anvils.putIfAbsent(k, anvil); // make sure the block is registered as a Mythic Anvil again

        if (d.endTime <= System.currentTimeMillis()) {
            // Elapsed while offline: deliver the forged reward now, no drawn-out VFX.
            ItemStack forged = HexForge.forge(d.weapon, d.hex);
            Location top = anvil.clone().add(0.5, 1.2, 0.5);
            if (forged != null) {
                world.dropItem(top, forged).setUnlimitedLifetime(true);
            } else {
                world.dropItemNaturally(top, d.hex);
                world.dropItemNaturally(top, d.weapon);
            }
            ritualData.remove(k);
            save();
            return;
        }

        java.util.UUID starterId = null;
        if (d.starterId != null) {
            try {
                starterId = java.util.UUID.fromString(d.starterId);
            } catch (IllegalArgumentException ignored) {
                // malformed stored id — leave null
            }
        }
        MythicRitual ritual = new MythicRitual(plugin, this, anvil, d.hex, d.weapon, d.endTime, starterId, d.starterName);
        rituals.put(k, ritual);
        ritual.activate(false, null);
    }

    public void save() {
        YamlConfiguration cfg = new YamlConfiguration();

        cfg.set("anvils", new ArrayList<>(anvils.keySet()));

        int i = 0;
        for (RitualData d : ritualData.values()) {
            String base = "rituals." + i;
            cfg.set(base + ".world", d.world);
            cfg.set(base + ".x", d.x);
            cfg.set(base + ".y", d.y);
            cfg.set(base + ".z", d.z);
            cfg.set(base + ".end", d.endTime);
            cfg.set(base + ".hex", d.hex);
            cfg.set(base + ".weapon", d.weapon);
            if (d.starterId != null) cfg.set(base + ".starterId", d.starterId);
            if (d.starterName != null) cfg.set(base + ".starterName", d.starterName);
            i++;
        }

        try {
            if (!dataFile.getParentFile().exists()) {
                dataFile.getParentFile().mkdirs();
            }
            // Atomic write: serialize to a temp file, then move into place, so a crash mid-write
            // can never leave a half-written mythic_anvils.yml.
            java.io.File tmp = new java.io.File(dataFile.getParentFile(), dataFile.getName() + ".tmp");
            cfg.save(tmp);
            try {
                java.nio.file.Files.move(tmp.toPath(), dataFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicUnsupported) {
                java.nio.file.Files.move(tmp.toPath(), dataFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save Mythic Anvil data", e);
        }
    }

    /** Plugin disable: persist everything, then tear down all live visuals and idle inputs. */
    public void shutdown() {
        save();
        for (MythicRitual ritual : rituals.values()) {
            ritual.suspend();
        }
        rituals.clear();
        for (LoadedAnvil state : loaded.values()) {
            state.dropInputsAndClose();
        }
        loaded.clear();
    }

    // --- Small helpers ---

    private void sendNote(Player player, String message) {
        player.sendMessage(Component.text(message, NamedTextColor.GRAY));
    }

    private void reject(Player player, Location anvil) {
        player.sendMessage(Component.text("These two do not bind.", NamedTextColor.RED));
        player.playSound(anvil, Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.6f);
    }

    private void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
        for (ItemStack extra : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), extra);
        }
    }

    /** A single-quantity clone of the hand stack (for validating a pair without consuming it). */
    private ItemStack singleOf(ItemStack hand) {
        ItemStack single = hand.clone();
        single.setAmount(1);
        return single;
    }

    /** Removes one from the player's hand and returns that single item. */
    private ItemStack consumeOne(Player player, ItemStack hand) {
        ItemStack single = singleOf(hand);
        int remaining = hand.getAmount() - 1;
        if (remaining <= 0) {
            player.getInventory().setItemInMainHand(null);
        } else {
            ItemStack left = hand.clone();
            left.setAmount(remaining);
            player.getInventory().setItemInMainHand(left);
        }
        return single;
    }

    private static int intOf(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Immutable persisted record of one in-progress ritual. */
    private record RitualData(String world, int x, int y, int z, ItemStack hex, ItemStack weapon, long endTime,
                              String starterId, String starterName) {
    }
}
