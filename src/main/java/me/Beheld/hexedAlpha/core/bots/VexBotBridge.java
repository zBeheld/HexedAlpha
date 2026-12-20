package me.Beheld.hexedAlpha.core.bots;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.List;
import java.util.logging.Logger;

/**
 * The only place in HexedAlpha that knows VexBot exists.
 *
 * <p><b>Everything here is reflection, and that is not laziness.</b> {@code vexbot.api.VexBotApi}
 * takes Minecraft server types: a {@code MinecraftServer} and a {@code Vec3}. This project builds
 * against plain {@code paper-api} with no {@code paperweight-userdev}, so those classes are not on
 * the compile classpath at all and a direct call would not compile. Adding NMS to the whole project
 * to reach one optional plugin would be a large, permanent cost for one ability.
 *
 * <p>Paper 1.21.11 runs Mojang-mapped at runtime, so the names resolved here are stable. Every
 * handle is resolved once, on the first call, and a failure to resolve any of them disables the
 * bridge permanently rather than throwing once per cast.
 *
 * <p><b>It is also the isolation boundary.</b> Nothing outside this package may name a VexBot class,
 * so a version that renames or removes something can only ever make {@link #available()} false. Both
 * {@link ReflectiveOperationException} and {@link LinkageError} are caught, because a changed method
 * signature surfaces as the latter and would otherwise reach the server's event loop.
 *
 * <p><b>Known limitation, stated rather than hidden:</b> this was written without the VexBot jar
 * present, so the method names and signatures come from the documented API and have not been run
 * against it. {@link #available()} is false on a server without VexBot, which is every server until
 * the jar is installed, and the Doppelganger falls back to its built-in clone. The first install
 * should check the server log for the one line this logs on failure.
 */
public final class VexBotBridge {

    private static final String API = "vexbot.api.VexBotApi";

    /**
     * TRUE once the API has resolved, and never anything else.
     *
     * <p><b>A "no" is deliberately not cached here.</b> {@code available()} used to cache whatever it
     * first answered, and it is called during {@code onEnable}, so on a server where HexedAlpha
     * enabled before VexBot the bridge was written off as unusable for the whole run. VexBot is now
     * a {@code softdepend} so that ordering is the normal case rather than the accident, but load
     * order is not something a plugin should have to be lucky about: the miss is simply not
     * remembered, and the next call asks again.
     */
    private static Boolean usable;
    /**
     * Set once the answer can no longer change for this run.
     *
     * <p>Two different things used to share one {@code false}: "VexBot has not enabled yet", which
     * is temporary, and "VexBot is here and its API did not resolve", which is permanent. Only the
     * second may be remembered, or a load-order miss becomes indistinguishable from a broken API.
     */
    private static boolean settled;
    private static Method spawnBot;
    private static Method despawnBot;
    private static Method huntMethod;
    private static Method lookAtMethod;
    private static Method clearLookAtMethod;
    private static Method isBotMethod;
    private static Method listBotsMethod;
    private static java.lang.reflect.Constructor<?> vec3;

    private VexBotBridge() {
    }

    // ==============================================================================================
    //  Capability
    // ==============================================================================================

    /**
     * @return whether VexBot is installed and its API resolved
     *
     * <p>Cheap to call repeatedly: a yes is resolved once, and a no costs one plugin-manager lookup.
     * See {@link #usable} for why the no is not cached.
     */
    public static boolean available() {
        if (Boolean.TRUE.equals(usable)) return true;
        if (settled) return false;
        // Not cached: this may only mean VexBot has not finished enabling yet.
        if (!Bukkit.getPluginManager().isPluginEnabled("VexBot")) return false;
        if (resolve()) {
            usable = true;
            return true;
        }
        // Installed, and did not resolve. Asking again will not change that.
        settled = true;
        return false;
    }

    private static boolean resolve() {
        Logger log = Bukkit.getLogger();
        try {
            Class<?> api = Class.forName(API);
            Class<?> serverClass = minecraftServer().getClass();
            Class<?> vec3Class = Class.forName("net.minecraft.world.phys.Vec3");

            // Resolved against the server's own class rather than a named parameter type, because
            // CraftServer#getServer returns the concrete server and the API declares the base class.
            spawnBot = find(api, "spawnBot", 5);
            despawnBot = find(api, "despawnBot", 2);
            huntMethod = find(api, "hunt", 2);
            lookAtMethod = find(api, "lookAt", 2);
            clearLookAtMethod = find(api, "clearLookAt", 1);
            isBotMethod = find(api, "isBot", 2);
            listBotsMethod = find(api, "listBots", 0);
            vec3 = vec3Class.getConstructor(double.class, double.class, double.class);

            boolean ok = spawnBot != null && despawnBot != null && huntMethod != null
                    && serverClass != null;
            if (!ok) {
                log.info("[HexedAlpha] VexBot is installed but its API did not resolve; "
                        + "Doppelganger will use the built-in clone.");
            }
            return ok;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            log.info("[HexedAlpha] VexBot not usable (" + e.getClass().getSimpleName() + ": "
                    + e.getMessage() + "); Doppelganger will use the built-in clone.");
            return false;
        }
    }

    /** @return the first method of this name with the right arity, or {@code null}. */
    private static Method find(Class<?> owner, String name, int arity) {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arity) {
                method.setAccessible(true);
                return method;
            }
        }
        return null;
    }

    private static Object minecraftServer() throws ReflectiveOperationException {
        return Bukkit.getServer().getClass().getMethod("getServer").invoke(Bukkit.getServer());
    }

    // ==============================================================================================
    //  The API, in Bukkit terms
    // ==============================================================================================

    /**
     * Asks VexBot for a bot called {@code name} at {@code where}.
     *
     * <p><b>Spawning is queued, not immediate.</b> A true return means the request was accepted; the
     * bot appears a few ticks later, which is why callers poll for the player rather than using it
     * straight away.
     */
    public static boolean spawn(String name, Location where) {
        if (!available() || where == null || where.getWorld() == null) return false;
        try {
            Object position = vec3.newInstance(where.getX(), where.getY(), where.getZ());
            Object result = spawnBot.invoke(null, minecraftServer(), name, position,
                    where.getYaw(), dimensionOf(where));
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return fail("spawn", e);
        }
    }

    public static boolean despawn(String name) {
        if (!available()) return false;
        try {
            return Boolean.TRUE.equals(despawnBot.invoke(null, minecraftServer(), name));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return fail("despawn", e);
        }
    }

    /** Puts {@code botName} onto {@code targetName}, both player names. */
    public static boolean hunt(String botName, String targetName) {
        if (!available()) return false;
        try {
            return Boolean.TRUE.equals(huntMethod.invoke(null, botName, targetName));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return fail("hunt", e);
        }
    }

    public static void lookAt(String botName, String targetName) {
        if (!available() || lookAtMethod == null) return;
        try {
            lookAtMethod.invoke(null, botName, targetName);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail("lookAt", e);
        }
    }

    public static void clearLookAt(String botName) {
        if (!available() || clearLookAtMethod == null) return;
        try {
            clearLookAtMethod.invoke(null, botName);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail("clearLookAt", e);
        }
    }

    public static boolean isBot(String name) {
        if (!available() || isBotMethod == null) return false;
        try {
            return Boolean.TRUE.equals(isBotMethod.invoke(null, minecraftServer(), name));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return fail("isBot", e);
        }
    }

    /**
     * @return every bot VexBot currently knows about, or an empty list
     *
     * <p>Used on enable to clear leftovers: VexBot can persist bots across a restart, so a crash
     * mid-ability would otherwise leave a mirror standing in the world for ever.
     */
    @SuppressWarnings("unchecked")
    public static List<String> listBots() {
        if (!available() || listBotsMethod == null) return List.of();
        try {
            Object result = listBotsMethod.invoke(null);
            return result instanceof List<?> list ? (List<String>) list : List.of();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail("listBots", e);
            return List.of();
        }
    }

    /** @return the resource id of a world's dimension, which is what the API wants. */
    private static String dimensionOf(Location where) {
        return switch (where.getWorld().getEnvironment()) {
            case NETHER -> "minecraft:the_nether";
            case THE_END -> "minecraft:the_end";
            default -> "minecraft:overworld";
        };
    }

    /**
     * One warning, then the bridge stays down.
     *
     * <p>A broken API is not a per-cast problem: if a call has started failing, every later one will
     * too, and a log line per press would bury the server's console.
     */
    private static boolean fail(String what, Throwable e) {
        usable = null;
        settled = true;
        Bukkit.getLogger().warning("[HexedAlpha] VexBot call '" + what + "' failed ("
                + e.getClass().getSimpleName() + "); falling back to the built-in clone from now on.");
        return false;
    }

    /** @return a free, valid Minecraft username starting with {@code prefix}, or {@code null}. */
    public static String freeName(String prefix) {
        String safe = prefix == null || prefix.isBlank() ? "Mirror_" : prefix;
        for (int attempt = 0; attempt < 64; attempt++) {
            // Base 36 keeps it short, and a name must be 3 to 16 of [A-Za-z0-9_].
            String name = safe + Integer.toString(attempt, 36);
            if (name.length() > 16) return null;
            if (!name.matches("[A-Za-z0-9_]{3,16}")) continue;
            Player online = Bukkit.getPlayerExact(name);
            if (online == null) return name;
        }
        return null;
    }
}
