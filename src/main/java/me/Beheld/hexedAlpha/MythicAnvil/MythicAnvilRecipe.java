package me.Beheld.hexedAlpha.MythicAnvil;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;

/**
 * Registers the shaped crafting recipe for the Mythic Anvil and auto-discovers it the first time a
 * player picks up either signature ingredient (an anvil or an iron block). Mirrors {@link
 * me.Beheld.hexedAlpha.HexRecipes}: added in {@link #register()}, removed in {@link #unregister()},
 * so a reload never leaves a stale recipe behind.
 *
 * <pre>
 *   .  IRON_BLOCK  .
 *   IRON_BLOCK  ANVIL  IRON_BLOCK
 *   .  IRON_BLOCK  .
 * </pre>
 */
public final class MythicAnvilRecipe implements Listener {

    private final NamespacedKey recipeKey = new NamespacedKey("hexed", "mythic_anvil_recipe");

    public void register() {
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, MythicAnvilItem.create());
        recipe.shape(" I ", "IAI", " I ");
        recipe.setIngredient('I', Material.IRON_BLOCK);
        recipe.setIngredient('A', Material.ANVIL);

        Bukkit.removeRecipe(recipeKey); // survive a reload
        Bukkit.addRecipe(recipe);
    }

    public void unregister() {
        Bukkit.removeRecipe(recipeKey);
    }

    /** Auto-discovers the recipe when a player first picks up an anvil or an iron block. */
    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack stack = event.getItem().getItemStack();
        if (stack.getType() == Material.ANVIL || stack.getType() == Material.IRON_BLOCK) {
            player.discoverRecipe(recipeKey);
        }
    }
}
