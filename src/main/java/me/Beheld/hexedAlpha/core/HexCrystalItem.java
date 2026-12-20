package me.Beheld.hexedAlpha.core;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The hex crystals: PDC-tagged candles the altar consumes to forge a hex weapon.
 *
 * <p><b>The PDC tag is the identity.</b> The display name is cosmetic and a player can reproduce it in
 * an anvil for the price of one level, so nothing in this plugin — and nothing consuming these — may
 * match on it. {@link #readHexId(ItemStack)} is the only supported way to ask what a crystal is.
 *
 * <p>Crystals of different hexes never stack, because their PDC differs; crystals of the same hex do.
 *
 * <p><b>This class holds the only copy of the crystal table</b>, ingredients included. {@code
 * HexRecipes} registers from it and {@code /hexrecipes} renders from it, so neither contains a material
 * literal and the GUI cannot drift out of step with what the recipes actually accept.
 */
public final class HexCrystalItem {

    /**
     * The tag every crystal carries, holding its hex id.
     *
     * <p>Namespaced to the plugin rather than the bare {@code "hexed"} literal the older item classes
     * use, because this key is a cross-plugin contract: the altar reads it. The plugin is named
     * {@code HexedAlpha}, so this resolves to {@code hexedalpha:hex_crystal}.
     *
     * <p>Safe as a static: {@code instance = this} is the first statement of {@code onEnable}, and
     * nothing can class-load this before then.
     */
    public static final NamespacedKey CRYSTAL_KEY =
            new NamespacedKey(HexedAlpha.getInstance(), "hex_crystal");

    /**
     * One crystal: its appearance and its recipe.
     *
     * <p>Every crystal shares one shape — corners, edges, centre — so these three materials are the
     * whole difference between them:
     *
     * <pre>
     *   C E C
     *   E M E
     *   C E C
     * </pre>
     */
    public record Crystal(String hexId, Material candle, String displayName, TextColor colour,
                          Material corner, Material edge, Material centre) {
    }

    /**
     * Every crystal, in a stable order for tab completion and the GUI.
     *
     * <p>Incendium is <b>orange</b>, not red. It and Sanguis both shipped as red candles in the first
     * draft, which left two crystals mechanically distinct but visually identical in an inventory and in
     * the altar's requirement display. Red suits blood more than fire, so Incendium moved; a crimson
     * candle does not exist, candles come only in the sixteen dye colours.
     */
    private static final Map<String, Crystal> CRYSTALS = new LinkedHashMap<>();

    /**
     * <b>Three hexes deliberately have no crystal.</b> Sculk predates the crystal system and keeps
     * its own direct recipe in {@code HexRecipes}; Creeper and Fulminare have recipes that are
     * switched off. They are reachable through the Mythic Anvil and the give commands, so the
     * absence is a recipe decision rather than a gap. Anything checking that every hex is craftable
     * has to exempt them.
     */

    static {
        put(new Crystal("incendium", Material.ORANGE_CANDLE, "Ember Crystal", HexColors.INCENDIUM,
                Material.NETHER_WART, Material.MAGMA_CREAM, Material.NETHERITE_SCRAP));
        put(new Crystal("sanguis", Material.RED_CANDLE, "Blood Crystal", HexColors.SANGUIS,
                Material.REDSTONE, Material.REDSTONE, Material.GUNPOWDER));
        put(new Crystal("aranea", Material.WHITE_CANDLE, "Silk Crystal", HexColors.ARANEA,
                Material.STRING, Material.COBWEB, Material.FERMENTED_SPIDER_EYE));
        // Not a candle: a shard cannot be placed as a block at all, so it needs no guard of its own.
        // The placement block stays generic (it keys on the PDC tag, not on the material).
        put(new Crystal("altum", Material.PRISMARINE_SHARD, "Tide Crystal", HexColors.ALTUM,
                Material.DRIED_KELP, Material.INK_SAC, Material.NAUTILUS_SHELL));
        put(new Crystal("speed", Material.YELLOW_CANDLE, "Swift Crystal", HexColors.SPEED,
                Material.SUGAR, Material.BLUE_ICE, Material.RABBIT_FOOT));
        put(new Crystal("strength", Material.BLACK_CANDLE, "Titan Crystal", HexColors.STRENGTH,
                Material.GOLD_INGOT, Material.BLAZE_POWDER,
                Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
        put(new Crystal("ice", Material.LIGHT_BLUE_CANDLE, "Rime Crystal", HexColors.ICE,
                Material.DIAMOND, Material.BLUE_ICE, Material.DIAMOND_BLOCK));
        put(new Crystal("lux", Material.CANDLE, "Dawn Crystal", HexColors.LUX,
                Material.GLOWSTONE, Material.SHROOMLIGHT, Material.BEACON));
        put(new Crystal("gravitas", Material.GRAY_CANDLE, "Lodestone Crystal", HexColors.GRAVITAS,
                Material.OBSIDIAN, Material.BREEZE_ROD, Material.LODESTONE));
        put(new Crystal("tempus", Material.BROWN_CANDLE, "Hourglass Crystal", HexColors.TEMPUS,
                Material.CLOCK, Material.SAND, Material.RECOVERY_COMPASS));
        put(new Crystal("pallor", Material.LIGHT_GRAY_CANDLE, "Pale Crystal", HexColors.PALLOR,
                Material.PALE_OAK_LOG, Material.RESIN_CLUMP, Material.CREAKING_HEART));
        put(new Crystal("aurum", Material.PINK_CANDLE, "Gilded Crystal", HexColors.AURUM,
                Material.GOLD_BLOCK, Material.GILDED_BLACKSTONE, Material.PIGLIN_HEAD));
        put(new Crystal("speculum", Material.PURPLE_CANDLE, "Mirror Crystal", HexColors.SPECULUM,
                Material.TINTED_GLASS, Material.AMETHYST_SHARD, Material.END_CRYSTAL));
        // Vorax REUSES strength's black candle. Exactly five candle colours were free and six
        // new hexes needed one, so one repeat was unavoidable; crystals are identified by PDC,
        // not by material, and the two recipes differ in every ingredient, so nothing collides.
        // The distinct display name and glint are what keep them apart in an inventory.
        put(new Crystal("vorax", Material.BLACK_CANDLE, "Maw Crystal", HexColors.VORAX,
                Material.ROTTEN_FLESH, Material.BONE_BLOCK, Material.SNIFFER_EGG));
        put(new Crystal("persona", Material.GREEN_CANDLE, "Mask Crystal", HexColors.PERSONA,
                Material.CARVED_PUMPKIN, Material.INK_SAC, Material.SKELETON_SKULL));
        put(new Crystal("augurium", Material.MAGENTA_CANDLE, "Omen Crystal",
                HexColors.AUGURIUM, Material.OMINOUS_BOTTLE, Material.AMETHYST_SHARD,
                Material.ENDER_EYE));
        put(new Crystal("hasta", Material.BLUE_CANDLE, "Lance Crystal", HexColors.HASTA,
                Material.SADDLE, Material.IRON_INGOT, Material.IRON_HORSE_ARMOR));
        put(new Crystal("aegis", Material.LIME_CANDLE, "Bulwark Crystal", HexColors.AEGIS,
                Material.IRON_BLOCK, Material.SHIELD, Material.HEAVY_CORE));
        // IRON_CHAIN, not CHAIN: the plain chain was renamed when the copper variants
        // arrived, and Material.CHAIN does not exist on 1.21.11.
        put(new Crystal("vinculum", Material.CYAN_CANDLE, "Pact Crystal", HexColors.VINCULUM,
                Material.IRON_CHAIN, Material.LEAD, Material.HEART_OF_THE_SEA));
    }

    private static void put(Crystal crystal) {
        CRYSTALS.put(crystal.hexId(), crystal);
    }

    private HexCrystalItem() {
    }

    /** @return the hex ids that have a crystal, in display order. */
    public static Set<String> hexIds() {
        return CRYSTALS.keySet();
    }

    /** @return every crystal definition, in display order. The single source for recipes and the GUI. */
    public static Collection<Crystal> all() {
        return CRYSTALS.values();
    }

    /** @return the definition for a hex id, or {@code null} if that hex has no crystal. */
    public static Crystal definition(String hexId) {
        return hexId == null ? null : CRYSTALS.get(hexId.toLowerCase(Locale.ROOT));
    }

    /**
     * Builds one crystal.
     *
     * @return the item, or {@code null} if {@code hexId} has no crystal defined.
     */
    public static ItemStack create(String hexId) {
        Crystal crystal = definition(hexId);
        if (crystal == null) return null;

        ItemStack item = new ItemStack(crystal.candle());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;   // no meta on this material: a valid candle, just untagged

        meta.getPersistentDataContainer().set(
                CRYSTAL_KEY, PersistentDataType.STRING, crystal.hexId());

        meta.displayName(Component.text(crystal.displayName(), crystal.colour())
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Forges the " + capitalise(crystal.hexId()) + " Hex.",
                        NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)));

        // The glint is what separates a crystal from a vanilla candle at a glance. It is not identity —
        // see readHexId — but it stops a player mistaking one for decoration.
        meta.setEnchantmentGlintOverride(true);

        // The crystal wears its hex's tooltip frame, so a candle in a chest reads as that hex before
        // it is ever forged. Style only, not the hidden-component half: a candle has no attribute
        // block and no durability, so there would be nothing for it to hide.
        TooltipStyle.applyStyle(meta, crystal.hexId());

        item.setItemMeta(meta);
        return item;
    }

    /**
     * Reads a crystal's hex id.
     *
     * @return the hex id, or {@code null} for a null stack, a stack with no meta, or any item not
     *         carrying {@link #CRYSTAL_KEY}. <b>Every caller must handle null.</b> A renamed vanilla
     *         candle returns null here, which is the whole point.
     */
    public static String readHexId(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return null;
        if (!stack.hasItemMeta()) return null;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return null;
        return meta.getPersistentDataContainer().get(CRYSTAL_KEY, PersistentDataType.STRING);
    }

    /** @return whether this stack is any hex crystal. */
    public static boolean isCrystal(ItemStack stack) {
        return readHexId(stack) != null;
    }

    /** @return the hex id capitalised for display. */
    public static String capitalise(String hexId) {
        if (hexId == null || hexId.isEmpty()) return "Unknown";
        return Character.toUpperCase(hexId.charAt(0)) + hexId.substring(1);
    }
}
