package me.Beheld.hexedAlpha.IceHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.logging.Level;

/**
 * {@code /icecutter} — puts Silk Touch on the pickaxe in the player's hand.
 *
 * <p>Not an ability. It occupies no action-bar slot and is deliberately absent from
 * {@code IceHex.abilityKeys()}, following Stalker's precedent; it uses the shared
 * {@link CooldownManager} under {@code icecutter} purely as a rate limit.
 *
 * <p>Unlike Strength's Titan Edge this change is <b>permanent and never reverted</b>. That is the
 * point: the player spends a five-minute cooldown to upgrade a tool and keeps it.
 */
public final class IceCutterCommand implements CommandExecutor {

    public static final String COOLDOWN_KEY = "icecutter";
    public static final int COOLDOWN_SECONDS = 300;

    private static final IceHex HEX = new IceHex();

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }
        try {
            run(player);
        } catch (Exception e) {
            HexedAlpha.getInstance().getLogger().log(Level.WARNING,
                    "Ice feature 'icecutter' failed for " + player.getName(), e);
            player.sendMessage(Component.text("The frost would not take. Try again.",
                    NamedTextColor.RED));
        }
        return true;
    }

    /** Every refusal is free: nothing is spent until the enchantment is certain to land. */
    private void run(Player player) {
        HexConfig cfg = HexConfig.get();

        if (cfg != null && (!cfg.isEnabled("ice")
                || !cfg.flag("ice", "icecutter", "enabled", true))) {
            player.sendMessage(deny("Icecutter is disabled on this server."));
            return;
        }

        // Carried, not held: you cannot hold the blade and the pickaxe at the same time.
        if (!HEX.carries(player)) {
            player.sendMessage(deny("You must carry the Frost Blade to cut with it."));
            return;
        }

        ItemStack pickaxe = player.getInventory().getItemInMainHand();
        if (pickaxe == null || !Tag.ITEMS_PICKAXES.isTagged(pickaxe.getType())) {
            player.sendMessage(deny("Hold the pickaxe you want to cut with."));
            return;
        }

        ItemMeta meta = pickaxe.getItemMeta();
        if (meta == null) {
            player.sendMessage(deny("That pickaxe cannot take an enchantment."));
            return;
        }
        if (meta.hasEnchant(Enchantment.SILK_TOUCH)) {
            player.sendMessage(deny("That pickaxe already carries Silk Touch."));
            return;
        }

        // REFUSED, not stripped. Silk Touch and Fortune are mutually exclusive in vanilla, and
        // silently removing Fortune would destroy levels the player earned for a swap they never
        // asked for. Making them break it themselves keeps the loss deliberate.
        if (meta.hasEnchant(Enchantment.FORTUNE)) {
            player.sendMessage(deny("That pickaxe has Fortune, which Silk Touch cannot share."));
            player.sendMessage(Component.text("Use a different pickaxe; Icecutter will not remove it.",
                    NamedTextColor.DARK_GRAY));
            return;
        }

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns != null && cooldowns.isActive(player, COOLDOWN_KEY)) {
            AbilityFeedback.denyCooldown(player, "Icecutter", COOLDOWN_KEY,
                    cooldowns.remainingSeconds(player, COOLDOWN_KEY));
            return;
        }

        meta.addEnchant(Enchantment.SILK_TOUCH, 1, true);
        pickaxe.setItemMeta(meta);

        int seconds = cfg == null ? COOLDOWN_SECONDS
                : cfg.integer("ice", "icecutter", "cooldown-seconds", COOLDOWN_SECONDS);
        if (cooldowns != null && seconds > 0) {
            cooldowns.start(player, COOLDOWN_KEY, seconds * 1000L);
        }

        player.sendMessage(Glyphs.statusLine("Icecutter", HexColors.ICE,
                Component.text("Silk Touch cut into your pickaxe", NamedTextColor.GRAY)));
        try {
            AbilitySounds.note(player, Sound.BLOCK_GLASS_BREAK, 0.8f, 1.6f);
            AbilitySounds.note(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.2f);
        } catch (Exception ignored) {
            // Cosmetic only; the enchantment has already landed.
        }
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Icecutter", HexColors.ICE,
                Component.text(text, NamedTextColor.GRAY));
    }
}
