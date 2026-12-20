package me.Beheld.hexedAlpha.SpeculumHex;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import me.Beheld.hexedAlpha.core.AbilitySounds;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.bots.VexBotBridge;
import me.Beheld.hexedAlpha.core.lore.HexColors;
import me.Beheld.hexedAlpha.core.vfx.HexPalette;
import me.Beheld.hexedAlpha.core.vfx.HexShapes;
import me.Beheld.hexedAlpha.core.vfx.VfxLevel;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * One mirror-self, for thirty seconds.
 *
 * <p><b>Two providers behind one session.</b> With VexBot installed the clone is a real fake
 * <i>player</i> with its full PvP behaviour: strafing, shields, pearls, the lot. Without it the
 * clone is a geared mob with vanilla hostile AI. The session is written so that everything which is
 * actually this plugin's business, the gear, the targeting, the damage fraction, the kill credit and
 * the teardown, is the same either way, and only the body differs.
 *
 * <p><b>The built-in clone is a mob on purpose.</b> Nothing in {@code paper-api} can create a fake
 * player, so a "builtin player clone" would be a mannequin that cannot path or swing; a zombie
 * wearing the holder's armour can chase, strafe and hit, which is what the ability is for. It is
 * silent, named and never drops anything, so the only thing it has in common with a zombie is the
 * AI that makes it work.
 *
 * <p><b>It can never hurt its own side.</b> That is enforced twice: by never choosing such a target
 * here, and by the listener cancelling the damage if one ever lands anyway. One of those alone would
 * be a promise rather than a guarantee.
 */
final class MirrorCloneSession {

    /** Everything the ability reads, resolved once at cast so a reload mid-clone cannot confuse it. */
    record Settings(int durationTicks, String provider, String difficulty, String namePrefix,
                    int spawnTimeoutTicks, double damageFraction, double aggroRange,
                    boolean copySkin) {
    }

    private final JavaPlugin plugin;
    private final Player holder;
    private final UUID holderId;
    private final Settings settings;
    private final Consumer<MirrorCloneSession> onEnd;

    /** Who recently hit the holder or the clone, and when. */
    private final Map<UUID, Long> provokers = new HashMap<>();

    private String botName;
    private UUID cloneId;
    private LivingEntity builtin;
    private BukkitRunnable task;
    private int ticksLived;
    private boolean finished;
    private boolean spawned;
    /** The server tick the body actually appeared on, for the "it vanished" diagnostic. */
    private int spawnTick = -1;
    /** Set when a body arrived and then went almost at once. Reported, but NOT refunded. */
    private boolean vanishedEarly;
    /**
     * Set when no body ever arrived at all.
     *
     * <p><b>This, and only this, earns a refund.</b> The previous version refunded any body that
     * disappeared inside {@link #VANISH_TICKS}, and with VexBot installed that is every cast where
     * the bot is removed right after spawning: {@code body()} is a name lookup, so a bot that left
     * reads as {@code null}, the refund fired every time, and the Doppelganger looked like it had
     * no cooldown while the real fault stayed invisible. A clone that was really there and then was
     * kicked or killed is a clone the holder got, so it costs the full cooldown.
     */
    private boolean neverAppeared;

    /**
     * A body that disappears within this many ticks of arriving did not die in a fight.
     *
     * <p>Worth saying in the log, because it means something else removed it. Not worth refunding:
     * see {@link #neverAppeared}.
     */
    private static final int VANISH_TICKS = 40;

    /** One warning per server run about the difficulty key, not one per cast. */
    private static boolean difficultyWarned;
    /** One line per server run about skins, not one per cast. */
    private static boolean skinWarned;

    MirrorCloneSession(JavaPlugin plugin, Player holder, Settings settings,
                       Consumer<MirrorCloneSession> onEnd) {
        this.plugin = plugin;
        this.holder = holder;
        this.holderId = holder.getUniqueId();
        this.settings = settings;
        this.onEnd = onEnd;
    }

    // ==============================================================================================
    //  Starting
    // ==============================================================================================

    /** @return whether a clone was actually produced, so the caller can refund its cooldown. */
    boolean start() {
        boolean wantVexBot = !"builtin".equalsIgnoreCase(settings.provider())
                && VexBotBridge.available();
        // Said out loud rather than ignored. Per-bot difficulty is not in VexBot's public API: it
        // needs the /vexbot command, whose exact syntax has to be read off a running server, and
        // guessing at a console command is how you end up silently setting nothing or something
        // else. The key is honoured as soon as that syntax is confirmed; until then an owner who
        // changed it deserves to be told it is not doing anything.
        if (wantVexBot && !"HARD".equalsIgnoreCase(settings.difficulty()) && !difficultyWarned) {
            difficultyWarned = true;
            plugin.getLogger().info("Speculum 'doppelganger': vexbot-difficulty is set to "
                    + settings.difficulty() + ", but per-bot difficulty is not part of VexBot's "
                    + "public API, so the bot keeps VexBot's own global setting.");
        }
        if (wantVexBot && startVexBot()) {
            tickLoop();
            return true;
        }
        if ("vexbot".equalsIgnoreCase(settings.provider())) {
            // Explicitly asked for VexBot and it is not there: say so rather than silently
            // substituting something that behaves differently.
            plugin.getLogger().warning("Speculum 'doppelganger' is set to bot-provider: vexbot, "
                    + "but VexBot is unavailable. No clone was spawned.");
            return false;
        }
        if (!startBuiltin()) return false;
        tickLoop();
        return true;
    }

    /**
     * Asks VexBot for a bot, then waits for it to arrive.
     *
     * <p>Spawning is queued, so the player does not exist yet when {@code spawn} returns true. The
     * poll is the only correct way to find it, and the timeout is why the ability can report "the
     * mirror is clouded" instead of hanging.
     */
    private boolean startVexBot() {
        botName = VexBotBridge.freeName(settings.namePrefix());
        if (botName == null) return false;

        Location at = holder.getLocation().clone()
                .subtract(holder.getLocation().getDirection().setY(0).normalize().multiply(1.0));
        at.setYaw(holder.getLocation().getYaw());
        if (!VexBotBridge.spawn(botName, at)) return false;

        spawned = false;
        final int[] waited = {0};
        new BukkitRunnable() {
            @Override
            public void run() {
                if (finished) {
                    cancel();
                    return;
                }
                Player bot = plugin.getServer().getPlayerExact(botName);
                if (bot != null) {
                    cancel();
                    adopt(bot);
                    return;
                }
                if (++waited[0] >= settings.spawnTimeoutTicks()) {
                    cancel();
                    // The spawn request was accepted, so the cast was already charged for. Nothing
                    // ever came of it, which is the one failure the holder did not get anything
                    // for and the only one that is refunded.
                    neverAppeared = true;
                    plugin.getLogger().warning("Speculum 'doppelganger': VexBot never produced "
                            + botName + " within " + settings.spawnTimeoutTicks()
                            + " ticks; the clone was abandoned.");
                    stop();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    /** The bot has arrived: dress it, name it, and register it as a clone. */
    private void adopt(Player bot) {
        spawned = true;
        cloneId = bot.getUniqueId();
        MirrorClones.register(cloneId, botName, holderId);

        spawnTick = plugin.getServer().getCurrentTick();

        if (settings.copySkin()) {
            // One tick later, deliberately. The bot has only just finished joining, and changing a
            // player's profile is the most disruptive thing that can be done to one, so it is kept
            // clear of the join itself. It also means the clone is already registered and dressed
            // by the time this runs, so if the skin IS the problem on some setup, the vanish
            // diagnostic in tick() fires and names copy-skin as the thing to turn off.
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (!finished && bot.isOnline()) copySkin(bot);
            });
        }
        try {
            Component name = Component.text(holder.getName() + "'s Reflection", HexColors.SPECULUM);
            bot.displayName(name);
            bot.playerListName(name);
            bot.customName(name);
            bot.setCustomNameVisible(true);
        } catch (Exception ignored) {
        }
        dress(bot.getEquipment());
        flourish(bot.getLocation());
    }

    /**
     * Gives the clone the holder's <b>skin</b>, and nothing else of the holder's identity.
     *
     * <p><b>This is the fix for a clone that left the server the instant it arrived.</b> It used to
     * be {@code bot.setPlayerProfile(holder.getPlayerProfile())}, and a profile is not a skin: it
     * carries the holder's <b>UUID and name</b>. Setting it gave the server two players claiming one
     * identity, which is a duplicate login, and {@code PlayerKickEvent.Cause.DUPLICATE_LOGIN} exists
     * precisely for that. It could also confuse the holder's own client and the tab list, because
     * the collision is with a player standing right there.
     *
     * <p>So the bot keeps its own profile, and exactly one property is copied onto it:
     * {@code textures}, <b>with its signature</b>. {@code PlayerTextures#setSkin} would be the
     * obvious route and is the wrong one, because it drops the signature and a client will not
     * render an unsigned skin. {@code complete()} is never called either: it blocks on Mojang's
     * session server, and this is the main thread.
     *
     * <p>An offline-mode server has no {@code textures} property to copy. That is not a failure and
     * is not reported as one; the clone keeps its default skin and still fights.
     */
    private void copySkin(Player bot) {
        try {
            PlayerProfile botProfile = bot.getPlayerProfile();   // the bot's own UUID and name
            ProfileProperty textures = null;
            for (ProfileProperty property : holder.getPlayerProfile().getProperties()) {
                if ("textures".equals(property.getName())) {
                    textures = property;
                    break;
                }
            }
            if (textures == null) {
                // Offline mode, or a profile that was never filled in. Nothing to copy.
                if (!skinWarned) {
                    skinWarned = true;
                    plugin.getLogger().info("Speculum 'doppelganger': " + holder.getName()
                            + " has no skin texture on this server (offline mode?), so the clone "
                            + "keeps its own skin. Nothing else about it is affected.");
                }
                return;
            }
            botProfile.removeProperty("textures");
            botProfile.setProperty(new ProfileProperty("textures", textures.getValue(),
                    textures.getSignature()));
            bot.setPlayerProfile(botProfile);
        } catch (Exception | LinkageError e) {
            // Cosmetic, so it may never take the clone down with it.
            if (!skinWarned) {
                skinWarned = true;
                plugin.getLogger().warning("Speculum 'doppelganger': could not copy "
                        + holder.getName() + "'s skin onto the clone ("
                        + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + "). Set speculum.abilities.doppelganger.copy-skin to false to stop "
                        + "trying.");
            }
        }
    }

    /** The fallback body: a geared, silent, named zombie with real hostile AI. */
    private boolean startBuiltin() {
        try {
            Location at = holder.getLocation().clone();
            builtin = at.getWorld().spawn(at, Zombie.class, zombie -> {
                zombie.setPersistent(false);
                zombie.setSilent(true);
                zombie.setRemoveWhenFarAway(true);
                zombie.setShouldBurnInDay(false);
                zombie.setAdult();
                zombie.customName(Component.text(holder.getName() + "'s Reflection",
                        HexColors.SPECULUM));
                zombie.setCustomNameVisible(true);
                // Nothing it wears belongs to it, so nothing it wears can drop.
                EntityEquipment gear = zombie.getEquipment();
                if (gear != null) {
                    gear.setHelmetDropChance(0f);
                    gear.setChestplateDropChance(0f);
                    gear.setLeggingsDropChance(0f);
                    gear.setBootsDropChance(0f);
                    gear.setItemInMainHandDropChance(0f);
                    gear.setItemInOffHandDropChance(0f);
                }
            });
            cloneId = builtin.getUniqueId();
            MirrorClones.register(cloneId, null, holderId);
            VfxSession.register(builtin, "speculum", holderId);
            dress(builtin.getEquipment());
            spawned = true;
            spawnTick = plugin.getServer().getCurrentTick();
            flourish(builtin.getLocation());
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning("Speculum 'doppelganger': could not spawn the built-in clone ("
                    + e.getMessage() + ")");
            return false;
        }
    }

    /**
     * Armour, weapon and shield, copied and stripped.
     *
     * <p><b>Nothing consumable.</b> No totems, no potions, no food, no pearls: the clone fights with
     * what it is wearing, and a clone popping a copy of your totem would be a second life for free.
     */
    private void dress(EntityEquipment gear) {
        if (gear == null) return;
        try {
            EntityEquipment theirs = holder.getEquipment();
            if (theirs == null) return;
            gear.setHelmet(MirrorClones.copyForClone(theirs.getHelmet()));
            gear.setChestplate(MirrorClones.copyForClone(theirs.getChestplate()));
            gear.setLeggings(MirrorClones.copyForClone(theirs.getLeggings()));
            gear.setBoots(MirrorClones.copyForClone(theirs.getBoots()));
            gear.setItemInMainHand(MirrorClones.copyForClone(theirs.getItemInMainHand()));

            ItemStack off = theirs.getItemInOffHand();
            if (off != null && off.getType() == org.bukkit.Material.SHIELD) {
                gear.setItemInOffHand(MirrorClones.copyForClone(off));
            } else {
                gear.setItemInOffHand(null);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Speculum 'doppelganger': could not dress the clone ("
                    + e.getMessage() + ")");
        }
    }

    private void flourish(Location at) {
        try {
            HexShapes.burst(at.clone().add(0, 1, 0), HexPalette.SPECULUM, 20, 0.45, 0.08,
                    VfxLevel.MAJOR);
            AbilitySounds.note(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.0f, 0.8f);
        } catch (Exception ignored) {
        }
    }

    // ==============================================================================================
    //  Living
    // ==============================================================================================

    private void tickLoop() {
        task = new BukkitRunnable() {
            @Override
            public void run() {
                try {
                    tick();
                } catch (Exception e) {
                    stop();
                }
            }
        };
        task.runTaskTimer(plugin, 5L, 5L);
    }

    private void tick() {
        ticksLived += 5;
        if (finished) {
            stop();
            return;
        }
        if (!holder.isOnline() || holder.isDead()) {
            stop();
            return;
        }
        if (ticksLived >= settings.durationTicks()) {
            stop();
            return;
        }
        if (!spawned) return;

        LivingEntity body = body();
        // ABSENT and DEAD are not the same thing, and only one of them is a failure.
        //
        // A clone that was killed lost a fight, which is the ability working as intended and must
        // still cost its cooldown, or letting your own reflection die would be a way to cast it for
        // free. A clone that is simply NOT THERE was removed by something else: a kick, another
        // plugin, a chunk, or a provider that did not keep it. Only that second case is refunded.
        boolean absent = body == null || (!body.isValid() && !body.isDead());
        if (absent || body.isDead() || !body.isValid()) {
            if (absent && spawnTick >= 0
                    && plugin.getServer().getCurrentTick() - spawnTick < VANISH_TICKS) {
                vanishedEarly = true;
                plugin.getLogger().warning("Mirror clone "
                        + (botName != null ? botName : "(built-in)") + " vanished "
                        + (plugin.getServer().getCurrentTick() - spawnTick)
                        + " ticks after spawning for " + holder.getName()
                        + ". The cooldown still stands, because the clone did arrive; the clone's "
                        + "own quit or kick line says what removed it.");
            }
            stop();
            return;
        }
        // A clone that has wandered off is no use to anyone: brought back rather than left to
        // fight something the holder cannot see.
        if (body.getWorld().equals(holder.getWorld())
                && body.getLocation().distanceSquared(holder.getLocation()) > 16 * 16
                && chooseTarget() == null) {
            try {
                body.teleport(holder.getLocation().clone().add(1, 0, 1));
            } catch (Exception ignored) {
            }
        }

        LivingEntity target = chooseTarget();
        if (target == null) {
            if (botName != null) VexBotBridge.lookAt(botName, holder.getName());
            if (body instanceof Mob mob) mob.setTarget(null);
            return;
        }
        if (botName != null && target instanceof Player victim) {
            VexBotBridge.hunt(botName, victim.getName());
        } else if (body instanceof Mob mob) {
            mob.setTarget(target);
        }
    }

    /**
     * @return whoever the clone should be fighting
     *
     * <p>Three tiers, in the brief's order: whoever has just hit the holder or the clone, then the
     * nearest enemy player, then anything hostile that is going for the holder. The holder, their
     * trusted allies and their other clones are never any of those, which is the first of the two
     * guarantees that a clone cannot turn on its own side.
     */
    private LivingEntity chooseTarget() {
        long now = System.currentTimeMillis();
        provokers.entrySet().removeIf(e -> now - e.getValue() > 5_000L);

        for (UUID id : provokers.keySet()) {
            Player provoker = plugin.getServer().getPlayer(id);
            if (provoker != null && isFoe(provoker)) return provoker;
        }

        LivingEntity body = body();
        if (body == null) return null;
        double range = settings.aggroRange();
        LivingEntity nearest = null;
        double bestSq = Double.MAX_VALUE;
        for (Entity entity : body.getNearbyEntities(range, range, range)) {
            if (!(entity instanceof Player other) || !isFoe(other)) continue;
            double distanceSq = entity.getLocation().distanceSquared(body.getLocation());
            if (distanceSq >= bestSq) continue;
            bestSq = distanceSq;
            nearest = other;
        }
        if (nearest != null) return nearest;

        // Anything hostile that has decided to go for the holder.
        for (Entity entity : holder.getNearbyEntities(range, range, range)) {
            if (!(entity instanceof Mob mob)) continue;
            if (holder.equals(mob.getTarget())) return mob;
        }
        return null;
    }

    /** @return whether this player is someone the clone may fight. */
    private boolean isFoe(Player other) {
        if (other == null || !other.isOnline() || other.isDead()) return false;
        if (other.getUniqueId().equals(holderId)) return false;
        if (MirrorClones.isClone(other)) {
            // Another of the same holder's clones is family; someone else's is fair game.
            return !holderId.equals(MirrorClones.ownerOf(other));
        }
        if (other.getGameMode() == GameMode.SPECTATOR
                || other.getGameMode() == GameMode.CREATIVE) {
            return false;
        }
        Trust trust = Trust.get();
        return trust == null || trust.canHarm(holder, other);
    }

    /** Records that someone hit the holder or the clone. */
    void noteProvoker(Player attacker) {
        if (attacker == null) return;
        provokers.put(attacker.getUniqueId(), System.currentTimeMillis());
    }

    // ==============================================================================================
    //  State
    // ==============================================================================================

    boolean isActive() {
        return !finished;
    }

    UUID holderId() {
        return holderId;
    }

    UUID cloneId() {
        return cloneId;
    }

    /** @return the clone's player name if it is a bot, or {@code null} for the built-in body. */
    String botName() {
        return botName;
    }

    /** @return how many ticks the body has existed, or -1 if it never arrived. */
    int ticksSinceSpawn() {
        return spawnTick < 0 ? -1 : plugin.getServer().getCurrentTick() - spawnTick;
    }

    /** @return whether a body arrived and then went within {@link #VANISH_TICKS}. */
    boolean vanishedEarly() {
        return vanishedEarly;
    }

    /** @return whether no body ever arrived, which is the only refundable outcome. */
    boolean neverAppeared() {
        return neverAppeared;
    }

    double damageFraction() {
        return settings.damageFraction();
    }

    /** @return the clone's body, whichever kind it is, or {@code null} if it is gone. */
    private LivingEntity body() {
        if (builtin != null) return builtin;
        if (botName == null) return null;
        return plugin.getServer().getPlayerExact(botName);
    }

    // ==============================================================================================
    //  Teardown
    // ==============================================================================================

    /** Shatters and removes the clone. Idempotent, and the only exit. */
    void stop() {
        if (finished) {
            return;
        }
        finished = true;

        LivingEntity body = body();
        if (body != null) {
            try {
                HexShapes.burst(body.getEyeLocation(), HexPalette.SPECULUM, 26, 0.5, 0.1,
                        VfxLevel.MAJOR);
                AbilitySounds.note(body.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.0f, 0.9f);
            } catch (Exception ignored) {
            }
        }

        MirrorClones.forget(cloneId, botName);

        if (botName != null) {
            final String name = botName;
            // Next tick: despawning a bot from inside its own death handling is what leaves a ghost
            // in the player list.
            plugin.getServer().getScheduler().runTask(plugin, () -> VexBotBridge.despawn(name));
        }
        if (builtin != null) {
            try {
                VfxSession.unregister(builtin);
                if (builtin.isValid()) builtin.remove();
            } catch (Exception ignored) {
            }
            builtin = null;
        }
        if (task != null) {
            try {
                task.cancel();
            } catch (IllegalStateException ignored) {
            }
            task = null;
        }
        if (onEnd != null) {
            try {
                onEnd.accept(this);
            } catch (Exception ignored) {
            }
        }
    }
}
