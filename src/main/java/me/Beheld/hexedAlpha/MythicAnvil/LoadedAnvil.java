package me.Beheld.hexedAlpha.MythicAnvil;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The idle, pre-ritual state of a Mythic Anvil: up to two inputs (a hex and/or a weapon) loaded onto
 * the anvil and shown as small {@link ItemDisplay} entities slowly orbiting above it, with a faint
 * enchant-glyph shimmer — the "items floating on the altar" look, modelled on the Botania Runic
 * Altar. As soon as a valid hex+weapon pair is present the manager promotes this into a
 * {@link MythicRitual}; the two displays are then adopted by the ritual so there is no visible pop.
 *
 * <p>Only ever one input sits here in steady state: an incompatible second input is rejected before
 * it is consumed, and a compatible one immediately starts the ritual.
 */
final class LoadedAnvil {

    // Orbit + presentation tuning.
    static final double DISPLAY_HEIGHT = 1.35;   // blocks above the anvil block corner
    static final double ORBIT_RADIUS = 0.55;
    static final float DISPLAY_SCALE = 0.35f;
    private static final double IDLE_ORBIT_SPEED = 0.05;   // radians per tick
    private static final double BOB_AMPLITUDE = 0.06;

    private final Location anvil;          // the anvil block location
    private final Location center;         // orbit centre above the anvil

    private ItemStack hex;
    private ItemStack weapon;
    private ItemDisplay hexDisplay;
    private ItemDisplay weaponDisplay;

    /** Which input was loaded most recently — the one an empty-handed sneak-click hands back. */
    private boolean lastWasHex;

    private BukkitTask task;
    private int ticks;

    LoadedAnvil(JavaPlugin plugin, Location anvil) {
        this.anvil = anvil.clone();
        this.center = anvil.clone().add(0.5, DISPLAY_HEIGHT, 0.5);
        this.task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    boolean hasHex() {
        return hex != null;
    }

    boolean hasWeapon() {
        return weapon != null;
    }

    boolean isEmpty() {
        return hex == null && weapon == null;
    }

    ItemStack getHex() {
        return hex;
    }

    ItemStack getWeapon() {
        return weapon;
    }

    /** Loads a single hex item and spawns its floating display. */
    void loadHex(ItemStack single) {
        this.hex = single;
        this.hexDisplay = spawnDisplay(single);
        this.lastWasHex = true;
    }

    /** Loads a single weapon and spawns its floating display. */
    void loadWeapon(ItemStack single) {
        this.weapon = single;
        this.weaponDisplay = spawnDisplay(single);
        this.lastWasHex = false;
    }

    /**
     * Hands back the most recently loaded input, removing it and its display. Returns {@code null}
     * if nothing is loaded.
     */
    ItemStack retrieveLast() {
        if (lastWasHex && hex != null) {
            ItemStack out = hex;
            hex = null;
            removeDisplay(hexDisplay);
            hexDisplay = null;
            lastWasHex = false;   // fall back to the weapon (if any) as the next retrievable
            return out;
        }
        if (weapon != null) {
            ItemStack out = weapon;
            weapon = null;
            removeDisplay(weaponDisplay);
            weaponDisplay = null;
            lastWasHex = true;
            return out;
        }
        if (hex != null) {
            ItemStack out = hex;
            hex = null;
            removeDisplay(hexDisplay);
            hexDisplay = null;
            return out;
        }
        return null;
    }

    /**
     * Detaches the live displays (hex first, then weapon) without removing them, so an ownership
     * transfer to a starting ritual is seamless. Stops the idle animation.
     */
    List<ItemDisplay> detachDisplays() {
        List<ItemDisplay> out = new ArrayList<>();
        if (hexDisplay != null) out.add(hexDisplay);
        if (weaponDisplay != null) out.add(weaponDisplay);
        hexDisplay = null;
        weaponDisplay = null;
        stopTask();
        return out;
    }

    /** Drops any loaded inputs at the anvil and tears the idle state down (used on break/disable). */
    void dropInputsAndClose() {
        World world = anvil.getWorld();
        Location drop = anvil.clone().add(0.5, 1.0, 0.5);
        if (world != null) {
            if (hex != null) world.dropItemNaturally(drop, hex);
            if (weapon != null) world.dropItemNaturally(drop, weapon);
        }
        close();
    }

    /** Removes displays and stops the idle animation without returning the inputs. */
    void close() {
        removeDisplay(hexDisplay);
        removeDisplay(weaponDisplay);
        hexDisplay = null;
        weaponDisplay = null;
        stopTask();
    }

    private void stopTask() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    // --- Idle animation ---

    private void tick() {
        ticks++;
        World world = center.getWorld();
        if (world == null) return;

        double angle = ticks * IDLE_ORBIT_SPEED;
        double bob = Math.sin(ticks * 0.08) * BOB_AMPLITUDE;

        // Two inputs sit opposite each other; a lone input just circles on its own.
        if (hexDisplay != null) {
            moveDisplay(hexDisplay, angle, bob);
        }
        if (weaponDisplay != null) {
            moveDisplay(weaponDisplay, angle + Math.PI, bob);
        }

        // Faint enchant-glyph shimmer drifting up over the anvil.
        if (ticks % 4 == 0) {
            world.spawnParticle(Particle.ENCHANT, center.clone().add(0, 0.15, 0), 2, 0.25, 0.3, 0.25, 0.01);
        }
    }

    private void moveDisplay(ItemDisplay display, double angle, double bob) {
        if (!display.isValid()) return;
        Location loc = center.clone().add(
                Math.cos(angle) * ORBIT_RADIUS,
                bob,
                Math.sin(angle) * ORBIT_RADIUS);
        loc.setYaw((float) Math.toDegrees(-angle));
        display.teleport(loc);
    }

    private ItemDisplay spawnDisplay(ItemStack model) {
        World world = center.getWorld();
        ItemDisplay disp = (ItemDisplay) world.spawnEntity(center, EntityType.ITEM_DISPLAY);
        disp.setItemStack(model.clone());
        disp.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
        disp.setBillboard(Display.Billboard.VERTICAL);
        disp.setBrightness(new Display.Brightness(15, 15));
        disp.setViewRange(1.5f);
        disp.setShadowRadius(0f);
        disp.setShadowStrength(0f);
        disp.setPersistent(false);
        disp.setTransformation(new Transformation(
                new Vector3f(0f, 0f, 0f),
                new Quaternionf(),
                new Vector3f(DISPLAY_SCALE, DISPLAY_SCALE, DISPLAY_SCALE),
                new Quaternionf()));
        return disp;
    }

    private void removeDisplay(ItemDisplay display) {
        if (display != null && display.isValid()) {
            display.remove();
        }
    }
}
