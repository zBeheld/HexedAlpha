package me.Beheld.hexedAlpha.GravitasHex;

import me.Beheld.hexedAlpha.core.Hex;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Gravitas Hex ("The Lodestone"): Anchor, Orbit and Downforce.
 *
 * <p>The only hex that forges onto a {@code MACE}. It banks weight from falling and from being hit,
 * then spends it in a slam, and pays for all of it with a curse that cannot glide and cannot swim up.
 *
 * <p>The Mass meter is composed separately by the display via {@code buildMassBar}; here we only
 * declare the ability slots and the disable-time cleanup.
 */
public class GravitasHex extends Hex {

    @Override
    public String id() {
        return "gravitas";
    }

    @Override
    public boolean isHexedWeapon(ItemStack item) {
        return GravitasHexListener.isGravitasHexed(item);
    }

    @Override
    public List<String> abilityKeys() {
        return List.of("meteor", "gravity_well", "crush");
    }

    @Override
    public void onDisable() {
        GravitasHexListener listener = GravitasHexListener.getInstance();
        if (listener == null) return;
        // A Gravity Well's stone is a live display entity, and Meteor's hang and the Grounded
        // jump lock are attribute modifiers written into player data. All of them outlive the
        // plugin unless something takes them down here.
        listener.shutdown();
    }
}
