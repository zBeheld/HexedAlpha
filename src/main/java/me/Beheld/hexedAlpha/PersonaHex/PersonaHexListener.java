package me.Beheld.hexedAlpha.PersonaHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.Modifiers;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.event.HexAbilityCastEvent;
import me.Beheld.hexedAlpha.core.event.HexAbilityPreCastEvent;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.text.MeterBar;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persona, "The Masks": three stances in one sword, and a transition move for changing between them.
 *
 * <p>Six abilities, two per mask, on one weapon. The mask you are wearing decides which pair your
 * two inputs reach, and <b>everyone can see which mask that is</b> — the display above your head is
 * a deliberate tell, because a stance system with hidden state is just a coin flip for whoever is
 * fighting you.
 *
 * <p>Applause is the connective tissue. You earn it by landing hits and spend it by changing face:
 * a mask swap with a full enough audience throws in a transition move chosen from the pair you moved
 * between. That is the whole reason to switch rather than to pick a mask and stay in it.
 *
 * <p>And Typecast is the reason you cannot simply rotate forever. Wear one face long enough and it
 * sticks.
 */
public class PersonaHexListener implements Listener {

    /** Marks a sword the Persona hex has been forged onto. */
    public static final NamespacedKey hasPersonaHexKey = new NamespacedKey("hexed", "has_persona_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long LAMENT_COOLDOWN_MS = 25_000;
    public static final long FINAL_ACT_COOLDOWN_MS = 90_000;
    public static final long PRATFALL_COOLDOWN_MS = 30_000;
    public static final long PUNCHLINE_COOLDOWN_MS = 45_000;
    public static final long HUSH_COOLDOWN_MS = 60_000;
    public static final long STILLNESS_COOLDOWN_MS = 30_000;

    // --- Applause ---
    private static final int APPLAUSE_MAX = 100;
    private static final int APPLAUSE_PER_MELEE = 10;
    private static final int APPLAUSE_PER_ABILITY = 5;
    private static final int TRANSITION_COST = 30;
    private static final TextColor APPLAUSE_BAR_COLOR = TextColor.color(0xF4F1DE);

    // --- Masks ---
    private static final int SWITCH_COOLDOWN_TICKS = 40;
    private static final int TYPECAST_SECONDS = 60;
    private static final int TYPECAST_LOCK_SECONDS = 20;

    // --- Tragedy ---
    private static final double TRAGEDY_DEALT_BONUS = 0.10;
    private static final double TRAGEDY_TAKEN_BONUS = 0.10;
    private static final int LAMENT_WINDOW_SECONDS = 6;
    private static final double LAMENT_BONUS = 0.50;
    private static final double LAMENT_RECOIL = 0.25;
    private static final double FINAL_ACT_HEALTH_FRACTION = 0.30;
    private static final double FINAL_ACT_LIFESTEAL = 0.30;
    private static final int FINAL_ACT_SECONDS = 5;

    // --- Comedy ---
    private static final double PRATFALL_RANGE = 12.0;
    private static final double PUNCHLINE_RANGE = 16.0;
    private static final int PUNCHLINE_WINDOW_SECONDS = 10;
    private static final long PUNCHLINE_EXTRA_MS = 5_000;

    // --- Silence ---
    private static final double SILENCE_ARMOUR = 2.0;
    private static final double SILENCE_KNOCKBACK = 0.2;
    private static final double HUSH_RADIUS = 4.0;
    private static final int HUSH_SECONDS = 3;
    private static final int STILLNESS_TICKS = 20;
    private static final double STILLNESS_KNOCKBACK = 1.2;

    // --- Transitions ---
    private static final int TRANSITION_PENDING_SECONDS = 10;
    private static final double TRANSITION_CRIT_BONUS = 0.50;
    private static final double TRANSITION_PIERCE = 0.30;
    private static final double TRANSITION_HEAL = 4.0;

    // --- Costume Box ---
    private static final int COMBAT_LOCKOUT_SECONDS = 10;

    private static final long DOUBLE_SNEAK_MS = 400;
    private static final long INTERACT_DEBOUNCE_MS = 250;

    /** The Silence mask's two modifiers. Namespaced so they can only ever be ours to remove. */
    private static final NamespacedKey SILENCE_ARMOUR_KEY =
            new NamespacedKey("hexedalpha", "persona_silence_armour");
    private static final NamespacedKey SILENCE_KB_KEY =
            new NamespacedKey("hexedalpha", "persona_silence_knockback");

    private static PersonaHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;
    private final PersonaMaskDisplay masks = new PersonaMaskDisplay();

    /** Applause, in memory. Not persisted: it is combat momentum, and a fight does not survive a relog. */
    private final Map<UUID, Integer> applause = new HashMap<>();
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    private final Map<UUID, Long> lastInteract = new HashMap<>();
    private final Map<UUID, Long> lastSwitch = new HashMap<>();
    private final Map<UUID, Long> lastCombat = new HashMap<>();
    /** Holders with a Lament armed, and when the window shuts. */
    private final Map<UUID, Long> lamentUntil = new HashMap<>();
    private final Map<UUID, Long> finalActUntil = new HashMap<>();
    private final Map<UUID, Long> stillnessUntil = new HashMap<>();
    /** Pending transition riders, each an expiry stamp on a single next hit. */
    private final Map<UUID, Long> pendingCrit = new HashMap<>();
    private final Map<UUID, Long> pendingPierce = new HashMap<>();
    /** Victim id to expiry: whose next hex cast Punchline is waiting to tax. */
    private final Map<UUID, Long> punchlineMarks = new HashMap<>();
    /** Whoever marked them, so the credit and the message go to the right player. */
    private final Map<UUID, UUID> punchlineOwners = new HashMap<>();
    /** Players who were told their mask is about to lock, so they are told exactly once. */
    private final Set<UUID> typecastWarned = new HashSet<>();
    /** Holders with the Costume Box open, which is how the menu is identified. */
    private final Set<UUID> viewingBox = new HashSet<>();
    /** Live Hush zones. Pruned in the sweep, so a stale one can never silence anyone. */
    private final List<PersonaHushSession> hushZones = new ArrayList<>();
    /** Everyone who had the Silence modifiers applied, so they come off even after unequipping. */
    private final Set<UUID> silenceApplied = new HashSet<>();

    private BukkitTask sweepTask;
    private int sweepTick;

    public PersonaHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startSweep();
    }

    public static PersonaHexListener getInstance() {
        return instance;
    }

    public static boolean isPersonaHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasPersonaHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isPersonaHexed(player.getInventory().getItemInMainHand());
    }

    private static ItemStack heldWeapon(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        return isPersonaHexed(main) ? main : null;
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("persona");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("persona")) return false;
        return cfg.flag("persona", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("persona", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("persona", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("persona", ability, def);
    }

    private Component deny(String text) {
        return Glyphs.statusLine("Persona", HexColors.PERSONA,
                Component.text(text, NamedTextColor.GRAY));
    }

    private boolean regionAllows(Location loc) {
        RegionGuard guard = RegionGuard.get();
        return guard == null || guard.abilitiesAllowed(loc);
    }

    private boolean isEnemy(Player caster, Entity entity) {
        if (entity == null || entity.equals(caster)) return false;
        if (!(entity instanceof LivingEntity living) || living.isDead() || !living.isValid()) {
            return false;
        }
        if (entity instanceof Player other) {
            if (other.getGameMode() == GameMode.CREATIVE
                    || other.getGameMode() == GameMode.SPECTATOR) {
                return false;
            }
        }
        Trust trust = Trust.get();
        return trust == null || trust.canHarm(caster, living);
    }

    private void safeVfx(Runnable vfx) {
        try {
            vfx.run();
        } catch (Exception e) {
            plugin.getLogger().warning("Persona VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Persona feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  Applause
    // ==============================================================================================

    private int applauseOf(UUID id) {
        return Math.max(0, Math.min(applauseMax(), applause.getOrDefault(id, 0)));
    }

    private int applauseMax() {
        return Math.max(1, integer("applause", "max", APPLAUSE_MAX));
    }

    private void addApplause(Player player, int amount) {
        if (!featureOn("applause") || amount <= 0) return;
        UUID id = player.getUniqueId();
        applause.put(id, Math.min(applauseMax(), applauseOf(id) + amount));
    }

    /** The Applause meter. One tinted glyph, so nothing may ever be appended to it. */
    public Component buildApplauseBar(Player player) {
        if (player == null || !holdsHex(player) || !hexOn() || !featureOn("applause")) {
            return Component.empty();
        }
        return MeterBar.build("persona", "applause", applauseOf(player.getUniqueId()),
                applauseMax(), APPLAUSE_BAR_COLOR, MeterBar.DEFAULT_FONT);
    }

    /**
     * The mask readout, on the slot line.
     *
     * <p>Carries the mask name and the Applause count. The bar shows the proportion; the number is
     * what tells a player whether a switch will buy them a transition.
     */
    public Component buildMaskIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();
        ItemStack weapon = heldWeapon(player);
        if (weapon == null) return Component.empty();

        PersonaMask mask = PersonaMask.read(weapon);
        Component line = Component.text(mask.displayName(), mask.colour());

        if (featureOn("applause")) {
            line = line.append(Component.text(
                    "  " + applauseOf(player.getUniqueId()) + "/" + applauseMax(),
                    NamedTextColor.GRAY));
        }

        long lock = PersonaMask.lockRemaining(weapon);
        if (lock > 0 && featureOn("typecast")) {
            line = line.append(Component.text("  TYPECAST " + ((lock + 999) / 1000) + "s",
                    NamedTextColor.RED));
        }
        return line;
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> changes mask, <b>sneak + F</b> casts the current mask's primary. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            PersonaMask mask = PersonaMask.read(heldWeapon(player));
            String ability = mask.primaryAbility();
            guarded(ability, player, () -> castPrimary(player, mask));
        } else {
            guarded("mask", player, () -> cycleMask(player));
        }
    }

    /** Double sneak casts the current mask's secondary. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("mask", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);

        PersonaMask mask = PersonaMask.read(heldWeapon(player));
        String ability = mask.secondaryAbility();
        guarded(ability, player, () -> castSecondary(player, mask));
    }

    /** <b>Shift + right-click</b> opens the Costume Box. */
    @EventHandler(ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        // An air click with an item that has no use action arrives already cancelled, so the
        // cancelled flag cannot be the test. DENY is the real "the server refused this" signal.
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;
        if (!player.isSneaking()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - lastInteract.getOrDefault(id, 0L) < INTERACT_DEBOUNCE_MS) return;
        lastInteract.put(id, now);

        event.setCancelled(true);
        guarded("costume_box", player, () -> openCostumeBox(player));
    }

    private void castPrimary(Player player, PersonaMask mask) {
        switch (mask) {
            case TRAGEDY -> castLament(player);
            case COMEDY -> castPratfall(player);
            case SILENCE -> castHush(player);
        }
    }

    private void castSecondary(Player player, PersonaMask mask) {
        switch (mask) {
            case TRAGEDY -> castFinalAct(player);
            case COMEDY -> castPunchline(player);
            case SILENCE -> castStillness(player);
        }
    }

    // ==============================================================================================
    //  Mask cycling and transitions
    // ==============================================================================================

    private void cycleMask(Player caster) {
        if (!featureOn("mask")) return;
        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        UUID id = caster.getUniqueId();
        long now = System.currentTimeMillis();

        long switchWindow = integer("mask", "switch-cooldown-ticks", SWITCH_COOLDOWN_TICKS) * 50L;
        if (now - lastSwitch.getOrDefault(id, 0L) < switchWindow) return;

        // Typecast. Checked before the switch cooldown is spent, so a locked player is not also
        // charged the gesture.
        long lock = PersonaMask.lockRemaining(weapon);
        if (lock > 0 && featureOn("typecast")) {
            caster.sendMessage(deny("typecast: the face will not come off for "
                    + ((lock + 999) / 1000) + "s"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "mask"));
            return;
        }

        lastSwitch.put(id, now);
        PersonaMask from = PersonaMask.read(weapon);
        PersonaMask to = from.next();
        PersonaMask.write(weapon, to);
        typecastWarned.remove(id);

        // Changing face strips the previous mask's modifiers immediately rather than waiting for
        // the next sweep, so the stance the display shows is always the stance you have.
        applyMaskPassives(caster, to);

        int cost = integer("transitions", "transition-cost", TRANSITION_COST);
        boolean paid = featureOn("transitions") && applauseOf(id) >= cost;
        if (paid) {
            applause.put(id, applauseOf(id) - cost);
            runTransition(caster, from, to);
        }

        final boolean withTransition = paid;
        safeVfx(() -> {
            HexShapes.burst(caster.getEyeLocation(), HexPalette.PERSONA,
                    withTransition ? 24 : 10, 0.4, 0.05, VfxLevel.CAST);
            AbilitySounds.note(caster.getLocation(), Sound.BLOCK_WOOL_BREAK, 0.7f, 1.4f);
            if (withTransition) {
                AbilitySounds.note(caster.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.8f);
            }
        });

        Component msg = Component.text(to.displayName(), to.colour());
        if (withTransition) {
            msg = msg.append(Component.text("  (" + transitionName(from, to) + ")",
                    NamedTextColor.GREEN));
        }
        caster.sendMessage(Glyphs.statusLine("Mask", HexColors.PERSONA, msg));
    }

    /** @return the display name of the move that firing {@code from -> to} buys. */
    private String transitionName(PersonaMask from, PersonaMask to) {
        if (from == PersonaMask.COMEDY && to == PersonaMask.TRAGEDY) return "guaranteed crit";
        if (from == PersonaMask.TRAGEDY && to == PersonaMask.SILENCE) return "mended";
        if (from == PersonaMask.SILENCE && to == PersonaMask.COMEDY) return "quickened";
        if (from == PersonaMask.COMEDY && to == PersonaMask.SILENCE) return "steeled";
        if (from == PersonaMask.SILENCE && to == PersonaMask.TRAGEDY) return "armour pierce";
        if (from == PersonaMask.TRAGEDY && to == PersonaMask.COMEDY) return "cleansed";
        return "transition";
    }

    /**
     * The six transition moves, chosen by the pair you moved between.
     *
     * <p>Only six of the nine ordered pairs exist, because a mask never transitions to itself. The
     * cycle is one-directional, so in practice a player reaches the reverse pairs by going the long
     * way around, which is exactly the cost the table is designed around.
     */
    private void runTransition(Player caster, PersonaMask from, PersonaMask to) {
        UUID id = caster.getUniqueId();
        long window = System.currentTimeMillis()
                + (long) (num("transitions", "pending-window-seconds", TRANSITION_PENDING_SECONDS) * 1000L);

        if (from == PersonaMask.COMEDY && to == PersonaMask.TRAGEDY) {
            pendingCrit.put(id, window);
        } else if (from == PersonaMask.TRAGEDY && to == PersonaMask.SILENCE) {
            double heal = num("transitions", "heal", TRANSITION_HEAL);
            double max = maxHealth(caster);
            caster.setHealth(Math.min(max, caster.getHealth() + heal));
        } else if (from == PersonaMask.SILENCE && to == PersonaMask.COMEDY) {
            caster.addPotionEffect(new PotionEffect(PotionEffectType.SPEED,
                    (int) (num("transitions", "speed-seconds", 3) * 20), 1, true, false, true));
        } else if (from == PersonaMask.COMEDY && to == PersonaMask.SILENCE) {
            caster.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE,
                    (int) (num("transitions", "resistance-seconds", 2) * 20), 1, true, false, true));
        } else if (from == PersonaMask.SILENCE && to == PersonaMask.TRAGEDY) {
            pendingPierce.put(id, window);
        } else if (from == PersonaMask.TRAGEDY && to == PersonaMask.COMEDY) {
            cleanse(caster);
        }
    }

    /** Strips every harmful effect, judged by the effect's own vanilla category. */
    private void cleanse(Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            if (effect.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL) {
                player.removePotionEffect(effect.getType());
            }
        }
    }

    private double maxHealth(Player player) {
        var attr = player.getAttribute(Attribute.MAX_HEALTH);
        return attr == null ? 20.0 : attr.getValue();
    }

    // ==============================================================================================
    //  Tragedy
    // ==============================================================================================

    private void castLament(Player caster) {
        if (!featureOn("lament")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "lament")) {
            AbilityFeedback.denyCooldown(caster, "Lament", "lament",
                    cooldowns.remainingSeconds(caster, "lament"));
            return;
        }

        cooldowns.start(caster, "lament", cooldownMs("lament", LAMENT_COOLDOWN_MS));
        lamentUntil.put(caster.getUniqueId(), System.currentTimeMillis()
                + (long) (num("lament", "window-seconds", LAMENT_WINDOW_SECONDS) * 1000L));

        safeVfx(() -> {
            HexShapes.ring(caster.getLocation().add(0, 0.1, 0), 1.2, 16, HexPalette.PERSONA,
                    0.9f, VfxLevel.CAST);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_WITHER_SKELETON_AMBIENT, 0.5f, 1.3f);
        });
        caster.sendMessage(Glyphs.statusLine("Lament", HexColors.PERSONA,
                Component.text("your next blow will cost you", NamedTextColor.GRAY)));
    }

    private void castFinalAct(Player caster) {
        if (!featureOn("final_act")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "final_act")) {
            AbilityFeedback.denyCooldown(caster, "Final Act", "final_act",
                    cooldowns.remainingSeconds(caster, "final_act"));
            return;
        }

        double threshold = num("final_act", "health-fraction", FINAL_ACT_HEALTH_FRACTION);
        if (caster.getHealth() > maxHealth(caster) * threshold) {
            caster.sendMessage(deny("not desperate enough yet"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "final_act"));
            return;   // no cooldown started
        }

        cooldowns.start(caster, "final_act", cooldownMs("final_act", FINAL_ACT_COOLDOWN_MS));
        finalActUntil.put(caster.getUniqueId(), System.currentTimeMillis()
                + (long) (num("final_act", "duration-seconds", FINAL_ACT_SECONDS) * 1000L));

        safeVfx(() -> {
            HexShapes.burst(caster.getEyeLocation(), HexPalette.PERSONA, 30, 0.6, 0.1,
                    VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.4f, 1.6f);
        });
        caster.sendMessage(Glyphs.statusLine("Final Act", HexColors.PERSONA,
                Component.text("take what you need", NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Comedy
    // ==============================================================================================

    private void castPratfall(Player caster) {
        if (!featureOn("pratfall")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "pratfall")) {
            AbilityFeedback.denyCooldown(caster, "Pratfall", "pratfall",
                    cooldowns.remainingSeconds(caster, "pratfall"));
            return;
        }

        double range = num("pratfall", "range", PRATFALL_RANGE);
        LivingEntity target = LookUtil.rayEntity(caster, range, 1.0,
                e -> e instanceof Player && isEnemy(caster, e));
        if (!(target instanceof Player victim)) {
            caster.sendMessage(deny("no one in the way"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "pratfall"));
            return;
        }

        Location here = caster.getLocation().clone();
        Location there = victim.getLocation().clone();
        if (!regionAllows(here) || !regionAllows(there)) {
            caster.sendMessage(deny("not here"));
            return;
        }
        if (caster.getVehicle() != null || victim.getVehicle() != null) {
            caster.sendMessage(deny("not while either of you is riding"));
            return;
        }

        cooldowns.start(caster, "pratfall", cooldownMs("pratfall", PRATFALL_COOLDOWN_MS));

        // Both turned around. The joke is that neither of you is facing the other any more.
        Location casterTo = there.clone();
        casterTo.setYaw(there.getYaw() + 180f);
        Location victimTo = here.clone();
        victimTo.setYaw(here.getYaw() + 180f);

        caster.teleport(casterTo);
        victim.teleport(victimTo);

        safeVfx(() -> {
            HexShapes.burst(casterTo, HexPalette.PERSONA, 18, 0.5, 0.08, VfxLevel.CAST);
            HexShapes.burst(victimTo, HexPalette.PERSONA, 18, 0.5, 0.08, VfxLevel.CAST);
            AbilitySounds.note(casterTo, Sound.ENTITY_ITEM_PICKUP, 0.8f, 0.6f);
            AbilitySounds.note(victimTo, Sound.ENTITY_ITEM_PICKUP, 0.8f, 0.6f);
        });
        addApplause(caster, integer("applause", "per-ability-hit", APPLAUSE_PER_ABILITY));
        victim.sendMessage(Glyphs.statusLine("Pratfall", HexColors.PERSONA,
                Component.text("you have been moved", NamedTextColor.GRAY)));
    }

    private void castPunchline(Player caster) {
        if (!featureOn("punchline")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "punchline")) {
            AbilityFeedback.denyCooldown(caster, "Punchline", "punchline",
                    cooldowns.remainingSeconds(caster, "punchline"));
            return;
        }

        double range = num("punchline", "range", PUNCHLINE_RANGE);
        LivingEntity target = LookUtil.rayEntity(caster, range, 1.0,
                e -> e instanceof Player && isEnemy(caster, e));
        if (!(target instanceof Player victim)) {
            caster.sendMessage(deny("no one to land it on"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "punchline"));
            return;
        }

        cooldowns.start(caster, "punchline", cooldownMs("punchline", PUNCHLINE_COOLDOWN_MS));

        boolean carriesAHex = carriesAnyHex(victim);
        if (carriesAHex) {
            long window = System.currentTimeMillis()
                    + (long) (num("punchline", "window-seconds", PUNCHLINE_WINDOW_SECONDS) * 1000L);
            punchlineMarks.put(victim.getUniqueId(), window);
            punchlineOwners.put(victim.getUniqueId(), caster.getUniqueId());
            victim.sendMessage(Glyphs.statusLine("Punchline", HexColors.PERSONA,
                    Component.text("your next trick will take longer", NamedTextColor.GRAY)));
        } else {
            victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS,
                    (int) (num("punchline", "slowness-seconds", 3) * 20), 1, true, true, true));
        }

        final Location at = victim.getEyeLocation();
        safeVfx(() -> {
            HexShapes.burst(at, HexPalette.PERSONA, 14, 0.4, 0.05, VfxLevel.CAST);
            AbilitySounds.note(at, Sound.BLOCK_NOTE_BLOCK_BASS, 0.9f, 0.5f);
        });
        addApplause(caster, integer("applause", "per-ability-hit", APPLAUSE_PER_ABILITY));
    }

    /**
     * @return whether the player carries any hex weapon at all.
     *
     * <p>Asked of the registry rather than of a hardcoded list, so a hex added later counts without
     * an edit here. Falls back to "no" if the registry is not up, which makes Punchline apply its
     * Slowness instead: the wrong branch, but never an exception mid-cast.
     */
    private boolean carriesAnyHex(Player player) {
        try {
            var registry = me.Beheld.hexedAlpha.HexedAlpha.getInstance().getHexRegistry();
            if (registry == null) return false;
            for (var hex : registry.all()) {
                if (hex.carries(player)) return true;
            }
        } catch (Exception ignored) {
            // Registry unavailable.
        }
        return false;
    }

    // ==============================================================================================
    //  Silence
    // ==============================================================================================

    private void castHush(Player caster) {
        if (!featureOn("hush")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "hush")) {
            AbilityFeedback.denyCooldown(caster, "Hush", "hush",
                    cooldowns.remainingSeconds(caster, "hush"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        cooldowns.start(caster, "hush", cooldownMs("hush", HUSH_COOLDOWN_MS));

        double radius = num("hush", "radius", HUSH_RADIUS);
        int ticks = (int) (num("hush", "duration-seconds", HUSH_SECONDS) * 20);
        hushZones.add(new PersonaHushSession(plugin, caster.getUniqueId(),
                caster.getLocation().add(0, 1, 0), radius, ticks));

        safeVfx(() -> {
            HexShapes.sphere(caster.getLocation().add(0, 1, 0), radius, 40, HexPalette.PERSONA,
                    0.9f, VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.8f);
        });
        caster.sendMessage(Glyphs.statusLine("Hush", HexColors.PERSONA,
                Component.text("nobody speaks here", NamedTextColor.GRAY)));
    }

    private void castStillness(Player caster) {
        if (!featureOn("stillness")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "stillness")) {
            AbilityFeedback.denyCooldown(caster, "Stillness", "stillness",
                    cooldowns.remainingSeconds(caster, "stillness"));
            return;
        }

        cooldowns.start(caster, "stillness", cooldownMs("stillness", STILLNESS_COOLDOWN_MS));
        int ticks = integer("stillness", "parry-ticks", STILLNESS_TICKS);
        stillnessUntil.put(caster.getUniqueId(), System.currentTimeMillis() + ticks * 50L);

        safeVfx(() -> {
            HexShapes.ring(caster.getLocation().add(0, 1, 0), 1.0, 14, HexPalette.PERSONA,
                    1.1f, VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.5f);
        });
        caster.sendMessage(Glyphs.statusLine("Stillness", HexColors.PERSONA,
                Component.text("hold", NamedTextColor.GRAY)));
    }

    /** @return whether this player is inside an enemy Hush zone right now. */
    private boolean isSilenced(Player player) {
        if (!featureOn("hush")) return false;
        for (PersonaHushSession zone : hushZones) {
            if (!zone.isActive()) continue;
            if (zone.owner().equals(player.getUniqueId())) continue;
            if (!zone.contains(player.getLocation())) continue;

            // Only an enemy's silence binds you. A pact partner's Hush should not cost an ally
            // their kit, and Trust is the plugin's existing answer to who counts as whose enemy.
            Player owner = Bukkit.getPlayer(zone.owner());
            if (owner == null) return true;
            if (isEnemy(owner, player)) return true;
        }
        return false;
    }

    /**
     * Hush, enforced.
     *
     * <p>Runs at {@code HIGH} rather than at {@code NORMAL} so a hex's own pre-cast bookkeeping has
     * already run, and deliberately does not touch an already-cancelled event: the first reason a
     * cast was refused is the one worth showing the caster.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPreCast(HexAbilityPreCastEvent event) {
        if (!hexOn()) return;
        Player caster = event.getPlayer();
        if (caster == null || !isSilenced(caster)) return;
        event.setCancelled(true);
        event.setDenyReason("Silenced");
    }

    /** Punchline, collected: the taxed player's next successful cast pays the five seconds. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onCast(HexAbilityCastEvent event) {
        if (!hexOn() || !featureOn("punchline")) return;
        Player caster = event.getPlayer();
        if (caster == null) return;

        UUID id = caster.getUniqueId();
        Long until = punchlineMarks.get(id);
        if (until == null) return;
        if (System.currentTimeMillis() > until) {
            punchlineMarks.remove(id);
            punchlineOwners.remove(id);
            return;
        }

        punchlineMarks.remove(id);
        UUID ownerId = punchlineOwners.remove(id);

        long extra = (long) num("punchline", "extra-cooldown-ms", PUNCHLINE_EXTRA_MS);
        if (cooldowns != null) cooldowns.extend(caster, event.getAbilityKey(), extra);

        caster.sendMessage(Glyphs.statusLine("Punchline", HexColors.PERSONA,
                Component.text("that took longer than you meant it to", NamedTextColor.GRAY)));
        Player owner = ownerId == null ? null : Bukkit.getPlayer(ownerId);
        if (owner != null) {
            owner.sendMessage(Glyphs.statusLine("Punchline", HexColors.PERSONA,
                    Component.text("it landed on " + caster.getName(), NamedTextColor.GRAY)));
        }
    }

    // ==============================================================================================
    //  Costume Box
    // ==============================================================================================

    private void openCostumeBox(Player caster) {
        if (!featureOn("costume_box")) return;
        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        long lockout = (long) (num("costume_box", "combat-lockout-seconds", COMBAT_LOCKOUT_SECONDS)
                * 1000L);
        long since = System.currentTimeMillis() - lastCombat.getOrDefault(caster.getUniqueId(), 0L);
        if (since < lockout) {
            caster.sendMessage(deny("not mid-performance (" + ((lockout - since + 999) / 1000)
                    + "s)"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "costume_box"));
            return;
        }

        viewingBox.add(caster.getUniqueId());
        caster.openInventory(PersonaCostumeBox.build(weapon));
        safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_BARREL_OPEN, 0.7f, 1.2f));
    }

    @EventHandler
    public void onBoxClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        // Keyed on the player, so a shift-click from their own inventory is refused just as firmly
        // as a click on the menu itself. Nothing may be moved into or out of this menu by hand.
        if (!viewingBox.contains(player.getUniqueId())) return;

        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        int index = PersonaCostumeBox.buttonIndex(event.getSlot());
        if (index < 0) return;

        ItemStack weapon = heldWeapon(player);
        if (weapon == null) {
            player.closeInventory();
            return;
        }

        guarded("costume_box", player, () -> {
            String what = PersonaCostumeBox.swap(player, weapon, index);
            player.sendMessage(Glyphs.statusLine("Costume Box", HexColors.PERSONA,
                    Component.text(what, NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(player, Sound.ITEM_ARMOR_EQUIP_GENERIC, 0.8f, 1.0f));
            // Rebuilt rather than patched: the exchange moved items on both sides, and showing a
            // stale button is how a player ends up clicking twice and undoing their own swap.
            player.openInventory(PersonaCostumeBox.build(weapon));
        });
    }

    @EventHandler
    public void onBoxDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (viewingBox.contains(player.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler
    public void onBoxClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            viewingBox.remove(player.getUniqueId());
        }
    }

    // ==============================================================================================
    //  Combat
    // ==============================================================================================

    /**
     * Everything that reads or edits outgoing damage, in one handler.
     *
     * <p>{@code setDamage(double)} rather than a {@code DamageModifier}: the modifier map is only
     * meaningful on a genuine vanilla melee event, and these hits include ability damage.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageDealt(EntityDamageByEntityEvent event) {
        if (!hexOn()) return;
        if (!(event.getDamager() instanceof Player caster)) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        UUID id = caster.getUniqueId();
        lastCombat.put(id, System.currentTimeMillis());

        if (!holdsHex(caster)) return;
        ItemStack weapon = heldWeapon(caster);
        if (weapon == null) return;

        boolean melee = event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
        PersonaMask mask = PersonaMask.read(weapon);
        long now = System.currentTimeMillis();
        double damage = event.getDamage();

        try {
            // Tragedy's half of its passive: you hit harder.
            if (mask == PersonaMask.TRAGEDY && featureOn("tragedy")) {
                damage *= 1.0 + num("tragedy", "damage-dealt-bonus", TRAGEDY_DEALT_BONUS);
            }

            // A pending armour pierce from the Silence to Tragedy transition. Modelled as flat
            // extra damage rather than as a real armour edit, because a DamageModifier on anything
            // but genuine vanilla melee is not safe to touch.
            Long pierce = pendingPierce.get(id);
            if (melee && pierce != null && now <= pierce) {
                pendingPierce.remove(id);
                damage *= 1.0 + num("transitions", "pierce", TRANSITION_PIERCE);
            }

            // A pending guaranteed crit from the Comedy to Tragedy transition.
            Long crit = pendingCrit.get(id);
            if (melee && crit != null && now <= crit) {
                pendingCrit.remove(id);
                damage *= 1.0 + num("transitions", "crit-bonus", TRANSITION_CRIT_BONUS);
            }

            // Lament: one blow, harder, and it costs you a quarter of what you dealt.
            Long lament = lamentUntil.get(id);
            boolean lamented = melee && lament != null && now <= lament && featureOn("lament");
            if (lamented) {
                lamentUntil.remove(id);
                damage *= 1.0 + num("lament", "bonus", LAMENT_BONUS);
            }

            event.setDamage(damage);

            final double dealt = damage;
            if (lamented) {
                double recoil = dealt * num("lament", "recoil-fraction", LAMENT_RECOIL);
                // Next tick: taking damage inside a damage event re-enters this handler, and the
                // recoil has to be measured against the blow that actually landed.
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (caster.isOnline() && !caster.isDead()) {
                        Combat.trueDamageSelf(caster, recoil);
                    }
                });
            }

            // Final Act's lifesteal.
            Long finalAct = finalActUntil.get(id);
            if (melee && finalAct != null && now <= finalAct && featureOn("final_act")) {
                double steal = dealt * num("final_act", "lifesteal", FINAL_ACT_LIFESTEAL);
                double max = maxHealth(caster);
                caster.setHealth(Math.min(max, caster.getHealth() + steal));
            }

            addApplause(caster, melee
                    ? integer("applause", "per-melee-hit", APPLAUSE_PER_MELEE)
                    : integer("applause", "per-ability-hit", APPLAUSE_PER_ABILITY));

            if (victim instanceof Player hit) {
                lastCombat.put(hit.getUniqueId(), now);
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Persona outgoing damage failed for " + caster.getName(), e);
        }
    }

    /** Stillness, Tragedy's other half, and the combat clock for the Costume Box. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageTaken(EntityDamageEvent event) {
        if (!hexOn()) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        UUID id = victim.getUniqueId();
        lastCombat.put(id, System.currentTimeMillis());

        try {
            // Stillness is checked whether or not the weapon is still in hand: the parry was paid
            // for when it was cast, and swapping items mid-parry should not void it.
            Long until = stillnessUntil.get(id);
            if (until != null && System.currentTimeMillis() <= until && featureOn("stillness")) {
                event.setCancelled(true);
                safeVfx(() -> {
                    HexShapes.burst(victim.getEyeLocation(), HexPalette.PERSONA, 10, 0.3, 0.02,
                            VfxLevel.CAST);
                    AbilitySounds.note(victim.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.0f, 1.9f);
                });

                if (event instanceof EntityDamageByEntityEvent byEntity
                        && byEntity.getDamager() instanceof LivingEntity attacker
                        && isMeleeCause(event.getCause())) {
                    Vector push = attacker.getLocation().toVector()
                            .subtract(victim.getLocation().toVector());
                    if (push.lengthSquared() > 1.0E-6) {
                        push = push.normalize()
                                .multiply(num("stillness", "knockback", STILLNESS_KNOCKBACK));
                        push.setY(Math.max(0.25, push.getY()));
                        attacker.setVelocity(push);
                    }
                }
                return;
            }

            if (!holdsHex(victim)) return;
            ItemStack weapon = heldWeapon(victim);
            if (weapon == null) return;

            // Tragedy's cost: you also take more.
            if (PersonaMask.read(weapon) == PersonaMask.TRAGEDY && featureOn("tragedy")) {
                event.setDamage(event.getDamage()
                        * (1.0 + num("tragedy", "damage-taken-bonus", TRAGEDY_TAKEN_BONUS)));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Persona incoming damage failed for " + victim.getName(), e);
        }
    }

    private static boolean isMeleeCause(EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
    }

    // ==============================================================================================
    //  Sweep
    // ==============================================================================================

    /**
     * One task, two cadences.
     *
     * <p>The mask display is moved every tick, because a mask that lags behind the head reads as
     * broken. Everything else (mask passives, Typecast, pruning) runs every tenth tick: none of it
     * is timing-sensitive, and running it per tick would be ten times the cost for no visible
     * difference.
     */
    private void startSweep() {
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            sweepTick++;
            boolean slow = sweepTick % 10 == 0;

            if (slow) prune();
            if (!hexOn()) {
                if (slow) masks.removeAll();
                return;
            }

            for (Player player : Bukkit.getOnlinePlayers()) {
                try {
                    if (player.getGameMode() == GameMode.SPECTATOR || !holdsHex(player)) {
                        masks.remove(player.getUniqueId());
                        if (slow) stripSilence(player);
                        continue;
                    }
                    ItemStack weapon = heldWeapon(player);
                    if (weapon == null) continue;
                    PersonaMask mask = PersonaMask.read(weapon);

                    if (featureOn("mask")) masks.update(player, mask);
                    if (slow) {
                        applyMaskPassives(player, mask);
                        checkTypecast(player, weapon);
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Persona sweep failed for " + player.getName(), e);
                }
            }
        }, 1L, 1L);
    }

    private void prune() {
        long now = System.currentTimeMillis();
        hushZones.removeIf(zone -> {
            if (zone.isActive()) return false;
            zone.stop();
            return true;
        });
        punchlineMarks.entrySet().removeIf(e -> e.getValue() < now);
        for (Iterator<UUID> it = punchlineOwners.keySet().iterator(); it.hasNext(); ) {
            if (!punchlineMarks.containsKey(it.next())) it.remove();
        }
        lamentUntil.entrySet().removeIf(e -> e.getValue() < now);
        finalActUntil.entrySet().removeIf(e -> e.getValue() < now);
        stillnessUntil.entrySet().removeIf(e -> e.getValue() < now);
        pendingCrit.entrySet().removeIf(e -> e.getValue() < now);
        pendingPierce.entrySet().removeIf(e -> e.getValue() < now);
    }

    /**
     * The held mask's passive.
     *
     * <p>Silence gets real attribute modifiers, because armour and knockback resistance have no
     * potion equivalent and a modifier can be removed exactly. Comedy gets a short Speed effect
     * refreshed rather than a permanent one removed on unequip: stripping Speed outright would also
     * strip a beacon's or a potion's, which is not this hex's to take.
     */
    private void applyMaskPassives(Player player, PersonaMask mask) {
        if (mask == PersonaMask.SILENCE && featureOn("silence")) {
            Modifiers.add(player, Attribute.ARMOR, SILENCE_ARMOUR_KEY,
                    num("silence", "armour", SILENCE_ARMOUR));
            Modifiers.add(player, Attribute.KNOCKBACK_RESISTANCE, SILENCE_KB_KEY,
                    num("silence", "knockback-resistance", SILENCE_KNOCKBACK));
            silenceApplied.add(player.getUniqueId());
        } else {
            stripSilence(player);
        }

        if (mask == PersonaMask.COMEDY && featureOn("comedy")) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 0, true, false, false));
        }
    }

    private void stripSilence(Player player) {
        if (!silenceApplied.remove(player.getUniqueId())) return;
        Modifiers.clear(player, Attribute.ARMOR, SILENCE_ARMOUR_KEY);
        Modifiers.clear(player, Attribute.KNOCKBACK_RESISTANCE, SILENCE_KB_KEY);
    }

    /** Typecast: a face worn long enough stops coming off. */
    private void checkTypecast(Player player, ItemStack weapon) {
        if (!featureOn("typecast")) return;
        if (PersonaMask.lockRemaining(weapon) > 0) return;

        long worn = PersonaMask.wornMillis(weapon);
        long threshold = (long) (num("typecast", "typecast-seconds", TYPECAST_SECONDS) * 1000L);
        long warnAt = threshold - 5_000L;

        UUID id = player.getUniqueId();
        if (worn >= warnAt && worn < threshold && typecastWarned.add(id)) {
            player.sendMessage(Glyphs.statusLine("Typecast", NamedTextColor.RED,
                    Component.text("the face is setting", NamedTextColor.GRAY)));
            return;
        }
        if (worn < threshold) return;

        long lockMs = (long) (num("typecast", "lock-seconds", TYPECAST_LOCK_SECONDS) * 1000L);
        PersonaMask.lockUntil(weapon, System.currentTimeMillis() + lockMs);
        // Rewritten so the clock restarts from the lock, not from when the mask first went on.
        // Without this the curse would re-fire the instant the lock lapsed, forever.
        PersonaMask.write(weapon, PersonaMask.read(weapon));
        typecastWarned.remove(id);

        player.sendMessage(Glyphs.statusLine("Typecast", NamedTextColor.RED,
                Component.text("you are stuck with it for " + (lockMs / 1000) + "s",
                        NamedTextColor.GRAY)));
        safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_WOOL_PLACE, 0.8f, 0.5f));
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        // The mask itself survives death, because it lives on the weapon. The windows do not: an
        // armed Lament or a live parry that outlasted its owner would fire for whoever picks up.
        UUID id = player.getUniqueId();
        lamentUntil.remove(id);
        finalActUntil.remove(id);
        stillnessUntil.remove(id);
        pendingCrit.remove(id);
        pendingPierce.remove(id);
        applause.remove(id);
        masks.remove(id);
        stripSilence(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        // The display cannot follow across worlds, so it is dropped and respawned by the sweep.
        masks.remove(event.getPlayer().getUniqueId());
    }

    private void forget(Player player) {
        UUID id = player.getUniqueId();
        stripSilence(player);
        masks.remove(id);
        applause.remove(id);
        lastSneak.remove(id);
        lastInteract.remove(id);
        lastSwitch.remove(id);
        lastCombat.remove(id);
        lamentUntil.remove(id);
        finalActUntil.remove(id);
        stillnessUntil.remove(id);
        pendingCrit.remove(id);
        pendingPierce.remove(id);
        punchlineMarks.remove(id);
        punchlineOwners.remove(id);
        typecastWarned.remove(id);
        viewingBox.remove(id);
    }

    /** Full teardown: every display gone, every modifier off, every zone stopped. */
    public void shutdown() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
        for (PersonaHushSession zone : new ArrayList<>(hushZones)) {
            zone.stop();
        }
        hushZones.clear();

        for (UUID id : new ArrayList<>(silenceApplied)) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) stripSilence(player);
        }
        silenceApplied.clear();

        masks.removeAll();
        applause.clear();
        viewingBox.clear();
        punchlineMarks.clear();
        punchlineOwners.clear();
    }
}
