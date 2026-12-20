package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * The 25 second channel that grows a Resin Heart.
 *
 * <p><b>The ability's whole cost moved from a cooldown into a window of vulnerability.</b> A
 * checkpoint that catches your next death was previously bought with a 2 minute cooldown and nothing
 * else: a player could plant one in the middle of a fight, at one heart, and keep fighting. It now
 * takes 25 uninterrupted seconds in which the holder may not take a hit, land a hit, cast anything or
 * walk more than a block and a half, which is a thing you can only do before a fight or well away
 * from one.
 *
 * <p><b>Loud on purpose.</b> The holder gets a private boss bar, and everyone else gets roots
 * crawling out of the ground and a heartbeat that quickens as it nears completion. A 25 second
 * channel that nobody could see would be a free checkpoint with extra steps; being interruptible is
 * only counterplay if it is noticeable.
 *
 * <p>The interrupts themselves are events, so they arrive from the listener rather than being watched
 * for here. This class owns only the clock, the two things it can see for itself (the holder's
 * distance from where they started, and whether they still hold the axe) and the teardown.
 */
final class PallorHeartChannelSession {

    private final JavaPlugin plugin;
    private final Player holder;
    private final UUID holderId;
    private final Location start;
    private final int totalTicks;
    private final double maxMoveSquared;
    private final Consumer<Player> onComplete;
    private final Consumer<String> onInterrupt;

    private BossBar bar;
    private BukkitRunnable task;
    private int ticksDone;
    private boolean finished;

    PallorHeartChannelSession(JavaPlugin plugin, Player holder, int totalTicks, double maxMove,
                              Consumer<Player> onComplete, Consumer<String> onInterrupt) {
        this.plugin = plugin;
        this.holder = holder;
        this.holderId = holder.getUniqueId();
        this.start = holder.getLocation().clone();
        this.totalTicks = Math.max(1, totalTicks);
        this.maxMoveSquared = Math.max(0.0, maxMove) * Math.max(0.0, maxMove);
        this.onComplete = onComplete;
        this.onInterrupt = onInterrupt;

        showBar();
        start();
    }

    boolean isActive() {
        return !finished;
    }

    UUID holderId() {
        return holderId;
    }

    /** How far through, for anything that wants to show it. */
    double progress() {
        return Math.min(1.0, (double) ticksDone / totalTicks);
    }

    // ==============================================================================================
    //  The clock
    // ==============================================================================================

    private void start() {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    tick();
                } catch (Exception e) {
                    interrupt("the channel failed");
                }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    private void tick() {
        if (finished) {
            stop();
            return;
        }
        if (!holder.isOnline() || holder.isDead()) {
            interrupt("you let it go");
            return;
        }
        if (!PallorHexListener.isPallorHexed(holder.getInventory().getItemInMainHand())) {
            interrupt("you put the axe away");
            return;
        }
        // Horizontal only: the brief measures a step away from the spot, and a player standing on a
        // block that pistons or water moves vertically has not walked anywhere.
        Location now = holder.getLocation();
        if (now.getWorld() == null || start.getWorld() == null
                || !now.getWorld().equals(start.getWorld())) {
            interrupt("you left the world");
            return;
        }
        double dx = now.getX() - start.getX();
        double dz = now.getZ() - start.getZ();
        if (dx * dx + dz * dz > maxMoveSquared) {
            interrupt("you stepped away");
            return;
        }

        ticksDone++;
        if (bar != null) bar.progress((float) progress());

        growth();

        if (ticksDone >= totalTicks) {
            complete();
        }
    }

    private void complete() {
        if (finished) return;
        finished = true;
        hideBar();
        cancelTask();
        try {
            if (onComplete != null) onComplete.accept(holder);
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor heart channel completion failed for "
                    + holder.getName() + ": " + e.getMessage());
        }
    }

    /** Ends the channel without a heart. Idempotent, and the only path that reports a reason. */
    void interrupt(String reason) {
        if (finished) return;
        finished = true;
        hideBar();
        cancelTask();
        safe(() -> {
            HexShapes.burst(start.clone().add(0, 0.5, 0), HexPalette.PALLOR, 10, 0.4, 0.05,
                    VfxLevel.CAST);
            AbilitySounds.note(start, Sound.BLOCK_CREAKING_HEART_BREAK, 0.8f, 1.4f);
        });
        try {
            if (onInterrupt != null) onInterrupt.accept(reason);
        } catch (Exception ignored) {
            // The listener's bookkeeping must not resurrect the channel.
        }
    }

    // ==============================================================================================
    //  Being seen
    // ==============================================================================================

    private void showBar() {
        try {
            bar = BossBar.bossBar(
                    Component.text("Growing a Resin Heart", HexColors.PALLOR),
                    0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
            holder.showBossBar(bar);
        } catch (Exception ignored) {
            bar = null;   // A missing boss bar costs feedback, never the channel.
        }
    }

    private void hideBar() {
        if (bar == null) return;
        try {
            holder.hideBossBar(bar);
        } catch (Exception ignored) {
        }
        bar = null;
    }

    /**
     * Roots crawling up, and a heartbeat that quickens.
     *
     * <p>The interval shortens from one beat every 2 seconds to one every half second as it nears
     * the end, which is what makes "something is nearly finished over there" audible rather than
     * merely visible.
     */
    private void growth() {
        double done = progress();
        int beatInterval = (int) Math.max(10, 40 - Math.round(done * 30));
        if (ticksDone % beatInterval == 0) {
            safe(() -> AbilitySounds.note(start, Sound.BLOCK_CREAKING_HEART_IDLE,
                    0.9f, (float) (0.6 + done * 0.5)));
        }
        if (ticksDone % 5 == 0) {
            final double height = 0.4 + done * 1.6;
            safe(() -> {
                HexShapes.helix(start.clone(), 0.7, height, 10, 1.5, HexPalette.PALLOR, 0.8f,
                        VfxLevel.AMBIENT);
                HexShapes.ring(start.clone().add(0, 0.05, 0), 1.1, 10, HexPalette.PALLOR, 0.9f);
            });
        }
    }

    private void safe(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor channel VFX error (ignored): " + e.getMessage());
        }
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    private void cancelTask() {
        if (task == null) return;
        try {
            task.cancel();
        } catch (IllegalStateException ignored) {
        }
        task = null;
    }

    /** Hard stop with no completion and no interrupt report, for shutdown and reload. */
    void stop() {
        if (finished) {
            hideBar();
            cancelTask();
            return;
        }
        finished = true;
        hideBar();
        cancelTask();
    }

    /** @return the colour-neutral label, for the holder's feedback line. */
    static Component label(String reason) {
        return Component.text(reason, NamedTextColor.GRAY);
    }
}
