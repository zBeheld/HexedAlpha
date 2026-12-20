package me.Beheld.hexedAlpha.core.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired before a hex ability runs, and cancellable, so one hex can stop another's cast.
 *
 * <p>Built for Persona's Hush (a zone where nobody may cast) and for anything later that needs to
 * interdict rather than merely react. A cancelled cast <b>does not start a cooldown</b>: the caster
 * loses the input, not the ability.
 *
 * <p>The canceller should set {@link #setDenyReason(String)} so the caster is told why. Without it
 * the ability simply fails silently, which reads as the plugin being broken.
 */
public class HexAbilityPreCastEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String hexId;
    private final String abilityKey;

    private boolean cancelled;
    private String denyReason;

    public HexAbilityPreCastEvent(Player player, String hexId, String abilityKey) {
        this.player = player;
        this.hexId = hexId;
        this.abilityKey = abilityKey;
    }

    public Player getPlayer() {
        return player;
    }

    /** @return the owning hex's id, or {@code null} if it could not be resolved. */
    public String getHexId() {
        return hexId;
    }

    public String getAbilityKey() {
        return abilityKey;
    }

    /** @return a short reason to show the caster, or {@code null}. */
    public String getDenyReason() {
        return denyReason;
    }

    public void setDenyReason(String reason) {
        this.denyReason = reason;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
