package me.Beheld.hexedAlpha.SculkHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.util.RayTraceResult;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Sculk Hex black hole ability: sneak + offhand swap spawns a wormhole-style black hole
 * in front of the player that drags nearby entities inward for a few seconds.
 *
 * <p>Mirrors the structure of the other Sculk abilities (its own listener + a BukkitRunnable
 * task). Triggered by sneak + offhand swap, routed from {@code SculkHexListener}.
 */
public class SculkBlackHoleListener implements Listener {

    public static final long COOLDOWN_MS = 60_000;

    public SculkBlackHoleListener(JavaPlugin plugin) {
        // Retained so registration is unchanged; the ability itself is static now.
    }

    /**
     * Casts the black hole.
     *
     * <p>Public and static because the trigger moved onto the offhand key, which
     * {@code SculkHexListener} owns — both swap abilities have to live on the same handler so a
     * plain F cannot fall through into this one. The weapon and hex-enabled checks stay here so the
     * ability remains self-contained.
     */
    public static void cast(JavaPlugin plugin, Player player) {
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (!SculkHexListener.isSculkHexed(mainHand)) return;
        if (!HexConfig.get().isEnabled("sculk")) return; // hex disabled in config

        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();

        if (cooldowns.isActive(player, "sculk_blackhole")) {
            AbilityFeedback.denyCooldown(player, "Sculk Hex", "sculk_blackhole", cooldowns.remainingSeconds(player, "sculk_blackhole"));
            return;
        }

        cooldowns.start(player, "sculk_blackhole", HexConfig.get().cooldownMs("sculk", "sculk_blackhole", COOLDOWN_MS));

        // Spawn point: raycast so it lands somewhere predictable and reachable, rather than
        // floating at eye height where it's hard to find.
        RayTraceResult ray = player.getWorld().rayTraceBlocks(
                player.getEyeLocation(), player.getEyeLocation().getDirection(), 24.0);
        Location center = (ray != null && ray.getHitPosition() != null)
                ? ray.getHitPosition().toLocation(player.getWorld())
                        .subtract(player.getEyeLocation().getDirection().multiply(1.5)) // pull back off the wall
                : player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(12.0));
        center.add(0, 1.0, 0); // lift ~1 block so it hovers at body height, not in the floor

        player.sendMessage(Component.text("You tear open a black hole!",
                NamedTextColor.DARK_GRAY));

        // Spawn feedback for punch.
        AbilitySounds.note(center, Sound.BLOCK_END_PORTAL_SPAWN, 1.0f, 0.6f);
        AbilitySounds.note(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f, 0.8f);

        ItemDisplay core = SculkBlackHoleTask.spawnCore(center);
        // Track the core so it's swept on quit/disable and its removal is paired with an untrack.
        me.Beheld.hexedAlpha.core.vfx.VfxSession.register(core, "sculk", player.getUniqueId());

        // One-time burst so the black hole announces its position.
        center.getWorld().spawnParticle(Particle.SONIC_BOOM, center, 1, 0, 0, 0, 0);
        center.getWorld().spawnParticle(Particle.REVERSE_PORTAL, center, 60, 0.5, 0.5, 0.5, 0.5);

        new SculkBlackHoleTask(center, core, player.getUniqueId())
                .runTaskTimer(plugin, 0L, 1L);
    }
}
