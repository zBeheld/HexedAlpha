package me.Beheld.hexedAlpha.core.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Fired when a hex ability has <b>succeeded</b>.
 *
 * <p>Built for Augurium's Hubris (an omen that triggers when its target casts something) and
 * Persona's Punchline (which lengthens the next cooldown of whatever a foe casts).
 *
 * <p>Fired from {@code CooldownManager.start}, because starting a cooldown is what every ability does
 * on success and nothing else does it. One hook covers all sixteen hexes and anything added later.
 *
 * <p><b>Known consequence:</b> an ability with no cooldown never fires this. The only ones in the
 * plugin are Aranea's mode cycle and a few utilities, none of which anything needs to observe.
 */
public class HexAbilityCastEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final String hexId;
    private final String abilityKey;

    public HexAbilityCastEvent(Player player, String hexId, String abilityKey) {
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

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
