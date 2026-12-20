package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The mask everyone else can see: a small display entity floating at the holder's head.
 *
 * <p><b>This follows the player; it is not mounted on them.</b> The brief asked for a passenger at
 * head height with a TextDisplay fallback "if passengers cause issues with vehicles/elytra". They
 * do, reliably: vanilla refuses to start a glide while an entity is riding you, so a mounted mask
 * would quietly cost every Persona holder their elytra. A display teleported to head height each
 * tick looks identical from outside, interpolates smoothly thanks to
 * {@link Display#setTeleportDuration(int)}, and cannot interact with riding at all. The
 * {@code text-fallback} config key still forces the plainer TextDisplay glyph for anyone who wants
 * it or whose pack has no mask models.
 *
 * <p>The mask is a <b>deliberate tell</b>. An enemy who can read the stance can play around it, so
 * it is drawn for everyone rather than privately for the holder.
 */
final class PersonaMaskDisplay {

    /** Marks a display this class owns, so a stray one left by a crash can be recognised. */
    private static final NamespacedKey OWNED_KEY = new NamespacedKey("hexed", "persona_mask_display");

    private final Map<UUID, Entity> displays = new HashMap<>();
    /** The mask each live display is currently showing, so it is only rebuilt on a real change. */
    private final Map<UUID, PersonaMask> shown = new HashMap<>();

    private static boolean textFallback() {
        HexConfig cfg = HexConfig.get();
        return cfg != null && cfg.flag("persona", "mask", "text-fallback", false);
    }

    private static double heightOffset() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 0.45 : cfg.number("persona", "mask", "height-offset", 0.45);
    }

    private static double scale() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 0.55 : cfg.number("persona", "mask", "scale", 0.55);
    }

    /** @return the configured resource-pack model for a mask, or blank to keep the vanilla item. */
    private static String modelFor(PersonaMask mask) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return "";
        String raw = cfg.string("persona", "mask", "model-" + mask.id(), "");
        return raw == null ? "" : raw.trim();
    }

    /**
     * Brings the holder's mask display in line with {@code mask}, spawning or respawning it as
     * needed, then parks it above their head.
     *
     * <p>Called every tick from the holder sweep. Everything but the teleport is skipped when
     * nothing has changed, so the steady-state cost is one move per holder per tick.
     */
    void update(Player player, PersonaMask mask) {
        UUID id = player.getUniqueId();
        Entity existing = displays.get(id);

        boolean wrongType = existing != null
                && (textFallback() ? !(existing instanceof TextDisplay)
                                   : !(existing instanceof ItemDisplay));
        if (existing != null && (!existing.isValid() || wrongType
                || existing.getWorld() != player.getWorld())) {
            discard(existing);
            displays.remove(id);
            shown.remove(id);
            existing = null;
        }

        if (existing == null) {
            existing = spawn(player, mask);
            if (existing == null) return;
            displays.put(id, existing);
            shown.put(id, mask);
        } else if (shown.get(id) != mask) {
            apply(existing, mask);
            shown.put(id, mask);
        }

        existing.teleport(anchor(player));
    }

    /** @return where the mask sits: just above the eyes, facing the way the player faces. */
    private Location anchor(Player player) {
        Location at = player.getEyeLocation().add(0, heightOffset(), 0);
        at.setPitch(0f);
        return at;
    }

    private Entity spawn(Player player, PersonaMask mask) {
        try {
            Location at = anchor(player);
            if (at.getWorld() == null) return null;

            if (textFallback()) {
                TextDisplay text = at.getWorld().spawn(at, TextDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTeleportDuration(2);
                    d.setViewRange(1.0f);
                    d.setDefaultBackground(false);
                    d.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
                });
                text.getPersistentDataContainer().set(OWNED_KEY, PersistentDataType.BOOLEAN, true);
                VfxSession.register(text, "persona", player.getUniqueId());
                apply(text, mask);
                return text;
            }

            ItemDisplay item = at.getWorld().spawn(at, ItemDisplay.class, d -> {
                d.setPersistent(false);
                // FIXED, not a billboard: the mask faces where the wearer faces, which is what
                // makes it read as worn rather than as a floating marker.
                d.setBillboard(Display.Billboard.FIXED);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(2);
                d.setViewRange(1.0f);
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
            });
            item.getPersistentDataContainer().set(OWNED_KEY, PersistentDataType.BOOLEAN, true);
            VfxSession.register(item, "persona", player.getUniqueId());
            apply(item, mask);
            return item;
        } catch (Exception ignored) {
            // A display that cannot be spawned costs the player a visual, never the ability.
            return null;
        }
    }

    private void apply(Entity display, PersonaMask mask) {
        float s = (float) scale();
        if (display instanceof TextDisplay text) {
            text.text(Component.text(mask.glyph(), mask.colour()));
            text.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(), new Vector3f(s * 2f, s * 2f, s * 2f),
                    new Quaternionf()));
            return;
        }
        if (!(display instanceof ItemDisplay item)) return;

        ItemStack stack = new ItemStack(mask.fallbackItem());
        String model = modelFor(mask);
        if (!model.isEmpty()) {
            try {
                NamespacedKey key = NamespacedKey.fromString(model);
                if (key != null) {
                    ItemMeta meta = stack.getItemMeta();
                    meta.setItemModel(key);
                    stack.setItemMeta(meta);
                }
            } catch (Exception ignored) {
                // An unparseable model key leaves the vanilla item showing, which is still a mask.
            }
        }
        item.setItemStack(stack);
        item.setTransformation(new Transformation(
                new Vector3f(), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
    }

    /** Drops the holder's mask display, if any. Safe to call for a player who never had one. */
    void remove(UUID id) {
        Entity display = displays.remove(id);
        shown.remove(id);
        discard(display);
    }

    /** Drops every live mask. Called from the listener's shutdown, so nothing survives a reload. */
    void removeAll() {
        for (Entity display : displays.values()) {
            discard(display);
        }
        displays.clear();
        shown.clear();
    }

    private void discard(Entity display) {
        if (display == null) return;
        try {
            VfxSession.unregister(display);
            display.remove();
        } catch (Exception ignored) {
            // Already gone, or the world unloaded under it. Either way there is nothing to clean.
        }
    }
}
