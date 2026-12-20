package me.Beheld.hexedAlpha.StrengthHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.Tag;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.NamespacedKey;

import java.util.UUID;
import java.util.logging.Level;

/**
 * Strength's carried passives: <b>Titan Edge</b> (Efficiency X on any pickaxe) and the Hero of the
 * Village aura.
 *
 * <p>Both follow the weapon rather than the hand, so mining works while the sword is stowed.
 *
 * <p><b>Titan Edge writes to the player's item, which is the dangerous part.</b> An enchantment left
 * behind is a permanent upgrade the player keeps forever, on a tool nobody would connect back to this
 * plugin. Every pickaxe we touch is therefore stamped with {@link #TITAN_EDGE} recording that we did
 * it and what level was there before, and every exit path reverses it: losing the hex, quitting, dying,
 * plugin disable, and a sweep at enable for anything a crash left behind.
 */
public final class TitanPassives {

    /**
     * Marks a pickaxe we enchanted, and stores the level it had before.
     *
     * <p>{@code -1} means "there was no Efficiency at all", which is how {@link #revert} knows to strip
     * the enchantment rather than restore a level. Without this distinction a pickaxe that already had
     * Efficiency IV would come back as Efficiency X or as nothing, and either is a bug the player pays
     * for.
     */
    public static final NamespacedKey TITAN_EDGE = new NamespacedKey("hexedalpha", "titan_edge");

    private static final int EFFICIENCY_LEVEL = 10;
    /** Amplifier 254 renders as level 255. */
    private static final int HERO_AMPLIFIER = 254;

    private final JavaPlugin plugin;

    public TitanPassives(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean featureOn(String feature) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("strength")) return false;
        return cfg.flag("strength", feature, "enabled", true);
    }

    private int integer(String feature, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("strength", feature, key, def);
    }

    // ==============================================================================================
    //  The pass
    // ==============================================================================================

    /** One pass for one player. {@code carried} is the signal to apply or to reverse. */
    public void tick(Player player, boolean carried) {
        try {
            tickTitanEdge(player, carried);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Strength passive 'titan-edge' failed for " + player.getName(), e);
        }
        try {
            tickHero(player, carried);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Strength passive 'hero-of-the-village' failed for " + player.getName(), e);
        }
    }

    /**
     * Keeps the held pickaxe enchanted while the hex is carried.
     *
     * <p>Only ever touches the <b>main hand</b>. Walking the whole inventory would mean tracking every
     * pickaxe a player owns and reverting all of them, which multiplies the number of items that can be
     * left enchanted by a crash.
     */
    private void tickTitanEdge(Player player, boolean carried) {
        ItemStack held = player.getInventory().getItemInMainHand();

        if (!carried || !featureOn("titan-edge")) {
            revert(held);
            return;
        }
        if (!isPickaxe(held)) return;
        apply(held);
    }

    private void tickHero(Player player, boolean carried) {
        if (!carried || !featureOn("hero-of-the-village")) {
            PotionEffect current = player.getPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
            if (current != null && current.getAmplifier() == HERO_AMPLIFIER) {
                player.removePotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
            }
            return;
        }

        int amplifier = integer("hero-of-the-village", "amplifier", HERO_AMPLIFIER);
        PotionEffect current = player.getPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
        if (current != null && current.getAmplifier() == amplifier
                && current.getDuration() == PotionEffect.INFINITE_DURATION) {
            return;   // already exactly right; re-adding every pass would churn it for nothing
        }
        player.addPotionEffect(new PotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE,
                PotionEffect.INFINITE_DURATION, amplifier, true, false, false));
    }

    // ==============================================================================================
    //  Titan Edge plumbing
    // ==============================================================================================

    private static boolean isPickaxe(ItemStack stack) {
        return stack != null && Tag.ITEMS_PICKAXES.isTagged(stack.getType());
    }

    /** Enchants a pickaxe, recording whatever level it already had. */
    private void apply(ItemStack pickaxe) {
        ItemMeta meta = pickaxe.getItemMeta();
        if (meta == null) return;

        int target = integer("titan-edge", "level", EFFICIENCY_LEVEL);

        if (meta.getPersistentDataContainer().has(TITAN_EDGE, PersistentDataType.INTEGER)) {
            // Already ours. Only rewrite if the configured level has moved since.
            if (meta.getEnchantLevel(Enchantment.EFFICIENCY) == target) return;
        } else {
            int original = meta.hasEnchant(Enchantment.EFFICIENCY)
                    ? meta.getEnchantLevel(Enchantment.EFFICIENCY)
                    : -1;
            meta.getPersistentDataContainer().set(TITAN_EDGE, PersistentDataType.INTEGER, original);
        }

        meta.addEnchant(Enchantment.EFFICIENCY, target, true);
        pickaxe.setItemMeta(meta);
    }

    /** Undoes {@link #apply}. Safe on anything: a pickaxe we never touched is left alone. */
    public void revert(ItemStack stack) {
        if (stack == null) return;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;

        Integer original = meta.getPersistentDataContainer().get(TITAN_EDGE, PersistentDataType.INTEGER);
        if (original == null) return;   // not ours

        meta.getPersistentDataContainer().remove(TITAN_EDGE);
        if (original < 0) {
            meta.removeEnchant(Enchantment.EFFICIENCY);
        } else {
            // Restore the exact level the player earned, rather than stripping it.
            meta.addEnchant(Enchantment.EFFICIENCY, original, true);
        }
        stack.setItemMeta(meta);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    /** Reverses everything for one player: quit, death, losing the hex. */
    public void clearPlayer(UUID id) {
        Player player = Bukkit.getPlayer(id);
        if (player == null) return;
        strip(player);
    }

    /**
     * Walks the player's <b>whole</b> inventory, not just the main hand.
     *
     * <p>Deliberately broader than {@link #tickTitanEdge}: a player can swap an enchanted pickaxe into
     * a backpack slot between passes, and on the way out we care about every pickaxe we ever stamped,
     * not the one they happen to be holding.
     */
    private void strip(Player player) {
        try {
            for (ItemStack item : player.getInventory().getContents()) {
                revert(item);
            }
            revert(player.getInventory().getItemInOffHand());

            PotionEffect current = player.getPotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
            if (current != null
                    && current.getAmplifier() == integer("hero-of-the-village", "amplifier", HERO_AMPLIFIER)) {
                player.removePotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Strength passive strip failed for " + player.getName(), e);
        }
    }

    /**
     * Reverses anything a previous run left behind.
     *
     * <p>An enchantment written into a player's item survives relogs and restarts with nothing in the
     * server that would ever take it back. This is the only thing that can.
     */
    public void sweepOnEnable(Server server) {
        try {
            for (Player player : server.getOnlinePlayers()) {
                strip(player);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Strength passive sweep failed", e);
        }
    }

    /** Called from {@code StrengthHex.onDisable()}. */
    public void shutdown(Server server) {
        sweepOnEnable(server);
    }
}
