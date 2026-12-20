package me.Beheld.hexedAlpha.MythicAnvil;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * One active forging ritual bound to a placed Mythic Anvil. Runs for {@link #RITUAL_DURATION_MS}
 * (15 minutes), driving a public bossbar and the layered VFX/SFX presentation modelled on the
 * Botania Runic Altar: the two input items orbit above the anvil, a rising double-helix and a
 * ground rune ring signal progress, milestones pulse as the timer winds down, and on completion the
 * forged weapon pops out for anyone to claim.
 *
 * <p>Each object is scheduled exactly once. Suspend/resume across world unloads and server restarts
 * is handled by discarding the object and rebuilding a fresh one from the persisted (anvil, hex,
 * weapon, endTime) — {@link #endTime} is absolute, so remaining time is always recomputed, never
 * restarted.
 */
public final class MythicRitual extends BukkitRunnable {

    /** Ritual length: 15 minutes. */
    public static final long RITUAL_DURATION_MS = 900_000L;

    // Milestone thresholds (ms remaining) and the bell pitch each one rings at.
    private static final long MILESTONE_10 = 600_000L;
    private static final long MILESTONE_5 = 300_000L;
    private static final long MILESTONE_1 = 60_000L;

    // Presentation tuning — deliberately a handful of points per tick; motion carries the effect.
    private static final Color RUNE_COLOR = Color.fromRGB(170, 60, 240);
    private static final Color BRIGHT_COLOR = Color.fromRGB(214, 148, 255);
    private static final Particle.DustOptions RUNE_DUST = new Particle.DustOptions(RUNE_COLOR, 1.0f);
    private static final Particle.DustOptions BRIGHT_DUST = new Particle.DustOptions(BRIGHT_COLOR, 1.2f);
    private static final double HELIX_TOP = 2.5;
    private static final int HELIX_PERIOD = 44;      // ticks for one point to rise the full helix
    private static final double HELIX_RADIUS = 0.45;
    private static final double RUNE_RING_RADIUS = 1.5;
    private static final int RUNE_MIN_SEGMENTS = 4;
    private static final int RUNE_MAX_SEGMENTS = 16;
    private static final int START_RING_TICKS = 20;
    private static final int HUM_PERIOD = 60;         // ambient beacon hum cadence (ticks)

    private final JavaPlugin plugin;
    private final MythicAnvilManager manager;
    private final Location anvil;     // the anvil block location
    private final Location center;    // anvil block, centred on X/Z at its base
    private final ItemStack hexInput;
    private final ItemStack weaponInput;
    private final long endTime;
    private final java.util.UUID starterId;   // who initiated the ritual (for announcements / unique claim)
    private final String starterName;

    private BossBar bar;
    private ItemDisplay hexDisplay;
    private ItemDisplay weaponDisplay;

    private int ticks;
    private boolean milestone10Fired;
    private boolean milestone5Fired;
    private boolean milestone1Fired;
    private boolean finished;

    MythicRitual(JavaPlugin plugin, MythicAnvilManager manager, Location anvil,
                 ItemStack hexInput, ItemStack weaponInput, long endTime,
                 java.util.UUID starterId, String starterName) {
        this.plugin = plugin;
        this.manager = manager;
        this.anvil = anvil.clone();
        this.center = anvil.clone().add(0.5, 0.0, 0.5);
        this.hexInput = hexInput;
        this.weaponInput = weaponInput;
        this.endTime = endTime;
        this.starterId = starterId;
        this.starterName = starterName;

        // Milestones already behind us on resume must not re-fire.
        long remaining = endTime - System.currentTimeMillis();
        this.milestone10Fired = remaining <= MILESTONE_10;
        this.milestone5Fired = remaining <= MILESTONE_5;
        this.milestone1Fired = remaining <= MILESTONE_1;
    }

    Location getAnvil() {
        return anvil;
    }

    ItemStack getHexInput() {
        return hexInput;
    }

    ItemStack getWeaponInput() {
        return weaponInput;
    }

    long getEndTime() {
        return endTime;
    }

    /**
     * Spawns the ritual's visuals and starts the per-tick task.
     *
     * @param playStartFx  play the ignition SFX + expanding ground ring (true for a fresh start,
     *                     false when silently resuming an in-progress ritual)
     * @param adopt        displays inherited from the pre-ritual idle state (hex first, then weapon);
     *                     empty to spawn fresh ones
     */
    void activate(boolean playStartFx, List<ItemDisplay> adopt) {
        bar = BossBar.bossBar(titleFor(endTime - System.currentTimeMillis()),
                progressFor(endTime - System.currentTimeMillis()),
                BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showBossBar(bar);
        }

        if (adopt != null && !adopt.isEmpty()) {
            hexDisplay = adopt.get(0);
            if (adopt.size() > 1) weaponDisplay = adopt.get(1);
        } else {
            hexDisplay = spawnDisplay(hexInput);
            weaponDisplay = spawnDisplay(weaponInput);
        }

        if (playStartFx) {
            World world = center.getWorld();
            if (world != null) {
                world.playSound(center, Sound.BLOCK_ANVIL_USE, 1.0f, 0.8f);
                world.playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 0.6f);
                announceForge(world);
            }
        }

        runTaskTimer(plugin, 1L, 1L);
    }

    /** Shows this ritual's bossbar to a player who joined mid-ritual. */
    void showTo(Player player) {
        if (bar != null) {
            player.showBossBar(bar);
        }
    }

    @Override
    public void run() {
        if (finished) return;

        long remaining = endTime - System.currentTimeMillis();
        if (remaining <= 0) {
            complete();
            return;
        }

        ticks++;
        updateBossbar(remaining);
        renderVFX(remaining);
        checkMilestones(remaining);
    }

    // --- Bossbar ---

    private void updateBossbar(long remaining) {
        if (bar == null) return;
        // Refresh the title (timer) once per second; the smooth progress every tick.
        if (ticks % 20 == 0) {
            bar.name(titleFor(remaining));
        }
        bar.progress(progressFor(remaining));
    }

    private Component titleFor(long remaining) {
        long totalSeconds = Math.max(0, (remaining + 999) / 1000);
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        String coords = "X: " + anvil.getBlockX() + " Y: " + anvil.getBlockY() + " Z: " + anvil.getBlockZ();
        return Component.text("Mythic Forge", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .append(Component.text("  " + coords + "  ", NamedTextColor.GRAY))
                .append(Component.text(String.format("%d:%02d", minutes, seconds), NamedTextColor.WHITE));
    }

    /** Progress fills from 0 (ignition) to 1 (forged) across the full duration. */
    private float progressFor(long remaining) {
        float elapsed = RITUAL_DURATION_MS - remaining;
        float p = elapsed / (float) RITUAL_DURATION_MS;
        return Math.max(0f, Math.min(1f, p));
    }

    // --- During-ritual VFX ---

    private void renderVFX(long remaining) {
        World world = center.getWorld();
        if (world == null) return;

        float progress = progressFor(remaining);

        // Expanding ground ring for the first second — the ignition flare.
        if (ticks <= START_RING_TICKS) {
            double r = ticks * 0.15;
            drawGroundRing(world, r, 12, RUNE_DUST, 0.05);
        }

        // Slow rising double-helix from the anvil to ~2.5 blocks.
        double t = (ticks % HELIX_PERIOD) / (double) HELIX_PERIOD;
        double hy = t * HELIX_TOP;
        double hAngle = t * Math.PI * 4;   // two full turns over the rise
        Location a = center.clone().add(Math.cos(hAngle) * HELIX_RADIUS, 0.2 + hy, Math.sin(hAngle) * HELIX_RADIUS);
        Location b = center.clone().add(Math.cos(hAngle + Math.PI) * HELIX_RADIUS, 0.2 + hy, Math.sin(hAngle + Math.PI) * HELIX_RADIUS);
        world.spawnParticle(Particle.END_ROD, a, 1, 0, 0, 0, 0);
        world.spawnParticle(Particle.DUST, b, 1, 0, 0, 0, 0, RUNE_DUST);

        // Orbiting input displays speed up and rise as progress grows.
        double orbitSpeed = 0.05 + progress * 0.15;
        double orbitRadius = LoadedAnvil.ORBIT_RADIUS + progress * 0.3;
        double orbitHeight = LoadedAnvil.DISPLAY_HEIGHT + progress * 0.8;
        double bob = Math.sin(ticks * 0.1) * 0.05;
        double angle = ticks * orbitSpeed;
        moveDisplay(hexDisplay, angle, orbitRadius, orbitHeight + bob);
        moveDisplay(weaponDisplay, angle + Math.PI, orbitRadius, orbitHeight + bob);

        // Ground rune ring whose segment count grows with progress — a glanceable timer.
        if (ticks % 3 == 0) {
            int segments = RUNE_MIN_SEGMENTS + (int) Math.floor(progress * (RUNE_MAX_SEGMENTS - RUNE_MIN_SEGMENTS));
            drawGroundRing(world, RUNE_RING_RADIUS, segments, RUNE_DUST, 0.0);
        }

        // Low ambient beacon hum every few seconds.
        if (ticks % HUM_PERIOD == 0) {
            world.playSound(center, Sound.BLOCK_BEACON_AMBIENT, 0.35f, 0.7f);
        }
    }

    private void drawGroundRing(World world, double radius, int segments, Particle.DustOptions dust, double speed) {
        if (segments < 1) return;
        for (int i = 0; i < segments; i++) {
            double ang = i * (Math.PI * 2 / segments);
            Location loc = center.clone().add(Math.cos(ang) * radius, 0.08, Math.sin(ang) * radius);
            world.spawnParticle(Particle.DUST, loc, 1, 0, 0, 0, speed, dust);
        }
    }

    private void moveDisplay(ItemDisplay display, double angle, double radius, double height) {
        if (display == null || !display.isValid()) return;
        Location loc = anvil.clone().add(0.5 + Math.cos(angle) * radius, height, 0.5 + Math.sin(angle) * radius);
        loc.setYaw((float) Math.toDegrees(-angle));
        display.teleport(loc);
    }

    // --- Milestones ---

    private void checkMilestones(long remaining) {
        if (!milestone10Fired && remaining <= MILESTONE_10) {
            milestone10Fired = true;
            fireMilestone(1.0f);
        } else if (!milestone5Fired && remaining <= MILESTONE_5) {
            milestone5Fired = true;
            fireMilestone(1.3f);
        } else if (!milestone1Fired && remaining <= MILESTONE_1) {
            milestone1Fired = true;
            fireMilestone(1.6f);
        }
    }

    private void fireMilestone(float bellPitch) {
        World world = center.getWorld();
        if (world == null) return;
        world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BELL, 0.9f, bellPitch);
        // A single expanding pulse ring so nearby players feel the build-up.
        new BukkitRunnable() {
            int i = 0;
            @Override
            public void run() {
                if (i >= 16 || world != center.getWorld()) {
                    cancel();
                    return;
                }
                drawGroundRing(world, 0.4 + i * 0.18, 14, BRIGHT_DUST, 0.02);
                i++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // --- Completion ---

    /**
     * Jumps this ritual straight to its finish, for {@code /hexforge finish}.
     *
     * <p>Calls the <b>same</b> {@link #complete()} the timer would have reached, deliberately. Writing
     * a separate reward path for the command is how the two drift until an admin-forced forge hands
     * out something a real one never would.
     *
     * @return whether anything happened; {@code false} if it had already finished.
     */
    public boolean forceComplete() {
        if (finished) return false;
        complete();
        return true;
    }

    /** @return epoch-millis this ritual is due to finish. */
    public long endTime() {
        return endTime;
    }

    /** @return the anvil block this ritual is bound to. */
    public Location anvilLocation() {
        return anvil.clone();
    }

    private void complete() {
        if (finished) return;
        finished = true;
        cancel();   // stop the per-tick task

        World world = center.getWorld();
        Location top = center.clone().add(0, 1.2, 0);

        if (world != null) {
            world.playSound(center, Sound.BLOCK_ANVIL_LAND, 1.0f, 0.9f);
            world.playSound(center, Sound.ITEM_TOTEM_USE, 0.7f, 1.2f);
            // Bright bell chord.
            world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.2f);
            world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.5f);
            world.playSound(center, Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 2.0f);

            world.spawnParticle(Particle.TOTEM_OF_UNDYING, top, 40, 0.4, 0.6, 0.4, 0.3);
            spawnCompletionBeam(world);
            spawnSettlingSparkle(world);
        }

        removeDisplays();
        hideBossBar();

        // Pop the forged weapon out for anyone to claim.
        dropForged(world, top);

        announceAndClaim();

        manager.onRitualFinished(this);
    }

    /** Broadcasts the forge (if enabled) and records the unique-hex claim (if scarcity mode is on). */
    private void announceAndClaim() {
        try {
            String hexId = HexForge.hexIdOf(hexInput);
            String hexName = HexForge.displayName(hexId);
            String binder = starterName != null ? starterName : "Someone";

            me.Beheld.hexedAlpha.core.HexConfig cfg = me.Beheld.hexedAlpha.core.HexConfig.get();
            if (cfg == null || cfg.general("crafting-announcements", true)) {
                me.Beheld.hexedAlpha.core.Messages m = me.Beheld.hexedAlpha.core.Messages.get();
                net.kyori.adventure.text.Component msg = m != null
                        ? m.msg("forge-announcement",
                        "<dark_purple>⚒ <white>{player}</white> has bound the <light_purple>{hex}</light_purple> Hex!</dark_purple>",
                        java.util.Map.of("player", binder, "hex", hexName))
                        : net.kyori.adventure.text.Component.text(binder + " has bound the " + hexName + " Hex!");
                Bukkit.broadcast(msg);
                // Quiet, respectful global cue.
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 0.5f, 1.0f);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.35f, 1.5f);
                }
            }

            me.Beheld.hexedAlpha.core.UniqueHexRegistry unique = me.Beheld.hexedAlpha.core.UniqueHexRegistry.get();
            if (unique != null && hexId != null) {
                // Always tally the ritual forge (persistent, survives logout) ...
                unique.recordForge(hexId);
                // ... and, in scarcity mode, claim the hex to its forger.
                if (unique.isEnabled() && starterId != null) {
                    unique.claim(hexId, starterId, binder);
                }
            }
        } catch (Exception ignored) {
            // Announcements/claims must never break ritual completion.
        }
    }

    private void spawnCompletionBeam(World world) {
        new BukkitRunnable() {
            int i = 0;
            @Override
            public void run() {
                if (i >= 20 || world != center.getWorld()) {
                    cancel();
                    return;
                }
                double y = i * 0.28;
                Location loc = center.clone().add(0, y, 0);
                world.spawnParticle(Particle.END_ROD, loc, 2, 0.03, 0.0, 0.03, 0.0);
                world.spawnParticle(Particle.FIREWORK, loc, 1, 0.05, 0.0, 0.05, 0.02);
                i++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 2.5s of settling sparkle as the effect fades out (the follow-through / polish pass). */
    private void spawnSettlingSparkle(World world) {
        new BukkitRunnable() {
            int i = 0;
            @Override
            public void run() {
                if (i >= 50 || world != center.getWorld()) {
                    cancel();
                    return;
                }
                Location loc = center.clone().add(0, 0.8, 0);
                world.spawnParticle(Particle.END_ROD, loc, 1, 0.35, 0.5, 0.35, 0.005);
                if (i % 4 == 0) {
                    world.spawnParticle(Particle.ENCHANT, loc, 3, 0.4, 0.4, 0.4, 0.02);
                }
                i++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void dropForged(World world, Location where) {
        if (world == null) return;
        ItemStack forged = HexForge.forge(weaponInput, hexInput);
        // Should never be null (validated at start), but never delete the inputs if it somehow is.
        if (forged == null) {
            world.dropItemNaturally(where, hexInput);
            world.dropItemNaturally(where, weaponInput);
            return;
        }

        Item drop = world.dropItem(where, forged);
        drop.setVelocity(new Vector(0, 0.35, 0));   // small upward toss
        drop.setPickupDelay(10);                    // free for ANYBODY — no owner lock
        drop.setUnlimitedLifetime(true);            // a 15-minute reward must not despawn
        drop.setPersistent(true);
        drop.setInvulnerable(true);                 // survive fire / explosions (e.g. a lava splash)
        drop.setWillAge(false);
    }

    // --- Teardown ---

    /** Cancels the task and clears visuals without completing (world unload / plugin disable). */
    void suspend() {
        if (finished) return;
        try {
            cancel();
        } catch (IllegalStateException ignored) {
            // Task was never scheduled; nothing to cancel.
        }
        removeDisplays();
        hideBossBar();
    }

    private void removeDisplays() {
        if (hexDisplay != null && hexDisplay.isValid()) hexDisplay.remove();
        if (weaponDisplay != null && weaponDisplay.isValid()) weaponDisplay.remove();
        hexDisplay = null;
        weaponDisplay = null;
    }

    private void hideBossBar() {
        if (bar == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(bar);
        }
        bar = null;
    }

    /** @return a value from the top-level {@code mythic-anvil} config block. */
    private static double anvilNumber(String key, double def) {
        try {
            me.Beheld.hexedAlpha.core.HexConfig cfg = me.Beheld.hexedAlpha.core.HexConfig.get();
            if (cfg == null) return def;
            org.bukkit.configuration.ConfigurationSection section = cfg.section("mythic-anvil");
            return section == null ? def : section.getDouble(key, def);
        } catch (Exception e) {
            return def;
        }
    }

    private static boolean anvilFlag(String key, boolean def) {
        try {
            me.Beheld.hexedAlpha.core.HexConfig cfg = me.Beheld.hexedAlpha.core.HexConfig.get();
            if (cfg == null) return def;
            org.bukkit.configuration.ConfigurationSection section = cfg.section("mythic-anvil");
            return section == null ? def : section.getBoolean(key, def);
        } catch (Exception e) {
            return def;
        }
    }

    /**
     * Tells the whole world a forge has begun.
     *
     * <p>Played <b>per player at their own position</b>, not at the anvil: {@code world.playSound}
     * attenuates with distance and fades out past roughly sixteen blocks, which is the opposite of the
     * intent. Everyone in the world should hear this at full volume.
     *
     * <p>The chat line deliberately does <b>not</b> name the hex. Announcing which hex is on the anvil
     * would hand every rival the one piece of information a competitor most wants.
     */
    private void announceForge(World world) {
        try {
            if (!anvilFlag("broadcast-forge-sound", true)) return;
            boolean chat = anvilFlag("broadcast-forge-message", true);
            for (Player p : world.getPlayers()) {
                p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 1.0f, 0.8f);
                if (chat) {
                    p.sendMessage(net.kyori.adventure.text.Component.text(
                            "A forge has begun. Somewhere, an anvil is burning.",
                            net.kyori.adventure.text.format.NamedTextColor.DARK_PURPLE));
                }
            }
        } catch (Exception e) {
            // Cosmetic: a broadcast fault must never abort the ritual it is announcing.
        }
    }

    private ItemDisplay spawnDisplay(ItemStack model) {
        World world = center.getWorld();
        Location spawn = anvil.clone().add(0.5, LoadedAnvil.DISPLAY_HEIGHT, 0.5);
        ItemDisplay disp = (ItemDisplay) world.spawnEntity(spawn, EntityType.ITEM_DISPLAY);
        disp.setItemStack(model.clone());
        disp.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
        disp.setBillboard(Display.Billboard.VERTICAL);
        disp.setBrightness(new Display.Brightness(15, 15));
        // A multiplier on 64 blocks, not a distance. Raised with the scale: a bigger item should be
        // readable from further off.
        disp.setViewRange((float) anvilNumber("display-view-range", 2.5));
        disp.setShadowRadius(0f);
        disp.setShadowStrength(0f);
        disp.setPersistent(false);
        // Scale is config-driven: 0.35 was small enough that the floating inputs read as specks from
        // more than a few blocks away. The two displays orbit at angle and angle+PI, so their
        // separation is a constant 2*radius (1.10 to 1.70 blocks) and never narrows - at 0.7 each they
        // still clear each other by roughly 0.4 blocks at the tightest point.
        float scale = (float) anvilNumber("display-scale", 0.7);
        disp.setTransformation(new Transformation(
                new Vector3f(0f, 0f, 0f),
                new Quaternionf(),
                new Vector3f(scale, scale, scale),
                new Quaternionf()));
        return disp;
    }
}
