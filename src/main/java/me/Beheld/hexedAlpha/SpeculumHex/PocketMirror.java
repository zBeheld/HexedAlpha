package me.Beheld.hexedAlpha.SpeculumHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The Pocket Mirror: a sixty second cast that takes you home, and anyone you trust standing on you.
 *
 * <p>Replaces Duplicate, which copied maps and banners and had nothing to do with the rest of the
 * hex. This is Mirrorglass doing the one thing a mirror is for.
 *
 * <p><b>Only a player's hit interrupts it, and ability damage counts.</b> That second half looks
 * impossible at first: a hex ability's damage goes through {@code Combat.trueDamage}, which writes
 * health directly and fires no cancellable event, which is the whole reason {@code core/HexDamage}
 * exists. But {@code trueDamage} deals an attributed <b>zero-damage</b> hit first, for kill credit
 * and PvP tagging, and that hit is a real {@link EntityDamageByEntityEvent}. So one handler catches
 * melee, projectiles and ability damage alike, and a damage amount of zero is not treated as "no
 * hit" anywhere in here.
 *
 * <p><b>The penalty is the point.</b> Being struck does not merely cancel the cast: the four effects
 * stay on for three minutes. A sixty second cast that cost nothing to attempt would be attempted in
 * the middle of fights.
 */
public final class PocketMirror implements Listener {

    private static final int CAST_SECONDS = 60;
    private static final double MAX_DISTANCE = 3000.0;
    private static final int SLOWNESS_AMPLIFIER = 1;
    private static final int FATIGUE_AMPLIFIER = 2;
    private static final int INTERRUPT_PENALTY_SECONDS = 180;
    private static final double COMPANION_RADIUS = 1.0;
    private static final int COOLDOWN_MINUTES = 10;
    private static final int INTERRUPT_COOLDOWN_MINUTES = 2;

    private final JavaPlugin plugin;

    /** Live casts, by player. */
    private final Map<UUID, PocketMirrorSession> casts = new HashMap<>();
    /** Player -> when they may try again. Its own clock, not the ability bar's. */
    private final Map<UUID, Long> nextUse = new HashMap<>();
    /**
     * Whoever was struck by a player mid-cast.
     *
     * <p>A mark rather than a parameter, because the session reports its own cancellation through one
     * callback: the damage handler sets this and lets that single path decide what to say, instead of
     * the handler and the callback both telling the player and in the wrong order.
     */
    private final java.util.Set<UUID> struck = new java.util.HashSet<>();

    public PocketMirror(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean enabled() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        return cfg.isEnabled("speculum") && cfg.flag("speculum", "pocket_mirror", "enabled", true);
    }

    private double num(String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("speculum", "pocket_mirror", key, def);
    }

    private int integer(String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("speculum", "pocket_mirror", key, def);
    }

    private static Component deny(String text) {
        return Glyphs.statusLine("Pocket Mirror", HexColors.SPECULUM,
                Component.text(text, NamedTextColor.GRAY));
    }

    /** @return whether a Mirrorglass is anywhere on them. Carried, not held: the cast takes a minute. */
    private static boolean carriesMirror(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && SpeculumHexListener.isSpeculumHexed(item)) return true;
        }
        return SpeculumHexListener.isSpeculumHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  The home
    // ==============================================================================================

    public void setHome(Player player) {
        if (!enabled()) {
            player.sendMessage(deny("the mirror is dark"));
            return;
        }
        Location where = player.getLocation();
        RegionGuard guard = RegionGuard.get();
        if (guard != null && !guard.abilitiesAllowed(where)) {
            player.sendMessage(deny("not somewhere like this"));
            return;
        }
        PocketMirrorHome.set(player, where);
        player.sendMessage(Glyphs.statusLine("Pocket Mirror", HexColors.SPECULUM,
                Component.text("home set at " + where.getBlockX() + ", " + where.getBlockY()
                        + ", " + where.getBlockZ(), NamedTextColor.GRAY)));
        AbilitySounds.note(player, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.4f);
    }

    public void deleteHome(Player player) {
        if (!PocketMirrorHome.has(player)) {
            player.sendMessage(deny("you have no home set"));
            return;
        }
        PocketMirrorHome.clear(player);
        player.sendMessage(deny("home forgotten"));
    }

    public void whereIsHome(Player player) {
        Location home = PocketMirrorHome.of(player);
        if (home == null) {
            player.sendMessage(deny("no home set. Use /pmhome set"));
            return;
        }
        player.sendMessage(Glyphs.statusLine("Pocket Mirror", HexColors.SPECULUM,
                Component.text("home is " + home.getBlockX() + ", " + home.getBlockY() + ", "
                        + home.getBlockZ() + " in " + home.getWorld().getName(),
                        NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  The cast
    // ==============================================================================================

    /** Starts, or cancels, a walk through the mirror. */
    public void begin(Player player) {
        if (!enabled()) {
            player.sendMessage(deny("the mirror is dark"));
            return;
        }
        UUID id = player.getUniqueId();

        PocketMirrorSession live = casts.get(id);
        if (live != null && live.isActive()) {
            // Pressing it again stops: a minute is long enough to change your mind, and the penalty
            // is for being struck, not for stopping.
            live.interrupt("you stepped back");
            return;
        }
        Long until = nextUse.get(id);
        if (until != null && System.currentTimeMillis() < until) {
            long left = (until - System.currentTimeMillis()) / 1000L;
            player.sendMessage(deny("the glass is still clouded, " + (left / 60) + "m "
                    + (left % 60) + "s"));
            return;
        }
        if (!carriesMirror(player)) {
            player.sendMessage(deny("you are not carrying the Mirrorglass"));
            return;
        }

        Location home = PocketMirrorHome.of(player);
        if (home == null) {
            player.sendMessage(deny("no home set. Use /pmhome set"));
            return;
        }
        if (home.getWorld() == null || !home.getWorld().equals(player.getWorld())) {
            player.sendMessage(deny("your home is in another world"));
            return;
        }
        double max = num("max-distance", MAX_DISTANCE);
        double dx = home.getX() - player.getX();
        double dz = home.getZ() - player.getZ();
        // Horizontal, so standing at the bottom of a deep mine does not count against you.
        if (dx * dx + dz * dz > max * max) {
            player.sendMessage(deny("home is more than " + (int) max + " blocks away"));
            return;
        }

        int ticks = Math.max(1, integer("cast-seconds", CAST_SECONDS) * 20);
        casts.put(id, new PocketMirrorSession(plugin, player, ticks,
                integer("slowness-amplifier", SLOWNESS_AMPLIFIER),
                integer("fatigue-amplifier", FATIGUE_AMPLIFIER),
                this::arrive,
                reason -> cancelled(id, reason)));

        player.sendMessage(Glyphs.statusLine("Pocket Mirror", HexColors.SPECULUM,
                Component.text("stepping through for " + integer("cast-seconds", CAST_SECONDS)
                        + "s. A player's blow will crack it.", NamedTextColor.GRAY)));
    }

    /** The cast finished: travel, with anyone trusted who is standing on you. */
    private void arrive(Player player) {
        UUID id = player.getUniqueId();
        casts.remove(id);

        Location home = PocketMirrorHome.of(player);
        if (home == null) {
            player.sendMessage(deny("the way home closed"));
            return;
        }
        RegionGuard guard = RegionGuard.get();
        if (guard != null && !guard.abilitiesAllowed(home)) {
            player.sendMessage(deny("something bars the way home"));
            return;
        }

        List<Player> companions = companions(player);
        Location safe = safeSpot(home);

        nextUse.put(id, System.currentTimeMillis()
                + integer("cooldown-minutes", COOLDOWN_MINUTES) * 60_000L);

        try {
            HexShapes.burst(player.getEyeLocation(), HexPalette.SPECULUM, 24, 0.5, 0.1,
                    VfxLevel.MAJOR);
            AbilitySounds.note(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1.0f, 0.8f);
        } catch (Exception ignored) {
        }

        // teleportAsync, because the destination may be thousands of blocks away and its chunk
        // almost certainly is not loaded: the synchronous call would stall the server to load it.
        player.teleportAsync(safe).thenAccept(ok -> {
            if (!Boolean.TRUE.equals(ok)) {
                player.sendMessage(deny("the mirror lost its grip"));
                return;
            }
            player.sendMessage(Glyphs.statusLine("Pocket Mirror", HexColors.SPECULUM,
                    Component.text("home", NamedTextColor.GRAY)));
            try {
                HexShapes.burst(player.getEyeLocation(), HexPalette.SPECULUM, 24, 0.5, 0.1,
                        VfxLevel.MAJOR);
                AbilitySounds.note(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                        1.0f, 1.2f);
            } catch (Exception ignored) {
            }
        });

        for (Player friend : companions) {
            // Each one gets their own spot near the home, so two companions do not land inside each
            // other, and so nobody arrives in a wall.
            Location theirs = safeSpot(home.clone().add(
                    (Math.random() - 0.5) * 2.0, 0, (Math.random() - 0.5) * 2.0));
            friend.teleportAsync(theirs).thenAccept(ok -> {
                if (Boolean.TRUE.equals(ok)) {
                    friend.sendMessage(deny("you came through with " + player.getName()));
                }
            });
        }
    }

    /**
     * @return trusted players standing close enough to come along
     *
     * <p>Trust is the whole gate: {@code canHarm} is false exactly for the people this player has
     * trusted, and one block is close enough that it cannot happen by accident.
     */
    private List<Player> companions(Player player) {
        List<Player> out = new ArrayList<>();
        double radius = num("companion-radius", COMPANION_RADIUS);
        Trust trust = Trust.get();
        if (trust == null || radius <= 0) return out;
        try {
            for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
                if (!(entity instanceof Player other)) continue;
                if (trust.canHarm(player, other)) continue;   // not trusted
                out.add(other);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** @return somewhere at or just above {@code where} that a player fits, block-centred. */
    private static Location safeSpot(Location where) {
        for (int up = 0; up <= 3; up++) {
            Location candidate = where.clone().add(0, up, 0);
            if (!candidate.getBlock().getType().isSolid()
                    && !candidate.clone().add(0, 1, 0).getBlock().getType().isSolid()) {
                return new Location(candidate.getWorld(),
                        candidate.getBlockX() + 0.5, candidate.getY(), candidate.getBlockZ() + 0.5,
                        where.getYaw(), where.getPitch());
            }
        }
        return where;
    }

    // ==============================================================================================
    //  Being interrupted
    // ==============================================================================================

    private void cancelled(UUID id, String reason) {
        casts.remove(id);
        boolean byPlayer = struck.remove(id);
        Player player = plugin.getServer().getPlayer(id);
        if (player == null || !player.isOnline()) return;

        if (byPlayer) {
            int seconds = integer("interrupt-penalty-seconds", INTERRUPT_PENALTY_SECONDS);
            markFor(player, seconds);
            nextUse.put(id, System.currentTimeMillis()
                    + integer("interrupt-cooldown-minutes", INTERRUPT_COOLDOWN_MINUTES) * 60_000L);
            player.sendMessage(deny("cracked: you stay marked for " + (seconds / 60) + " minutes"));
            return;
        }
        player.sendMessage(deny(reason));
    }

    /** The three minutes of being marked: the same four effects, in one long application. */
    private void markFor(Player player, int seconds) {
        try {
            int ticks = Math.max(1, seconds) * 20;
            player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ticks, 0,
                    true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks,
                    integer("slowness-amplifier", SLOWNESS_AMPLIFIER), true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0,
                    true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, ticks,
                    integer("fatigue-amplifier", FATIGUE_AMPLIFIER), true, false, true));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Pocket Mirror penalty failed for " + player.getName(), e);
        }
    }

    /**
     * A player's hit breaks the mirror. A mob's or the world's does not.
     *
     * <p>MONITOR because this must not change the damage, only observe it, and the observation has to
     * be of what actually landed. <b>Zero damage still counts</b>: see the class note on
     * {@code Combat.trueDamage}, whose attributed zero-damage hit is how a hex ability's damage shows
     * up as an event at all.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamaged(EntityDamageByEntityEvent event) {
        try {
            if (!(event.getEntity() instanceof Player victim)) return;
            PocketMirrorSession session = casts.get(victim.getUniqueId());
            if (session == null || !session.isActive()) return;

            Player attacker = attackerOf(event.getDamager());
            if (attacker == null) return;                          // a mob, or the world: no break
            if (attacker.getUniqueId().equals(victim.getUniqueId())) return;   // your own doing

            struck.add(victim.getUniqueId());
            session.interrupt("struck");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Pocket Mirror interrupt failed", e);
        }
    }

    /** @return the player behind this damager, through a projectile if need be. */
    private static Player attackerOf(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PocketMirrorSession session = casts.remove(event.getPlayer().getUniqueId());
        if (session != null) session.stop();
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        PocketMirrorSession session = casts.get(event.getPlayer().getUniqueId());
        if (session != null && session.isActive()) session.interrupt("you left the world");
    }

    /**
     * Checks the one thing the session cannot see for itself.
     *
     * <p>Called from Speculum's own passive pass rather than on a task of its own: the Mirrorglass
     * leaving the inventory mid-cast has to end it, and there is no event for "an item stopped being
     * in a container".
     */
    public void sweep() {
        for (UUID id : new ArrayList<>(casts.keySet())) {
            PocketMirrorSession session = casts.get(id);
            if (session == null || !session.isActive()) {
                casts.remove(id);
                continue;
            }
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || !player.isOnline()) {
                session.stop();
                casts.remove(id);
                continue;
            }
            if (!carriesMirror(player)) session.interrupt("the mirror left your hands");
        }
    }

    /** Called from Speculum's shutdown. */
    public void shutdown() {
        for (PocketMirrorSession session : new ArrayList<>(casts.values())) {
            session.stop();
        }
        casts.clear();
        nextUse.clear();
        struck.clear();
    }
}
