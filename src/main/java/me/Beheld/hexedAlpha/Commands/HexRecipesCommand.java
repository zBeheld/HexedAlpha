package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.core.HexCrystalItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * {@code /hexrecipes} — a browsable catalogue of the crystal recipes. No permission: this is player
 * documentation, and a recipe nobody can look up may as well not exist.
 *
 * <p>Two screens. The index lists every crystal; clicking one opens its 3×3 grid and result.
 *
 * <p><b>Both use a null {@link org.bukkit.inventory.InventoryHolder}</b>, deliberately. SmpUtils'
 * {@code ItemLimitListener.isPluginMenu} treats a null holder as "not a real container", which is what
 * keeps its per-item limits from firing on the display items in here. A custom holder would be tidier
 * Java and would break that.
 *
 * <p>Because the holder is null, the open screens are tracked in {@link #viewing} rather than
 * identified by title — titles are the wrong thing to branch on, and a null holder gives nothing else
 * to ask.
 */
public final class HexRecipesCommand implements CommandExecutor, Listener {

    private static final int SIZE = 27;
    private static final Component INDEX_TITLE =
            Component.text("Hex Crystals", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD);

    /** A centred 3×3 inside a 27-slot chest. Rows are 0-8, 9-17 and 18-26. */
    private static final int[] GRID_SLOTS = {3, 4, 5, 12, 13, 14, 21, 22, 23};
    private static final int RESULT_SLOT = 16;
    private static final int BACK_SLOT = 18;
    /** Seven crystals centred on the middle row. */
    private static final int[] INDEX_SLOTS = {10, 11, 12, 13, 14, 15, 16};

    /**
     * Viewer -> the hex id whose recipe they are on, or {@code ""} for the index.
     *
     * <p>Two earlier attempts at this got it wrong, and both failures are worth recording because the
     * code looks correct either way.
     *
     * <p><b>First</b>, the entry was written <i>before</i> {@code openInventory}. That call closes
     * whatever is already open, which fires {@link InventoryCloseEvent}, which removed the entry that
     * had just been written. Every screen reached by navigating had no entry, so {@link #onClick}
     * returned before it ever reached {@code setCancelled}.
     *
     * <p><b>Second</b>, keying on the {@code Inventory} object instead looked airtight but was not:
     * the close of the outgoing screen ran a "drop inventories nobody is viewing" sweep at the exact
     * moment the incoming screen had been registered but not yet opened, so the sweep deleted it.
     * Keying on the inventory also quietly assumed {@code getTopInventory()} returns the very object
     * that was passed to {@code openInventory}, which is not a guarantee the API makes.
     *
     * <p>So: keyed on the player, written <b>after</b> the open completes, and removed by exactly one
     * thing. Nothing runs between the write and the next click that could undo it.
     */
    private final Map<UUID, String> viewing = new HashMap<>();

    private final JavaPlugin plugin;

    public HexRecipesCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can open the recipe book.",
                    NamedTextColor.RED));
            return true;
        }
        try {
            openIndex(player);
        } catch (Exception e) {
            sender.sendMessage(Component.text("Could not open the recipe book; see console.",
                    NamedTextColor.RED));
            plugin.getLogger().log(Level.WARNING, "/hexrecipes failed for " + player.getName(), e);
        }
        return true;
    }

    // ==============================================================================================
    //  Screens
    // ==============================================================================================

    /** Built fresh on every open, so a {@code /hexreload} is reflected without a restart. */
    private void openIndex(Player player) {
        Inventory inv = Bukkit.createInventory(null, SIZE, INDEX_TITLE);
        fill(inv);

        int i = 0;
        for (HexCrystalItem.Crystal crystal : HexCrystalItem.all()) {
            if (i >= INDEX_SLOTS.length) break;
            // The real crystal item, so the glint and colour carry through exactly as in an inventory.
            ItemStack icon = HexCrystalItem.create(crystal.hexId());
            if (icon == null) continue;
            addLore(icon, Component.text("Click to view recipe", NamedTextColor.YELLOW));
            inv.setItem(INDEX_SLOTS[i++], icon);
        }

        // Opened FIRST. openInventory closes whatever was showing, and that close event is what
        // clears the map - so the entry has to be written on the far side of it.
        player.openInventory(inv);
        viewing.put(player.getUniqueId(), "");
    }

    private void openDetail(Player player, String hexId) {
        HexCrystalItem.Crystal crystal = HexCrystalItem.definition(hexId);
        if (crystal == null) return;

        Inventory inv = Bukkit.createInventory(null, SIZE,
                Component.text(crystal.displayName(), crystal.colour(), TextDecoration.BOLD));
        fill(inv);

        // The grid is read from the same record the recipe is registered from, so the picture cannot
        // disagree with what the crafting table will accept.
        Material[] layout = {
                crystal.corner(), crystal.edge(), crystal.corner(),
                crystal.edge(), crystal.centre(), crystal.edge(),
                crystal.corner(), crystal.edge(), crystal.corner(),
        };
        for (int i = 0; i < GRID_SLOTS.length; i++) {
            inv.setItem(GRID_SLOTS[i], new ItemStack(layout[i]));
        }

        ItemStack result = HexCrystalItem.create(hexId);
        if (result != null) inv.setItem(RESULT_SLOT, result);

        ItemStack back = new ItemStack(Material.ARROW);
        rename(back, Component.text("Back", NamedTextColor.YELLOW));
        inv.setItem(BACK_SLOT, back);

        // Opened FIRST; see openIndex.
        player.openInventory(inv);
        viewing.put(player.getUniqueId(), hexId);
    }

    private void fill(Inventory inv) {
        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        rename(pane, Component.text(" "));
        for (int slot = 0; slot < SIZE; slot++) {
            inv.setItem(slot, pane.clone());
        }
    }

    private static void rename(ItemStack stack, Component name) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        meta.displayName(name.decoration(TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
    }

    private static void addLore(ItemStack stack, Component line) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(Component.empty());
        lore.add(line.decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        stack.setItemMeta(meta);
    }

    // ==============================================================================================
    //  Locking the display down
    // ==============================================================================================

    /**
     * Cancels <b>every</b> click while one of these screens is open.
     *
     * <p>Unconditional on purpose. Shift-click, number-key swap, offhand swap and double-click-collect
     * all arrive as this event, and each one is a way to walk off with a display item. Whitelisting
     * click types would mean getting all of them right; cancelling everything and then acting on the
     * slot cannot be got wrong.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        // Keyed on the player, so a shift-click in their own inventory - an attempt to move an item
        // INTO the menu - is refused just as firmly as a click on the display itself.
        String screen = viewing.get(player.getUniqueId());
        if (screen == null) return;

        event.setCancelled(true);
        // Belt and braces alongside setCancelled: some paths (notably COLLECT_TO_CURSOR and the
        // creative-mode click handling) consult the result rather than the cancelled flag.
        event.setResult(org.bukkit.event.Event.Result.DENY);

        try {
            // Navigation only reacts to clicks in the menu itself, never the player's own inventory.
            if (event.getClickedInventory() == null
                    || event.getClickedInventory() != event.getView().getTopInventory()) {
                return;
            }

            if (screen.isEmpty()) {
                int index = indexOf(INDEX_SLOTS, event.getSlot());
                if (index < 0) return;
                List<String> ids = new ArrayList<>(HexCrystalItem.hexIds());
                if (index >= ids.size()) return;
                click(player);
                // Deferred a tick: opening an inventory from inside click handling is unreliable and
                // can leave the client showing a stale window.
                Bukkit.getScheduler().runTask(plugin, () -> openDetail(player, ids.get(index)));
                return;
            }

            if (event.getSlot() == BACK_SLOT) {
                click(player);
                Bukkit.getScheduler().runTask(plugin, () -> openIndex(player));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "/hexrecipes click failed", e);
        }
    }

    /** Drags can span many slots at once, so they are refused wholesale. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!viewing.containsKey(player.getUniqueId())) return;
        event.setCancelled(true);
        event.setResult(org.bukkit.event.Event.Result.DENY);
    }

    /**
     * The single place an entry is removed.
     *
     * <p>Deliberately the only one. Every extra removal path added here so far has fired at the wrong
     * moment and unprotected the menu; navigating to another screen writes its entry after this has
     * already run for the outgoing one.
     */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        viewing.remove(event.getPlayer().getUniqueId());
    }

    /** A player who logs out with the menu open may never fire a close on some versions. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        viewing.remove(event.getPlayer().getUniqueId());
    }

    /** Closes every open screen. Called from {@code onDisable}, so no menu outlives the plugin. */
    public void closeAll() {
        for (UUID id : new ArrayList<>(viewing.keySet())) {
            HumanEntity viewer = Bukkit.getPlayer(id);
            if (viewer != null) viewer.closeInventory();
        }
        viewing.clear();
    }

    private static void click(Player player) {
        try {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.6f);
        } catch (Exception ignored) {
            // Cosmetic only.
        }
    }

    private static int indexOf(int[] slots, int slot) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == slot) return i;
        }
        return -1;
    }
}
