package me.Beheld.hexedAlpha.AurumHex;

import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxModels;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * One spin of Jackpot: three reels revealing a result that was already decided.
 *
 * <p><b>The outcome is rolled on the server at cast time and only revealed by the animation.</b> That
 * ordering is the whole point. If the reels decided the result as they landed, the ability's outcome
 * would depend on the animation running to completion, and the animation is exactly the part that a
 * disconnect, a world change or a busy tick can interrupt. Rolling first means a player who logs out
 * mid-spin has already won or lost, and the payout can be applied without the reels at all.
 *
 * <p>A session rather than animator clips, for the same reason: the payout is gameplay.
 */
public final class AurumJackpotSession {

    /** What a spin can come to. */
    public enum Outcome {
        TRIPLE,
        PAIR,
        BUST
    }

    private final Player caster;
    private final Outcome outcome;
    private final List<String> symbols;
    private final int spinTicks;
    private final Consumer<Outcome> onResolve;
    private final Runnable onEnd;

    private final List<ItemDisplay> coins = new ArrayList<>();
    /** The symbol each reel has settled on, or null while still spinning. */
    private final String[] locked = new String[3];

    private BukkitTask task;
    private int ticks;
    private boolean finished;
    private boolean resolved;

    AurumJackpotSession(Plugin plugin, Player caster, Outcome outcome, List<String> symbols,
                        int spinTicks, Consumer<Outcome> onResolve, Runnable onEnd) {
        this.caster = caster;
        this.outcome = outcome;
        this.symbols = symbols.isEmpty() ? List.of("?") : symbols;
        this.spinTicks = Math.max(6, spinTicks);
        this.onResolve = onResolve;
        this.onEnd = onEnd;

        // Three coins spinning above the caster's head, one per reel.
        Location above = caster.getLocation().add(0, 2.3, 0);
        for (int i = 0; i < 3; i++) {
            ItemDisplay coin = VfxModels.spinningItem(
                    above.clone().add((i - 1) * 0.45, 0, 0), Material.GOLD_NUGGET, 0.5, 28,
                    this.spinTicks + 25, "aurum", caster.getUniqueId(), VfxLevel.CAST);
            if (coin != null) coins.add(coin);
        }

        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        if (finished) return;
        if (!caster.isOnline()) {
            // The result was decided at cast time, so it is paid out regardless.
            resolve();
            end();
            return;
        }

        ticks++;
        int third = spinTicks / 3;

        // Reels stop in turn at one third, two thirds and the end.
        for (int reel = 0; reel < 3; reel++) {
            if (locked[reel] == null && ticks >= third * (reel + 1)) {
                locked[reel] = symbolFor(reel);
                safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_LEVER_CLICK, 0.8f, 1.4f));
                if (reel < coins.size()) VfxModels.remove(coins.get(reel));
            }
        }

        // Still-spinning reels show a rolling symbol; locked ones hold.
        caster.sendActionBar(reelLine());

        if (ticks % 3 == 0) {
            safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, 1.9f));
        }

        if (ticks >= spinTicks) {
            resolve();
            end();
        }
    }

    /**
     * @return the symbol reel {@code index} lands on
     *
     * <p>Derived from the already-decided outcome rather than rolled here: a triple shows three of
     * the same, a pair shows two, and a bust shows three different symbols. The reels are a readout.
     */
    private String symbolFor(int index) {
        return switch (outcome) {
            case TRIPLE -> symbols.get(0);
            case PAIR -> index < 2 ? symbols.get(0) : symbols.get(Math.min(1, symbols.size() - 1));
            case BUST -> symbols.get(Math.min(index, symbols.size() - 1));
        };
    }

    private Component reelLine() {
        StringBuilder sb = new StringBuilder();
        for (int reel = 0; reel < 3; reel++) {
            if (sb.length() > 0) sb.append("  ");
            sb.append(locked[reel] != null
                    ? locked[reel]
                    : symbols.get((ticks + reel) % symbols.size()));
        }
        return Component.text(sb.toString(), HexColors.AURUM);
    }

    /** Applies the payout exactly once, however the session ends. */
    private void resolve() {
        if (resolved) return;
        resolved = true;

        if (caster.isOnline()) {
            Component title = switch (outcome) {
                case TRIPLE -> Component.text("JACKPOT", NamedTextColor.GOLD);
                case PAIR -> Component.text("Pair", HexColors.AURUM);
                case BUST -> Component.text("Bust", NamedTextColor.DARK_GRAY);
            };
            caster.showTitle(Title.title(title, Component.empty(),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1000),
                            Duration.ofMillis(250))));
            safeVfx(this::outcomeVfx);
        }

        if (onResolve != null) {
            try {
                onResolve.accept(outcome);
            } catch (Exception ignored) {
                // The payout is the caller's business; a VFX fault must not block it.
            }
        }
    }

    private void outcomeVfx() {
        Location at = caster.getLocation();
        switch (outcome) {
            case TRIPLE -> {
                HexShapes.shockwave(at, 5.0, 14, HexPalette.AURUM, VfxLevel.MAJOR,
                        caster.getUniqueId());
                HexShapes.burst(at.clone().add(0, 1, 0), HexPalette.AURUM, 40, 0.8, 0.2,
                        VfxLevel.MAJOR);
                AbilitySounds.note(caster, Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.6f);
                try {
                    org.bukkit.entity.Firework fw = at.getWorld().spawn(
                            at.clone().add(0, 1, 0), org.bukkit.entity.Firework.class);
                    org.bukkit.inventory.meta.FireworkMeta meta = fw.getFireworkMeta();
                    meta.addEffect(org.bukkit.FireworkEffect.builder()
                            .withColor(org.bukkit.Color.fromRGB(0xFFC83D))
                            .with(org.bukkit.FireworkEffect.Type.BURST)
                            .withTrail()
                            .build());
                    fw.setFireworkMeta(meta);
                    fw.detonate();
                } catch (Exception ignored) {
                }
            }
            case PAIR -> {
                HexShapes.spiralOut(at, 2.2, 2.2, 14, HexPalette.AURUM, VfxLevel.CAST,
                        caster.getUniqueId());
                AbilitySounds.note(caster, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.3f);
            }
            case BUST -> {
                HexShapes.burst(at.clone().add(0, 1.5, 0), HexPalette.AURUM, 14, 0.4, 0.05,
                        VfxLevel.CAST);
                AbilitySounds.note(caster, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.5f);
            }
        }
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception ignored) {
        }
    }

    /** Ends the spin, clearing the coins. Idempotent, and resolves first if it has not already. */
    public void end() {
        if (finished) return;
        finished = true;
        if (task != null) {
            task.cancel();
            task = null;
        }
        // A spin torn down early (quit, reload, disable) still pays out: the roll already happened.
        resolve();
        for (ItemDisplay coin : coins) VfxModels.remove(coin);
        coins.clear();
        if (onEnd != null) onEnd.run();
    }

    public boolean isFinished() {
        return finished;
    }
}
