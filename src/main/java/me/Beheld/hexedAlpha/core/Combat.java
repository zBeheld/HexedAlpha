package me.Beheld.hexedAlpha.core;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * Shared combat helpers.
 *
 * <p>Exists so there is exactly <b>one</b> armour-ignoring damage implementation in the plugin.
 * There were previously two — Altum's and Incendium's — plus a third approach in Incendium's Fireball
 * built on {@code EntityDamageEvent.DamageModifier}, and that third one did not work.
 */
public final class Combat {

    private Combat() {
    }

    /**
     * Deals damage that armour, resistance, absorption and shields cannot reduce, credited to
     * {@code caster}.
     *
     * <p><b>Why not {@code DamageModifier}?</b> Zeroing the reduction modifiers on an
     * {@link org.bukkit.event.entity.EntityDamageEvent} is the obvious way to do this, and it is the
     * way that does not work here: the whole {@code DamageModifier} enum is deprecated in this Paper
     * version and {@code setDamage(DamageModifier, double)} is declared to throw
     * {@code UnsupportedOperationException}. A caller that zeroes the modifiers and trusts the result
     * silently lands whatever raw amount it originally passed in.
     *
     * <p>So the damage is applied directly instead. The 0-damage attributed hit first is not
     * decoration: it is what registers the attacker for kill credit and PvP tagging, applies
     * knockback, and lets other plugins' damage listeners see the hit at all. The real amount then
     * goes on through {@code setHealth}, which nothing can reduce. Reaching 0 kills the victim,
     * credited to the caster by that first hit.
     *
     * <p>Main thread only. Never damages the caster.
     */
    public static void trueDamage(LivingEntity victim, double amount, Player caster) {
        if (victim == null || caster == null) return;
        if (victim.getUniqueId().equals(caster.getUniqueId())) return;
        if (amount <= 0) return;

        // A borrowed ability deals less. Applied here rather than at the cast site because the damage
        // from an ability usually lands long after the call that started it has returned: a fireball
        // travels, a meteor falls, an aura ticks. See MimicContext.
        double scaled = amount * MimicContext.scaleFor(caster);
        if (scaled <= 0) return;
        amount = scaled;

        // Offer it for reflection before applying any of it. This is the only path by which another
        // hex's ability damage can be caught, since writing health directly fires no cancellable
        // event. If a reflector consumes it, nothing lands on the victim.
        if (HexDamage.tryReflect(victim, caster, amount, HexDamage.Kind.ABILITY)) return;

        victim.setNoDamageTicks(0);      // clear i-frames so the hit always lands
        victim.damage(0.0, caster);      // attribution, knockback, and other listeners
        victim.setNoDamageTicks(0);

        AttributeInstance maxAttr = victim.getAttribute(Attribute.MAX_HEALTH);
        double maxHealth = maxAttr != null ? maxAttr.getValue() : 20.0;
        victim.setHealth(Math.max(0.0, Math.min(maxHealth, victim.getHealth() - amount)));

        try {
            victim.playHurtAnimation(0f); // red flash, since the damage did not come from an event
        } catch (Exception ignored) {
            // Cosmetic only; a version-specific fault here must never cost the damage.
        }
    }

    /**
     * Armour-ignoring damage a player deals to <b>themselves</b>.
     *
     * <p>Separate from {@link #trueDamage} on purpose. That method refuses self-damage, and every
     * other caller in the plugin depends on that guard — an area ability must never catch its own
     * caster. Blood Debt is the one case that genuinely needs it, so it gets its own door rather
     * than the guard being loosened for everyone.
     *
     * <p>No attributed hit here: there is no attacker to credit, and {@code damage(0.0)} on oneself
     * would only add a redundant hurt animation. This can kill.
     */
    public static void trueDamageSelf(Player player, double amount) {
        if (player == null || amount <= 0 || player.isDead()) return;
        player.setNoDamageTicks(0);
        player.setHealth(Math.max(0.0, player.getHealth() - amount));
        try {
            player.playHurtAnimation(0f);
        } catch (Exception ignored) {
            // Cosmetic only; a version-specific fault here must never cost the damage.
        }
    }
}
