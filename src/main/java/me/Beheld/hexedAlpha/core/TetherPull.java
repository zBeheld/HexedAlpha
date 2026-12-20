package me.Beheld.hexedAlpha.core;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Pulls a player to a point: a ballistic launch for the shape, then a per-tick reel that fights
 * drag the rest of the way.
 *
 * <p><b>Why both halves are necessary.</b> A single {@code setVelocity} from a textbook ballistic
 * solve does not get anyone anywhere, because that formula assumes a vacuum and Minecraft applies
 * 0.91x horizontal drag every airborne tick. A pure impulse is down to 39% of its speed after ten
 * ticks and 15% after twenty, so a long leap lands less than two thirds of the way. The launch sets
 * the <i>shape</i> of the flight and the reel pays for the distance.
 *
 * <p>This is Aranea's Grappler algorithm, constants and all.
 *
 * <p><b>Nothing calls this today.</b> It was extracted for Hasta's Vault, which was then cut when
 * the hex was simplified to three abilities. It is kept on purpose: the constants below were
 * measured against a live server and are not recoverable by reading code, so this is the
 * algorithm's one documented home. Aranea still has its own inline copy and is the obvious
 * candidate to migrate here, which is now a small and testable change rather than archaeology.
 *
 * <p>If a future hex needs "pull a player to a point", start here rather than writing a
 * ballistic solve: a single impulse does not work, and the reasons are documented below.
 */
public final class TetherPull {

    /**
     * Player gravity, in blocks per tick squared.
     *
     * <p>Not {@code 0.115}. That figure appears in most Bukkit "calculateVelocity" snippets and is
     * the <i>thrown potion</i> constant; using it for a player overshoots the arc badly at range.
     */
    private static final double PLAYER_GRAVITY = 0.08;

    /** Live pulls, so a second pull on one player can never leave two tasks fighting over them. */
    private static final java.util.Map<UUID, BukkitTask> ACTIVE = new java.util.HashMap<>();

    private TetherPull() {
    }

    /**
     * How hard to pull, and when to give up.
     *
     * <p>Every default here was measured rather than guessed:
     *
     * <ul>
     *   <li>{@code accel} must exceed what drag removes each tick, or the pull simply stalls.</li>
     *   <li>{@code gravityHold} exists because {@code maxSpeed} caps <i>total</i> velocity: as
     *       horizontal speed builds, the cap squeezes the vertical component out and gravity wins.
     *       Without it a 60-block pull touched down at 63% of the way and a 40-block one at 89%,
     *       with the ground itself as the obstruction long before any terrain.</li>
     *   <li>{@code gravityHoldRange} scales that hold down at short range. At full strength a
     *       5-block pull sailed past its target and landed at 155% of the distance.</li>
     *   <li>{@code pullTicks} is a <b>ceiling, not a duration</b> — every pull ends on arrival, so
     *       it only bounds the worst case. 50 completed a 60-block pull at tick 48; 60 leaves room
     *       for clipping a block corner, turning mid-flight, or a spike of latency.</li>
     *   <li>{@code arriveDistance} stops short of the block on purpose. Keep pushing into it and
     *       the player stutters against the face instead of arriving.</li>
     * </ul>
     *
     * @param arcStrength      multiplier on distance, <b>not</b> a block height
     * @param stallEpsilon     progress smaller than this in one tick counts as none at all
     */
    public record Settings(double arcStrength, double minArc, double maxArc, double accel,
                           double maxSpeed, int pullTicks, double arriveDistance,
                           double gravityHold, double gravityHoldRange, int stallTicks,
                           double stallEpsilon) {

        /** The Grappler's shipped tuning, which is the only tuning that has ever been measured. */
        public static Settings defaults() {
            return new Settings(0.25, 2.0, 12.0, 0.28, 1.9, 60, 2.0, 0.08, 40.0, 6, 0.05);
        }
    }

    /** A live pull, so the caller can end it on death, quit, world change or disable. */
    public static final class Handle {
        private final UUID playerId;

        private Handle(UUID playerId) {
            this.playerId = playerId;
        }

        public boolean isActive() {
            return ACTIVE.containsKey(playerId);
        }

        /** Ends the pull. Idempotent. The player keeps whatever velocity they had. */
        public void cancel() {
            stop(playerId);
        }
    }

    /**
     * Launches {@code player} toward {@code target} and reels them in.
     *
     * @param onTick called each tick of the reel, for a rope or a trail. Never for gameplay: the
     *               pull is gameplay and lives here, where no VFX budget can drop it.
     * @param onEnd  called once however the pull ends, including on arrival and on a stall
     * @return a handle, or {@code null} if the pull could not start
     */
    public static Handle pull(Plugin plugin, Player player, Location target, Settings settings,
                              BiConsumer<Player, Location> onTick, Runnable onEnd) {
        if (plugin == null || player == null || target == null || target.getWorld() == null) {
            return null;
        }
        if (!target.getWorld().equals(player.getWorld())) return null;

        UUID id = player.getUniqueId();
        // Chaining a second pull must not leave two tasks fighting over one player's velocity.
        stop(id);

        Location anchor = target.clone();
        double distance = anchor.toVector().subtract(player.getLocation().toVector()).length();

        // Arc scales with distance, so a short pull stays flat and a long one climbs.
        double arc = Math.min(settings.maxArc(),
                Math.max(settings.minArc(), distance * settings.arcStrength()));
        Vector launch = ballisticLaunch(player.getLocation(), anchor, arc);
        if (finite(launch)) player.setVelocity(launch);

        startReel(plugin, player, anchor, distance, settings, onTick, onEnd);
        return new Handle(id);
    }

    /**
     * A launch velocity that arcs from {@code from} to {@code to}, climbing by {@code arcStrength}.
     *
     * <p>{@code arcStrength} is a <b>vacuum-model</b> height, not the height the player will
     * actually reach: drag removes roughly 60% of it on the way up, so a strength of 12 peaks near
     * 6 blocks.
     *
     * <p><b>Both degenerate branches are load-bearing.</b> The solve divides by the horizontal
     * distance and square-roots a discriminant: a straight-up pull has no horizontal solution at
     * all, and an unsolvable arc yields {@code NaN}. Either would reach {@code setVelocity} as an
     * undefined velocity and throw the player to an undefined position.
     */
    public static Vector ballisticLaunch(Location from, Location to, double arcStrength) {
        double endGain = to.getY() - from.getY();
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double horizDist = Math.sqrt(dx * dx + dz * dz);

        if (horizDist < 1.0E-4) {
            // Straight up (or straight down): there is no horizontal component to solve for.
            return new Vector(0, Math.sqrt(Math.max(0.1, endGain) * PLAYER_GRAVITY * 2.0), 0);
        }

        double peakStrength = Math.max(arcStrength, endGain + arcStrength);
        double a = -horizDist * horizDist / (4 * peakStrength);
        double b = horizDist;
        double c = -endGain;
        double disc = b * b - 4 * a * c;
        if (disc < 0 || a == 0) {
            // No real arc reaches the anchor. A flat shove is a poor pull but a defined one, and
            // the per-tick reel will still drag the player most of the way there.
            return flatShove(from, to);
        }

        double slope = -b / (2 * a) - Math.sqrt(disc) / (2 * a);
        if (slope == 0 || !Double.isFinite(slope)) return flatShove(from, to);

        // sqrt(2*g*h), not sqrt(g*h). Reaching height h under gravity g needs the factor of two;
        // the one-factor form is a common transcription of this formula and launches low by
        // sqrt(2), which is not merely cosmetic. A flattened arc clips terrain between the player
        // and the anchor, and the reel then grinds them into it instead of failing.
        double vy = Math.sqrt(2.0 * peakStrength * PLAYER_GRAVITY);
        double vh = vy / slope;
        return new Vector(vh * dx / horizDist, vy, vh * dz / horizDist);
    }

    private static Vector flatShove(Location from, Location to) {
        Vector away = to.toVector().subtract(from.toVector());
        if (away.lengthSquared() < 1.0E-6) return new Vector(0, 0.5, 0);
        return away.normalize().multiply(1.2).setY(0.5);
    }

    /**
     * Fights the drag for the rest of the flight.
     *
     * <p><b>Adds</b> acceleration to the player's current velocity rather than replacing it.
     * Replacing it would overwrite the ballistic arc every tick and flatten the whole thing back
     * into a dragged shove; adding preserves the arc and tops it up against the 0.91x that
     * Minecraft takes out each tick.
     */
    private static void startReel(Plugin plugin, Player player, Location anchor,
                                  double launchDistance, Settings settings,
                                  BiConsumer<Player, Location> onTick, Runnable onEnd) {
        UUID id = player.getUniqueId();

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int ticks;
            /** Distance to the anchor last tick, for the stall detector. */
            double lastRemaining = Double.MAX_VALUE;
            int stalled;

            @Override
            public void run() {
                try {
                    Player p = Bukkit.getPlayer(id);
                    if (p == null || !p.isOnline() || p.isDead()
                            || anchor.getWorld() == null
                            || !p.getWorld().equals(anchor.getWorld())
                            || ticks++ >= settings.pullTicks()) {
                        finish();
                        return;
                    }

                    Vector toAnchor = anchor.toVector().subtract(p.getLocation().toVector());
                    double remaining = toAnchor.length();
                    if (remaining <= settings.arriveDistance()) {
                        finish();
                        return;
                    }

                    // Stall detection. A pull that keeps accelerating into a wall grinds the player
                    // against it for the rest of pullTicks; letting go instead is the graceful
                    // failure. Cancelling leaves their velocity alone, so they carry their momentum
                    // away rather than stopping dead.
                    if (remaining > lastRemaining - settings.stallEpsilon()) {
                        if (++stalled >= settings.stallTicks()) {
                            finish();
                            return;
                        }
                    } else {
                        stalled = 0;
                    }
                    lastRemaining = remaining;

                    Vector velocity = p.getVelocity()
                            .add(toAnchor.normalize().multiply(settings.accel()));

                    // Hold the arc up against gravity, scaled by how far this pull was aimed.
                    // Applied BEFORE the cap, so a hold that would exceed maxSpeed is trimmed with
                    // everything else rather than sneaking past it.
                    double holdRange = Math.max(1.0, settings.gravityHoldRange());
                    double hold = settings.gravityHold()
                            * Math.min(1.0, launchDistance / holdRange);
                    velocity.setY(velocity.getY() + hold);

                    if (velocity.length() > settings.maxSpeed()) {
                        velocity = velocity.normalize().multiply(settings.maxSpeed());
                    }
                    if (finite(velocity)) p.setVelocity(velocity);

                    if (onTick != null) {
                        try {
                            onTick.accept(p, anchor);
                        } catch (Exception ignored) {
                            // A rope that cannot draw itself must not end the flight.
                        }
                    }
                } catch (Exception e) {
                    // A throwing repeating task would otherwise keep throwing every tick forever.
                    finish();
                    plugin.getLogger().log(Level.WARNING, "TetherPull reel failed", e);
                }
            }

            private void finish() {
                stop(id);
                if (onEnd == null) return;
                try {
                    onEnd.run();
                } catch (Exception ignored) {
                    // The pull is already over; a failing callback cannot un-end it.
                }
            }
        }, 1L, 1L);

        ACTIVE.put(id, task);
    }

    /** Ends a pull, however it ended. Idempotent, and the only place a reel task is cancelled. */
    private static void stop(UUID id) {
        BukkitTask task = ACTIVE.remove(id);
        if (task != null) task.cancel();
    }

    /** Ends any pull on this player. For a listener's quit, death and world-change handlers. */
    public static void cancel(UUID id) {
        stop(id);
    }

    /** Ends every live pull. For plugin disable, so no task survives a reload. */
    public static void cancelAll() {
        for (UUID id : new java.util.ArrayList<>(ACTIVE.keySet())) {
            stop(id);
        }
    }

    /** @return whether every component is a real number, so a bad solve never reaches setVelocity. */
    private static boolean finite(Vector v) {
        return Double.isFinite(v.getX()) && Double.isFinite(v.getY()) && Double.isFinite(v.getZ());
    }
}
