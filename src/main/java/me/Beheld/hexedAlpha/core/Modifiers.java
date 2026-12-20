package me.Beheld.hexedAlpha.core;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.attribute.Attributable;

/**
 * Namespaced attribute modifiers, added and removed idempotently.
 *
 * <p>Three hexes now hand out attribute modifiers that have to come off again exactly: Persona's
 * Silence mask, Hasta's Inertia curse and its mount speed bonus, and Aegis's Burdened curse. Each
 * one was about to grow its own copy of the same twenty lines, and the hazard those lines guard
 * against is not theoretical: a modifier added twice stacks, and one whose owner stopped running
 * before removing it is permanent until the player's data is edited.
 *
 * <p>The contract is "the modifier with this key should now have this value, or not exist". Every
 * method here is safe to call every tick, and {@link #set} replaces rather than stacks.
 */
public final class Modifiers {

    private Modifiers() {
    }

    /**
     * Ensures the attribute carries exactly one modifier under {@code key} with the given amount.
     *
     * <p>A modifier already present at the same amount and operation is left alone, so the common
     * case costs one list scan and no entity update.
     *
     * @return whether anything was changed
     */
    public static boolean set(Attributable target, Attribute attribute, NamespacedKey key,
                              double amount, AttributeModifier.Operation operation) {
        if (target == null || attribute == null || key == null) return false;
        try {
            AttributeInstance instance = target.getAttribute(attribute);
            if (instance == null) return false;

            AttributeModifier existing = find(instance, key);
            if (existing != null) {
                // Compared with an epsilon, not with ==: these amounts come from config doubles,
                // and an exact comparison would churn the attribute every tick on a value that
                // cannot be represented exactly.
                if (Math.abs(existing.getAmount() - amount) < 1.0E-9
                        && existing.getOperation() == operation) {
                    return false;
                }
                instance.removeModifier(existing);
            }
            instance.addModifier(new AttributeModifier(key, amount, operation));
            return true;
        } catch (Exception ignored) {
            // An attribute the entity does not have, or a removed entity. Never worth throwing for.
            return false;
        }
    }

    /** Convenience for the common {@code ADD_NUMBER} case. */
    public static boolean add(Attributable target, Attribute attribute, NamespacedKey key,
                              double amount) {
        return set(target, attribute, key, amount, AttributeModifier.Operation.ADD_NUMBER);
    }

    /** Convenience for a proportional change, e.g. {@code 0.2} for +20%. */
    public static boolean scale(Attributable target, Attribute attribute, NamespacedKey key,
                                double fraction) {
        return set(target, attribute, key, fraction,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1);
    }

    /**
     * Removes the modifier under {@code key}, if present.
     *
     * @return whether one was removed
     */
    public static boolean clear(Attributable target, Attribute attribute, NamespacedKey key) {
        if (target == null || attribute == null || key == null) return false;
        try {
            AttributeInstance instance = target.getAttribute(attribute);
            if (instance == null) return false;
            AttributeModifier existing = find(instance, key);
            if (existing == null) return false;
            instance.removeModifier(existing);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** @return whether the attribute currently carries a modifier under {@code key}. */
    public static boolean has(Attributable target, Attribute attribute, NamespacedKey key) {
        if (target == null || attribute == null || key == null) return false;
        try {
            AttributeInstance instance = target.getAttribute(attribute);
            return instance != null && find(instance, key) != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static AttributeModifier find(AttributeInstance instance, NamespacedKey key) {
        for (AttributeModifier modifier : instance.getModifiers()) {
            if (key.equals(modifier.getKey())) return modifier;
        }
        return null;
    }
}
