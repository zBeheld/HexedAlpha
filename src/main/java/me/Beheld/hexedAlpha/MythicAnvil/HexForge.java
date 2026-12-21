package me.Beheld.hexedAlpha.MythicAnvil;

import me.Beheld.hexedAlpha.AnvilListener;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexItem;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexListener;
import me.Beheld.hexedAlpha.AltumHex.AltumHexItem;
import me.Beheld.hexedAlpha.AltumHex.AltumHexListener;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexItem;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexListener;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexItem;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexListener;
import me.Beheld.hexedAlpha.IceHex.IceHexItem;
import me.Beheld.hexedAlpha.LuxHex.LuxHexItem;
import me.Beheld.hexedAlpha.LuxHex.LuxHexListener;
import me.Beheld.hexedAlpha.IceHex.IceHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexItem;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexItem;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener;
import me.Beheld.hexedAlpha.SculkHex.SculkHexItem;
import me.Beheld.hexedAlpha.SculkHex.SculkHexListener;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexItem;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexListener;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.TooltipStyle;
import org.bukkit.configuration.ConfigurationSection;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;

/**
 * The single hex-to-weapon forging path, lifted verbatim out of the old {@code AnvilListener}
 * {@code PrepareAnvilEvent} handler so the Mythic Anvil ritual mints a result that is byte-for-byte
 * identical to what the vanilla anvil used to produce (same names, PDC keys, item models, lore built
 * through {@link me.Beheld.hexedAlpha.core.lore.LoreBuilder}, and preserved enchants).
 *
 * <p>Nothing here talks to a UI or an event — {@link #forge(ItemStack, ItemStack)} is a pure
 * function from (weapon, hex) to the forged weapon, returning {@code null} for any invalid pairing.
 */
public final class HexForge {

    private HexForge() {
    }

    /**
     * Points a forged weapon at its custom model, if the server has configured one.
     *
     * <p>Uses the {@code item_model} component rather than {@code custom_model_data}. The integer
     * predicate system was restructured in 1.21.4 and the old approach is legacy; {@code item_model}
     * names a model definition directly and cannot be ambiguous. (The Fulminare staff still uses
     * {@code setCustomModelData(1)} and is worth migrating separately.)
     *
     * <p>Read from config so a pack can be repointed without a rebuild. A <b>blank</b> value means
     * "no custom model" — a server running without the resource pack gets vanilla appearance rather
     * than a pointer to a model nobody has.
     *
     * <p><b>Read by absolute path, not through {@code HexConfig.string}.</b> That accessor builds
     * {@code hexes.<hex>.abilities.<section>.<key>}, so it would look for the block inside
     * {@code abilities:}. {@code weapon} is a sibling of {@code abilities:}, not an ability, so the
     * section is fetched directly.
     *
     * <p>A malformed key is logged and skipped, never thrown. {@link NamespacedKey#fromString(String)}
     * returns {@code null} rather than throwing, and the surrounding catch covers everything else:
     * this runs inside the forge, where an exception would consume the player's weapon and their hex
     * and hand back nothing.
     */
    private static void applyItemModel(ItemMeta meta, String hexId, String defaultModel) {
        try {
            HexConfig cfg = HexConfig.get();
            String raw = defaultModel;
            if (cfg != null) {
                ConfigurationSection section = cfg.section("hexes." + hexId + ".weapon");
                if (section != null) raw = section.getString("item-model", defaultModel);
            }
            if (raw == null || raw.isBlank()) return;

            // No namespace means minecraft:, which is where the rest of this plugin's models live.
            NamespacedKey key = NamespacedKey.fromString(raw);
            if (key == null) {
                Bukkit.getLogger().warning("[HexedAlpha] Invalid item-model for " + hexId
                        + ": '" + raw + "' — skipped; the weapon keeps its vanilla model.");
                return;
            }
            meta.setItemModel(key);
        } catch (Exception e) {
            Bukkit.getLogger().warning("[HexedAlpha] " + hexId
                    + " weapon: could not apply item-model (" + e.getMessage() + ")");
        }
    }

    /**
     * Gives an already-forged weapon its configured model, if it was forged without one.
     *
     * <p>The model is baked in when a weapon is forged, so one made while its {@code item-model} was
     * blank would stay vanilla forever. Only fills a gap: an item that already names a model keeps
     * it, and a hex with a blank or absent key is left alone.
     *
     * @return whether the item was changed
     */
    public static boolean refreshItemModel(ItemStack stack, String hexId) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null || meta.hasItemModel()) return false;
        applyItemModel(meta, hexId, null);
        if (!meta.hasItemModel()) return false;
        stack.setItemMeta(meta);
        return true;
    }

    /** @return the stable hex id of a loose hex item (e.g. {@code "sculk"}), or null if not a hex. */
    public static String hexIdOf(ItemStack item) {
        if (StrengthHexItem.isSHex(item)) return "strength";
        if (IceHexItem.isIceHex(item)) return "ice";
        if (SculkHexItem.isSculkHex(item)) return "sculk";
        if (SpeedHexItem.isSpeedHex(item)) return "speed";
        if (CreeperHexItem.isCreeperHex(item)) return "creeper";
        if (FulminareHexItem.isFulminareHex(item)) return "fulminare";
        if (AltumHexItem.isAltumHex(item)) return "altum";
        if (IncendiumHexItem.isIncendiumHex(item)) return "incendium";
        if (SanguisHexItem.isSanguisHex(item)) return "sanguis";
        if (AraneaHexItem.isAraneaHex(item)) return "aranea";
        if (LuxHexItem.isLuxHex(item)) return "lux";
        if (me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem.isGravitasHex(item)) return "gravitas";
        if (me.Beheld.hexedAlpha.TempusHex.TempusHexItem.isTempusHex(item)) return "tempus";
        if (me.Beheld.hexedAlpha.PallorHex.PallorHexItem.isPallorHex(item)) return "pallor";
        if (me.Beheld.hexedAlpha.AurumHex.AurumHexItem.isAurumHex(item)) return "aurum";
        if (me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexItem.isSpeculumHex(item)) return "speculum";
        if (me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem.isVoraxHex(item)) return "vorax";
        if (me.Beheld.hexedAlpha.PersonaHex.PersonaHexItem.isPersonaHex(item)) return "persona";
        if (me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexItem.isAuguriumHex(item)) return "augurium";
        if (me.Beheld.hexedAlpha.HastaHex.HastaHexItem.isHastaHex(item)) return "hasta";
        if (me.Beheld.hexedAlpha.AegisHex.AegisHexItem.isAegisHex(item)) return "aegis";
        if (me.Beheld.hexedAlpha.VinculumHex.VinculumHexItem.isVinculumHex(item)) return "vinculum";
        return null;
    }

    /** @return a hex id capitalised for display (e.g. {@code "sculk"} -> {@code "Sculk"}). */
    public static String displayName(String hexId) {
        if (hexId == null || hexId.isEmpty()) return "Unknown";
        return Character.toUpperCase(hexId.charAt(0)) + hexId.substring(1);
    }

    /**
     * @return whether the item is one of the raw hex consumables (a valid ritual "hex" input).
     *
     * <p>Sanguis was missing from this list, which meant the Mythic Anvil ritual silently refused to
     * accept the Sanguis Hex as an input even though {@link #forge} knew how to build a Bloodletter.
     * {@code /getallhexes} hid the bug by calling {@code forge} directly and never consulting this.
     */
    public static boolean isHexItem(ItemStack item) {
        return StrengthHexItem.isSHex(item)
                || IceHexItem.isIceHex(item)
                || SculkHexItem.isSculkHex(item)
                || SpeedHexItem.isSpeedHex(item)
                || CreeperHexItem.isCreeperHex(item)
                || FulminareHexItem.isFulminareHex(item)
                || AltumHexItem.isAltumHex(item)
                || IncendiumHexItem.isIncendiumHex(item)
                || SanguisHexItem.isSanguisHex(item)
                || AraneaHexItem.isAraneaHex(item)
                || LuxHexItem.isLuxHex(item)
                || me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem.isGravitasHex(item)
                || me.Beheld.hexedAlpha.TempusHex.TempusHexItem.isTempusHex(item)
                || me.Beheld.hexedAlpha.PallorHex.PallorHexItem.isPallorHex(item)
                || me.Beheld.hexedAlpha.AurumHex.AurumHexItem.isAurumHex(item)
                || me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexItem.isSpeculumHex(item)
                || me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem.isVoraxHex(item)
                || me.Beheld.hexedAlpha.PersonaHex.PersonaHexItem.isPersonaHex(item)
                || me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexItem.isAuguriumHex(item)
                || me.Beheld.hexedAlpha.HastaHex.HastaHexItem.isHastaHex(item)
                || me.Beheld.hexedAlpha.AegisHex.AegisHexItem.isAegisHex(item)
                || me.Beheld.hexedAlpha.VinculumHex.VinculumHexItem.isVinculumHex(item);
    }

    /**
     * @return whether the item can be loaded as the ritual's weapon input: a plain sword or trident
     *         that is not already carrying any hex. The final hex/weapon compatibility (trident only
     *         pairs with Fulminare, swords with the rest) is enforced by {@link #forge}.
     */
    public static boolean isForgeableWeapon(ItemStack item) {
        if (item == null) return false;
        if (isAlreadyHexed(item)) return false;
        return switch (item.getType()) {
            // BOW is Aranea's; TRIDENT is Fulminare's; MACE is Gravitas's. All three are rejected
            // by the sword-only path below and handled by their own branches at the top of forge().
            case NETHERITE_SWORD, DIAMOND_SWORD, IRON_SWORD, STONE_SWORD, TRIDENT, BOW, MACE -> true;
            // Pallor is the axe hex; the sword-only path below rejects an axe outright.
            case NETHERITE_AXE, DIAMOND_AXE, IRON_AXE, STONE_AXE, GOLDEN_AXE, WOODEN_AXE -> true;
            // Aegis is the first NON-WEAPON base: a shield.
            case SHIELD -> true;
            // Hasta is the spear hex. Spears are matched by TAG rather than enumerated, so a
            // spear tier added by a later version needs no edit here.
            default -> me.Beheld.hexedAlpha.HastaHex.HastaHexListener.isSpear(item.getType());
        };
    }

    /** @return whether the item already carries any hex (so it must not be re-forged). */
    public static boolean isAlreadyHexed(ItemStack item) {
        return hasStrengthHex(item)
                || IceHexListener.isIceHexed(item)
                || SculkHexListener.isSculkHexed(item)
                || SpeedHexListener.isSpeedHexed(item)
                || CreeperHexListener.isCreeperHexed(item)
                || FulminareHexListener.isFulminareHexed(item)
                || AltumHexListener.isAltumHexed(item)
                || IncendiumHexListener.isIncendiumHexed(item)
                // Sanguis was missing here too: without it a forged Bloodletter read as un-hexed and
                // could be fed back into the anvil to have a SECOND hex layered onto it.
                || SanguisHexListener.isSanguisHexed(item)
                || AraneaHexListener.isAraneaHexed(item)
                || LuxHexListener.isLuxHexed(item)
                || me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener.isGravitasHexed(item)
                || me.Beheld.hexedAlpha.TempusHex.TempusHexListener.isTempusHexed(item)
                || me.Beheld.hexedAlpha.PallorHex.PallorHexListener.isPallorHexed(item)
                || me.Beheld.hexedAlpha.AurumHex.AurumHexListener.isAurumHexed(item)
                || me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener.isSpeculumHexed(item)
                || me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener.isVoraxHexed(item)
                || me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener.isPersonaHexed(item)
                || me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener.isAuguriumHexed(item)
                || me.Beheld.hexedAlpha.HastaHex.HastaHexListener.isHastaHexed(item)
                || me.Beheld.hexedAlpha.AegisHex.AegisHexListener.isAegisHexed(item)
                || me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener.isVinculumHexed(item);
    }

    private static boolean hasStrengthHex(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(AnvilListener.hasHexKey, PersistentDataType.BOOLEAN);
    }

    /** The sword-only weapon check (Fulminare's trident case is handled up front in {@link #forge}). */
    private static boolean isValidSwordWeapon(ItemStack item) {
        if (isAlreadyHexed(item)) return false;
        return switch (item.getType()) {
            case NETHERITE_SWORD, DIAMOND_SWORD, IRON_SWORD, STONE_SWORD -> true;
            default -> false;
        };
    }

    /**
     * Forges {@code hex} onto {@code weapon}, returning the finished weapon or {@code null} if the
     * pair is invalid. The branch order, PDC keys, display names, item models, lore, and enchant
     * handling are identical to the retired vanilla-anvil path.
     */
    public static ItemStack forge(ItemStack weapon, ItemStack hex) {
        ItemStack forged = forgeWeapon(weapon, hex);
        // Styled here rather than in each branch. forgeWeapon has ten return points, one per weapon
        // family plus Ice's own factory, and a tooltip call in each would be ten chances to miss one
        // the next time a hex is added. This wrapper cannot miss: everything leaves through it.
        if (forged != null) TooltipStyle.refresh(forged);
        return forged;
    }

    @SuppressWarnings("deprecation")
    private static ItemStack forgeWeapon(ItemStack weapon, ItemStack hex) {
        if (weapon == null || hex == null) return null;

        // Fulminare Hex is special: it fuses ONLY onto a plain Trident, producing a "Fulminare Staff"
        // (not a "... Hex Blade"). Handle it before the sword-only check below.
        if (FulminareHexItem.isFulminareHex(hex)) {
            if (weapon.getType() != Material.TRIDENT || FulminareHexListener.isFulminareHexed(weapon)) {
                return null;
            }

            ItemStack staff = weapon.clone();
            ItemMeta staffMeta = staff.getItemMeta();
            staffMeta.getPersistentDataContainer().set(
                    FulminareHexListener.hasFulminareHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            staffMeta.lore(new ArrayList<>(FulminareHexItem.buildHexedWeaponLore()));
            staffMeta.displayName(Component.text("Fulminare Staff", NamedTextColor.YELLOW, TextDecoration.BOLD));
            // Tag with custom model data so the resource pack renders the custom trident model.
            staffMeta.setCustomModelData(1);
            staffMeta.setEnchantmentGlintOverride(true);
            applyFulminareEnchants(staffMeta);
            staff.setItemMeta(staffMeta);
            return staff;
        }

        // Aranea is the only bow hex: it fuses ONLY onto a plain Bow, producing the "Silkstring".
        // Handled here for the same reason as Fulminare above — the sword-only check below would
        // reject a bow outright.
        if (AraneaHexItem.isAraneaHex(hex)) {
            if (weapon.getType() != Material.BOW || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack bow = weapon.clone();
            ItemMeta bowMeta = bow.getItemMeta();
            bowMeta.getPersistentDataContainer().set(
                    AraneaHexListener.hasAraneaHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            bowMeta.lore(new ArrayList<>(AraneaHexItem.buildHexedWeaponLore()));
            bowMeta.displayName(Component.text("Silkstring", HexColors.ARANEA, TextDecoration.BOLD));
            bowMeta.setEnchantmentGlintOverride(true);
            applyItemModel(bowMeta, "aranea", "silkstring");
            bow.setItemMeta(bowMeta);
            return bow;
        }

        // Gravitas is the only mace hex: it fuses ONLY onto a plain Mace, producing "The Lodestone".
        // Handled before the sword-only check for the same reason as Fulminare and Aranea above.
        if (me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem.isGravitasHex(hex)) {
            if (weapon.getType() != Material.MACE || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack mace = weapon.clone();
            ItemMeta maceMeta = mace.getItemMeta();
            maceMeta.getPersistentDataContainer().set(
                    me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener.hasGravitasHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            maceMeta.lore(new ArrayList<>(
                    me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem.buildHexedWeaponLore()));
            maceMeta.displayName(Component.text("The Lodestone", HexColors.GRAVITAS,
                    TextDecoration.BOLD));
            maceMeta.setEnchantmentGlintOverride(true);
            applyItemModel(maceMeta, "gravitas", "the_lodestone");
            mace.setItemMeta(maceMeta);
            return mace;
        }

        // Pallor is the only axe hex: it fuses ONLY onto a plain axe, producing the
        // "Heart of the Creaking". Handled before the sword-only check for the same reason as
        // Fulminare, Aranea and Gravitas above.
        if (me.Beheld.hexedAlpha.PallorHex.PallorHexItem.isPallorHex(hex)) {
            if (!Tag.ITEMS_AXES.isTagged(weapon.getType()) || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack axe = weapon.clone();
            ItemMeta axeMeta = axe.getItemMeta();
            axeMeta.getPersistentDataContainer().set(
                    me.Beheld.hexedAlpha.PallorHex.PallorHexListener.hasPallorHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            axeMeta.lore(new ArrayList<>(
                    me.Beheld.hexedAlpha.PallorHex.PallorHexItem.buildHexedWeaponLore()));
            axeMeta.displayName(Component.text("Heart of the Creaking", HexColors.PALLOR,
                    TextDecoration.BOLD));
            axeMeta.setEnchantmentGlintOverride(true);
            applyItemModel(axeMeta, "pallor", "heart_of_the_creaking");
            axe.setItemMeta(axeMeta);
            return axe;
        }

        // Aegis is the only SHIELD hex, and the first hex whose base is not a weapon at all.
        // Handled before the sword-only check below for the same reason as every other
        // non-sword hex.
        if (me.Beheld.hexedAlpha.AegisHex.AegisHexItem.isAegisHex(hex)) {
            if (weapon.getType() != Material.SHIELD || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack shield = weapon.clone();
            ItemMeta shieldMeta = shield.getItemMeta();
            shieldMeta.getPersistentDataContainer().set(
                    me.Beheld.hexedAlpha.AegisHex.AegisHexListener.hasAegisHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            shieldMeta.lore(new ArrayList<>(
                    me.Beheld.hexedAlpha.AegisHex.AegisHexItem.buildHexedWeaponLore()));
            shieldMeta.displayName(Component.text("The Bulwark", HexColors.AEGIS,
                    TextDecoration.BOLD));
            shieldMeta.setEnchantmentGlintOverride(true);
            applyItemModel(shieldMeta, "aegis", "aegis");
            shield.setItemMeta(shieldMeta);
            return shield;
        }

        // Hasta is the only SPEAR hex, and spears are the first base this plugin matches by tag
        // rather than by an enumerated list. Handled before the sword-only check below for the
        // same reason as Fulminare, Aranea, Gravitas and the two axe hexes.
        if (me.Beheld.hexedAlpha.HastaHex.HastaHexItem.isHastaHex(hex)) {
            if (!me.Beheld.hexedAlpha.HastaHex.HastaHexListener.isSpear(weapon.getType())
                    || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack spear = weapon.clone();
            ItemMeta spearMeta = spear.getItemMeta();
            spearMeta.getPersistentDataContainer().set(
                    me.Beheld.hexedAlpha.HastaHex.HastaHexListener.hasHastaHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            spearMeta.lore(new ArrayList<>(
                    me.Beheld.hexedAlpha.HastaHex.HastaHexItem.buildHexedWeaponLore()));
            spearMeta.displayName(Component.text("The Lance", HexColors.HASTA,
                    TextDecoration.BOLD));
            spearMeta.setEnchantmentGlintOverride(true);
            applyItemModel(spearMeta, "hasta", "hasta");
            spear.setItemMeta(spearMeta);
            return spear;
        }

        // Vorax is the SECOND axe hex. It gets its own branch beside Pallor's rather than
        // sharing one, because the two are told apart by which hex item was supplied, not by
        // the base: an axe plus either hex item is a valid pair.
        if (me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem.isVoraxHex(hex)) {
            if (!Tag.ITEMS_AXES.isTagged(weapon.getType()) || isAlreadyHexed(weapon)) {
                return null;
            }

            ItemStack maw = weapon.clone();
            ItemMeta mawMeta = maw.getItemMeta();
            mawMeta.getPersistentDataContainer().set(
                    me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener.hasVoraxHexKey,
                    PersistentDataType.BOOLEAN,
                    true
            );
            mawMeta.lore(new ArrayList<>(
                    me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem.buildHexedWeaponLore()));
            mawMeta.displayName(Component.text("The Maw", HexColors.VORAX,
                    TextDecoration.BOLD));
            mawMeta.setEnchantmentGlintOverride(true);
            applyItemModel(mawMeta, "vorax", "vorax");
            maw.setItemMeta(mawMeta);
            return maw;
        }

        if (!isValidSwordWeapon(weapon)) {
            return null;
        }

        String swordHexId = hexIdOf(hex);
        if (swordHexId == null) {
            return null;
        }

        // Ice Hex mints its blade through the dedicated frost-blade factory (custom model + lore).
        if (swordHexId.equals("ice")) {
            return IceHexItem.applyFrostBlade(weapon);
        }

        ItemStack output = weapon.clone();
        ItemMeta meta = output.getItemMeta();

        ArrayList<Component> lore = new ArrayList<>();

        // Dispatch on the hex id rather than on a hand-maintained chain of booleans.
        //
        // This shape exists because the chain had failed TWICE in the same way. Each hex needed to be
        // listed in an "is it any known hex" guard as well as in its own branch, and a hex present in
        // the second but missing from the first was rejected before its branch could run: the anvil
        // refused it and /getallhexes skipped it, with no error anywhere. Sanguis hit that, and Tempus
        // hit it again. The old trailing `else` was the mirror image of the same hazard, because a hex
        // that passed the guard with no branch of its own silently came out as an Incendium Blade.
        //
        // A switch on hexIdOf cannot half-register a hex: the id either has a case or it returns null.
        switch (swordHexId) {
            case "strength" -> {
                meta.getPersistentDataContainer().set(
                        AnvilListener.hasHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                meta.getPersistentDataContainer().set(
                        StrengthHexItem.stalkerChargesKey,
                        PersistentDataType.INTEGER,
                        StrengthHexItem.MAX_STALKER_CHARGES
                );
                lore.addAll(StrengthHexItem.buildHexedWeaponLore(StrengthHexItem.MAX_STALKER_CHARGES));
                meta.displayName(Component.text("Strength Sword", NamedTextColor.DARK_RED, TextDecoration.BOLD));
                // Colossal model via the item_model component (same pattern as altum_blade/fire_axe).
                // NOT custom_model_data — that 1 is the Frost Blade's and would collide.
                meta.setItemModel(NamespacedKey.minecraft("colossal"));
            }
            case "sculk" -> {
                meta.getPersistentDataContainer().set(
                        SculkHexListener.hasSculkHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(SculkHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Sculk Scythe", HexColors.SCULK, TextDecoration.BOLD));
                meta.setItemModel(NamespacedKey.minecraft("sculk_blade"));
            }
            case "speed" -> {
                meta.getPersistentDataContainer().set(
                        SpeedHexListener.hasSpeedHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(SpeedHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Supersonic", HexColors.SPEED, TextDecoration.BOLD));
                // Great Sword model via the item_model component (mirrors the Altum/fire-sword pattern,
                // meta.setItemModel(NamespacedKey.minecraft(...))). NOT custom_model_data.
                meta.setItemModel(NamespacedKey.minecraft("great_sword"));
            }
            case "creeper" -> {
                meta.getPersistentDataContainer().set(
                        CreeperHexListener.hasCreeperHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(CreeperHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("The Bomber", NamedTextColor.GREEN, TextDecoration.BOLD));
            }
            case "altum" -> {
                meta.getPersistentDataContainer().set(
                        AltumHexListener.hasAltumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(AltumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Rising Tide", HexColors.ALTUM, TextDecoration.BOLD));
                meta.setItemModel(NamespacedKey.minecraft("altum_blade"));
            }
            case "vinculum" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener.hasVinculumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(
                        me.Beheld.hexedAlpha.VinculumHex.VinculumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("The Pact", HexColors.VINCULUM,
                        TextDecoration.BOLD));
                applyItemModel(meta, "vinculum", "the_pact");
            }
            case "augurium" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener.hasAuguriumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(
                        me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("The Omen", HexColors.AUGURIUM,
                        TextDecoration.BOLD));
                applyItemModel(meta, "augurium", "the_omen");
            }
            case "persona" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener.hasPersonaHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(
                        me.Beheld.hexedAlpha.PersonaHex.PersonaHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("The Masks", HexColors.PERSONA,
                        TextDecoration.BOLD));
                applyItemModel(meta, "persona", "persona");
            }
            case "speculum" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener.hasSpeculumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(
                        me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Mirrorglass", HexColors.SPECULUM,
                        TextDecoration.BOLD));
                applyItemModel(meta, "speculum", "mirrorglass");
            }
            case "aurum" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.AurumHex.AurumHexListener.hasAurumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(me.Beheld.hexedAlpha.AurumHex.AurumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Avarice", HexColors.AURUM,
                        TextDecoration.BOLD));
                applyItemModel(meta, "aurum", "avarice");
            }
            case "tempus" -> {
                meta.getPersistentDataContainer().set(
                        me.Beheld.hexedAlpha.TempusHex.TempusHexListener.hasTempusHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(me.Beheld.hexedAlpha.TempusHex.TempusHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Hourglass Edge", HexColors.TEMPUS,
                        TextDecoration.BOLD));
                applyItemModel(meta, "tempus", "hourglass_edge");
            }
            case "lux" -> {
                meta.getPersistentDataContainer().set(
                        LuxHexListener.hasLuxHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(LuxHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Dawnbreaker", HexColors.LUX, TextDecoration.BOLD));
                applyItemModel(meta, "lux", "dawnbreaker");
            }
            case "sanguis" -> {
                meta.getPersistentDataContainer().set(
                        SanguisHexListener.hasSanguisHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(SanguisHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Bloodletter", HexColors.SANGUIS, TextDecoration.BOLD));
                applyItemModel(meta, "sanguis", "bloodletter");
            }
            case "incendium" -> {
                meta.getPersistentDataContainer().set(
                        IncendiumHexListener.hasIncendiumHexKey,
                        PersistentDataType.BOOLEAN,
                        true
                );
                lore.addAll(IncendiumHexItem.buildHexedWeaponLore());
                meta.displayName(Component.text("Incendium Blade", NamedTextColor.GOLD, TextDecoration.BOLD));
                // Fire Axe model via the item_model component (same pattern as altum_blade/great_sword).
                // NOT custom_model_data — that 1 is the Frost Blade's and would collide.
                    meta.setItemModel(NamespacedKey.minecraft("fire_axe"));
            }
                // No silent fallback. A hex id with no case here is refused outright, which is loud and
                // findable, rather than quietly producing the wrong weapon.
            default -> {
                    return null;
            }
        }

        meta.lore(lore);
        meta.setEnchantmentGlintOverride(true);

        output.setItemMeta(meta);
        return output;
    }

    /**
     * Stamps the Fulminare Staff with its signature storm enchants: Impaling V, Unbreaking III,
     * Mending, and Loyalty III.
     */
    private static void applyFulminareEnchants(ItemMeta meta) {
        addEnchant(meta, "impaling", 5);
        addEnchant(meta, "unbreaking", 3);
        addEnchant(meta, "mending", 1);
        addEnchant(meta, "loyalty", 3);
    }

    @SuppressWarnings("deprecation")
    private static void addEnchant(ItemMeta meta, String key, int level) {
        Enchantment ench = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key));
        if (ench != null) {
            meta.addEnchant(ench, level, true);
        }
    }
}
