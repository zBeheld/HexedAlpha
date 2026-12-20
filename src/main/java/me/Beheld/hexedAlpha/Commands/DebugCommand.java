package me.Beheld.hexedAlpha.Commands;

import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.ArrayList;
import java.util.List;

public class DebugCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("testmodel", "checkitem", "give");

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase();
            List<String> out = new ArrayList<>();
            for (String s : SUBCOMMANDS) {
                if (s.startsWith(p)) out.add(s);
            }
            return out;
        }
        return List.of();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("Only players can use this command.");
            return true;
        }

        Player player = (Player) sender;

        if (args.length == 0) {
            player.sendMessage(Component.text("Usage: /hexdebug <testmodel|checkitem|give>", NamedTextColor.RED));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "testmodel":
                testCustomModel(player);
                break;
            case "checkitem":
                checkHeldItem(player);
                break;
            case "give":
                giveTestItem(player);
                break;
            default:
                player.sendMessage(Component.text("Unknown subcommand. Use: testmodel, checkitem, or give", NamedTextColor.RED));
        }

        return true;
    }

    @SuppressWarnings("deprecation")
    private void testCustomModel(Player player) {
        // Create a diamond sword with custom_model_data: 1
        ItemStack testSword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = testSword.getItemMeta();

        if (meta != null) {
            meta.setCustomModelData(1);
            meta.displayName(Component.text("Test Frost Blade (Model Data: 1)")
                .color(NamedTextColor.AQUA));
            testSword.setItemMeta(meta);

            player.getInventory().addItem(testSword);

            player.sendMessage(Component.text("=== DEBUG: Custom Model Test ===", NamedTextColor.YELLOW));
            player.sendMessage(Component.text("Given you a diamond sword with custom_model_data: 1", NamedTextColor.GREEN));
            player.sendMessage(Component.text("Check if it shows the Frost Blade model", NamedTextColor.GRAY));
            player.sendMessage(Component.text("If you see a vanilla diamond sword, the resource pack isn't loading", NamedTextColor.RED));
            player.sendMessage(Component.text("If you see the Frost Blade, the pack works!", NamedTextColor.GREEN));

            System.out.println("[HexedAlpha DEBUG] Gave test sword to " + player.getName());
            System.out.println("[HexedAlpha DEBUG] CustomModelData: " + meta.getCustomModelData());
        }
    }

    @SuppressWarnings("deprecation")
    private void checkHeldItem(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();

        player.sendMessage(Component.text("=== DEBUG: Held Item Check ===", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("Material: " + item.getType().name(), NamedTextColor.WHITE));

        if (item.hasItemMeta()) {
            ItemMeta meta = item.getItemMeta();

            player.sendMessage(Component.text("Has ItemMeta: true", NamedTextColor.GREEN));

            if (meta.hasCustomModelData()) {
                int modelData = meta.getCustomModelData();
                player.sendMessage(Component.text("CustomModelData: " + modelData, NamedTextColor.GREEN));

                System.out.println("[HexedAlpha DEBUG] Player " + player.getName() + " holding item with CustomModelData: " + modelData);
            } else {
                player.sendMessage(Component.text("CustomModelData: NOT SET", NamedTextColor.RED));
                System.out.println("[HexedAlpha DEBUG] Player " + player.getName() + " holding item WITHOUT CustomModelData");
            }

            if (meta.hasDisplayName()) {
                player.sendMessage(Component.text("Display Name: " + meta.displayName(), NamedTextColor.WHITE));
            }
        } else {
            player.sendMessage(Component.text("Has ItemMeta: false", NamedTextColor.RED));
        }
    }

    @SuppressWarnings("deprecation")
    private void giveTestItem(Player player) {
        // Give a simple test item with different model data values
        for (int i = 1; i <= 3; i++) {
            ItemStack testItem = new ItemStack(Material.DIAMOND_SWORD);
            ItemMeta meta = testItem.getItemMeta();

            if (meta != null) {
                meta.setCustomModelData(i);
                meta.displayName(Component.text("Test Sword (Model: " + i + ")")
                    .color(NamedTextColor.YELLOW));
                testItem.setItemMeta(meta);

                player.getInventory().addItem(testItem);
            }
        }

        // Warden's Heart: the real tagged item, so its drop/craft/place rules can be tested.
        player.getInventory().addItem(me.Beheld.hexedAlpha.WardensHeart.WardensHeartItem.create());

        player.sendMessage(Component.text("=== DEBUG: Test Items ===", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("Gave you 3 diamond swords with model data 1, 2, 3", NamedTextColor.GREEN));
        player.sendMessage(Component.text("Gave you 1 Warden's Heart", NamedTextColor.GREEN));
        player.sendMessage(Component.text("Check if any show custom models from the resource pack", NamedTextColor.GRAY));
    }
}
