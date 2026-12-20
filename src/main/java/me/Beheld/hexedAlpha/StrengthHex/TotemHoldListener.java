package me.Beheld.hexedAlpha.StrengthHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Unbowed</b> — the Strength curse: while the hex is anywhere in a player's inventory, a Totem of
 * Undying cannot get into that inventory. Not picked up, not dragged in, not shift-clicked in, not
 * crafted or smithed into existence.
 *
 * <p>The gate is <b>carry</b>, not hold: any slot, armour or offhand counts. There is deliberately no
 * sheathe escape hatch — unlike Ice's Preserved, stashing the weapon in a backpack slot does not
 * lift it. The weapon has to leave the inventory entirely.
 *
 * <h2>Why the sweep triggers on the weapon, not the totem</h2>
 * The condition flips the moment the <i>hex</i> arrives, so that is what has to be watched: picking
 * the sword up off a death pile, or pulling it out of a chest, is what makes a carried totem
 * illegal. Those two paths schedule a deferred sweep, with a periodic pass as the backstop for
 * anything else that can put a weapon in an inventory (commands, other plugins).
 *
 * <h2>Deliberate omissions</h2>
 * <ul>
 *   <li><b>No recursion into shulkers or bundles.</b> Dropping someone's whole shulker because a
 *       totem sits inside is far harsher than the rule intends, and it is unnecessary: taking the
 *       totem <i>out</i> goes through {@link InventoryClickEvent}, which is already blocked. A totem
 *       sealed in a shulker is not a totem the player can use.</li>
 *   <li><b>No {@code PlayerSwapHandItemsEvent} handler.</b> Swapping moves an item within an
 *       inventory the totem is already banned from, so there is nothing to block — and Strength
 *       binds Heavy Blow to that event, which cancelling would silently break.</li>
 *   <li><b>No {@code CrafterCraftEvent}.</b> A crafter block has no owning player to gate on.</li>
 * </ul>
 */
public final class TotemHoldListener implements Listener {

    private static final Material TOTEM = Material.TOTEM_OF_UNDYING;
    /** Repeat denials inside this window produce no extra chat line. */
    private static final long MESSAGE_THROTTLE_MS = 1_500L;
    /** Dragging a stack across slots fires many events a second; the cue needs its own, tighter gate. */
    private static final long SOUND_THROTTLE_MS = 300L;
    /** Backstop sweep interval, for weapons that arrive by a route no event covers. */
    private static final long SWEEP_PERIOD_TICKS = 100L;
    /** Ticks to wait after a join before sweeping — inventory state is not settled on the event. */
    private static final long JOIN_SWEEP_DELAY_TICKS = 20L;

    private static TotemHoldListener instance;

    private final JavaPlugin plugin;
    private final Map<UUID, Long> blockedCooldowns = new HashMap<>();
    private final Map<UUID, Long> soundCooldowns = new HashMap<>();
    private BukkitTask periodicTask;

    public TotemHoldListener(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        startPeriodicSweep();
    }

    public static TotemHoldListener getInstance() {
        return instance;
    }

    /** Cancels the backstop sweep (plugin disable). */
    public void shutdown() {
        if (periodicTask != null) {
            periodicTask.cancel();
            periodicTask = null;
        }
        blockedCooldowns.clear();
        soundCooldowns.clear();
    }

    // --- The gate ---------------------------------------------------------------------------------

    /** Read fresh every time, so {@code /hexreload} takes effect with no restart. */
    private boolean banned(Player player) {
        HexConfig cfg = HexConfig.get();
        return cfg != null
                && cfg.isEnabled("strength")
                && cfg.flag("strength", "unbowed", "enabled", true)
                && carriesStrengthHex(player);
    }

    /**
     * @return whether the Strength hex is anywhere in this player's inventory. Mirrors
     *         {@code Hex.carries}: {@code getContents()} on a player inventory already spans storage,
     *         armour and offhand, and the explicit offhand check matches the base class.
     */
    private static boolean carriesStrengthHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && StrengthHexListener.isStrengthHexed(item)) return true;
        }
        return StrengthHexListener.isStrengthHexed(player.getInventory().getItemInOffHand());
    }

    private static boolean isTotem(ItemStack item) {
        return item != null && item.getType() == TOTEM;
    }

    /** @return whether the sweep should also drop totems already carried, or merely block new ones. */
    private boolean dropsOnPickup() {
        HexConfig cfg = HexConfig.get();
        String mode = cfg == null ? "drop" : cfg.string("strength", "unbowed", "on-pickup", "drop");
        return !"block-only".equalsIgnoreCase(mode);
    }

    // --- Entry points a totem can use -------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack stack = event.getItem().getItemStack();

        if (isTotem(stack)) {
            if (banned(player)) {
                event.setCancelled(true);
                notifyBlocked(player);
            }
            return;
        }

        // The WEAPON arriving is what flips the gate — the death-pile case. Defer a tick so the
        // pickup has actually landed in the inventory before we test for it.
        if (StrengthHexListener.isStrengthHexed(stack)) {
            Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getView().getType() == InventoryType.CREATIVE) return;
        if (isPluginMenu(event.getView().getTopInventory())) return;

        // Pulling the weapon out of a chest / ender chest also flips the gate.
        if (StrengthHexListener.isStrengthHexed(event.getCurrentItem())
                || StrengthHexListener.isStrengthHexed(event.getCursor())) {
            Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
        }

        if (!banned(player)) return;

        InventoryAction action = event.getAction();
        boolean fromCursor = action == InventoryAction.PLACE_ALL
                || action == InventoryAction.PLACE_ONE
                || action == InventoryAction.PLACE_SOME
                || action == InventoryAction.SWAP_WITH_CURSOR;

        boolean blocked = false;
        if (fromCursor && isTotem(event.getCursor()) && isOwnInventory(event.getClickedInventory(), player)) {
            blocked = true;
        } else if (action == InventoryAction.COLLECT_TO_CURSOR && isTotem(event.getCurrentItem())) {
            blocked = true;
        } else if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY
                && isTotem(event.getCurrentItem())
                && !isOwnInventory(event.getClickedInventory(), player)) {
            blocked = true; // shift-clicking OUT of a container, i.e. into the player
        }
        if (!blocked) return;

        event.setCancelled(true);
        player.updateInventory();
        if (fromCursor) dropCursorSafe(player);
        notifyBlocked(player);
    }

    /**
     * Shift-clicking a totem out of a container is a second, distinct route into the inventory: the
     * click type rather than the resolved action, and only when the clicked side is not the player's.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShiftClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getView().getType() == InventoryType.CREATIVE) return;
        if (isPluginMenu(event.getView().getTopInventory())) return;

        ClickType click = event.getClick();
        if (click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) return;
        if (isOwnInventory(event.getClickedInventory(), player)) return;
        if (!isTotem(event.getCurrentItem())) return;
        if (!banned(player)) return;

        event.setCancelled(true);
        player.updateInventory();
        notifyBlocked(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getView().getType() == InventoryType.CREATIVE) return;
        if (isPluginMenu(event.getView().getTopInventory())) return;
        if (!isTotem(event.getOldCursor())) return;
        if (!banned(player)) return;

        // Raw slots at or beyond the top inventory's size belong to the player's own inventory.
        int topSize = event.getView().getTopInventory().getSize();
        boolean intoPlayer = false;
        for (int raw : event.getRawSlots()) {
            if (raw >= topSize) {
                intoPlayer = true;
                break;
            }
        }
        if (!intoPlayer) return;

        event.setCancelled(true);
        player.updateInventory();
        notifyBlocked(player);
    }

    /** Not {@code ignoreCancelled}: a cancelled close still leaves a totem sitting on the cursor. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (!banned(player)) return;

        if (isTotem(player.getItemOnCursor())) dropCursorSafe(player);
        Bukkit.getScheduler().runTask(plugin, () -> sweep(player));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!banned(player)) return;
        if (!isTotem(player.getItemOnCursor())) return;

        event.setCancelled(true);
        dropCursorSafe(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> sweep(player), JOIN_SWEEP_DELAY_TICKS);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (!isTotem(event.getInventory().getResult())) return;
        for (org.bukkit.entity.HumanEntity viewer : event.getViewers()) {
            if (viewer instanceof Player player && banned(player)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        if (!isTotem(event.getInventory().getResult())) return;
        for (org.bukkit.entity.HumanEntity viewer : event.getViewers()) {
            if (viewer instanceof Player player && banned(player)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    /**
     * The backstop, and the <b>only</b> thing that makes the curse bite in {@code block-only} mode:
     * a totem that slipped in cannot save you.
     *
     * <p>{@code ignoreCancelled} is mandatory here. Bukkit fires this on every player death,
     * pre-cancelled when no totem is present — without it, every death on the server is processed.
     *
     * <p>Needs no coordination with the lethal-blow passive: that zeroes the damage in
     * {@code onTakeDamage}, so the player never reaches death and this never fires.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!banned(player)) return;

        event.setCancelled(true);

        Location at = player.getLocation().add(0, 1, 0);
        AbilitySounds.note(at, Sound.ITEM_TOTEM_USE, 1.0f, 0.5f);
        if (at.getWorld() != null) {
            at.getWorld().spawnParticle(Particle.SOUL, at, 30, 0.4, 0.6, 0.4, 0.05);
        }
        Messages m = Messages.get();
        player.sendMessage(m != null
                ? m.msg("unbowed-resurrect",
                        "<dark_red>The hex refuses the totem's protection.</dark_red>")
                : Component.text("The hex refuses the totem's protection.", NamedTextColor.DARK_RED));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        blockedCooldowns.remove(uuid);
        soundCooldowns.remove(uuid);
    }

    // --- Sweep ------------------------------------------------------------------------------------

    private void startPeriodicSweep() {
        periodicTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!plugin.isEnabled()) {
                if (periodicTask != null) periodicTask.cancel();
                return;
            }
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                sweep(player);
            }
        }, SWEEP_PERIOD_TICKS, SWEEP_PERIOD_TICKS);
    }

    /**
     * Ejects every totem in the player's storage, armour and offhand, dropping them at their feet.
     * No-op in {@code block-only} mode, which keeps every entry block but lets totems already
     * carried stay put — avoiding the death-pile scenario entirely.
     */
    private void sweep(Player player) {
        if (!player.isOnline() || !banned(player) || !dropsOnPickup()) return;

        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents(); // storage + armour + offhand
        List<ItemStack> ejected = new ArrayList<>();
        for (int i = 0; i < contents.length; i++) {
            if (isTotem(contents[i])) {
                ejected.add(contents[i].clone());
                inv.setItem(i, null);
            }
        }
        if (ejected.isEmpty()) return;

        int count = 0;
        Location at = player.getLocation();
        for (ItemStack stack : ejected) {
            count += stack.getAmount();
            if (at.getWorld() != null) at.getWorld().dropItemNaturally(at, stack);
        }
        player.updateInventory();

        // Explicit about cause AND effect: "items dropped" alone reads as a bug at a death pile.
        Messages m = Messages.get();
        player.sendMessage(m != null
                ? m.msg("unbowed-dropped",
                        "<red>The hex will not suffer a totem — {count} dropped at your feet.</red>",
                        "count", Integer.toString(count))
                : Component.text("The hex will not suffer a totem — " + count
                        + " dropped at your feet.", NamedTextColor.RED));
        AbilitySounds.note(player, Sound.BLOCK_ANVIL_LAND, 0.5f, 0.8f);
    }

    // --- Helpers ----------------------------------------------------------------------------------

    /**
     * @return whether this top inventory is one of the plugin's own GUIs. A chest-type inventory with
     *         no holder is the signature of a menu built in code — without this check the curse fires
     *         inside the Hex Codex and any other custom menu and breaks them.
     */
    private static boolean isPluginMenu(Inventory top) {
        return top != null && top.getType() == InventoryType.CHEST && top.getHolder() == null;
    }

    private static boolean isOwnInventory(Inventory clicked, Player player) {
        return clicked != null && clicked.equals(player.getInventory());
    }

    /**
     * Clears the cursor and drops its contents <b>on the next tick</b>. Dropping synchronously inside
     * an inventory event leaves the client and server disagreeing about the cursor, which looks
     * exactly like a dupe.
     */
    private void dropCursorSafe(Player player) {
        ItemStack cursor = player.getItemOnCursor();
        if (cursor == null || cursor.getType() == Material.AIR) return;
        ItemStack copy = cursor.clone();
        player.setItemOnCursor(null);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getLocation().getWorld() != null) {
                player.getWorld().dropItemNaturally(player.getLocation(), copy);
            }
        });
    }

    /** One message per {@value #MESSAGE_THROTTLE_MS} ms and one cue per {@value #SOUND_THROTTLE_MS}. */
    private void notifyBlocked(Player player) {
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();

        Long lastSound = soundCooldowns.get(uuid);
        if (lastSound == null || now - lastSound >= SOUND_THROTTLE_MS) {
            soundCooldowns.put(uuid, now);
            AbilitySounds.note(player, Sound.BLOCK_ANVIL_LAND, 0.4f, 1.6f);
        }

        Long lastMessage = blockedCooldowns.get(uuid);
        if (lastMessage == null || now - lastMessage >= MESSAGE_THROTTLE_MS) {
            blockedCooldowns.put(uuid, now);
            Messages m = Messages.get();
            player.sendMessage(m != null
                    ? m.msg("unbowed-blocked", "<red>The hex will not suffer a totem.</red>")
                    : Component.text("The hex will not suffer a totem.", NamedTextColor.RED));
        }
    }
}
