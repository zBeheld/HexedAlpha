package me.Beheld.hexedAlpha.WardensHeart;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Enforces the Warden's Heart rules:
 * <ul>
 *   <li>it can never be placed as a block (a plain heavy core still can);</li>
 *   <li>it can never be used as the heavy-core component of a vanilla Mace — any mace recipe
 *       containing a tagged heart has its result nulled (plain heavy cores craft maces normally);</li>
 *   <li>the Warden drops one on death at {@link #WARDEN_DROP_CHANCE}.</li>
 * </ul>
 */
public final class WardensHeartListener implements Listener {

    /** Chance (0..1) the Warden drops a Warden's Heart on death. Flagged for easy retuning. */
    public static final double WARDEN_DROP_CHANCE = 1.0;

    // --- Not placeable ---

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (WardensHeartItem.isWardensHeart(event.getItemInHand())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "The Warden's Heart cannot be placed.", NamedTextColor.RED));
        }
    }

    // --- Cannot craft a vanilla Mace ---

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack result = inv.getResult();
        if (result == null || result.getType() != Material.MACE) return;

        for (ItemStack ingredient : inv.getMatrix()) {
            if (WardensHeartItem.isWardensHeart(ingredient)) {
                inv.setResult(null); // a tagged heart in a mace recipe yields nothing
                return;
            }
        }
    }

    // --- Warden drop ---

    @EventHandler
    public void onWardenDeath(EntityDeathEvent event) {
        if (event.getEntityType() != EntityType.WARDEN) return;
        if (ThreadLocalRandom.current().nextDouble() < WARDEN_DROP_CHANCE) {
            event.getDrops().add(WardensHeartItem.create());
        }
    }
}
