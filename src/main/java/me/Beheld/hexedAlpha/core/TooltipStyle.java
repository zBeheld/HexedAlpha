package me.Beheld.hexedAlpha.core;

import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The coloured tooltip frame behind a hex weapon, and the vanilla lines it hides.
 *
 * <p>Two separate 1.21.5 item components, applied together because they are one visual decision:
 *
 * <ul>
 *   <li><b>{@code tooltip_style}</b> points at a nine-slice background and frame in the resource
 *       pack, so each hex's tooltip carries its own colour and, for seven of them, an animated
 *       border. Set on the {@link ItemMeta}.
 *   <li><b>{@code tooltip_display}</b> hides vanilla blocks the lore already says better. Set on the
 *       {@link ItemStack}, which is why both halves cannot be done at one level.
 * </ul>
 *
 * <p><b>Everything degrades to vanilla.</b> A player without the pack sees a normal tooltip: an
 * unknown {@code tooltip_style} is ignored by the client rather than erroring, which is what makes
 * this safe to ship before the pack reaches everyone. A blank config value removes the component
 * entirely, so a server that never installs the pack can switch the whole thing off.
 *
 * <p><b>Enchantments are not hidden by default, deliberately.</b> The brief allows it only if the
 * lore re-lists the enchantments that matter, and the lore does not: hiding them would delete
 * information with nothing standing in for it. The key is honoured if an owner adds it, since by
 * then they have decided their own pack says it some other way.
 */
public final class TooltipStyle {

    /** What {@code style.hide-vanilla-lines} ships with. Enchantments are absent on purpose. */
    private static final List<String> DEFAULT_HIDDEN = List.of("attribute_modifiers", "unbreakable");

    private TooltipStyle() {
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    /**
     * @return the configured style key for this hex, or {@code null} for "leave it vanilla"
     *
     * <p>Read per call rather than cached, so {@code /hexreload} followed by picking the weapon up
     * again is enough to change it. Reads through {@link HexConfig#section} because the key lives
     * under {@code weapon}, beside {@code item-model}, rather than under an ability.
     */
    private static String configuredStyle(String hexId) {
        try {
            HexConfig cfg = HexConfig.get();
            if (cfg == null) return "hexedalpha:" + hexId;
            ConfigurationSection section = cfg.section("hexes." + hexId + ".weapon");
            if (section == null) return "hexedalpha:" + hexId;
            String raw = section.getString("tooltip-style", "hexedalpha:" + hexId);
            return raw == null || raw.isBlank() ? null : raw.trim();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * @return the vanilla tooltip blocks to hide
     *
     * <p>Names are matched against {@link DataComponentTypes} by their key, so the config reads as
     * {@code attribute_modifiers} rather than as a Java constant, and an unknown name is reported
     * once rather than failing the item.
     */
    private static List<DataComponentType> hiddenComponents() {
        List<DataComponentType> out = new ArrayList<>();
        HexConfig cfg = HexConfig.get();
        List<String> names = cfg == null ? DEFAULT_HIDDEN
                : cfg.styleList("hide-vanilla-lines", DEFAULT_HIDDEN);
        if (names == null || names.isEmpty()) return out;

        for (String name : names) {
            if (name == null || name.isBlank()) continue;
            switch (name.trim().toLowerCase(Locale.ROOT)) {
                case "attribute_modifiers" -> out.add(DataComponentTypes.ATTRIBUTE_MODIFIERS);
                case "unbreakable" -> out.add(DataComponentTypes.UNBREAKABLE);
                case "enchantments" -> out.add(DataComponentTypes.ENCHANTMENTS);
                case "stored_enchantments" -> out.add(DataComponentTypes.STORED_ENCHANTMENTS);
                case "dyed_color" -> out.add(DataComponentTypes.DYED_COLOR);
                case "can_break" -> out.add(DataComponentTypes.CAN_BREAK);
                case "can_place_on" -> out.add(DataComponentTypes.CAN_PLACE_ON);
                default -> Bukkit.getLogger().warning("[HexedAlpha] style.hide-vanilla-lines: '"
                        + name + "' is not a hideable component, skipped.");
            }
        }
        return out;
    }

    // ==============================================================================================
    //  Applying
    // ==============================================================================================

    /**
     * Sets the style on a meta being built, for the creation paths that only have one.
     *
     * @return whether the meta was changed
     */
    public static boolean applyStyle(ItemMeta meta, String hexId) {
        if (meta == null || hexId == null) return false;
        try {
            String wanted = configuredStyle(hexId);
            NamespacedKey current = meta.getTooltipStyle();

            if (wanted == null) {
                if (current == null) return false;
                meta.setTooltipStyle(null);
                return true;
            }
            NamespacedKey key = NamespacedKey.fromString(wanted);
            if (key == null) {
                Bukkit.getLogger().warning("[HexedAlpha] Invalid tooltip-style for " + hexId
                        + ": '" + wanted + "' — skipped; the weapon keeps the vanilla tooltip.");
                return false;
            }
            if (key.equals(current)) return false;
            meta.setTooltipStyle(key);
            return true;
        } catch (Exception e) {
            Bukkit.getLogger().warning("[HexedAlpha] " + hexId
                    + " weapon: could not apply tooltip-style (" + e.getMessage() + ")");
            return false;
        }
    }

    /**
     * Applies both halves to a finished item.
     *
     * @return whether the item was changed, so a caller can skip writing it back
     */
    public static boolean apply(ItemStack stack, String hexId) {
        if (stack == null || hexId == null) return false;
        boolean changed = false;
        try {
            ItemMeta meta = stack.getItemMeta();
            if (meta != null && applyStyle(meta, hexId)) {
                stack.setItemMeta(meta);
                changed = true;
            }
            changed |= applyHidden(stack);
        } catch (Exception e) {
            Bukkit.getLogger().warning("[HexedAlpha] " + hexId
                    + " weapon: could not style the tooltip (" + e.getMessage() + ")");
        }
        return changed;
    }

    /**
     * Hides the configured vanilla blocks.
     *
     * <p>Compared before writing, because this runs on every hex item a player holds and rewriting
     * an unchanged component would dirty the stack on every pass.
     */
    private static boolean applyHidden(ItemStack stack) {
        try {
            List<DataComponentType> hide = hiddenComponents();
            TooltipDisplay existing = stack.getData(DataComponentTypes.TOOLTIP_DISPLAY);

            if (hide.isEmpty()) {
                if (existing == null || existing.hiddenComponents().isEmpty()) return false;
                stack.resetData(DataComponentTypes.TOOLTIP_DISPLAY);
                return true;
            }
            if (existing != null && existing.hiddenComponents().size() == hide.size()
                    && existing.hiddenComponents().containsAll(hide)) {
                return false;
            }
            TooltipDisplay.Builder builder = TooltipDisplay.tooltipDisplay();
            for (DataComponentType type : hide) {
                builder.addHiddenComponents(type);
            }
            stack.setData(DataComponentTypes.TOOLTIP_DISPLAY, builder.build());
            return true;
        } catch (Exception ignored) {
            // An item or server that will not take the component keeps the vanilla tooltip.
            return false;
        }
    }

    /**
     * Stamps an item that is already in the world, if it is a hex weapon that wants it.
     *
     * <p><b>The one-time refresh for existing items.</b> Thousands of hex weapons already exist in
     * chests and inventories, forged before any of this, and nothing else would ever give them a
     * frame. This is called from the paths that see an item without costing anything to watch: a
     * join, a hotbar switch, an inventory opening.
     *
     * <p>Identification is by PDC through {@link HexRegistry#hexFor}, never by name or material, so
     * a player-renamed sword is never touched and a hex weapon always is.
     *
     * <p><b>Not {@code HexForge.hexIdOf}.</b> That identifies an unforged hex <i>token</i> by a
     * different PDC key, so using it here would quietly match nothing: every forged weapon in the
     * game would come back null and keep the vanilla tooltip, with no error to show for it.
     *
     * @return whether the item was changed
     */
    public static boolean refresh(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return false;
        try {
            HexRegistry registry = me.Beheld.hexedAlpha.HexedAlpha.getInstance() == null
                    ? null : me.Beheld.hexedAlpha.HexedAlpha.getInstance().getHexRegistry();
            if (registry == null) return false;
            Hex hex = registry.hexFor(stack);
            if (hex == null) return false;
            // Same items, same moments: a weapon forged before its model existed picks it up here.
            boolean changed = me.Beheld.hexedAlpha.MythicAnvil.HexForge
                    .refreshItemModel(stack, hex.id());
            return apply(stack, hex.id()) | changed;
        } catch (Exception ignored) {
            return false;
        }
    }
}
