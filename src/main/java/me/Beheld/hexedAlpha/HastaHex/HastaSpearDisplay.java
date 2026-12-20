package me.Beheld.hexedAlpha.HastaHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * A spear-shaped {@link ItemDisplay} that points where it is going.
 *
 * <p>Used by the Harpoon tip. It was shared by three sessions before the hex was simplified, and
 * is kept general enough for the next one that needs a spear in flight.
 *
 * <p><b>Oriented through the display's own yaw and pitch, not through its Transformation.</b> A
 * display's location rotation turns its whole rendering, which is exactly what is wanted for a
 * thrown spear. {@code VfxModels} deliberately flattens yaw and pitch for the opposite reason: its
 * shapes must not inherit the caster's facing. Both are correct for their own job, and mixing the
 * two up is what made Dawnbreaker's beam point sideways.
 *
 * <p>Cosmetic. Every method swallows failure and no caller checks a return value, because a
 * projectile that cannot draw itself must still fly, still hit and still be cleaned up.
 */
final class HastaSpearDisplay {

    /** Marks a display this class owns, so a stray one left by a crash is recognisable. */
    private static final NamespacedKey OWNED_KEY = new NamespacedKey("hexed", "hasta_spear_display");

    private ItemDisplay display;

    /**
     * Spawns the display at {@code at}, pointing along {@code direction}.
     *
     * @param glowing whether to force full brightness, so the tip reads at night
     */
    HastaSpearDisplay(Location at, Vector direction, Material material, double scale,
                      boolean glowing, UUID owner) {
        try {
            if (at.getWorld() == null) return;
            Location spawn = oriented(at, direction);
            float s = (float) scale;
            display = at.getWorld().spawn(spawn, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setBillboard(Display.Billboard.FIXED);
                d.setTeleportDuration(1);
                d.setViewRange(1.2f);
                if (glowing) d.setBrightness(new Display.Brightness(15, 15));
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.THIRDPERSON_RIGHTHAND);
                d.setTransformation(new Transformation(
                        new Vector3f(), new Quaternionf(), new Vector3f(s, s, s),
                        new Quaternionf()));
            });
            display.setItemStack(spear(material));
            display.getPersistentDataContainer().set(OWNED_KEY, PersistentDataType.BOOLEAN, true);
            VfxSession.register(display, "hasta", owner);
        } catch (Exception ignored) {
            // No display is a worse-looking ability, never a broken one.
            display = null;
        }
    }

    /** Moves the display, re-pointing it along its new direction. */
    void move(Location to, Vector direction) {
        if (display == null || !display.isValid()) return;
        try {
            display.teleport(oriented(to, direction));
        } catch (Exception ignored) {
            // A failed move costs one frame.
        }
    }

    /** Removes the display. Idempotent, and the only place one is despawned. */
    void remove() {
        if (display == null) return;
        try {
            VfxSession.unregister(display);
            display.remove();
        } catch (Exception ignored) {
            // Already gone, or its world unloaded.
        }
        display = null;
    }

    private static Location oriented(Location at, Vector direction) {
        Location out = at.clone();
        if (direction != null && direction.lengthSquared() > 1.0E-6) {
            out.setDirection(direction);
        }
        return out;
    }

    /**
     * The item shown.
     *
     * <p>Takes the configured projectile model when one is set, so a pack that gives Hasta a custom
     * spear sees that spear in flight rather than a vanilla iron one. Blank keeps the vanilla item.
     */
    private static ItemStack spear(Material material) {
        ItemStack stack = new ItemStack(material);
        try {
            HexConfig cfg = HexConfig.get();
            String raw = cfg == null ? null
                    : cfg.string("hasta", "harpoon", "projectile-model", null);
            if (raw == null || raw.isBlank()) return stack;
            NamespacedKey key = NamespacedKey.fromString(raw.trim());
            if (key == null) return stack;
            ItemMeta meta = stack.getItemMeta();
            meta.setItemModel(key);
            stack.setItemMeta(meta);
        } catch (Exception ignored) {
            // An unparseable model leaves the vanilla item showing, which is still a spear.
        }
        return stack;
    }
}
