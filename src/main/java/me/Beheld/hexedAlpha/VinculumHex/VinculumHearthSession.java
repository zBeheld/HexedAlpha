package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Hearth: a five second channel that ends with you standing next to your partner.
 *
 * <p><b>A session with its own tick, not an animator clip.</b> The channel is the ability. A clip is
 * dropped when the VFX budget fills, which would mean the channel never completed and never
 * refunded, on a ten minute cooldown.
 *
 * <p>Interruptible on purpose, and interruptible by the two things the player can see: taking any
 * damage, or moving further than half a block from where they started. Both are checked here rather
 * than from the listener, so the window has exactly one owner.
 */
final class VinculumHearthSession {

    private final UUID casterId;
    private final Player caster;
    private final Location anchor;
    private final double moveAllowance;
    private final Consumer<Player> onComplete;
    private final Consumer<String> onCancel;

    private BukkitRunnable task;
    private boolean finished;

    VinculumHearthSession(JavaPlugin plugin, Player caster, int channelTicks, double moveAllowance,
                          Consumer<Player> onComplete, Consumer<String> onCancel) {
        this.caster = caster;
        this.casterId = caster.getUniqueId();
        this.anchor = caster.getLocation().clone();
        this.moveAllowance = moveAllowance;
        this.onComplete = onComplete;
        this.onCancel = onCancel;
        start(plugin, channelTicks);
    }

    UUID casterId() {
        return casterId;
    }

    boolean isActive() {
        return !finished;
    }

    private void start(JavaPlugin plugin, int channelTicks) {
        task = new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (finished) {
                    stop();
                    return;
                }
                if (!caster.isOnline() || caster.isDead()) {
                    // Qualified: a bare cancel(...) inside a BukkitRunnable resolves to the
                    // runnable's own no-arg cancel(), not to this session's.
                    VinculumHearthSession.this.cancel("you left the circle");
                    return;
                }

                Location now = caster.getLocation();
                boolean sameWorld = now.getWorld() != null && anchor.getWorld() != null
                        && now.getWorld().equals(anchor.getWorld());
                if (!sameWorld || now.distance(anchor) > moveAllowance) {
                    VinculumHearthSession.this.cancel("you moved");
                    return;
                }

                if (ticks++ >= channelTicks) {
                    finished = true;
                    stopTask();
                    onComplete.accept(caster);
                    return;
                }

                try {
                    // Cosmetic, and allowed to drop. The progress line on the action bar is the
                    // channel's real feedback, and the listener owns that.
                    double progress = ticks / (double) Math.max(1, channelTicks);
                    HexShapes.ring(anchor.clone().add(0, 0.1, 0), 1.6 * (1.0 - progress) + 0.2,
                            14, HexPalette.VINCULUM, 0.9f, VfxLevel.CAST);
                } catch (Exception ignored) {
                    // VFX never ends the channel.
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    /** Ends the channel with a reason. Called by the session itself and by the damage handler. */
    void cancel(String reason) {
        if (finished) return;
        finished = true;
        stopTask();
        onCancel.accept(reason);
    }

    void stop() {
        if (finished) return;
        finished = true;
        stopTask();
    }

    private void stopTask() {
        if (task == null) return;
        try {
            task.cancel();
        } catch (IllegalStateException ignored) {
            // Never scheduled, or already cancelled.
        }
        task = null;
    }
}
