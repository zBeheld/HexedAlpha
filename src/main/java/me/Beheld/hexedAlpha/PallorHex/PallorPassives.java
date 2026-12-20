package me.Beheld.hexedAlpha.PallorHex;

import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.PassiveShare;
import org.bukkit.Bukkit;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The two passives that make the holder genuinely unnoticed: <b>Unnoticed</b> and <b>Hidden
 * Effects</b>.
 *
 * <p>Its own listener rather than more handlers on {@link PallorHexListener}, because both are about
 * <i>other</i> entities' and the potion system's events rather than the hex's own casts. Registered
 * from the listener's constructor, so there is still one place Pallor is wired up.
 *
 * <p><b>One targeting handler, not two.</b> The brief asks for {@code EntityTargetEvent} and
 * {@code EntityTargetLivingEntityEvent}. {@code javap} says the subclass declares no handler list of
 * its own, so it is delivered to this superclass handler as well: registering both would run the
 * same check twice on every mob retarget on the server, which is one of the hottest events there is.
 *
 * <p><b>Hidden Effects exists for invisibility.</b> An invisible player trailing grey swirls is not
 * invisible, and this hex is built around not being seen. It re-applies each effect with particles
 * off rather than hiding anything client-side, so it never touches {@code PacketHider}.
 */
public final class PallorPassives implements Listener {

    /** Bosses that see you whatever you carry, by default. */
    private static final List<String> DEFAULT_EXCLUDED =
            List.of("ENDER_DRAGON", "WITHER", "WARDEN", "ELDER_GUARDIAN");

    private final JavaPlugin plugin;

    /** Mob -> when its grudge lapses. Only consulted when {@code retaliate} is on. */
    private final Map<UUID, Long> grudges = new HashMap<>();
    /** Players this class is mid-re-application for, so its own writes do not recurse. */
    private final Set<UUID> reapplying = new HashSet<>();

    PallorPassives(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean enabled() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        return cfg.isEnabled("pallor") && cfg.flag("pallor", "passives", "enabled", true);
    }

    private boolean flag(String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("pallor", "passives", key, def);
    }

    private List<String> excluded() {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return DEFAULT_EXCLUDED;
        List<String> configured =
                cfg.stringList("pallor", "passives", "undetected-exclude", DEFAULT_EXCLUDED);
        return configured == null || configured.isEmpty() ? DEFAULT_EXCLUDED : configured;
    }

    /** Pallor's passives travel to a bonded partner; its curse does not. */
    private static boolean carries(Player player) {
        if (player == null) return false;
        boolean held = PallorHexListener.isPallorHexed(player.getInventory().getItemInMainHand());
        return PassiveShare.or(held, player, "pallor");
    }

    // ==============================================================================================
    //  Unnoticed
    // ==============================================================================================

    /**
     * @return whether this is the kind of thing that hunts players
     *
     * <p>{@link Monster} misses a lot: slimes, magma cubes, phantoms, ghasts, shulkers and hoglins
     * are hostile without being monsters. {@link Enemy} covers most of that gap in this API version,
     * and the explicit types are belt and braces for anything it misses.
     */
    static boolean hostile(Entity entity) {
        if (entity instanceof Monster || entity instanceof Enemy) return true;
        return switch (entity.getType()) {
            case PHANTOM, SLIME, MAGMA_CUBE, HOGLIN, ZOGLIN, GHAST, SHULKER -> true;
            default -> false;
        };
    }

    private boolean isExcluded(Entity entity) {
        String name = entity.getType().name();
        for (String excluded : excluded()) {
            if (excluded != null && excluded.trim().toUpperCase(Locale.ROOT).equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Hostile mobs cannot decide to attack the holder.
     *
     * <p>HIGH rather than MONITOR: the point is to change the outcome, and something later may still
     * want to see the cancelled event.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent event) {
        try {
            if (!enabled() || !flag("undetected", true)) return;
            if (!(event.getTarget() instanceof Player holder)) return;
            if (!carries(holder)) return;

            Entity mob = event.getEntity();
            if (!hostile(mob) || isExcluded(mob)) return;
            if (holdsGrudge(mob.getUniqueId())) return;

            event.setCancelled(true);
            event.setTarget(null);
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor 'undetected' failed (ignored): " + e.getMessage());
        }
    }

    /**
     * Everything already hunting the holder forgets them.
     *
     * <p>Without this, equipping the axe leaves whatever is already chasing you still chasing you:
     * {@code EntityTargetEvent} fires when a mob <i>picks</i> a target, not every tick it keeps one.
     */
    void clearNearbyTargets(Player holder) {
        if (!enabled() || !flag("undetected", true)) return;
        try {
            for (Entity entity : holder.getNearbyEntities(32, 32, 32)) {
                if (!(entity instanceof Mob mob)) continue;
                if (!hostile(mob) || isExcluded(mob)) continue;
                if (holder.equals(mob.getTarget())) mob.setTarget(null);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor 'undetected' sweep failed for " + holder.getName()
                    + " (ignored): " + e.getMessage());
        }
    }

    /**
     * Records that the holder hit this mob, so it may hunt them back for a while.
     *
     * <p>Only consulted when {@code retaliate} is on. With it off, the default, hitting a mob still
     * does not let it see you, which is the stronger and stranger reading the brief asks for.
     */
    void noteRetaliation(Entity mob) {
        if (!enabled() || !flag("retaliate", false)) return;
        if (mob == null || !hostile(mob)) return;
        grudges.put(mob.getUniqueId(), System.currentTimeMillis() + 10_000L);
    }

    private boolean holdsGrudge(UUID mobId) {
        Long until = grudges.get(mobId);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            grudges.remove(mobId);
            return false;
        }
        return true;
    }

    // ==============================================================================================
    //  Hidden Effects
    // ==============================================================================================

    /**
     * Re-applies every effect the holder already has, with its particles off.
     *
     * <p>Called when they pick the axe up. Duration, amplifier and the HUD icon are preserved: only
     * the swirls go, so a player cannot be read by looking at them but can still read their own
     * effect list.
     */
    void hideExisting(Player holder) {
        if (!enabled() || !flag("hide-effect-particles", true)) return;
        UUID id = holder.getUniqueId();
        reapplying.add(id);
        try {
            for (PotionEffect effect : new ArrayList<>(holder.getActivePotionEffects())) {
                if (!effect.hasParticles() && !effect.isAmbient()) continue;
                holder.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(),
                        effect.getAmplifier(), false, false, effect.hasIcon()));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor 'hide-effect-particles' failed for "
                    + holder.getName() + " (ignored): " + e.getMessage());
        } finally {
            reapplying.remove(id);
        }
    }

    /**
     * Catches anything new that would arrive with particles on.
     *
     * <p>Cancel, then re-apply an identical effect without them a tick later. It has to be a tick
     * later: the effect has not been added yet when this fires, and applying it inside the handler
     * is exactly what the cancel is about to undo.
     *
     * <p><b>Beacons and conduits come through here every few seconds</b>, which is why the
     * re-entrancy guard is a set rather than a boolean: two players at one beacon are two
     * independent re-applications.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        try {
            if (!enabled() || !flag("hide-effect-particles", true)) return;
            if (!(event.getEntity() instanceof Player holder)) return;

            EntityPotionEffectEvent.Action action = event.getAction();
            if (action != EntityPotionEffectEvent.Action.ADDED
                    && action != EntityPotionEffectEvent.Action.CHANGED) {
                return;
            }
            PotionEffect incoming = event.getNewEffect();
            if (incoming == null) return;
            if (!incoming.hasParticles() && !incoming.isAmbient()) return;

            UUID id = holder.getUniqueId();
            if (reapplying.contains(id)) return;
            if (!carries(holder)) return;

            event.setCancelled(true);
            final PotionEffect quiet = new PotionEffect(incoming.getType(), incoming.getDuration(),
                    incoming.getAmplifier(), false, false, incoming.hasIcon());
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!holder.isOnline()) return;
                reapplying.add(id);
                try {
                    holder.addPotionEffect(quiet);
                } catch (Exception ignored) {
                    // An effect that will not re-apply is one the player does not get, which is
                    // better than one that gives their position away.
                } finally {
                    reapplying.remove(id);
                }
            });
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor effect-particle hiding failed (ignored): "
                    + e.getMessage());
        }
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    /**
     * Gives the particles back, if the owner asked for that.
     *
     * <p>Called when the axe leaves the holder's hand. Off by default, and the default is the honest
     * one: an effect's particles are a property of the effect as applied, so the quiet form simply
     * persists until whatever granted it grants it again. Turning this on re-applies each effect
     * loudly at once, which is more faithful to "the hex stopped doing it" and more obvious to
     * anyone watching.
     */
    void restoreOnUnhold(Player holder) {
        if (!enabled() || !flag("hide-effect-particles", true)) return;
        if (!flag("restore-particles-on-unhold", false)) return;
        UUID id = holder.getUniqueId();
        reapplying.add(id);
        try {
            for (PotionEffect effect : new ArrayList<>(holder.getActivePotionEffects())) {
                if (effect.hasParticles()) continue;
                holder.addPotionEffect(new PotionEffect(effect.getType(), effect.getDuration(),
                        effect.getAmplifier(), effect.isAmbient(), true, effect.hasIcon()));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Pallor 'restore-particles-on-unhold' failed for "
                    + holder.getName() + " (ignored): " + e.getMessage());
        } finally {
            reapplying.remove(id);
        }
    }

    void forget(UUID id) {
        reapplying.remove(id);
    }

    /**
     * Drops every grudge and guard.
     *
     * <p>Nothing here needs undoing in the world: {@code restore-particles-on-unhold} is false by
     * design, so effects keep their quiet form until whatever applied them applies it again.
     */
    void clearAll() {
        grudges.clear();
        reapplying.clear();
    }
}
