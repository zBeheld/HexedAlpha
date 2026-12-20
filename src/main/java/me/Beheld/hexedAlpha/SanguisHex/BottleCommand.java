package me.Beheld.hexedAlpha.SanguisHex;

import me.Beheld.hexedAlpha.HexedAlpha;
import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.List;
import java.util.logging.Level;

/**
 * {@code /bottle} — Coagulate: the Bloodletter's wielder bleeds themselves into a healing potion.
 *
 * <p>Not an ability. It occupies no action-bar slot and is deliberately absent from
 * {@link SanguisHex#abilityKeys()}, following the precedent set by Stalker on the Strength hex: a
 * cooldown slot for something with no cast and no target would sit on the bar saying nothing useful.
 * It does still use the shared {@link CooldownManager} under the key {@code coagulate}, purely as a
 * rate limit — see the economy note below.
 *
 * <p><b>The economy problem this cooldown exists to contain.</b> Sanguine Edge returns a sixth of
 * melee damage dealt against <i>any</i> living entity, passive mobs included. That makes health a
 * renewable resource next to a cow pen, and Coagulate converts health into a brewing-grade consumable.
 * Without a rate limit the loop "hit cow, heal, bottle" yields unlimited Splash Potions of Healing II
 * and bypasses the nether wart and glistering melon chain outright. The cooldown does not close the
 * loop; it only meters it.
 */
public final class BottleCommand implements CommandExecutor {

    /** Health spent per bottle. 5.0 = two and a half hearts. */
    public static final double HEALTH_COST = 5.0;
    /**
     * Health the caster must still have left afterwards — three hearts.
     *
     * <p>With the default 5.0 cost this means bottling needs more than 11.0 HP (5.5 hearts) on the
     * clock, so it is a thing you do between fights rather than during one.
     */
    public static final double HEALTH_FLOOR = 6.0;
    /** Rate limit on the mob-farm conversion loop. */
    public static final int COOLDOWN_SECONDS = 15;

    /** The cooldown key. Intentionally not an entry in {@link SanguisHex#abilityKeys()}. */
    public static final String COOLDOWN_KEY = "coagulate";

    /**
     * Used only for {@link SanguisHex#holds} / {@link SanguisHex#carries}, which the base {@code Hex}
     * declares as instance methods. The class carries no per-instance state, so one is enough.
     */
    private static final SanguisHex HEX = new SanguisHex();

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only Players are allowed to send this command");
            return true;
        }

        // The whole body is guarded. A command that throws prints a raw stack trace at the player,
        // and this one has already taken health by the time most of the interesting work happens.
        try {
            run(player);
        } catch (Exception e) {
            HexedAlpha.getInstance().getLogger().log(Level.WARNING,
                    "Sanguis feature 'coagulate' failed for " + player.getName(), e);
            player.sendMessage(Component.text("Your blood would not clot. Try again.",
                    NamedTextColor.RED));
        }
        return true;
    }

    /**
     * Every refusal is checked <b>before</b> anything is spent. The order matters: health is deducted
     * only once the potion is guaranteed to have somewhere to go, so no failure path can leave the
     * player poorer with nothing to show for it.
     */
    private void run(Player player) {
        HexConfig cfg = HexConfig.get();

        // 1. Feature gate.
        if (cfg != null && (!cfg.isEnabled("sanguis")
                || !cfg.flag("sanguis", "coagulate", "enabled", true))) {
            player.sendMessage(deny("Coagulate is disabled on this server."));
            return;
        }

        // 2. Main hand only. Carrying the blade in a backpack slot is not bleeding yourself with it.
        if (!HEX.holds(player)) {
            player.sendMessage(deny("You must hold the Bloodletter to bottle your blood."));
            return;
        }

        double cost = cfg == null ? HEALTH_COST : cfg.number("sanguis", "coagulate", "health-cost", HEALTH_COST);
        double floor = cfg == null ? HEALTH_FLOOR : cfg.number("sanguis", "coagulate", "health-floor", HEALTH_FLOOR);

        // 3. The health floor. Without this the command is a suicide button, and — since it can be
        //    run repeatedly on yourself with no target and no line of sight — a grief vector too.
        //    The message names the exact shortfall so the player knows how much to heal.
        double health = player.getHealth();
        double required = cost + floor;
        if (health <= required) {
            // The test is strictly greater-than, so at exactly `required` the true shortfall is
            // infinitesimal and would format as "0.0 more health" — which reads like a bug. Floor the
            // displayed figure at 0.1 so the message always names a number worth acting on.
            double shortfall = Math.max(0.1, required - health);
            player.sendMessage(deny(String.format(
                    "Not enough blood to spare — you need %.1f more health (%.1f of %.1f).",
                    shortfall, health, required)));
            return;
        }

        // 4. Rate limit.
        CooldownManager cooldowns = HexedAlpha.getInstance().getCooldownManager();
        if (cooldowns != null && cooldowns.isActive(player, COOLDOWN_KEY)) {
            // Chat, not the action bar: the bar is rewritten every tick by HexCooldownDisplay for
            // anyone holding the blade, so an action-bar refusal here would be overwritten before it
            // could be read. See AbilityFeedback.denyCooldownChat.
            AbilityFeedback.denyCooldownChat(player, "Coagulate", COOLDOWN_KEY,
                    cooldowns.remainingSeconds(player, COOLDOWN_KEY));
            return;
        }

        // 5. Somewhere to put it. Deliberately NOT dropped at their feet on a full inventory: a
        //    potion on the floor after paying two and a half hearts gets lost or stolen, and would
        //    be reported as a bug rather than as the intended behaviour.
        if (player.getInventory().firstEmpty() == -1) {
            player.sendMessage(deny("No room in your inventory for the vial."));
            return;
        }

        ItemStack potion = buildPotion(player);
        if (potion == null) {
            player.sendMessage(deny("The vial would not take. Nothing was spent."));
            return;
        }

        // Past this point nothing can refuse, so it is safe to charge.
        //
        // setHealth, NOT damage(): a voluntary command must not fire armour reduction, the hurt
        // animation, the Blood Meter's "blood from hits taken" gain, or any other plugin's damage
        // listeners. Routing it through damage() would also make the cost vary with armour, so the
        // advertised "2.5 hearts" would be a lie for anyone in diamond.
        player.setHealth(Math.max(0.1, health - cost));
        player.getInventory().addItem(potion);

        int seconds = cfg == null ? COOLDOWN_SECONDS
                : cfg.integer("sanguis", "coagulate", "cooldown-seconds", COOLDOWN_SECONDS);
        if (cooldowns != null && seconds > 0) {
            cooldowns.start(player, COOLDOWN_KEY, seconds * 1000L);
        }

        feedback(player);
    }

    /**
     * A Splash Potion of Healing II.
     *
     * <p>{@code setBasePotionType(PotionType.STRONG_HEALING)} is the 1.20.5+ spelling and the only one
     * that exists here: {@code PotionType.INSTANT_HEAL} has been removed from this API and
     * {@code PotionData} is deprecated for removal, so the older
     * {@code setBasePotionData(new PotionData(INSTANT_HEAL, false, true))} path does not compile at all.
     *
     * @return the finished item, or {@code null} if the meta came back in an unexpected shape.
     */
    private ItemStack buildPotion(Player player) {
        ItemStack potion = new ItemStack(Material.SPLASH_POTION);
        if (!(potion.getItemMeta() instanceof PotionMeta meta)) return null;

        meta.setBasePotionType(PotionType.STRONG_HEALING);

        // Italics off explicitly: vanilla italicises any custom display name, and every other named
        // item in this plugin reads upright.
        meta.displayName(Component.text("Coagulated Blood", HexColors.SANGUIS)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Drawn from " + player.getName() + ".", NamedTextColor.DARK_GRAY)
                .decoration(TextDecoration.ITALIC, false)));

        potion.setItemMeta(meta);
        return potion;
    }

    /** Cosmetics only — guarded so a particle fault cannot undo a transaction that already settled. */
    private void feedback(Player player) {
        try {
            AbilitySounds.note(player, Sound.ITEM_BOTTLE_FILL_DRAGONBREATH, 0.9f, 0.6f);
            Location at = player.getLocation().add(0, 1.0, 0);
            at.getWorld().spawnParticle(Particle.DUST, at, 20, 0.3, 0.4, 0.3, 0.0,
                    HexPalette.SANGUIS.dust(1.2f));
            player.sendMessage(Glyphs.statusLine("Coagulate", HexColors.SANGUIS,
                    Component.text("bottled", NamedTextColor.GRAY)));
        } catch (Exception e) {
            HexedAlpha.getInstance().getLogger().warning(
                    "Sanguis 'coagulate' VFX error (ignored): " + e.getMessage());
        }
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Coagulate", HexColors.SANGUIS,
                Component.text(text, NamedTextColor.GRAY));
    }
}
