package me.Beheld.hexedAlpha.SpeculumHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * One sixty second walk through the mirror.
 *
 * <p><b>The four effects are the cost and the warning in one.</b> Glowing says where you are to
 * everyone, and Slowness, Blindness and Mining Fatigue say you are not doing anything else for a
 * minute. A player can still walk, which matters: the cast is meant to be survivable but obvious,
 * not a sixty second stun.
 *
 * <p><b>Only a player can break it.</b> A zombie, a fall or a cactus does not, because this is a
 * travel ability and being interrupted by scenery on the way home would make it unusable rather than
 * contested. What a player's hit costs is the whole three minutes of being marked, which is the real
 * price of trying it anywhere near one.
 *
 * <p>Each effect is re-applied every second rather than given a sixty second duration, so clearing
 * them with milk buys one second rather than the rest of the cast. The interrupts themselves arrive
 * from the command's listener; this class owns the clock, the bar and the effects.
 */
final class PocketMirrorSession {

    private final JavaPlugin plugin;
    private final Player player;
    private final UUID playerId;
    private final int totalTicks;
    private final int slownessAmplifier;
    private final int fatigueAmplifier;
    private final Consumer<Player> onComplete;
    private final Consumer<String> onCancel;

    private BossBar bar;
    private BukkitRunnable task;
    private int ticksDone;
    private boolean finished;

    PocketMirrorSession(JavaPlugin plugin, Player player, int totalTicks, int slownessAmplifier,
                        int fatigueAmplifier, Consumer<Player> onComplete,
                        Consumer<String> onCancel) {
        this.plugin = plugin;
        this.player = player;
        this.playerId = player.getUniqueId();
        this.totalTicks = Math.max(1, totalTicks);
        this.slownessAmplifier = Math.max(0, slownessAmplifier);
        this.fatigueAmplifier = Math.max(0, fatigueAmplifier);
        this.onComplete = onComplete;
        this.onCancel = onCancel;

        showBar();
        start();
    }

    boolean isActive() {
        return !finished;
    }

    UUID playerId() {
        return playerId;
    }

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
                    interrupt("the glass clouded over");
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
        if (!player.isOnline() || player.isDead()) {
            interrupt("you let go of it");
            return;
        }
        ticksDone++;
        if (bar != null) bar.progress((float) progress());

        if (ticksDone % 20 == 1) applyEffects();
        if (ticksDone % 10 == 0) shimmer();

        if (ticksDone >= totalTicks) complete();
    }

    /** The four effects, a second and a half at a time, refreshed every second. */
    private void applyEffects() {
        try {
            int duration = 30;
            player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, duration, 0,
                    true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, duration,
                    slownessAmplifier, true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, duration, 0,
                    true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, duration,
                    fatigueAmplifier, true, false, true));
        } catch (Exception ignored) {
            // A missed second of effects is a missed second, not a failed cast.
        }
    }

    private void complete() {
        if (finished) return;
        finished = true;
        hideBar();
        cancelTask();
        try {
            if (onComplete != null) onComplete.accept(player);
        } catch (Exception e) {
            plugin.getLogger().warning("Pocket Mirror completion failed for " + player.getName()
                    + ": " + e.getMessage());
        }
    }

    /**
     * Ends the cast without travelling. Idempotent, and the only path that reports a reason.
     *
     * <p>Named {@code interrupt} rather than {@code cancel} because the clock is an anonymous
     * {@link BukkitRunnable}, whose own no-argument {@code cancel()} shadows anything called that
     * from inside it.
     */
    void interrupt(String reason) {
        if (finished) return;
        finished = true;
        hideBar();
        cancelTask();
        try {
            if (player.isOnline()) {
                HexShapes.burst(player.getEyeLocation(), HexPalette.SPECULUM, 14, 0.4, 0.06,
                        VfxLevel.CAST);
                AbilitySounds.note(player, Sound.BLOCK_GLASS_BREAK, 1.0f, 0.7f);
            }
        } catch (Exception ignored) {
            // Cosmetic only.
        }
        try {
            if (onCancel != null) onCancel.accept(reason);
        } catch (Exception ignored) {
        }
    }

    // ==============================================================================================
    //  Being seen
    // ==============================================================================================

    private void showBar() {
        try {
            bar = BossBar.bossBar(Component.text("Stepping through the mirror", HexColors.SPECULUM),
                    0f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
            player.showBossBar(bar);
        } catch (Exception ignored) {
            bar = null;
        }
    }

    private void hideBar() {
        if (bar == null) return;
        try {
            player.hideBossBar(bar);
        } catch (Exception ignored) {
        }
        bar = null;
    }

    private void shimmer() {
        try {
            HexShapes.ring(player.getLocation().add(0, 0.1, 0), 0.9, 10, HexPalette.SPECULUM, 0.8f);
            if (ticksDone % 40 == 0) {
                AbilitySounds.note(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                        0.5f, 1.6f);
            }
        } catch (Exception ignored) {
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

    /** Hard stop with no completion and no report, for shutdown and reload. */
    void stop() {
        finished = true;
        hideBar();
        cancelTask();
    }
}
