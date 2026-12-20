package me.Beheld.hexedAlpha.VinculumHex;

import me.Beheld.hexedAlpha.core.AbilityFeedback;
import me.Beheld.hexedAlpha.core.AbilityGate;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Combat;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.LookUtil;
import me.Beheld.hexedAlpha.core.PactStore;
import me.Beheld.hexedAlpha.core.PassiveShare;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.event.HexAbilityCastEvent;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.core.text.Glyphs;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.world.GenericGameEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Vinculum, "The Pact": a weapon for two people, and the only hex whose state belongs to a pair.
 *
 * <p>The bond lives in {@link PactStore}, written to <b>both</b> players so it survives a restart
 * even while one of them is away. Only the holder needs the sword; the partner can be anybody, and
 * gets the whole arrangement explained to them in a clickable line of chat before agreeing to it.
 *
 * <p>Nothing works unless the bond is <b>active</b>: both online, same world, within range. That is
 * the honest cost of a duo weapon, and it is shown on the action bar as a bearing and a distance so
 * neither player has to guess.
 *
 * <p>Borrowed Passive is the reason this hex was built last. It needs an entry for every other hex
 * in the plugin, so it could only be written once they all existed.
 */
public class VinculumHexListener implements Listener {

    /** Marks a sword the Vinculum hex has been forged onto. */
    public static final NamespacedKey hasVinculumHexKey =
            new NamespacedKey("hexed", "has_vinculum_hex");

    // --- Cooldowns (ms), public so HexLore can read them ---
    public static final long SWAP_COOLDOWN_MS = 45_000;
    public static final long TRANSFUSION_COOLDOWN_MS = 40_000;
    public static final long LAST_STAND_COOLDOWN_MS = 120_000;
    public static final long HEARTH_COOLDOWN_MS = 600_000;

    // --- Bond ---
    private static final double BOND_RANGE = 8.0;
    private static final int REQUEST_SECONDS = 15;

    // --- Swap ---
    private static final int SWAP_COMBAT_LOCKOUT_SECONDS = 0;

    // --- Last Stand ---
    private static final int LAST_STAND_SECONDS = 6;

    // --- In Step ---
    private static final double IN_STEP_RANGE = 12.0;
    private static final double IN_STEP_BONUS = 0.10;

    // --- Hearth ---
    private static final int HEARTH_CHANNEL_SECONDS = 5;
    private static final double HEARTH_MOVE_ALLOWANCE = 0.5;
    private static final int HEARTH_COMBAT_LOCKOUT_SECONDS = 10;

    // --- Severed (curse) ---
    // Severed's own numbers live in VinculumSevered, which owns the stacks and their storage.

    private static final long DOUBLE_SNEAK_MS = 400;
    private static final long INTERACT_DEBOUNCE_MS = 250;

    private static VinculumHexListener instance;

    private final JavaPlugin plugin;
    private final CooldownManager cooldowns;

    /** One pending request: target id to requester id. */
    private final Map<UUID, UUID> requests = new HashMap<>();
    /** When each pending request lapses. */
    private final Map<UUID, Long> requestExpiry = new HashMap<>();
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    private final Map<UUID, Long> lastInteract = new HashMap<>();
    private final Map<UUID, Long> lastCombat = new HashMap<>();
    /**
     * When each player was last hit <b>by another player</b>, for Swap's combat lockout.
     *
     * <p>Separate from {@link #lastCombat}, which Hearth uses and which any damage feeds. A lockout
     * that fired on fall damage or a cactus would block a swap nobody was fighting over.
     */
    private final Map<UUID, Long> lastPlayerHit = new HashMap<>();
    /** Swaps whose teleports are in flight, so a second press cannot start another. */
    private final Set<UUID> swapping = new HashSet<>();
    /** Holders mid-Last-Stand, and when it ends. Keyed by the HOLDER. */
    private final Map<UUID, Long> lastStandUntil = new HashMap<>();
    /** Live Hearth channels, at most one per holder. */
    private final Map<UUID, VinculumHearthSession> hearths = new HashMap<>();
    /**
     * Players whose damage is being split right now.
     *
     * <p>The re-entrancy guard the brief calls for. Last Stand deals half the pooled damage to each
     * player, and dealing damage inside a damage handler re-enters it. Without this flag the split
     * would recurse until one of them died.
     */
    private final Set<UUID> splitting = new HashSet<>();
    /** The hex each holder is currently borrowing from, for the action bar and the handlers. */
    private final Map<UUID, String> borrowing = new HashMap<>();
    /** Mounts carrying the borrowed Hasta speed, so it comes off again. */

    private BukkitTask sweepTask;

    public VinculumHexListener(JavaPlugin plugin, CooldownManager cooldowns) {
        this.plugin = plugin;
        this.cooldowns = cooldowns;
        instance = this;
        startSweep();
    }

    public static VinculumHexListener getInstance() {
        return instance;
    }

    public static boolean isVinculumHexed(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta()
                .getPersistentDataContainer()
                .has(hasVinculumHexKey, PersistentDataType.BOOLEAN);
    }

    private static boolean holdsHex(Player player) {
        return isVinculumHexed(player.getInventory().getItemInMainHand());
    }

    private static boolean carriesHex(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && isVinculumHexed(item)) return true;
        }
        return isVinculumHexed(player.getInventory().getItemInOffHand());
    }

    // ==============================================================================================
    //  Config
    // ==============================================================================================

    private boolean hexOn() {
        HexConfig cfg = HexConfig.get();
        return cfg == null || cfg.isEnabled("vinculum");
    }

    private boolean featureOn(String ability) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return true;
        if (!cfg.isEnabled("vinculum")) return false;
        return cfg.flag("vinculum", ability, "enabled", true);
    }

    private double num(String ability, String key, double def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.number("vinculum", ability, key, def);
    }

    private int integer(String ability, String key, int def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.integer("vinculum", ability, key, def);
    }

    private long cooldownMs(String ability, long def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.cooldownMs("vinculum", ability, def);
    }

    /** A per-feature boolean other than {@code enabled}. */
    private boolean flag(String ability, String key, boolean def) {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? def : cfg.flag("vinculum", ability, key, def);
    }

    private List<String> stringList(String ability, String key, List<String> def) {
        HexConfig cfg = HexConfig.get();
        if (cfg == null) return def;
        List<String> configured = cfg.stringList("vinculum", ability, key, def);
        return configured == null || configured.isEmpty() ? def : configured;
    }

    private Component deny(String text) {
        return Glyphs.statusLine("The Pact", HexColors.VINCULUM,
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
            plugin.getLogger().warning("Vinculum VFX error (ignored): " + e.getMessage());
        }
    }

    private void guarded(String feature, Player player, Runnable body) {
        if (!AbilityGate.allowed(player, feature)) return;
        try {
            body.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum feature '" + feature + "' failed for "
                            + (player == null ? "<none>" : player.getName()), e);
        }
    }

    // ==============================================================================================
    //  The bond
    // ==============================================================================================

    /** @return the bonded partner if they are online, or {@code null}. */
    private Player partner(Player player) {
        UUID id = PactStore.partnerOf(player.getUniqueId());
        return id == null ? null : Bukkit.getPlayer(id);
    }

    /**
     * @return whether the bond is <b>active</b>: both online, and in the same world unless the
     * bond is configured to reach across dimensions
     *
     * <p><b>There is no distance term.</b> A pact is a standing agreement between two players, and
     * a range on it meant the bond quietly stopped working at the moment the pair split up, which
     * is exactly when a duo weapon should still be doing something. The action bar still reports
     * active or not, because the one remaining way to lose the bond, a partner logging off, is
     * invisible otherwise.
     *
     * <p>Two things keep their own range on purpose, and neither goes through this method:
     * <b>In Step</b>, whose 12 blocks are the point of it, and <b>Hearth</b>, which is about a
     * place rather than a partner. <b>Last Stand</b> needs only that both are online, which this
     * now grants at any distance.
     */
    private boolean bondActive(Player player) {
        Player other = partner(player);
        if (other == null || !other.isOnline()) return false;
        if (other.getWorld() == null || player.getWorld() == null) return false;
        if (other.getWorld().equals(player.getWorld())) return true;
        return flag("bond", "cross-world", true);
    }

    /** @return a short name for a world's dimension, for the bar when the partner is elsewhere. */
    private static String dimensionName(Player player) {
        try {
            if (player.getWorld() == null) return "away";
            return switch (player.getWorld().getEnvironment()) {
                case NETHER -> "Nether";
                case THE_END -> "The End";
                case NORMAL -> "Overworld";
                default -> player.getWorld().getName();
            };
        } catch (Exception ignored) {
            return "away";
        }
    }

    /**
     * The partner bearing and distance.
     *
     * <p>Server-side information about a player who has <i>agreed</i> to be tracked, which is why
     * it does not fall foul of the rule that nothing may reveal a player's position: the only
     * person who sees it is the one their partner consented to.
     */
    public Component buildPactIndicator(Player player) {
        if (player == null || !holdsHex(player) || !hexOn()) return Component.empty();

        UUID partnerId = PactStore.partnerOf(player.getUniqueId());
        if (partnerId == null) {
            return Component.text("unbound", NamedTextColor.DARK_GRAY)
                    .append(severedMarker(player));
        }

        Player other = Bukkit.getPlayer(partnerId);
        if (other == null || !other.isOnline()) {
            return Component.text("partner away", NamedTextColor.DARK_GRAY);
        }
        boolean active = bondActive(player);
        Component line;
        if (other.getWorld() == null || player.getWorld() == null
                || !other.getWorld().equals(player.getWorld())) {
            // A bearing is meaningless across dimensions, so name the dimension instead. Still the
            // partner's own consented-to position, and still only visible to them.
            line = Component.text(dimensionName(other),
                    active ? HexColors.VINCULUM : NamedTextColor.DARK_GRAY);
        } else {
            double distance = other.getLocation().distance(player.getLocation());
            line = Component.text(
                    arrowTo(player, other.getLocation()) + " " + (int) Math.round(distance) + "m",
                    active ? HexColors.VINCULUM : NamedTextColor.DARK_GRAY);
        }

        String borrowed = borrowing.get(player.getUniqueId());
        String label = VinculumBorrowed.label(borrowed);
        if (active && !label.isEmpty()) {
            line = line.append(Component.text("  " + label, NamedTextColor.AQUA));
        }
        if (lastStandUntil.containsKey(player.getUniqueId())) {
            line = line.append(Component.text("  SHARED", NamedTextColor.RED));
        }
        return line.append(severedMarker(player));
    }

    /**
     * @return the broken-chain marker, with stack count and the soonest stack's time left
     *
     * <p>Empty when the player carries no stacks, so an uncursed holder's bar is unchanged. The
     * curse outlives the bond, so this hangs off the bar whether or not a pact is standing.
     */
    private Component severedMarker(Player player) {
        try {
            int stacks = VinculumSevered.stackCount(player);
            if (stacks <= 0) return Component.empty();
            String label = VinculumSevered.soonestLabel(player);
            return Component.text("  \u26d3 " + stacks + " " + label, NamedTextColor.RED);
        } catch (Exception ignored) {
            return Component.empty();
        }
    }

    /** @return an arrow pointing from the player's facing toward a location, in eight steps. */
    private static String arrowTo(Player from, Location to) {
        double dx = to.getX() - from.getLocation().getX();
        double dz = to.getZ() - from.getLocation().getZ();
        double bearing = Math.toDegrees(Math.atan2(-dx, dz)) - from.getLocation().getYaw();
        bearing = ((bearing % 360) + 360) % 360;
        int step = (int) Math.round(bearing / 45.0) % 8;
        return switch (step) {
            case 0 -> "↑";
            case 1 -> "↗";
            case 2 -> "→";
            case 3 -> "↘";
            case 4 -> "↓";
            case 5 -> "↙";
            case 6 -> "←";
            default -> "↖";
        };
    }

    // ==============================================================================================
    //  Requesting and accepting
    // ==============================================================================================

    /** <b>Shift + right-click</b> a player offers a pact; on nothing it channels Hearth. */
    @EventHandler(ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        // An air click with an item that has no use action arrives already cancelled.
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

        double range = num("bond", "bond-range", BOND_RANGE);
        LivingEntity looked = LookUtil.rayEntity(player, range, 1.0, e -> e instanceof Player);
        if (looked instanceof Player target) {
            guarded("bond", player, () -> offerPact(player, target));
        } else {
            // Nothing targeted, so this is the long way home.
            guarded("hearth", player, () -> castHearth(player));
        }
    }

    private void offerPact(Player holder, Player target) {
        if (!featureOn("bond")) return;
        if (target.equals(holder)) return;
        if (target.getGameMode() == GameMode.SPECTATOR) return;

        if (!PactStore.canBond(holder.getUniqueId())) {
            long lock = PactStore.lockoutRemaining(holder.getUniqueId());
            holder.sendMessage(deny(lock > 0
                    ? "the pact will not take for " + ((lock + 999) / 1000) + "s"
                    : "you are already bound. Use /hexpact break first"));
            return;
        }
        if (!PactStore.canBond(target.getUniqueId())) {
            long lock = PactStore.lockoutRemaining(target.getUniqueId());
            holder.sendMessage(deny(lock > 0
                    ? target.getName() + " cannot be bound for " + ((lock + 999) / 1000) + "s"
                    : target.getName() + " is already bound to someone"));
            return;
        }

        // Trust, where the server runs it. A pact is a standing agreement to be tracked and to
        // share damage, so it sits exactly where the trust system is meant to apply.
        HexConfig cfg = HexConfig.get();
        boolean trustOn = cfg != null && cfg.general("trust-system", false);
        if (trustOn) {
            Trust trust = Trust.get();
            if (trust != null && !trust.trusts(holder, target)) {
                holder.sendMessage(deny("trust " + target.getName() + " first"));
                return;
            }
        }

        int seconds = integer("bond", "request-seconds", REQUEST_SECONDS);
        requests.put(target.getUniqueId(), holder.getUniqueId());
        requestExpiry.put(target.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);

        holder.sendMessage(Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text("offered to " + target.getName() + ", " + seconds + "s to answer",
                        NamedTextColor.GRAY)));

        // Clickable, because typing a command is a worse answer to "do you accept" than a button.
        // Both run /hexpact, which is also usable by hand for anyone who prefers it.
        target.sendMessage(Component.empty());
        target.sendMessage(Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text(holder.getName() + " offers you a pact.", NamedTextColor.GRAY)));
        target.sendMessage(Component.text("  While bound you share their fortune, and ",
                        NamedTextColor.GRAY)
                .append(Component.text("their dying", NamedTextColor.RED))
                .append(Component.text(".", NamedTextColor.GRAY)));
        target.sendMessage(Component.text("  ")
                .append(Component.text("[Accept Pact]", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.runCommand("/hexpact accept"))
                        .hoverEvent(HoverEvent.showText(
                                Component.text("Bind yourself to " + holder.getName(),
                                        NamedTextColor.GRAY))))
                .append(Component.text("   "))
                .append(Component.text("[Decline]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/hexpact decline"))
                        .hoverEvent(HoverEvent.showText(
                                Component.text("Refuse", NamedTextColor.GRAY)))));
        target.sendMessage(Component.empty());

        safeVfx(() -> {
            AbilitySounds.note(target, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.3f);
            HexShapes.beam(holder.getEyeLocation(), target.getEyeLocation(), HexPalette.VINCULUM,
                    VfxLevel.CAST);
        });
    }

    /**
     * Called by {@code /hexpact invite <player>}. The same offer, without the eight block reach.
     *
     * <p><b>The command exists because the bond no longer has a range, and offering one did.</b>
     * Shift-clicking a player you can see is the quicker way to do it and stays; this is the only
     * way for a pair who are not standing together, which is now a pair the bond fully supports.
     *
     * <p>Still the holder's ability: the sword, the Trust requirement and the fifteen second answer
     * window are all unchanged, so the command is a second door to one place rather than a looser
     * version of it.
     */
    public Component invitePact(Player holder, String targetName) {
        if (!hexOn() || !featureOn("bond")) {
            return Glyphs.statusLine("The Pact", HexColors.VINCULUM,
                    Component.text("the pact is not available", NamedTextColor.GRAY));
        }
        if (!holdsHex(holder)) {
            return deny("hold The Pact to offer one");
        }
        if (targetName == null || targetName.isBlank()) {
            return Glyphs.statusLine("The Pact", HexColors.VINCULUM,
                    Component.text("name someone: /hexpact invite <player>",
                            NamedTextColor.GRAY));
        }
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || !target.isOnline()) {
            return deny(targetName + " is not here");
        }
        if (target.equals(holder)) {
            return deny("you cannot bind yourself to yourself");
        }
        guarded("bond", holder, () -> offerPact(holder, target));
        return Component.empty();
    }

    /** @return the id of whoever offered this player a live pact, or {@code null}. */
    public UUID pendingRequestFor(UUID targetId) {
        Long until = requestExpiry.get(targetId);
        if (until == null || System.currentTimeMillis() > until) {
            requests.remove(targetId);
            requestExpiry.remove(targetId);
            return null;
        }
        return requests.get(targetId);
    }

    /** Called by {@code /hexpact accept}. Returns a message for the player either way. */
    public Component acceptPact(Player target) {
        UUID requesterId = pendingRequestFor(target.getUniqueId());
        if (requesterId == null) {
            return deny("nobody has offered you a pact");
        }
        requests.remove(target.getUniqueId());
        requestExpiry.remove(target.getUniqueId());

        Player holder = Bukkit.getPlayer(requesterId);
        if (holder == null || !holder.isOnline()) {
            return deny("they are gone");
        }
        if (!PactStore.canBond(target.getUniqueId()) || !PactStore.canBond(requesterId)) {
            return deny("one of you can no longer be bound");
        }

        PactStore.bond(requesterId, target.getUniqueId());

        safeVfx(() -> {
            HexShapes.burst(holder.getEyeLocation(), HexPalette.VINCULUM, 24, 0.5, 0.06,
                    VfxLevel.MAJOR);
            HexShapes.burst(target.getEyeLocation(), HexPalette.VINCULUM, 24, 0.5, 0.06,
                    VfxLevel.MAJOR);
            AbilitySounds.note(holder.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.5f);
            AbilitySounds.note(target.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.5f);
        });

        holder.sendMessage(Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text(target.getName() + " took it", NamedTextColor.GRAY)));
        return Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text("bound to " + holder.getName(), NamedTextColor.GRAY));
    }

    /** Called by {@code /hexpact decline}. */
    public Component declinePact(Player target) {
        UUID requesterId = pendingRequestFor(target.getUniqueId());
        requests.remove(target.getUniqueId());
        requestExpiry.remove(target.getUniqueId());
        if (requesterId == null) return deny("nothing to decline");

        Player holder = Bukkit.getPlayer(requesterId);
        if (holder != null) {
            holder.sendMessage(Glyphs.statusLine("Pact", HexColors.VINCULUM,
                    Component.text(target.getName() + " refused", NamedTextColor.GRAY)));
        }
        return deny("refused");
    }

    /** Called by {@code /hexpact break}. Both sides are told. */
    public Component breakPact(Player player) {
        UUID partnerId = PactStore.partnerOf(player.getUniqueId());
        if (partnerId == null) return deny("you are not bound to anyone");

        PactStore.breakBond(player.getUniqueId());
        endLastStand(player.getUniqueId());
        endLastStand(partnerId);
        clearBorrowed(player);

        Player other = Bukkit.getPlayer(partnerId);
        if (other != null) {
            clearBorrowed(other);
            other.sendMessage(Glyphs.statusLine("Pact", HexColors.VINCULUM,
                    Component.text(player.getName() + " let go", NamedTextColor.GRAY)));
            safeVfx(() -> AbilitySounds.note(other, Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 0.8f));
        }
        safeVfx(() -> AbilitySounds.note(player, Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 0.8f));
        return Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text("let go", NamedTextColor.GRAY));
    }

    /** Called by {@code /hexpact status}. */
    public Component pactStatus(Player player) {
        UUID partnerId = PactStore.partnerOf(player.getUniqueId());
        if (partnerId == null) {
            int stacks = VinculumSevered.stackCount(player);
            if (stacks > 0) {
                return deny("unbound, and severed " + stacks + " deep for another "
                        + VinculumSevered.soonestLabel(player));
            }
            return deny("unbound");
        }
        Player other = Bukkit.getPlayer(partnerId);
        String name = other != null ? other.getName()
                : Bukkit.getOfflinePlayer(partnerId).getName();
        if (other == null || !other.isOnline()) {
            return Glyphs.statusLine("Pact", HexColors.VINCULUM,
                    Component.text("bound to " + name + ", who is away", NamedTextColor.GRAY));
        }

        // Same world before any distance. Location#distance throws outright when the two worlds
        // differ, and a cross-world bond is now the supported case rather than an impossible one.
        String where;
        if (!bondActive(player)) {
            where = "out of reach";
        } else if (player.getWorld() != null && player.getWorld().equals(other.getWorld())) {
            where = Math.round(other.getLocation().distance(player.getLocation())) + "m away";
        } else {
            where = "in the " + dimensionName(other);
        }
        return Glyphs.statusLine("Pact", HexColors.VINCULUM,
                Component.text("bound to " + name + ", " + where, NamedTextColor.GRAY));
    }

    // ==============================================================================================
    //  Cast routing
    // ==============================================================================================

    /** <b>F</b> swaps places, <b>sneak + F</b> transfuses. */
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!holdsHex(player)) return;

        event.setCancelled(true);
        if (!hexOn()) return;

        if (player.isSneaking()) {
            guarded("transfusion", player, () -> castTransfusion(player));
        } else {
            guarded("swap", player, () -> castSwap(player));
        }
    }

    /** Double sneak calls Last Stand. */
    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) return;
        Player player = event.getPlayer();
        if (!holdsHex(player) || !hexOn()) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long window = (long) num("bond", "double-sneak-ms", DOUBLE_SNEAK_MS);

        if (now - lastSneak.getOrDefault(id, 0L) > window) {
            lastSneak.put(id, now);
            return;
        }
        lastSneak.remove(id);
        guarded("last_stand", player, () -> castLastStand(player));
    }

    /** @return the partner, or null after telling the caster why not. */
    private Player requireActiveBond(Player caster) {
        Player other = partner(caster);
        if (other == null) {
            caster.sendMessage(deny("you are bound to nobody"));
            return null;
        }
        if (!bondActive(caster)) {
            caster.sendMessage(deny("too far from " + other.getName()));
            return null;
        }
        return other;
    }

    // ==============================================================================================
    //  Swap
    // ==============================================================================================

    private void castSwap(Player caster) {
        if (!featureOn("swap")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "swap")) {
            AbilityFeedback.denyCooldown(caster, "Swap", "swap",
                    cooldowns.remainingSeconds(caster, "swap"));
            return;
        }
        Player other = requireActiveBond(caster);
        if (other == null) return;

        if (swapping.contains(caster.getUniqueId())) return;   // one already in flight

        // Any distance in the same world. Across dimensions only when the owner allows it: pulling
        // someone into or out of the Nether on a 45 second cooldown is a different ability from
        // closing a gap, so it is a separate switch rather than a longer range.
        boolean sameWorld = caster.getWorld() != null && caster.getWorld().equals(other.getWorld());
        if (!sameWorld && !flag("swap", "cross-world", false)) {
            caster.sendMessage(deny("not across worlds"));
            return;
        }

        // Optional, and off by default. It exists because a swap can pull a partner who is losing a
        // fight straight out of it, which is a stronger escape than the cooldown prices in.
        int lockout = integer("swap", "combat-lockout-seconds", SWAP_COMBAT_LOCKOUT_SECONDS);
        if (lockout > 0) {
            long since = System.currentTimeMillis()
                    - lastPlayerHit.getOrDefault(other.getUniqueId(), 0L);
            if (since < lockout * 1000L) {
                caster.sendMessage(deny("they are still in a fight"));
                return;
            }
        }

        // A vehicle or a bed holds a player in place in ways a teleport does not respect, and the
        // result is a desynced rider or a sleeper standing in the wrong world.
        if (caster.getVehicle() != null || other.getVehicle() != null) {
            caster.sendMessage(deny("not while either of you is riding"));
            return;
        }
        if (caster.isSleeping() || other.isSleeping()) {
            caster.sendMessage(deny("not while either of you is asleep"));
            return;
        }

        Location here = caster.getLocation().clone();
        Location there = other.getLocation().clone();
        if (!regionAllows(here) || !regionAllows(there)) {
            caster.sendMessage(deny("not here"));
            return;
        }

        cooldowns.start(caster, "swap", cooldownMs("swap", SWAP_COOLDOWN_MS));

        UUID casterId = caster.getUniqueId();
        UUID otherId = other.getUniqueId();
        swapping.add(casterId);
        swapping.add(otherId);

        // teleportAsync, which is what loads the far chunk. Now that the range is unlimited the
        // destination is routinely in unloaded terrain, and a plain teleport there drags the chunk
        // in on the main thread: a visible freeze for everyone, paid for by one player's swap.
        try {
            caster.teleportAsync(there).thenAcceptBoth(other.teleportAsync(here),
                    (castersWent, othersWent) -> Bukkit.getScheduler().runTask(plugin,
                            () -> finishSwap(casterId, otherId, here, there,
                                    Boolean.TRUE.equals(castersWent)
                                            && Boolean.TRUE.equals(othersWent))))
                    .exceptionally(error -> {
                        // Never leave the pair flagged as mid-swap on a failed future.
                        swapping.remove(casterId);
                        swapping.remove(otherId);
                        return null;
                    });
        } catch (Exception e) {
            swapping.remove(casterId);
            swapping.remove(otherId);
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum Swap failed for " + caster.getName(), e);
        }
    }

    /**
     * The half of Swap that runs once both teleports have landed.
     *
     * <p>Separate because the teleports are asynchronous, and everything here needs the players to
     * actually be at their new positions: the shield would be wasted on a swap that failed, and the
     * particles would fire at the wrong end of it.
     */
    private void finishSwap(UUID casterId, UUID otherId, Location here, Location there,
                            boolean landed) {
        swapping.remove(casterId);
        swapping.remove(otherId);

        Player caster = Bukkit.getPlayer(casterId);
        Player other = Bukkit.getPlayer(otherId);
        if (caster == null) return;

        if (!landed) {
            // A refused teleport is usually a cancelled event from another plugin. Give the
            // cooldown back rather than charging 45 seconds for nothing happening.
            if (cooldowns != null) cooldowns.reduce(caster, "swap", 1.0);
            caster.sendMessage(deny("the swap would not take"));
            return;
        }

        int shield = (int) (num("swap", "resistance-seconds", 1) * 20);
        caster.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, shield, 0,
                true, false, true));
        if (other != null) {
            other.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, shield, 0,
                    true, false, true));
        }

        safeVfx(() -> {
            HexShapes.burst(here, HexPalette.VINCULUM, 20, 0.5, 0.06, VfxLevel.MAJOR);
            HexShapes.burst(there, HexPalette.VINCULUM, 20, 0.5, 0.06, VfxLevel.MAJOR);
            AbilitySounds.note(here, Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.4f);
            AbilitySounds.note(there, Sound.ENTITY_ENDERMAN_TELEPORT, 0.9f, 1.4f);
        });
        String otherName = other == null ? "them" : other.getName();
        caster.sendMessage(Glyphs.statusLine("Swap", HexColors.VINCULUM,
                Component.text("traded with " + otherName, NamedTextColor.GRAY)));
        if (other != null) {
            other.sendMessage(Glyphs.statusLine("Swap", HexColors.VINCULUM,
                    Component.text(caster.getName() + " pulled you across", NamedTextColor.GRAY)));
        }
    }

    // ==============================================================================================
    //  Transfusion
    // ==============================================================================================

    /**
     * Takes your partner's blessings and wears them one level stronger.
     *
     * <p>Beneficial is decided by each effect's own vanilla
     * {@link PotionEffectType.Category}, so an effect added by a later version is classified
     * without an edit here. Harmful effects are never touched: this takes, it does not dump.
     *
     * <p><b>Levels, not amplifiers, everywhere the config and the player can see.</b> Strength II
     * is amplifier 1, and a cap written as an amplifier would read as one level lower than it is to
     * everyone except the person who wrote it. The conversion happens once, at the boundary.
     */
    private void castTransfusion(Player caster) {
        if (!featureOn("transfusion")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "transfusion")) {
            AbilityFeedback.denyCooldown(caster, "Transfusion", "transfusion",
                    cooldowns.remainingSeconds(caster, "transfusion"));
            return;
        }
        Player other = requireActiveBond(caster);
        if (other == null) return;

        boolean skipInfinite = flag("transfusion", "skip-infinite", true);
        List<String> exclude = stringList("transfusion", "exclude-effects", List.of());

        List<PotionEffect> takeable = new ArrayList<>();
        for (PotionEffect effect : new ArrayList<>(other.getActivePotionEffects())) {
            if (!isBeneficial(effect)) continue;
            // An infinite effect comes from a beacon, a passive or another hex, and would be back
            // on them within the tick. Taking it would read as the ability doing nothing.
            if (skipInfinite && effect.getDuration() == PotionEffect.INFINITE_DURATION) continue;
            if (!exclude.isEmpty() && matches(exclude, effect)) continue;
            takeable.add(effect);
        }

        if (takeable.isEmpty()) {
            caster.sendMessage(deny("your partner has nothing to give"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "transfusion"));
            return;   // no cooldown started
        }

        cooldowns.start(caster, "transfusion", cooldownMs("transfusion", TRANSFUSION_COOLDOWN_MS));

        int duration = Math.max(1, integer("transfusion", "duration-seconds", 30)) * 20;
        List<String> singleLevel = stringList("transfusion", "single-level-effects",
                DEFAULT_SINGLE_LEVEL);
        List<String> gained = new ArrayList<>();
        List<String> lost = new ArrayList<>();

        for (PotionEffect effect : takeable) {
            PotionEffectType type = effect.getType();
            int theirLevel = effect.getAmplifier() + 1;

            other.removePotionEffect(type);
            lost.add(effectLabel(type, theirLevel));

            int level;
            if (matches(singleLevel, effect)) {
                // Fire Resistance II is not a thing, so stepping it up would be a no-op dressed as
                // a reward. These move across as they are.
                level = theirLevel;
            } else {
                level = Math.max(theirLevel, levelOf(caster, type)) + 1;
            }
            level = Math.min(level, maxLevelFor(type));

            // Replaces rather than stacks: two instances of one effect is not a state Minecraft
            // keeps, and adding a weaker one over a stronger one silently does nothing.
            caster.removePotionEffect(type);
            caster.addPotionEffect(new PotionEffect(type, duration, level - 1, true, true, true));
            gained.add(effectLabel(type, level));
        }

        safeVfx(() -> {
            HexShapes.beam(other.getEyeLocation(), caster.getEyeLocation(), HexPalette.VINCULUM,
                    VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.ENTITY_ILLUSIONER_CAST_SPELL, 0.8f, 1.2f);
        });
        int seconds = duration / 20;
        caster.sendMessage(Glyphs.statusLine("Transfusion", HexColors.VINCULUM,
                Component.text(String.join(", ", gained) + "  " + seconds + "s",
                        NamedTextColor.GRAY)));
        other.sendMessage(Glyphs.statusLine("Transfusion", HexColors.VINCULUM,
                Component.text(caster.getName() + " took " + String.join(", ", lost),
                        NamedTextColor.GRAY)));
    }

    /**
     * Effects with no meaningful second level, kept as a list rather than guessed at runtime.
     *
     * <p>Nothing in the API says how many levels an effect has: {@code Fire Resistance II} is a
     * legal {@link PotionEffect} that behaves exactly like the first level. A list can be wrong and
     * corrected in config; a runtime guess is wrong silently.
     */
    private static final List<String> DEFAULT_SINGLE_LEVEL = List.of(
            "FIRE_RESISTANCE", "WATER_BREATHING", "NIGHT_VISION", "INVISIBILITY", "SLOW_FALLING");

    /** @return the holder's current level of an effect, or 0 when they do not have it. */
    private static int levelOf(Player player, PotionEffectType type) {
        try {
            PotionEffect active = player.getPotionEffect(type);
            return active == null ? 0 : active.getAmplifier() + 1;
        } catch (Exception ignored) {
            return 0;
        }
    }

    /**
     * @return the highest level this effect may be handed out at
     *
     * <p>Per-effect caps beat the default, which is why Resistance stops at IV: Resistance V is
     * total immunity to everything, and a 30 second window of it on a 40 second cooldown would be
     * the ability rather than a part of it.
     */
    private int maxLevelFor(PotionEffectType type) {
        int fallback = Math.max(1, integer("transfusion", "default-max-level", 5));
        try {
            String key = type.getKey().getKey().toUpperCase(Locale.ROOT);
            return Math.max(1, integer("transfusion", "max-level." + key, fallback));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    /** @return "Strength III", for the summaries both players read. */
    private static String effectLabel(PotionEffectType type, int level) {
        String raw = type.getKey().getKey().replace('_', ' ');
        StringBuilder name = new StringBuilder();
        for (String word : raw.split(" ")) {
            if (word.isEmpty()) continue;
            if (name.length() > 0) name.append(' ');
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return level <= 1 ? name.toString() : name + " " + roman(level);
    }

    /** @return a roman numeral for a potion level. Beyond X the number itself is clearer. */
    private static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(level);
        };
    }

    /**
     * @return whether this effect counts as a blessing worth taking
     *
     * <p>The vanilla category, with no override list. There used to be one, and it was removed with
     * the keys that fed it: an override path that config.yml no longer ships is a branch nobody can
     * reach, which is worse than not having it. {@code exclude-effects} is the supported way to
     * leave a specific effect alone, and it is read above.
     */
    private boolean isBeneficial(PotionEffect effect) {
        return effect.getType().getEffectCategory() == PotionEffectType.Category.BENEFICIAL;
    }

    private static boolean matches(List<String> names, PotionEffect effect) {
        String key = effect.getType().getKey().getKey().toUpperCase(Locale.ROOT);
        for (String name : names) {
            if (name != null && name.trim().equalsIgnoreCase(key)) return true;
        }
        return false;
    }

    // ==============================================================================================
    //  Last Stand
    // ==============================================================================================

    private void castLastStand(Player caster) {
        if (!featureOn("last_stand")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "last_stand")) {
            AbilityFeedback.denyCooldown(caster, "Last Stand", "last_stand",
                    cooldowns.remainingSeconds(caster, "last_stand"));
            return;
        }
        Player other = requireActiveBond(caster);
        if (other == null) return;

        cooldowns.start(caster, "last_stand", cooldownMs("last_stand", LAST_STAND_COOLDOWN_MS));

        long until = System.currentTimeMillis()
                + (long) (num("last_stand", "duration-seconds", LAST_STAND_SECONDS) * 1000L);
        // Recorded for BOTH, because either one taking damage triggers the split and the handler
        // has to recognise it from whichever side the blow landed on.
        lastStandUntil.put(caster.getUniqueId(), until);
        lastStandUntil.put(other.getUniqueId(), until);

        safeVfx(() -> {
            HexShapes.beam(caster.getEyeLocation(), other.getEyeLocation(), HexPalette.VINCULUM,
                    VfxLevel.MAJOR);
            AbilitySounds.note(caster.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.5f);
            AbilitySounds.note(other.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.5f);
        });
        Component line = Component.text("what one of you takes, both take half of",
                NamedTextColor.GRAY);
        caster.sendMessage(Glyphs.statusLine("Last Stand", HexColors.VINCULUM, line));
        other.sendMessage(Glyphs.statusLine("Last Stand", HexColors.VINCULUM, line));
    }

    private void endLastStand(UUID id) {
        if (id == null) return;
        lastStandUntil.remove(id);
    }

    // ==============================================================================================
    //  Hearth
    // ==============================================================================================

    private void castHearth(Player caster) {
        if (!featureOn("hearth")) return;
        if (cooldowns != null && cooldowns.isActive(caster, "hearth")) {
            AbilityFeedback.denyCooldown(caster, "Hearth", "hearth",
                    cooldowns.remainingSeconds(caster, "hearth"));
            return;
        }

        VinculumHearthSession live = hearths.get(caster.getUniqueId());
        if (live != null && live.isActive()) {
            live.cancel("you stopped");
            return;
        }

        UUID partnerId = PactStore.partnerOf(caster.getUniqueId());
        if (partnerId == null) {
            caster.sendMessage(deny("you are bound to nobody"));
            return;
        }
        Player other = Bukkit.getPlayer(partnerId);
        if (other == null || !other.isOnline()) {
            caster.sendMessage(deny("they are not here to walk to"));
            return;
        }

        long lockout = (long) (num("hearth", "combat-lockout-seconds",
                HEARTH_COMBAT_LOCKOUT_SECONDS) * 1000L);
        long since = System.currentTimeMillis() - lastCombat.getOrDefault(caster.getUniqueId(), 0L);
        if (since < lockout) {
            caster.sendMessage(deny("not with a fight this close (" + ((lockout - since + 999)
                    / 1000) + "s)"));
            safeVfx(() -> AbilitySounds.playDeny(caster, "hearth"));
            return;
        }
        if (!regionAllows(caster.getLocation())) {
            caster.sendMessage(deny("not here"));
            return;
        }

        int channel = (int) (num("hearth", "channel-seconds", HEARTH_CHANNEL_SECONDS) * 20);
        double allowance = num("hearth", "move-allowance", HEARTH_MOVE_ALLOWANCE);

        hearths.put(caster.getUniqueId(), new VinculumHearthSession(plugin, caster, channel,
                allowance, this::finishHearth, reason -> {
                    hearths.remove(caster.getUniqueId());
                    caster.sendMessage(deny("the way home closed: " + reason));
                    safeVfx(() -> AbilitySounds.note(caster, Sound.BLOCK_FIRE_EXTINGUISH,
                            0.7f, 1.0f));
                }));

        caster.sendMessage(Glyphs.statusLine("Hearth", HexColors.VINCULUM,
                Component.text("hold still", NamedTextColor.GRAY)));
    }

    private void finishHearth(Player caster) {
        hearths.remove(caster.getUniqueId());

        UUID partnerId = PactStore.partnerOf(caster.getUniqueId());
        Player other = partnerId == null ? null : Bukkit.getPlayer(partnerId);
        if (other == null || !other.isOnline()) {
            caster.sendMessage(deny("they left while you walked"));
            return;   // no cooldown spent on a journey that had nowhere to end
        }

        Location destination = other.getLocation().clone();
        if (!regionAllows(destination)) {
            caster.sendMessage(deny("you cannot arrive there"));
            return;
        }

        cooldowns.start(caster, "hearth", cooldownMs("hearth", HEARTH_COOLDOWN_MS));
        Location from = caster.getLocation().clone();
        caster.teleport(destination);

        safeVfx(() -> {
            HexShapes.burst(from, HexPalette.VINCULUM, 18, 0.5, 0.05, VfxLevel.CAST);
            HexShapes.burst(destination, HexPalette.VINCULUM, 24, 0.5, 0.06, VfxLevel.MAJOR);
            AbilitySounds.note(destination, Sound.BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.8f, 1.2f);
        });
        caster.sendMessage(Glyphs.statusLine("Hearth", HexColors.VINCULUM,
                Component.text("home", NamedTextColor.GRAY)));
        other.sendMessage(Glyphs.statusLine("Hearth", HexColors.VINCULUM,
                Component.text(caster.getName() + " found you", NamedTextColor.GRAY)));
    }

    // ==============================================================================================
    //  Damage: Last Stand, In Step, the borrowed reactive passives
    // ==============================================================================================

    /**
     * Last Stand's split, and the Hearth interrupt.
     *
     * <p>Runs at {@code HIGHEST} so every other hex's edits to the damage have already landed: the
     * number being halved should be the damage that would actually have been taken.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageTaken(EntityDamageEvent event) {
        if (!hexOn()) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        UUID id = victim.getUniqueId();
        long now = System.currentTimeMillis();
        lastCombat.put(id, now);
        // Player-dealt damage only, for Swap's optional combat lockout. Recorded here rather than
        // in onDamageDealt so that a hit which another plugin cancels later still counts: being
        // shot at is being in a fight.
        if (event instanceof EntityDamageByEntityEvent byEntity
                && byEntity.getDamager() instanceof Player) {
            lastPlayerHit.put(id, now);
        }

        // Any damage at all ends a Hearth channel. Checked before anything else, so a blow that is
        // then halved still interrupts.
        VinculumHearthSession channel = hearths.get(id);
        if (channel != null && channel.isActive()) {
            channel.cancel("you were hit");
            hearths.remove(id);
        }

        try {
            if (!featureOn("last_stand")) return;
            Long until = lastStandUntil.get(id);
            if (until == null) return;
            if (System.currentTimeMillis() > until) {
                endLastStand(id);
                return;
            }
            // The re-entrancy guard. Half the damage is dealt to each player below, and dealing
            // damage re-enters this handler; without the flag the split would recurse.
            if (splitting.contains(id)) return;

            UUID partnerId = PactStore.partnerOf(id);
            Player other = partnerId == null ? null : Bukkit.getPlayer(partnerId);
            if (other == null || !other.isOnline() || !bondActive(victim)) {
                // Out of range or gone: the pool has nobody to share with, so it ends rather than
                // silently halving the victim's damage for free.
                endLastStand(id);
                if (partnerId != null) endLastStand(partnerId);
                return;
            }
            if (splitting.contains(partnerId)) return;

            double pooled = event.getFinalDamage();
            if (pooled <= 0) return;
            double half = pooled / 2.0;

            event.setCancelled(true);
            splitting.add(id);
            splitting.add(partnerId);
            try {
                Combat.trueDamageSelf(victim, half);
                Combat.trueDamageSelf(other, half);
            } finally {
                splitting.remove(id);
                splitting.remove(partnerId);
            }

            safeVfx(() -> {
                HexShapes.beam(victim.getEyeLocation(), other.getEyeLocation(),
                        HexPalette.VINCULUM, VfxLevel.CAST);
                AbilitySounds.note(other, Sound.ENTITY_PLAYER_HURT, 0.5f, 1.2f);
            });
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum Last Stand split failed for " + victim.getName(), e);
        }
    }

    /** In Step, the mutual bonus, and the borrowed on-hit entries. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageDealt(EntityDamageByEntityEvent event) {
        if (!hexOn()) return;
        if (!(event.getDamager() instanceof Player caster)) return;
        if (!(event.getEntity() instanceof LivingEntity victim)) return;

        lastCombat.put(caster.getUniqueId(), System.currentTimeMillis());
        if (!holdsHex(caster)) return;

        try {
            double damage = event.getDamage();
            boolean melee = event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;

            // In Step keeps its own range on purpose: it is the one part of the kit that is about
            // standing together. The same-world test is not redundant with the range test, because
            // distanceSquared THROWS across worlds and the bond now spans them.
            Player other = partner(caster);
            if (featureOn("in_step") && other != null && bondActive(caster)
                    && caster.getWorld() != null && caster.getWorld().equals(other.getWorld())) {
                double range = num("in_step", "in-step-range", IN_STEP_RANGE);
                if (other.getLocation().distanceSquared(caster.getLocation()) <= range * range) {
                    damage *= 1.0 + num("in_step", "bonus", IN_STEP_BONUS);
                }
            }

            // The ONE borrowed entry that is not a shared passive, and the reason it cannot be:
            // Vinculum's own passives are never borrowable, so a pair who both hold it would
            // otherwise borrow nothing at all. This is what they get instead.
            if ("vinculum".equalsIgnoreCase(borrowing.get(caster.getUniqueId()))) {
                damage *= 1.0 + num("borrowed", "vinculum-damage", 0.05);
            }

            event.setDamage(damage);
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum outgoing damage failed for " + caster.getName(), e);
        }
    }

    /**
     * @return whether this is an undead mob.
     *
     * <p>Asked of the vanilla {@code minecraft:undead} entity-type tag rather than of a hand-kept
     * list, so a mob added by a later version is covered without an edit. Deliberately NOT
     * {@code LivingEntity#getCategory()}, which is deprecated and marked for removal.
     */
    private static boolean isUndead(LivingEntity entity) {
        try {
            return Tag.ENTITY_TYPES_UNDEAD.isTagged(entity.getType());
        } catch (Exception ignored) {
            // Tag unavailable on this server build. A missed ignition is not worth throwing for.
            return false;
        }
    }


    // ==============================================================================================
    //  Severed
    // ==============================================================================================

    /**
     * The curse: when your partner dies, part of you goes with them for half an hour.
     *
     * <p><b>The bond survives.</b> The old Severed broke the pact and barred both players from
     * forming another for five minutes, which meant the cost of a partner dying was mostly
     * administrative: re-bonding. Now the pact holds and the survivor carries a heart less, which
     * is a cost they keep playing with rather than one they wait out.
     *
     * <p>Stacks and their storage belong to {@link VinculumSevered}. This method only decides that
     * a death counts and tells the player.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player dead = event.getEntity();
        UUID deadId = dead.getUniqueId();

        endLastStand(deadId);
        VinculumHearthSession channel = hearths.remove(deadId);
        if (channel != null) channel.stop();
        clearBorrowed(dead);
        // The survivor stops borrowing from a corpse the moment it drops its weapon.
        UUID deadPartner = PactStore.partnerOf(deadId);
        if (deadPartner != null) {
            Player survivorOfDeath = Bukkit.getPlayer(deadPartner);
            if (survivorOfDeath != null) clearBorrowed(survivorOfDeath);
        }

        if (!hexOn()) return;
        UUID partnerId = PactStore.partnerOf(deadId);
        if (partnerId == null) return;

        endLastStand(partnerId);
        if (!featureOn("severed")) return;

        Player survivor = Bukkit.getPlayer(partnerId);
        if (survivor == null || !survivor.isOnline()) {
            // Nothing is lost by the survivor being away: the curse is theirs to carry, and an
            // offline player's data cannot be written. It is not applied retroactively, which is
            // the one deliberate hole in it, and is noted in the test log.
            return;
        }

        // Any cause, any distance, as long as the bond was standing. The curse applies whether or
        // not the survivor is holding Vinculum right now: they were the bonded holder when it
        // happened, and putting the sword away afterwards is not a way out of it.
        try {
            int stacks = VinculumSevered.addStack(survivor);
            if (stacks <= 0) return;

            double hearts = num("severed", "hearts-per-stack", 1.0) * stacks;
            int minutes = integer("severed", "duration-minutes", 30);

            safeVfx(() -> {
                HexShapes.burst(survivor.getEyeLocation(), HexPalette.VINCULUM, 26, 0.6, 0.08,
                        VfxLevel.MAJOR);
                AbilitySounds.note(survivor.getLocation(), Sound.ENTITY_WITHER_DEATH, 0.5f, 1.6f);
            });
            survivor.sendMessage(Glyphs.statusLine("Severed", NamedTextColor.RED,
                    Component.text(dead.getName() + " is gone. It took the difference out of you.",
                            NamedTextColor.GRAY)));
            survivor.sendMessage(Component.text("  -" + trimNumber(hearts) + " max hearts for "
                            + minutes + " minutes", NamedTextColor.RED)
                    .append(Component.text(stacks > 1 ? "  (" + stacks + " stacks)" : "",
                            NamedTextColor.DARK_GRAY)));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum Severed failed for " + survivor.getName(), e);
        }
    }

    /** @return "1" rather than "1.0", so a whole number of hearts reads as one. */
    private static String trimNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 1.0E-9) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format("%.1f", value);
    }

    // ==============================================================================================
    //  Sweep: borrowed passives, expiry, pruning
    // ==============================================================================================

    private void startSweep() {
        sweepTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            prune(now);

            for (Player player : Bukkit.getOnlinePlayers()) {
                try {
                    // Severed runs for everyone, holder or not. The curse outlives the weapon: a
                    // survivor who sheathes the sword still owes the hearts.
                    VinculumSevered.refresh(player);

                    if (!hexOn() || !holdsHex(player)
                            || player.getGameMode() == GameMode.SPECTATOR) {
                        clearBorrowed(player);
                        continue;
                    }
                    refreshBorrowed(player);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING,
                            "Vinculum sweep failed for " + player.getName(), e);
                }
            }
        }, 20L, Math.max(1L, sweepTicks()));
    }

    /** @return the safety-net sweep interval. Events do the real work; this catches what they miss. */
    private long sweepTicks() {
        HexConfig cfg = HexConfig.get();
        return cfg == null ? 20L
                : cfg.integer("vinculum", "borrowed", "reevaluate-ticks", 20);
    }

    private void prune(long now) {
        requestExpiry.entrySet().removeIf(e -> {
            if (e.getValue() >= now) return false;
            requests.remove(e.getKey());
            return true;
        });
        lastStandUntil.entrySet().removeIf(e -> e.getValue() < now);
        hearths.entrySet().removeIf(e -> !e.getValue().isActive());

    }

    /**
     * Works out which hex the holder is borrowing and records it in {@link PassiveShare}.
     *
     * <p>The sweep is a safety net, not the mechanism. Anything that can change the answer, a
     * partner swapping weapon, either side joining or leaving, a death, a world change, calls this
     * at once: a passive table that updated on a twenty tick timer would leave a borrower with the
     * wrong hex's passives for up to a second, which is long enough to matter in a fight.
     *
     * <p><b>Vinculum is never borrowable.</b> Two bonded Vinculum holders would otherwise each read
     * the other as a source, and In Step would resolve twice. They get the mirrored damage bonus in
     * the damage handler instead.
     */
    private void refreshBorrowed(Player holder) {
        if (!featureOn("borrowed") || !bondActive(holder)) {
            clearBorrowed(holder);
            return;
        }
        Player other = partner(holder);
        if (other == null) {
            clearBorrowed(holder);
            return;
        }

        String partnerHex = heldHexIdOf(other);
        if (partnerHex == null) {
            clearBorrowed(holder);
            return;
        }

        // Recorded either way, because the action bar names what the partner is holding even when
        // it is a hex with nothing to give, and "mirrored" is the honest label for Vinculum.
        borrowing.put(holder.getUniqueId(), partnerHex);
        if ("vinculum".equalsIgnoreCase(partnerHex)) {
            PassiveShare.clearBorrowed(holder.getUniqueId());
        } else {
            PassiveShare.setBorrowed(holder.getUniqueId(), partnerHex);
        }
    }

    /**
     * Re-evaluates both sides of a pact at once.
     *
     * <p>Both, because the two are symmetrical: whatever changed for one of them changed what the
     * other borrows. Called from every event that can alter the answer.
     */
    private void reevaluateBond(Player player) {
        if (player == null) return;
        try {
            Player other = partner(player);
            if (holdsHex(player)) {
                refreshBorrowed(player);
            } else {
                clearBorrowed(player);
            }
            if (other != null && other.isOnline()) {
                if (holdsHex(other)) {
                    refreshBorrowed(other);
                } else {
                    clearBorrowed(other);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum borrow re-evaluation failed for " + player.getName(), e);
        }
    }

    /**
     * Fires when either partner changes weapon, which is the main way a borrow changes hex.
     *
     * <p><b>Runs a tick later on purpose.</b> {@code PlayerItemHeldEvent} is delivered before the
     * slot actually changes, so reading the main hand inside it returns the item being put away.
     */
    @EventHandler
    public void onItemHeld(org.bukkit.event.player.PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        if (PactStore.partnerOf(player.getUniqueId()) == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) reevaluateBond(player);
        });
    }

    /** @return the id of the hex this player is wielding, or {@code null}. */
    private String heldHexIdOf(Player player) {
        try {
            var registry = me.Beheld.hexedAlpha.HexedAlpha.getInstance().getHexRegistry();
            if (registry == null) return null;
            var hex = registry.heldBy(player);
            return hex == null ? null : hex.id();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Ends a borrow.
     *
     * <p>Dropping the {@link PassiveShare} record is all that is needed to take the passives away:
     * each hex's own passive pass reads the gate and strips what it applied, by the same path it
     * uses when a holder puts the weapon down. Reversing twenty hexes' worth of modifiers from here
     * would mean this class knowing what every one of them does.
     */
    private void clearBorrowed(Player player) {
        if (player == null) return;
        borrowing.remove(player.getUniqueId());
        PassiveShare.clearBorrowed(player.getUniqueId());
        VinculumBorrowed.clearAttributes(player);
    }

    // ==============================================================================================
    //  Cleanup
    // ==============================================================================================

    /**
     * Re-applies Severed on join, before the sweep can age it.
     *
     * <p>Ordering matters: the sweep advances each stack by the time since it was last written, and
     * after a login that span includes the whole logout. {@link VinculumSevered#onJoin} discards
     * it, which is what makes {@code count-offline: false} mean anything.
     */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        try {
            VinculumSevered.onJoin(event.getPlayer());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                    "Vinculum Severed join failed for " + event.getPlayer().getName(), e);
        }
        // A join changes what the PARTNER borrows as much as what the joiner does, and the bond is
        // loaded by then, so both sides are settled here rather than a second later by the sweep.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (event.getPlayer().isOnline()) reevaluateBond(event.getPlayer());
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();

        // The BOND survives a quit on purpose: that is the whole reason it is persisted. Everything
        // transient around it does not.
        VinculumHearthSession channel = hearths.remove(id);
        if (channel != null) channel.stop();
        endLastStand(id);
        UUID partnerId = PactStore.partnerOf(id);
        if (partnerId != null) endLastStand(partnerId);

        requests.remove(id);
        requestExpiry.remove(id);
        requests.values().removeIf(id::equals);
        lastSneak.remove(id);
        lastInteract.remove(id);
        lastCombat.remove(id);
        lastPlayerHit.remove(id);
        swapping.remove(id);
        clearBorrowed(player);
        // The partner loses what they were borrowing from this player, immediately.
        if (partnerId != null) {
            Player other = Bukkit.getPlayer(partnerId);
            if (other != null && other.isOnline()) clearBorrowed(other);
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        // A world change can make the bond inactive, or active again, depending on cross-world.
        // Settled at once rather than left to the sweep.
        reevaluateBond(player);
        VinculumHearthSession channel = hearths.remove(player.getUniqueId());
        if (channel != null) channel.cancel("you left the world");
        endLastStand(player.getUniqueId());
    }

    /** Full teardown: every channel stopped, every borrowed modifier off, the mirror cleared. */
    public void shutdown() {
        if (sweepTask != null) {
            sweepTask.cancel();
            sweepTask = null;
        }
        for (VinculumHearthSession channel : new ArrayList<>(hearths.values())) {
            channel.stop();
        }
        hearths.clear();

        for (UUID id : new ArrayList<>(borrowing.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) VinculumBorrowed.clearAttributes(player);
        }
        borrowing.clear();
        PassiveShare.clearAll();

        // The modifier, not the stacks: the curse is meant to survive a restart, so only its
        // live attribute comes off. It is re-applied for everyone on join.
        for (Player player : Bukkit.getOnlinePlayers()) {
            VinculumSevered.clear(player);
        }

        requests.clear();
        requestExpiry.clear();
        lastStandUntil.clear();
        splitting.clear();
        lastCombat.clear();
        lastPlayerHit.clear();
        swapping.clear();
    }
}
