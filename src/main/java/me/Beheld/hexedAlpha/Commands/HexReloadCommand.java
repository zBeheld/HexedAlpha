package me.Beheld.hexedAlpha.Commands;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Messages;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

/**
 * {@code /hexreload} — hot-reloads {@code config.yml} (values + messages) without a server restart.
 * Permission {@code HexedAlpha.Reload}.
 */
public final class HexReloadCommand implements CommandExecutor {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("HexedAlpha.Reload")) {
            sender.sendMessage(Component.text("You lack permission to do that.", NamedTextColor.RED));
            return true;
        }
        HexConfig config = HexConfig.get();
        if (config == null) {
            sender.sendMessage(Component.text("Config system not initialised.", NamedTextColor.RED));
            return true;
        }
        config.reload();
        // Re-apply the live VFX particle budget so /hexreload retunes it without a restart.
        me.Beheld.hexedAlpha.core.vfx.VfxBudget.configureGlobal(config.vfxBudgetPerTick());
        // Cancel every in-flight timed effect, running its cleanup. Without this, a clip spawned
        // under the old settings keeps running and any display it owns outlives the reload.
        me.Beheld.hexedAlpha.core.vfx.VfxAnimator.cancelAll();
        me.Beheld.hexedAlpha.core.vfx.VfxBudget.resetStats();
        Messages m = Messages.get();
        sender.sendMessage(m != null
                ? m.msg("reload-done", "<green>HexedAlpha config reloaded.</green>")
                : Component.text("HexedAlpha config reloaded.", NamedTextColor.GREEN));
        return true;
    }
}
