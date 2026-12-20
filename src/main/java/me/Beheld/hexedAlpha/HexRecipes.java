package me.Beheld.hexedAlpha;

import me.Beheld.hexedAlpha.AltumHex.AltumHexItem;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexItem;
import me.Beheld.hexedAlpha.IceHex.IceHexItem;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexItem;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexItem;
import me.Beheld.hexedAlpha.SculkHex.SculkHexItem;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexItem;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import me.Beheld.hexedAlpha.WardensHeart.WardensHeartItem;
import me.Beheld.hexedAlpha.core.CondensedBlazeRodItem;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.HexCrystalItem;
import org.bukkit.configuration.ConfigurationSection;
import me.Beheld.hexedAlpha.core.CondensedMagmaCreamItem;
import me.Beheld.hexedAlpha.core.PowerCoreItem;
import me.Beheld.hexedAlpha.core.SoulMagmaItem;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.MusicInstrument;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.MusicInstrumentMeta;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Registers the shaped crafting recipes for every raw hex item plus the crafted components they
 * consume (Power Core, Condensed Blaze Rod, Condensed Magma Cream, Soul Magma), and auto-discovers
 * them for a player the first time they pick up a signature ingredient.
 *
 * <p>Non-trivial ingredients — the Warden's Heart (a PDC-tagged heavy core), the ponder goat horn,
 * and every tagged component above — use {@link RecipeChoice.ExactChoice} so a plain material will
 * NOT satisfy the recipe. Each recipe outputs the exact tagged item from its factory (PDC + lore
 * intact), not a plain material.
 *
 * <p>Recipes are added in {@link #register()} and removed in {@link #unregister()} so a plugin
 * reload never leaves stale recipes behind.
 */
public final class HexRecipes implements Listener {

    private final NamespacedKey sculkKey = new NamespacedKey("hexed", "sculk_hex_recipe");
    private final NamespacedKey altumKey = new NamespacedKey("hexed", "altum_hex_recipe");
    private final NamespacedKey speedKey = new NamespacedKey("hexed", "speed_hex_recipe");
    private final NamespacedKey frostKey = new NamespacedKey("hexed", "frost_hex_recipe");
    private final NamespacedKey powerCoreKey = new NamespacedKey("hexed", "power_core_recipe");
    private final NamespacedKey condensedBlazeRodKey = new NamespacedKey("hexed", "condensed_blaze_rod_recipe");
    private final NamespacedKey condensedMagmaCreamKey = new NamespacedKey("hexed", "condensed_magma_cream_recipe");
    private final NamespacedKey soulMagmaKey = new NamespacedKey("hexed", "soul_magma_recipe");
    private final NamespacedKey strengthKey = new NamespacedKey("hexed", "strength_hex_recipe");
    private final NamespacedKey creeperKey = new NamespacedKey("hexed", "creeper_hex_recipe");
    private final NamespacedKey fulminareKey = new NamespacedKey("hexed", "fulminare_hex_recipe");
    private final NamespacedKey incendiumKey = new NamespacedKey("hexed", "incendium_hex_recipe");
    private final NamespacedKey sanguisKey = new NamespacedKey("hexed", "sanguis_hex_recipe");
    private final NamespacedKey araneaKey = new NamespacedKey("hexed", "aranea_hex_recipe");

    /** One key per crystal, built once so {@link #unregister()} can find them all again. */
    private final Map<String, NamespacedKey> crystalKeys = new HashMap<>();

    {
        for (String hexId : HexCrystalItem.hexIds()) {
            crystalKeys.put(hexId, new NamespacedKey("hexed", "crystal_" + hexId));
        }
    }

    // Signature pickup -> recipe to auto-discover. Kept distinct per recipe so a pickup is unambiguous.
    private final Map<Material, NamespacedKey> unlockTriggers = new HashMap<>();

    public void register() {
        if (directWeaponsEnabled()) {
            registerDirectWeapons();
        } else {
            // Not merely skipped: a recipe registered by a previous run persists in already-loaded
            // worlds and in players' recipe books until a restart, so turning the flag off has to
            // actively take them back.
            removeDirectWeapons();
            Bukkit.getLogger().info("[HexedAlpha] Direct hex-weapon recipes are disabled;"
                    + " hex weapons come from crystals and the altar."
                    + " Set recipes.direct-weapons: true to restore them.");
        }
        registerCrystals();
        registerUnlockTriggers();
    }

    /**
     * Whether a hex weapon can be crafted outright, with no crystal and no altar.
     *
     * <p>Off by default. Every hex shipped with a direct weapon recipe, which meant the entire crystal
     * and altar route was optional from the day it was built. It stays available behind a flag because
     * the altar lives in a second plugin, and a server without that plugin working needs some way to
     * obtain a weapon.
     */
    private boolean directWeaponsEnabled() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return false;
        ConfigurationSection section = cfg.section("recipes");
        return section != null && section.getBoolean("direct-weapons", false);
    }

    /** Takes back every direct weapon recipe, including ones a previous run registered. */
    private void removeDirectWeapons() {
        for (NamespacedKey key : directWeaponKeys()) {
            Bukkit.removeRecipe(key);
        }
    }

    private List<NamespacedKey> directWeaponKeys() {
        return List.of(sculkKey, altumKey, speedKey, frostKey, strengthKey,
                creeperKey, fulminareKey, incendiumKey, sanguisKey, araneaKey);
    }

    private void registerDirectWeapons() {
        // --- Sculk Hex ---
        // D E D  (Music Disc 5, Echo Shard, Music Disc 5)
        // S W S  (Silence trim template, Warden's Heart [exact], Silence trim template)
        // D E D
        ShapedRecipe sculk = new ShapedRecipe(sculkKey, SculkHexItem.createSculkHex());
        sculk.shape("DED", "SWS", "DED");
        sculk.setIngredient('D', Material.MUSIC_DISC_5);
        sculk.setIngredient('E', Material.ECHO_SHARD);
        sculk.setIngredient('S', Material.SILENCE_ARMOR_TRIM_SMITHING_TEMPLATE);
        sculk.setIngredient('W', new RecipeChoice.ExactChoice(WardensHeartItem.create()));
        addRecipe(sculk);

        // --- Altum Hex ---
        // P H P  (Prismarine Shard, Heart of the Sea, Prismarine Shard)
        // H C H  (Heart of the Sea, Conduit, Heart of the Sea)
        // P H P
        ShapedRecipe altum = new ShapedRecipe(altumKey, AltumHexItem.createAltumHex());
        altum.shape("PHP", "HCH", "PHP");
        altum.setIngredient('P', Material.PRISMARINE_SHARD);
        altum.setIngredient('H', Material.HEART_OF_THE_SEA);
        altum.setIngredient('C', Material.CONDUIT);
        addRecipe(altum);

        // --- Speed Hex ---
        // S R S  (Sugar, Rabbit Foot, Sugar)
        // R B R  (Rabbit Foot, Blue Ice, Rabbit Foot)
        // S R S
        ShapedRecipe speed = new ShapedRecipe(speedKey, SpeedHexItem.createSpeedHex());
        speed.shape("SRS", "RBR", "SRS");
        speed.setIngredient('S', Material.SUGAR);
        speed.setIngredient('R', Material.RABBIT_FOOT);
        speed.setIngredient('B', Material.BLUE_ICE);
        addRecipe(speed);

        // --- Frost Hex ---
        // B N B  (Blue Ice, Snow Block, Blue Ice)
        // G M G  (ponder Goat Horn [exact], Music Disc Creator, ponder Goat Horn [exact])
        // B N B
        ShapedRecipe frost = new ShapedRecipe(frostKey, IceHexItem.createIceHex());
        frost.shape("BNB", "GMG", "BNB");
        frost.setIngredient('B', Material.BLUE_ICE);
        frost.setIngredient('N', Material.SNOW_BLOCK);
        frost.setIngredient('M', Material.MUSIC_DISC_CREATOR);
        frost.setIngredient('G', new RecipeChoice.ExactChoice(ponderGoatHorn()));
        addRecipe(frost);

        // --- Power Core ---
        // The shared "rare heart" for the hexes below. One netherite ingot fused in molten cream.
        // M M M  (Magma Cream)
        // M N M  (Magma Cream, Netherite Ingot, Magma Cream)
        // M M M
        ShapedRecipe powerCore = new ShapedRecipe(powerCoreKey, PowerCoreItem.create());
        powerCore.shape("MMM", "MNM", "MMM");
        powerCore.setIngredient('M', Material.MAGMA_CREAM);
        powerCore.setIngredient('N', Material.NETHERITE_INGOT);
        addRecipe(powerCore);

        // --- Condensed Blaze Rod (x2) ---
        // A full grid of blaze rods pressed into two condensed rods.
        // B B B
        // B B B  (Blaze Rod in every slot)
        // B B B
        ItemStack condensedRods = CondensedBlazeRodItem.create();
        condensedRods.setAmount(2);
        ShapedRecipe condensedBlazeRod = new ShapedRecipe(condensedBlazeRodKey, condensedRods);
        condensedBlazeRod.shape("BBB", "BBB", "BBB");
        condensedBlazeRod.setIngredient('B', Material.BLAZE_ROD);
        addRecipe(condensedBlazeRod);

        // --- Condensed Magma Cream (x2) ---
        // A full grid of magma cream churned into two condensed drops (mirrors the blaze rod press).
        // M M M
        // M M M  (Magma Cream in every slot)
        // M M M
        ItemStack condensedCreams = CondensedMagmaCreamItem.create();
        condensedCreams.setAmount(2);
        ShapedRecipe condensedMagmaCream = new ShapedRecipe(condensedMagmaCreamKey, condensedCreams);
        condensedMagmaCream.shape("MMM", "MMM", "MMM");
        condensedMagmaCream.setIngredient('M', Material.MAGMA_CREAM);
        addRecipe(condensedMagmaCream);

        // --- Soul Magma ---
        // A soul sand block smothered in Condensed Magma Cream [exact].
        // C C C
        // C S C  (Condensed Magma Cream, Soul Sand, Condensed Magma Cream)
        // C C C
        ShapedRecipe soulMagma = new ShapedRecipe(soulMagmaKey, SoulMagmaItem.create());
        soulMagma.shape("CCC", "CSC", "CCC");
        soulMagma.setIngredient('C', new RecipeChoice.ExactChoice(CondensedMagmaCreamItem.create()));
        soulMagma.setIngredient('S', Material.SOUL_SAND);
        addRecipe(soulMagma);

        // Every hex recipe below sinks a Power Core [exact] into its center, so a plain nether star
        // will never craft a hex.
        RecipeChoice core = new RecipeChoice.ExactChoice(PowerCoreItem.create());
        // Strength and Incendium both burn Condensed Blaze Rods [exact] — plain rods won't do.
        RecipeChoice condensedRod = new RecipeChoice.ExactChoice(CondensedBlazeRodItem.create());

        // --- Strength Hex ---
        // C G C  (Condensed Blaze Rod [exact], Golden Apple, Condensed Blaze Rod [exact])
        // S * A  (Netherite Sword, Power Core [exact], Netherite Axe)
        // C G C
        ShapedRecipe strength = new ShapedRecipe(strengthKey, StrengthHexItem.createSHex());
        strength.shape("CGC", "S*A", "CGC");
        strength.setIngredient('C', condensedRod);
        strength.setIngredient('G', Material.GOLDEN_APPLE);
        strength.setIngredient('S', Material.NETHERITE_SWORD);
        strength.setIngredient('A', Material.NETHERITE_AXE);
        strength.setIngredient('*', core);
        addRecipe(strength);

        // --- Creeper Hex & Fulminare Hex: crafting recipes DISABLED ---
        // These two are intentionally not craftable — their shaped recipes are not registered, so they
        // never appear in the vanilla recipe book or the /hexes codex (its detail view falls back to a
        // "no crafting recipe" note). They remain obtainable via command and forgeable onto a weapon at
        // a Mythic Anvil. To restore, re-register their recipes here and their discovery hooks below.

        // --- Incendium Hex ---
        // L C L  (Soul Magma [exact], Condensed Blaze Rod [exact], Soul Magma [exact])
        // C * C  (Condensed Blaze Rod [exact], Power Core [exact], Condensed Blaze Rod [exact])
        // L C L
        ShapedRecipe incendium = new ShapedRecipe(incendiumKey, IncendiumHexItem.createIncendiumHex());
        incendium.shape("LCL", "C*C", "LCL");
        incendium.setIngredient('L', new RecipeChoice.ExactChoice(SoulMagmaItem.create()));
        incendium.setIngredient('C', condensedRod);
        incendium.setIngredient('*', core);
        addRecipe(incendium);

        // --- Sanguis Hex ---
        // R G R  (Redstone Block, Golden Apple, Redstone Block)
        // G T G  (Golden Apple, Ghast Tear, Golden Apple)
        // R G R
        // Redstone for blood, golden apples for the healing it replaces, and a ghast tear at the
        // centre because the hex item IS a ghast tear — the clot that will not dry.
        ShapedRecipe sanguis = new ShapedRecipe(sanguisKey, SanguisHexItem.createSanguisHex());
        sanguis.shape("RGR", "GTG", "RGR");
        sanguis.setIngredient('R', Material.REDSTONE_BLOCK);
        sanguis.setIngredient('G', Material.GOLDEN_APPLE);
        sanguis.setIngredient('T', Material.GHAST_TEAR);
        addRecipe(sanguis);

        // --- Aranea Hex ---
        // S E S  (String, Spider Eye, String)
        // E C E  (Spider Eye, Cobweb, Spider Eye)
        // S E S
        // Silk and the thing that spun it. The cobweb at the centre is the gate: it needs shears or
        // Silk Touch, so the hex costs a deliberate trip rather than a stack of mob drops.
        ShapedRecipe aranea = new ShapedRecipe(araneaKey, AraneaHexItem.createAraneaHex());
        aranea.shape("SES", "ECE", "SES");
        aranea.setIngredient('S', Material.STRING);
        aranea.setIngredient('E', Material.SPIDER_EYE);
        aranea.setIngredient('C', Material.COBWEB);
        addRecipe(aranea);

    }

    private void registerUnlockTriggers() {
        // Auto-discovery triggers: a distinctive ingredient per recipe.
        unlockTriggers.put(Material.ECHO_SHARD, sculkKey);
        unlockTriggers.put(Material.GHAST_TEAR, sanguisKey);
        unlockTriggers.put(Material.HEART_OF_THE_SEA, altumKey);
        unlockTriggers.put(Material.RABBIT_FOOT, speedKey);
        unlockTriggers.put(Material.GOAT_HORN, frostKey);
        unlockTriggers.put(Material.NETHERITE_INGOT, powerCoreKey);
        unlockTriggers.put(Material.BLAZE_ROD, condensedBlazeRodKey);
        unlockTriggers.put(Material.MAGMA_CREAM, condensedMagmaCreamKey);
        unlockTriggers.put(Material.SOUL_SAND, soulMagmaKey);
        unlockTriggers.put(Material.GOLDEN_APPLE, strengthKey);
        unlockTriggers.put(Material.SPIDER_EYE, araneaKey);
        unlockTriggers.put(Material.GLOWSTONE_DUST, crystalKeys.get("lux"));
        unlockTriggers.put(Material.HEAVY_CORE, crystalKeys.get("gravitas"));
        unlockTriggers.put(Material.CLOCK, crystalKeys.get("tempus"));
        unlockTriggers.put(Material.RESIN_CLUMP, crystalKeys.get("pallor"));
        unlockTriggers.put(Material.GILDED_BLACKSTONE, crystalKeys.get("aurum"));
        unlockTriggers.put(Material.AMETHYST_SHARD, crystalKeys.get("speculum"));
        unlockTriggers.put(Material.ROTTEN_FLESH, crystalKeys.get("vorax"));
        unlockTriggers.put(Material.CARVED_PUMPKIN, crystalKeys.get("persona"));
        unlockTriggers.put(Material.OMINOUS_BOTTLE, crystalKeys.get("augurium"));
        unlockTriggers.put(Material.SADDLE, crystalKeys.get("hasta"));
        unlockTriggers.put(Material.SHIELD, crystalKeys.get("aegis"));
        unlockTriggers.put(Material.LEAD, crystalKeys.get("vinculum"));
        // Creeper (TNT) and Fulminare (Lightning Rod) triggers are omitted — those recipes are disabled.
    }

    /**
     * The seven hex crystals.
     *
     * <p>Every crystal shares one shape — corners, edges, centre — so the table below is the whole
     * difference between them:
     *
     * <pre>
     *   C E C
     *   E M E
     *   C E C
     * </pre>
     *
     * <p><b>Ingredients live here, not in config.</b> Config-driven shaped recipes would mean parsing
     * material names and a shape string at runtime and handling every malformed combination — a lot of
     * failure surface for a table that changes about once a year. The {@code crystals.enabled} flag and
     * the yield are config-driven, which covers the cases a server owner actually needs.
     */
    private void registerCrystals() {
        // Read by absolute path: crystals is a TOP-LEVEL block, and HexConfig's typed accessors all
        // build "hexes.<hex>.abilities.<section>.<key>", which would never find it.
        boolean enabled = true;
        int yield = 1;
        HexConfig cfg = HexConfig.get();
        if (cfg != null) {
            ConfigurationSection section = cfg.section("crystals");
            if (section != null) {
                enabled = section.getBoolean("enabled", true);
                yield = Math.max(1, section.getInt("yield", 1));
            }
        }
        if (!enabled) return;

        // Ingredients come from HexCrystalItem, which /hexrecipes also renders from. There is no
        // material literal here or there, so the GUI cannot claim a recipe the table will not accept.
        int registered = 0;
        for (HexCrystalItem.Crystal crystal : HexCrystalItem.all()) {
            if (crystal(yield, crystal)) registered++;
        }
        Bukkit.getLogger().info("[HexedAlpha] Hex crystal recipes registered: "
                + registered + " of " + HexCrystalItem.all().size() + ".");
    }

    /**
     * Registers one crystal recipe.
     *
     * <p>Guarded individually: one bad material or a name collision must not stop the other six from
     * registering, so a failure logs and moves on rather than aborting {@link #register()}.
     */
    private boolean crystal(int yield, HexCrystalItem.Crystal crystal) {
        String hexId = crystal.hexId();
        try {
            ItemStack result = HexCrystalItem.create(hexId);
            if (result == null) {
                Bukkit.getLogger().warning("[HexedAlpha] No crystal defined for '" + hexId
                        + "' — recipe skipped.");
                return false;
            }
            result.setAmount(yield);

            NamespacedKey key = crystalKeys.get(hexId);
            ShapedRecipe recipe = new ShapedRecipe(key, result);
            recipe.shape("CEC", "EME", "CEC");
            recipe.setIngredient('C', crystal.corner());
            recipe.setIngredient('E', crystal.edge());
            recipe.setIngredient('M', crystal.centre());
            // addRecipe removes the old key first, which is what keeps /reload from throwing
            // "Duplicate recipe ignored".
            return addRecipe(recipe);
        } catch (Exception e) {
            Bukkit.getLogger().warning("[HexedAlpha] Crystal recipe '" + hexId
                    + "' failed to register: " + e);
            return false;
        }
    }

    public void unregister() {
        // sanguisKey was missing from this list, so the Sanguis recipe survived a plugin reload and
        // was then re-added on top of itself.
        for (NamespacedKey key : List.of(sculkKey, altumKey, speedKey, frostKey,
                powerCoreKey, condensedBlazeRodKey, condensedMagmaCreamKey, soulMagmaKey,
                strengthKey, creeperKey, fulminareKey, incendiumKey, sanguisKey, araneaKey)) {
            Bukkit.removeRecipe(key);
        }
        for (NamespacedKey key : crystalKeys.values()) {
            Bukkit.removeRecipe(key);
        }
    }

    /** Builds a goat horn carrying the ponder instrument, so ExactChoice matches only ponder horns. */
    private ItemStack ponderGoatHorn() {
        ItemStack horn = new ItemStack(Material.GOAT_HORN);
        horn.editMeta(MusicInstrumentMeta.class, m -> m.setInstrument(MusicInstrument.PONDER_GOAT_HORN));
        return horn;
    }

    /** Removes any prior recipe under this key (surviving a reload) before adding it fresh. */
    /**
     * Replaces any recipe already under this key, then registers.
     *
     * <p>The {@code removeRecipe} first is what keeps {@code /reload} from throwing "Duplicate recipe
     * ignored" on the second pass.
     *
     * <p><b>The return value is checked.</b> {@code Bukkit.addRecipe} answers {@code false} when it
     * declines a recipe, and this method used to discard that — so a recipe that never registered
     * looked exactly like one that did, and the only symptom was an empty result slot in a crafting
     * table with no explanation anywhere. Now it says so.
     *
     * @return whether the recipe is actually registered.
     */
    private boolean addRecipe(ShapedRecipe recipe) {
        Bukkit.removeRecipe(recipe.getKey());
        boolean added = Bukkit.addRecipe(recipe);
        if (!added) {
            Bukkit.getLogger().warning("[HexedAlpha] The server REFUSED recipe '"
                    + recipe.getKey() + "'. It will not appear in any crafting table."
                    + " Usually a key collision with another plugin.");
        }
        return added;
    }

    /** Auto-discovers a hex recipe the first time a player picks up its signature ingredient. */
    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack stack = event.getItem().getItemStack();

        // The Warden's Heart is a (tagged) heavy core; treat picking one up as a Sculk trigger too.
        if (WardensHeartItem.isWardensHeart(stack)) {
            player.discoverRecipe(sculkKey);
        }
        // Tagged components chain discovery down to the recipes that consume them.
        if (PowerCoreItem.isPowerCore(stack)) {
            player.discoverRecipe(strengthKey);
            player.discoverRecipe(incendiumKey);
        }
        if (CondensedBlazeRodItem.isCondensedBlazeRod(stack)) {
            player.discoverRecipe(strengthKey);
            player.discoverRecipe(incendiumKey);
        }
        if (CondensedMagmaCreamItem.isCondensedMagmaCream(stack)) {
            player.discoverRecipe(soulMagmaKey);
        }
        if (SoulMagmaItem.isSoulMagma(stack)) {
            player.discoverRecipe(incendiumKey);
        }
        NamespacedKey recipe = unlockTriggers.get(stack.getType());
        if (recipe != null) {
            player.discoverRecipe(recipe);
        }
    }
}
