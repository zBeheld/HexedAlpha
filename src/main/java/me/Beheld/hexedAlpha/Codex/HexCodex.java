package me.Beheld.hexedAlpha.Codex;

import me.Beheld.hexedAlpha.AltumHex.AltumHexItem;
import me.Beheld.hexedAlpha.IceHex.IceHexItem;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexItem;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexItem;
import me.Beheld.hexedAlpha.MythicAnvil.HexForge;
import me.Beheld.hexedAlpha.MythicAnvil.MythicAnvilItem;
import me.Beheld.hexedAlpha.SculkHex.SculkHexItem;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexItem;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexItem;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.UniqueHexRegistry;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The Hex Codex GUI ({@code /hexes}): a click-locked inventory listing every enabled hex. Each entry
 * shows the forged weapon (its {@link me.Beheld.hexedAlpha.core.lore.LoreBuilder} lore already lists
 * abilities, triggers, and cooldowns), the weapon type it binds to, the Mythic Anvil forge
 * requirement, and — when scarcity mode is on — its claimed/unclaimed status. Clicking an entry opens
 * a detail view with a back button.
 *
 * <p>The inventory is identified by its {@link Holder} (not by title text), and every click is
 * cancelled so nothing can be removed.
 */
public final class HexCodex implements Listener {

    /** @param base the weapon to render the codex icon on, or {@code null} for a diamond sword. */
    private record HexEntry(String id, Material base, Supplier<ItemStack> hexItem, TextColor color, String weaponLabel) {
    }

    private static final List<HexEntry> HEXES = List.of(
            new HexEntry("strength", null, StrengthHexItem::createSHex, HexColors.STRENGTH, "Sword"),
            new HexEntry("ice", null, IceHexItem::createIceHex, HexColors.ICE, "Sword"),
            new HexEntry("sculk", null, SculkHexItem::createSculkHex, HexColors.SCULK, "Sword"),
            new HexEntry("speed", null, SpeedHexItem::createSpeedHex, HexColors.SPEED, "Sword"),
            // Creeper and Fulminare hex weapons are intentionally hidden from the /hexes codex.
            new HexEntry("altum", null, AltumHexItem::createAltumHex, HexColors.ALTUM, "Sword"),
            new HexEntry("incendium", null, IncendiumHexItem::createIncendiumHex, HexColors.INCENDIUM, "Sword"),
            new HexEntry("sanguis", null, SanguisHexItem::createSanguisHex, HexColors.SANGUIS, "Sword"),
            new HexEntry("aranea", Material.BOW,
                    me.Beheld.hexedAlpha.AraneaHex.AraneaHexItem::createAraneaHex, HexColors.ARANEA, "Bow"),
            new HexEntry("lux", null,
                    me.Beheld.hexedAlpha.LuxHex.LuxHexItem::createLuxHex, HexColors.LUX, "Sword"),
            new HexEntry("gravitas", Material.MACE,
                    me.Beheld.hexedAlpha.GravitasHex.GravitasHexItem::createGravitasHex,
                    HexColors.GRAVITAS, "Mace"),
            new HexEntry("tempus", null,
                    me.Beheld.hexedAlpha.TempusHex.TempusHexItem::createTempusHex,
                    HexColors.TEMPUS, "Sword"),
            new HexEntry("pallor", Material.NETHERITE_AXE,
                    me.Beheld.hexedAlpha.PallorHex.PallorHexItem::createPallorHex,
                    HexColors.PALLOR, "Axe"),
            new HexEntry("aurum", null,
                    me.Beheld.hexedAlpha.AurumHex.AurumHexItem::createAurumHex,
                    HexColors.AURUM, "Sword"),
            new HexEntry("speculum", null,
                    me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexItem::createSpeculumHex,
                    HexColors.SPECULUM, "Sword"),
            new HexEntry("vorax", Material.NETHERITE_AXE,
                    me.Beheld.hexedAlpha.VoraxHex.VoraxHexItem::createVoraxHex,
                    HexColors.VORAX, "Axe"),
            new HexEntry("persona", null,
                    me.Beheld.hexedAlpha.PersonaHex.PersonaHexItem::createPersonaHex,
                    HexColors.PERSONA, "Sword"),
            new HexEntry("augurium", null,
                    me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexItem::createAuguriumHex,
                    HexColors.AUGURIUM, "Sword"),
            new HexEntry("hasta", Material.NETHERITE_SPEAR,
                    me.Beheld.hexedAlpha.HastaHex.HastaHexItem::createHastaHex,
                    HexColors.HASTA, "Spear"),
            new HexEntry("aegis", Material.SHIELD,
                    me.Beheld.hexedAlpha.AegisHex.AegisHexItem::createAegisHex,
                    HexColors.AEGIS, "Shield"),
            new HexEntry("vinculum", null,
                    me.Beheld.hexedAlpha.VinculumHex.VinculumHexItem::createVinculumHex,
                    HexColors.VINCULUM, "Sword"));

    /** A crafted component (or structure) whose recipe gets its own codex button on the bottom row. */
    private record ComponentEntry(String id, String name, Supplier<ItemStack> item, String recipeKey, TextColor color) {
    }

    /**
     * The bottom row.
     *
     * <p>Only the Mythic Anvil now. Power Core, Condensed Blaze Rod, Condensed Magma Cream and Soul
     * Magma were listed here too and have been dropped from the display; their recipes are untouched
     * and those items are still craftable, they simply no longer get a codex button.
     */
    private static final List<ComponentEntry> COMPONENTS = List.of(
            new ComponentEntry("mythic_anvil", "Mythic Anvil", MythicAnvilItem::create,
                    "mythic_anvil_recipe", NamedTextColor.DARK_PURPLE));

    /** Main-page slot for the component button: dead centre of the bottom row. */
    private static final int[] COMPONENT_SLOTS = {49};

    /** Tags a codex inventory (and, for a detail view, which hex it shows). */
    private static final class Holder implements InventoryHolder {
        private final String detailHexId; // null = main list page
        private Inventory inventory;

        Holder(String detailHexId) {
            this.detailHexId = detailHexId;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    public void openMain(Player player) {
        Holder holder = new Holder(null);
        Inventory inv = Bukkit.createInventory(holder, 54,
                Component.text("Hex Codex", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD));
        holder.inventory = inv;

        Map<String, Integer> forged = countForgedWeapons();
        inv.setItem(4, forgeLedger(forged)); // at-a-glance overview of what's been made
        int slot = 10;
        for (HexEntry e : HEXES) {
            if (!HexConfig.get().isEnabled(e.id())) continue;
            inv.setItem(slot, codexIcon(e, false, forged.getOrDefault(e.id(), 0)));
            slot += (slot % 9 == 7) ? 3 : 1; // skip to the next row's inner columns
        }
        // Bottom row: one recipe button per crafted component (Power Core, condensed items, anvil).
        for (int i = 0; i < COMPONENTS.size() && i < COMPONENT_SLOTS.length; i++) {
            inv.setItem(COMPONENT_SLOTS[i], componentIcon(COMPONENTS.get(i)));
        }
        player.openInventory(inv);
    }

    /** The main-page button for a crafted component: its item with a "view recipe" hint appended. */
    private ItemStack componentIcon(ComponentEntry c) {
        ItemStack icon = c.item().get();
        ItemMeta meta = icon.getItemMeta();
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(Component.empty());
        lore.add(Component.text("Click to view crafting recipe", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        icon.setItemMeta(meta);
        return icon;
    }

    /** Detail view for a crafted component: its 3x3 recipe read from the registered shaped recipe. */
    private void openComponentDetail(Player player, ComponentEntry c) {
        Holder holder = new Holder("component:" + c.id());
        Inventory inv = Bukkit.createInventory(holder, 45,
                Component.text("Hex Codex — " + c.name(), c.color(), TextDecoration.BOLD));
        holder.inventory = inv;

        inv.setItem(4, c.item().get());

        Recipe recipe = Bukkit.getRecipe(new NamespacedKey("hexed", c.recipeKey()));
        ItemStack[] grid = recipeGrid(recipe);
        if (grid != null) {
            for (int i = 0; i < 9; i++) {
                if (grid[i] != null) inv.setItem(RECIPE_GRID_SLOTS[i], grid[i]);
            }
            inv.setItem(YIELDS_SLOT, labelItem(Material.CRAFTING_TABLE, "Crafts", NamedTextColor.GRAY));
            inv.setItem(RESULT_SLOT, recipe.getResult()); // carries the yield amount (e.g. x2)
        } else {
            inv.setItem(RECIPE_GRID_SLOTS[4], labelItem(Material.PAPER,
                    c.name() + ": no crafting recipe registered", NamedTextColor.GRAY));
        }

        inv.setItem(BACK_SLOT, backButton());
        player.openInventory(inv);
    }

    /** A summary book listing every hex and how many of its forged weapon currently exist. */
    private ItemStack forgeLedger(Map<String, Integer> forged) {
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        ItemMeta meta = book.getItemMeta();
        meta.displayName(Component.text("Forge Ledger", NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Forged weapons currently in existence:", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());
        int total = 0;
        for (HexEntry e : HEXES) {
            if (!HexConfig.get().isEnabled(e.id())) continue;
            int n = forged.getOrDefault(e.id(), 0);
            total += n;
            lore.add(Component.text(HexForge.displayName(e.id()) + ": ", e.color()).decoration(TextDecoration.ITALIC, false)
                    .append(Component.text(n > 0 ? String.valueOf(n) : "none", n > 0 ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY)));
        }
        lore.add(Component.empty());
        lore.add(Component.text("Total: " + total, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("(counted each time a ritual forges one)", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        book.setItemMeta(meta);
        return book;
    }

    /**
     * @return the persistent per-hex forge tally — how many of each hex's weapon have been forged via
     *         a Mythic Anvil ritual (incremented on completion, survives logout/restart).
     */
    private Map<String, Integer> countForgedWeapons() {
        UniqueHexRegistry unique = UniqueHexRegistry.get();
        return unique == null ? Map.of() : unique.allCounts();
    }

    // Detail layout (45 slots): forged weapon up top, the hex item's 3x3 crafting recipe below.
    private static final int[] RECIPE_GRID_SLOTS = {10, 11, 12, 19, 20, 21, 28, 29, 30};
    private static final int YIELDS_SLOT = 23;
    private static final int RESULT_SLOT = 25;
    private static final int BACK_SLOT = 40;

    private void openDetail(Player player, HexEntry e) {
        Holder holder = new Holder(e.id());
        Inventory inv = Bukkit.createInventory(holder, 45,
                Component.text("Hex Codex — " + HexForge.displayName(e.id()), e.color(), TextDecoration.BOLD));
        holder.inventory = inv;

        // The forged weapon (abilities/cooldowns/status in its lore).
        inv.setItem(4, codexIcon(e, true, countForgedWeapons().getOrDefault(e.id(), 0)));

        // The hex item's own crafting recipe (from the registered shaped recipe), if it has one.
        ItemStack[] grid = recipeGrid(e.id());
        if (grid != null) {
            for (int i = 0; i < 9; i++) {
                if (grid[i] != null) inv.setItem(RECIPE_GRID_SLOTS[i], grid[i]);
            }
            inv.setItem(YIELDS_SLOT, labelItem(Material.CRAFTING_TABLE, "Crafts", NamedTextColor.GRAY));
            inv.setItem(RESULT_SLOT, e.hexItem().get()); // the hex consumable this recipe yields
        } else {
            inv.setItem(RECIPE_GRID_SLOTS[4], labelItem(Material.PAPER,
                    HexForge.displayName(e.id()) + " Hex: obtained via command (no crafting recipe)", NamedTextColor.GRAY));
        }

        inv.setItem(BACK_SLOT, backButton());
        player.openInventory(inv);
    }

    /**
     * @return the hex item's 3x3 crafting grid (nullable cells) read from its registered shaped
     *         recipe, or null if the hex has no crafting recipe.
     */
    private ItemStack[] recipeGrid(String hexId) {
        // Every hex's recipe key follows "<id>_hex_recipe"; ice was registered as "frost".
        String key = ("ice".equals(hexId) ? "frost" : hexId) + "_hex_recipe";
        return recipeGrid(Bukkit.getRecipe(new NamespacedKey("hexed", key)));
    }

    /** @return the 3x3 crafting grid (nullable cells) of a registered shaped recipe, else null. */
    @SuppressWarnings("deprecation") // RecipeChoice.getItemStack() is the simplest representative item
    private ItemStack[] recipeGrid(Recipe recipe) {
        if (!(recipe instanceof ShapedRecipe shaped)) return null;

        ItemStack[] grid = new ItemStack[9];
        String[] shape = shaped.getShape();
        Map<Character, RecipeChoice> choices = shaped.getChoiceMap();
        for (int row = 0; row < shape.length && row < 3; row++) {
            String line = shape[row];
            for (int col = 0; col < line.length() && col < 3; col++) {
                RecipeChoice choice = choices.get(line.charAt(col));
                if (choice != null) grid[row * 3 + col] = choice.getItemStack();
            }
        }
        return grid;
    }

    private ItemStack labelItem(Material material, String name, NamedTextColor color) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }

    /** Builds the forged-weapon icon with appended codex lore (existence count, weapon type, forge, status). */
    private ItemStack codexIcon(HexEntry e, boolean detail, int forgedCount) {
        ItemStack base = new ItemStack(e.base() != null ? e.base() : Material.DIAMOND_SWORD);
        ItemStack forged = HexForge.forge(base, e.hexItem().get());
        if (forged == null) forged = e.hexItem().get(); // fallback to the loose hex item

        ItemMeta meta = forged.getItemMeta();
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();

        // How many have been forged via ritual (persistent tally, incremented on completion).
        lore.add(Component.empty());
        lore.add(forgedCount > 0
                ? Component.text("Forged via ritual: " + forgedCount, NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false)
                : Component.text("None forged yet", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));

        lore.add(Component.text("Binds to: ", NamedTextColor.GRAY)
                .append(Component.text(e.weaponLabel(), NamedTextColor.WHITE)).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Forge: Mythic Anvil ritual", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("  (place the hex + a " + e.weaponLabel().toLowerCase() + " on a Mythic Anvil)",
                NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));

        UniqueHexRegistry unique = UniqueHexRegistry.get();
        if (unique != null && unique.isEnabled()) {
            UniqueHexRegistry.Claim claim = unique.claimOf(e.id());
            lore.add(claim != null
                    ? Component.text("Status: Claimed by " + claim.ownerName(), NamedTextColor.RED).decoration(TextDecoration.ITALIC, false)
                    : Component.text("Status: Unclaimed", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false));
        }

        if (!detail) {
            lore.add(Component.empty());
            lore.add(Component.text("Click for details", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        }

        meta.lore(lore);
        forged.setItemMeta(meta);
        return forged;
    }

    private ItemStack backButton() {
        ItemStack arrow = new ItemStack(Material.ARROW);
        ItemMeta meta = arrow.getItemMeta();
        meta.displayName(Component.text("Back", NamedTextColor.YELLOW, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
        arrow.setItemMeta(meta);
        return arrow;
    }

    /**
     * Refuses drags across the codex.
     *
     * <p>Cancelling clicks alone is not enough: a drag is a <b>separate event</b> that never reaches
     * {@link #onClick}, and it can pull a stack out across several slots in one gesture. The codex
     * displays real forged weapons, so that gap was an unlimited source of them for anyone who could
     * run {@code /hexes}.
     */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        event.setCancelled(true);
        event.setResult(org.bukkit.event.Event.Result.DENY);
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true); // codex is read-only — nothing leaves it
        // Some paths (COLLECT_TO_CURSOR, creative click handling) read the result, not the flag.
        event.setResult(org.bukkit.event.Event.Result.DENY);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() == null || !(event.getClickedInventory().getHolder() instanceof Holder)) return;

        if (holder.detailHexId == null) {
            // Main list: clicking a hex icon opens its detail view; a component button, its recipe.
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;
            HexEntry entry = entryFromIcon(clicked);
            if (entry != null) {
                openDetail(player, entry);
                return;
            }
            ComponentEntry component = componentFromIcon(clicked);
            if (component != null) openComponentDetail(player, component);
        } else {
            // Detail view: the back button returns to the list.
            if (event.getCurrentItem() != null && event.getCurrentItem().getType() == Material.ARROW) {
                openMain(player);
            }
        }
    }

    /** Matches a clicked component button back to its entry by comparing display names. */
    private ComponentEntry componentFromIcon(ItemStack clicked) {
        if (!clicked.hasItemMeta() || !clicked.getItemMeta().hasDisplayName()) return null;
        Component name = clicked.getItemMeta().displayName();
        for (ComponentEntry c : COMPONENTS) {
            ItemStack item = c.item().get();
            if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()
                    && item.getItemMeta().displayName().equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** Matches a clicked forged-weapon icon back to its hex by re-forging and comparing display names. */
    private HexEntry entryFromIcon(ItemStack clicked) {
        if (!clicked.hasItemMeta() || !clicked.getItemMeta().hasDisplayName()) return null;
        Component name = clicked.getItemMeta().displayName();
        for (HexEntry e : HEXES) {
            ItemStack base = new ItemStack(e.base() != null ? e.base() : Material.DIAMOND_SWORD);
            ItemStack forged = HexForge.forge(base, e.hexItem().get());
            if (forged != null && forged.hasItemMeta() && forged.getItemMeta().hasDisplayName()
                    && forged.getItemMeta().displayName().equals(name)) {
                return e;
            }
        }
        return null;
    }
}
