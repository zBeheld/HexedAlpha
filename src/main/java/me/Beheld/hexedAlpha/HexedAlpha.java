package me.Beheld.hexedAlpha;

import me.Beheld.hexedAlpha.IceHex.IceHexCommand;
import me.Beheld.hexedAlpha.IceHex.IceHexListener;
import me.Beheld.hexedAlpha.SculkHex.SculkBlackHoleListener;
import me.Beheld.hexedAlpha.SculkHex.SculkHexCommand;
import me.Beheld.hexedAlpha.SculkHex.SculkHexListener;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexCommand;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHexListener;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexCommand;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHexListener;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexCommand;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHexListener;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexCommand;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHexListener;
import me.Beheld.hexedAlpha.AltumHex.AltumHexCommand;
import me.Beheld.hexedAlpha.AltumHex.AltumHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexCommand;
import me.Beheld.hexedAlpha.GravitasHex.GravitasHex;
import me.Beheld.hexedAlpha.GravitasHex.GravitasHexCommand;
import me.Beheld.hexedAlpha.GravitasHex.GravitasHexListener;
import me.Beheld.hexedAlpha.AegisHex.AegisHex;
import me.Beheld.hexedAlpha.VinculumHex.VinculumHex;
import me.Beheld.hexedAlpha.VinculumHex.VinculumHexCommand;
import me.Beheld.hexedAlpha.VinculumHex.VinculumHexListener;
import me.Beheld.hexedAlpha.VinculumHex.VinculumPactCommand;
import me.Beheld.hexedAlpha.AegisHex.AegisHexCommand;
import me.Beheld.hexedAlpha.AegisHex.AegisHexListener;
import me.Beheld.hexedAlpha.AuguriumHex.AuguriumHex;
import me.Beheld.hexedAlpha.HastaHex.HastaHex;
import me.Beheld.hexedAlpha.HastaHex.HastaHexCommand;
import me.Beheld.hexedAlpha.HastaHex.HastaHexListener;
import me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexCommand;
import me.Beheld.hexedAlpha.AuguriumHex.AuguriumHexListener;
import me.Beheld.hexedAlpha.PersonaHex.PersonaHex;
import me.Beheld.hexedAlpha.PersonaHex.PersonaHexCommand;
import me.Beheld.hexedAlpha.PersonaHex.PersonaHexListener;
import me.Beheld.hexedAlpha.VoraxHex.VoraxHex;
import me.Beheld.hexedAlpha.VoraxHex.VoraxHexCommand;
import me.Beheld.hexedAlpha.VoraxHex.VoraxHexListener;
import me.Beheld.hexedAlpha.SpeculumHex.SpeculumHex;
import me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexCommand;
import me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener;
import me.Beheld.hexedAlpha.PallorHex.PallorHex;
import me.Beheld.hexedAlpha.PallorHex.PallorHexCommand;
import me.Beheld.hexedAlpha.PallorHex.PallorHexListener;
import me.Beheld.hexedAlpha.AurumHex.AurumHex;
import me.Beheld.hexedAlpha.AurumHex.AurumHexCommand;
import me.Beheld.hexedAlpha.AurumHex.AurumHexListener;
import me.Beheld.hexedAlpha.TempusHex.TempusHex;
import me.Beheld.hexedAlpha.TempusHex.TempusHexCommand;
import me.Beheld.hexedAlpha.TempusHex.TempusHexListener;
import me.Beheld.hexedAlpha.LuxHex.LuxHex;
import me.Beheld.hexedAlpha.LuxHex.LuxHexCommand;
import me.Beheld.hexedAlpha.LuxHex.LuxHexListener;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHex;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexCommand;
import me.Beheld.hexedAlpha.AraneaHex.AraneaHexListener;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHex;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexCommand;
import me.Beheld.hexedAlpha.SanguisHex.SanguisHexListener;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener;
import me.Beheld.hexedAlpha.Commands.DebugCommand;
import me.Beheld.hexedAlpha.Commands.CooldownCommand;
import me.Beheld.hexedAlpha.Commands.HexReloadCommand;
import me.Beheld.hexedAlpha.Commands.HexTrustCommand;
import me.Beheld.hexedAlpha.core.HexConfig;
import me.Beheld.hexedAlpha.core.Messages;
import me.Beheld.hexedAlpha.core.Trust;
import me.Beheld.hexedAlpha.core.region.RegionGuard;
import me.Beheld.hexedAlpha.MythicAnvil.MythicAnvilListener;
import me.Beheld.hexedAlpha.MythicAnvil.MythicAnvilManager;
import me.Beheld.hexedAlpha.MythicAnvil.MythicAnvilRecipe;
import me.Beheld.hexedAlpha.core.CooldownManager;
import me.Beheld.hexedAlpha.core.HexRegistry;
import me.Beheld.hexedAlpha.core.vfx.PassiveAuraTask;
import me.Beheld.hexedAlpha.core.vfx.VfxCleanup;
import me.Beheld.hexedAlpha.core.vfx.VfxSession;
import me.Beheld.hexedAlpha.StrengthHex.StrengthHex;
import me.Beheld.hexedAlpha.IceHex.IceHex;
import me.Beheld.hexedAlpha.SculkHex.SculkHex;
import me.Beheld.hexedAlpha.SpeedHex.SpeedHex;
import me.Beheld.hexedAlpha.CreeperHex.CreeperHex;
import me.Beheld.hexedAlpha.FulminareHex.FulminareHex;
import me.Beheld.hexedAlpha.AltumHex.AltumHex;
import me.Beheld.hexedAlpha.IncendiumHex.IncendiumHex;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

public final class HexedAlpha extends JavaPlugin {

    // bStats service id — register the plugin at https://bstats.org/ and replace this with the real id.
    private static final int BSTATS_SERVICE_ID = 12345;

    private static HexedAlpha instance;
    private HexConfig hexConfig;
    private Messages messages;
    private CooldownManager cooldownManager;
    private HexRegistry hexRegistry;
    private HexCooldownDisplay cooldownDisplay;
    private HexRecipes hexRecipes;
    private me.Beheld.hexedAlpha.Commands.HexRecipesCommand hexRecipesMenu;
    /** Kept, like the recipe book, because it is a listener as well as a command. */
    private me.Beheld.hexedAlpha.Commands.MawCommand mawMenu;
    private MythicAnvilManager mythicAnvilManager;

    /** @return the anvil manager, or {@code null} if the ritual system failed to start. */
    public MythicAnvilManager getMythicAnvilManager() {
        return mythicAnvilManager;
    }
    private MythicAnvilRecipe mythicAnvilRecipe;
    private PassiveAuraTask passiveAuraTask;
    private Trust trust;
    private RegionGuard regionGuard;
    private me.Beheld.hexedAlpha.core.port.PacketHider packetHider;
    private me.Beheld.hexedAlpha.core.UniqueHexRegistry uniqueHexRegistry;

    @Override
    public void onLoad() {
        // WorldGuard custom flags MUST be registered in onLoad (before WorldGuard finishes init).
        RegionGuard.registerFlagIfPresent(this);
    }

    @Override
    public void onEnable() {
        instance = this;

        getLogger().info("========================================");
        getLogger().info("HexedAlpha is starting...");
        getLogger().info("========================================");

        try {
            // Config foundation first, so every later system can read tunables/messages from it.
            hexConfig = new HexConfig(this);
            messages = new Messages(getConfig());
            trust = new Trust(this);
            try {
                trust.load();
            } catch (Throwable t) {
                getLogger().log(Level.WARNING, "Failed to load trust.yml — continuing with empty trust data", t);
            }
            regionGuard = new RegionGuard(this);
            // Shared packet-based player hider (generalized from the Sculk invisibility manager) — used
            // by Sculk invisibility and the port toolkit's vanish helper. Guarded: no-op without ProtocolLib.
            packetHider = new me.Beheld.hexedAlpha.core.port.PacketHider(this);
            // Apply the configured global VFX particle budget (retuned live by /hexreload).
            me.Beheld.hexedAlpha.core.vfx.VfxBudget.configureGlobal(hexConfig.vfxBudgetPerTick());
            uniqueHexRegistry = new me.Beheld.hexedAlpha.core.UniqueHexRegistry(this);
            try {
                uniqueHexRegistry.load();
            } catch (Throwable t) {
                getLogger().log(Level.WARNING, "Failed to load unique_hexes.yml — continuing with no claims", t);
            }
            getLogger().info("Configuration loaded");

            // Shared VFX toolkit: reap any crash-orphaned displays and keep sweeping them.
            getLogger().info("Initializing VFX system...");
            guardedStep("VFX system", () -> {
                int reaped = VfxCleanup.sweepAllWorlds(getServer());
                if (reaped > 0) getLogger().info("Swept " + reaped + " orphaned VFX display(s)");
                getServer().getPluginManager().registerEvents(new VfxCleanup(), this);
                // Gives tooltip frames to hex weapons forged before the frames existed. Three cheap
                // hooks rather than a repeating scan: the migration is over once each item has
                // been seen once, so paying for a sweep every tick forever would be wrong.
                getServer().getPluginManager().registerEvents(
                        new me.Beheld.hexedAlpha.core.TooltipRefreshListener(this), this);
                // One shared tick loop drives every timed effect in the plugin. Started here rather
                // than lazily, so there is exactly one of it and exactly one place it is stopped.
                me.Beheld.hexedAlpha.core.vfx.VfxAnimator.start(this);
                // Shared sampler for speed-driven abilities. Idle until a hex asks to watch someone,
                // so it costs nothing until Hasta is in play.
                me.Beheld.hexedAlpha.core.SpeedSampler.start(this);
            });
            getLogger().info("VFX system initialized");

            // Shared cooldown + hex systems that every ability goes through.
            cooldownManager = new CooldownManager();
            hexRegistry = new HexRegistry();
            hexRegistry.register(new StrengthHex());
            hexRegistry.register(new IceHex());
            hexRegistry.register(new SculkHex());
            hexRegistry.register(new SpeedHex());
            hexRegistry.register(new CreeperHex());
            hexRegistry.register(new FulminareHex());
            hexRegistry.register(new AltumHex());
            hexRegistry.register(new IncendiumHex());
            hexRegistry.register(new SanguisHex());
            hexRegistry.register(new AraneaHex());
            hexRegistry.register(new LuxHex());
            hexRegistry.register(new GravitasHex());
            hexRegistry.register(new TempusHex());
            hexRegistry.register(new PallorHex());
            hexRegistry.register(new AurumHex());
            hexRegistry.register(new SpeculumHex());
            hexRegistry.register(new VoraxHex());
            hexRegistry.register(new PersonaHex());
            hexRegistry.register(new AuguriumHex());
            hexRegistry.register(new HastaHex());
            hexRegistry.register(new AegisHex());
            hexRegistry.register(new VinculumHex());

            // Passive identity aura: a faint palette ring around anyone holding a hex weapon.
            guardedStep("passive aura", () -> {
                passiveAuraTask = new PassiveAuraTask(this, hexRegistry);
                passiveAuraTask.start();
            });

            // Assert every hex can actually be forged. A hex that cannot is unobtainable, and the
            // two times that has happened it went unnoticed for a whole release.
            guardedStep("forge self-test", () -> {
                int failures = me.Beheld.hexedAlpha.Commands.GetAllHexesCommand.selfTest(getLogger());
                if (failures > 0) {
                    getLogger().warning("forge self-test: " + failures
                            + " hex(es) cannot be forged. See the lines above.");
                }
            });

            // Initialize cooldown display system
            getLogger().info("Initializing cooldown display system...");
            guardedStep("cooldown display", () ->
                    cooldownDisplay = new HexCooldownDisplay(this, cooldownManager, hexRegistry));
            getLogger().info("Cooldown display system initialized successfully");

            // Register commands
            getLogger().info("Registering commands...");
            registerCommand("gethex", new StrengthHexCommand());
            registerCommand("getfrosthex", new IceHexCommand());
            registerCommand("getsculkhex", new SculkHexCommand());
            registerCommand("getspeedhex", new SpeedHexCommand());
            registerCommand("getcreeperhex", new CreeperHexCommand());
            registerCommand("getfulminarehex", new FulminareHexCommand());
            registerCommand("getaltumhex", new AltumHexCommand());
            registerCommand("getincendiumhex", new IncendiumHexCommand());
            registerCommand("getsanguishex", new SanguisHexCommand());
            registerCommand("getaraneahex", new AraneaHexCommand());
            registerCommand("getluxhex", new LuxHexCommand());
            registerCommand("getgravitashex", new GravitasHexCommand());
            registerCommand("gettempushex", new TempusHexCommand());
            registerCommand("getpallorhex", new PallorHexCommand());
            registerCommand("getaurumhex", new AurumHexCommand());
            registerCommand("getspeculumhex", new SpeculumHexCommand());
            registerCommand("getvoraxhex", new VoraxHexCommand());
            registerCommand("getpersonahex", new PersonaHexCommand());
            registerCommand("getauguriumhex", new AuguriumHexCommand());
            registerCommand("gethastahex", new HastaHexCommand());
            registerCommand("getaegishex", new AegisHexCommand());
            registerCommand("getvinculumhex", new VinculumHexCommand());
            registerCommand("hexpact", new VinculumPactCommand());
            registerCommand("bottle", new me.Beheld.hexedAlpha.SanguisHex.BottleCommand());
            registerCommand("hexdebug", new DebugCommand());
            registerCommand("cd", new CooldownCommand());
            registerCommand("hexreload", new HexReloadCommand());
            registerCommand("getallhexes", new me.Beheld.hexedAlpha.Commands.GetAllHexesCommand());
            registerCommand("hextrust", new HexTrustCommand());
            registerCommand("hexadmin", new me.Beheld.hexedAlpha.Commands.HexAdminCommand());
            registerCommand("hexvfx", new me.Beheld.hexedAlpha.Commands.HexVfxCommand());
            registerCommand("hexcrystal", new me.Beheld.hexedAlpha.Commands.HexCrystalCommand());
            hexRecipesMenu = new me.Beheld.hexedAlpha.Commands.HexRecipesCommand(this);
            registerCommand("hexrecipes", hexRecipesMenu);
            registerCommand("icecutter", new me.Beheld.hexedAlpha.IceHex.IceCutterCommand());
            registerCommand("hexforge", new me.Beheld.hexedAlpha.Commands.HexForgeCommand());
            mawMenu = new me.Beheld.hexedAlpha.Commands.MawCommand(this);
            registerCommand("maw", mawMenu);
            // registerPocketMirror() and the mirror-clone sweep used to be called here. Both
            // need SpeculumHexListener.getInstance(), and the listener is not constructed until the
            // listener block BELOW this one, so both were reading a null instance: /pm and /pmhome
            // were never given an executor, and the leftover sweep never ran. They are now after
            // the listeners, which is the earliest point at which they mean anything.
            getServer().getPluginManager().registerEvents(hexRecipesMenu, this);
            // A screen whose clicks must be cancelled is a listener too, exactly like the recipe
            // book above it.
            getServer().getPluginManager().registerEvents(mawMenu, this);
            me.Beheld.hexedAlpha.Codex.HexCodex codex = new me.Beheld.hexedAlpha.Codex.HexCodex();
            getServer().getPluginManager().registerEvents(codex, this);
            registerCommand("hexes", new me.Beheld.hexedAlpha.Commands.HexCodexCommand(codex));
            auditCommands();
            getLogger().info("Commands registered successfully");

            // Register event listeners (each guarded so one bad listener can't abort the rest).
            getLogger().info("Registering event listeners...");
            var pm = getServer().getPluginManager();
            if (cooldownDisplay != null) guardedStep("cooldown display listener", () -> pm.registerEvents(cooldownDisplay, this));
            guardedStep("Ice listener", () -> pm.registerEvents(new IceHexListener(this), this));
            guardedStep("Sculk listener", () -> pm.registerEvents(new SculkHexListener(this), this));
            guardedStep("Sculk black hole listener", () -> pm.registerEvents(new SculkBlackHoleListener(this), this));
            guardedStep("Strength listener", () -> pm.registerEvents(new StrengthHexListener(this), this));
            // Unbowed: the Strength curse — no totem may enter the inventory while the hex is carried.
            guardedStep("Unbowed curse", () -> pm.registerEvents(
                    new me.Beheld.hexedAlpha.StrengthHex.TotemHoldListener(this), this));
            guardedStep("Speed listener", () -> pm.registerEvents(new SpeedHexListener(this), this));
            guardedStep("Creeper listener", () -> pm.registerEvents(new CreeperHexListener(this), this));
            guardedStep("Fulminare listener", () -> pm.registerEvents(new FulminareHexListener(this), this));
            guardedStep("Altum listener", () -> pm.registerEvents(new AltumHexListener(this), this));
            guardedStep("Incendium listener", () -> pm.registerEvents(new IncendiumHexListener(this), this));
            guardedStep("Sanguis listener", () -> pm.registerEvents(new SanguisHexListener(this), this));
            guardedStep("Aranea listener", () -> pm.registerEvents(new AraneaHexListener(this), this));
            guardedStep("Lux listener", () -> pm.registerEvents(new LuxHexListener(this), this));
            guardedStep("Gravitas listener", () -> pm.registerEvents(
                    new GravitasHexListener(this, cooldownManager), this));
            guardedStep("Tempus listener", () -> pm.registerEvents(
                    new TempusHexListener(this, cooldownManager), this));
            guardedStep("Pallor listener", () -> pm.registerEvents(
                    new PallorHexListener(this, cooldownManager), this));
            guardedStep("Aurum listener", () -> pm.registerEvents(
                    new AurumHexListener(this, cooldownManager), this));
            guardedStep("Vorax listener", () -> pm.registerEvents(
                    new VoraxHexListener(this, cooldownManager), this));
            guardedStep("Persona listener", () -> pm.registerEvents(
                    new PersonaHexListener(this, cooldownManager), this));
            guardedStep("Augurium listener", () -> pm.registerEvents(
                    new AuguriumHexListener(this, cooldownManager), this));
            guardedStep("Hasta listener", () -> pm.registerEvents(
                    new HastaHexListener(this, cooldownManager), this));
            guardedStep("Aegis listener", () -> pm.registerEvents(
                    new AegisHexListener(this, cooldownManager), this));
            // Vinculum after every other hex: its Borrowed Passive reads whatever hex the
            // partner is holding, through the registry, so every hex must be registered first.
            guardedStep("Vinculum listener", () -> pm.registerEvents(
                    new VinculumHexListener(this, cooldownManager), this));
            // Speculum LAST: it reads the cast log and the invokers every other hex registers.
            guardedStep("Speculum listener", () -> pm.registerEvents(
                    new SpeculumHexListener(this, cooldownManager), this));
            guardedStep("Hex crystal listener", () -> pm.registerEvents(
                    new me.Beheld.hexedAlpha.core.HexCrystalListener(this), this));
            // Smelter + Forge Heat: block-facing perks, kept out of the combat listener.
            guardedStep("Incendium workshop", () -> {
                var incendium = me.Beheld.hexedAlpha.IncendiumHex.IncendiumHexListener.getInstance();
                if (incendium == null) return;
                var workshop = new me.Beheld.hexedAlpha.IncendiumHex.IncendiumWorkshop(this, incendium);
                incendium.setWorkshop(workshop);
                pm.registerEvents(workshop, this);
            });
            guardedStep("Warden's Heart listener", () -> pm.registerEvents(new me.Beheld.hexedAlpha.WardensHeart.WardensHeartListener(), this));
            getLogger().info("Event listeners registered successfully");

            // Anything that needs a live hex listener goes after this line, not before it.
            guardedStep("Pocket Mirror commands", this::registerPocketMirror);

            // VexBot can persist its bots across a restart, so a crash mid-ability would otherwise
            // leave a reflection standing in the world with nothing left to end it.
            //
            // ONE TICK LATER, not now: VexBot is a softdepend, so it is normally enabled before us,
            // but "normally" is not a guarantee and a sweep that runs before VexBot exists finds
            // nothing. By the first tick every plugin has enabled. If VexBot arrives later still,
            // Speculum's PluginEnableEvent handler sweeps again.
            getServer().getScheduler().runTask(this, () -> {
                try {
                    me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener mirror =
                            me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener.getInstance();
                    if (mirror != null) mirror.sweepLeftoverClones();
                } catch (Throwable t) {
                    getLogger().log(Level.WARNING, "Mirror clone sweep failed", t);
                }
            });

            // Register the hex crafting recipes and their auto-discovery listener.
            getLogger().info("Registering hex crafting recipes...");
            guardedStep("hex recipes", () -> {
                hexRecipes = new HexRecipes();
                hexRecipes.register();
                pm.registerEvents(hexRecipes, this);
            });
            getLogger().info("Hex crafting recipes registered successfully");

            // Mythic Anvil ritual forging: recipe, placed-anvil tracking + ritual persistence.
            getLogger().info("Initializing Mythic Anvil ritual system...");
            guardedStep("Mythic Anvil system", () -> {
                mythicAnvilRecipe = new MythicAnvilRecipe();
                mythicAnvilRecipe.register();
                pm.registerEvents(mythicAnvilRecipe, this);

                mythicAnvilManager = new MythicAnvilManager(this);
                try {
                    mythicAnvilManager.load();
                } catch (Throwable t) {
                    getLogger().log(Level.WARNING, "Failed to load Mythic Anvil data — continuing without resuming rituals", t);
                }
                pm.registerEvents(new MythicAnvilListener(mythicAnvilManager), this);
            });
            getLogger().info("Mythic Anvil ritual system initialized successfully");

            // bStats metrics (shaded + relocated), opt-out via general.bstats.
            if (hexConfig.general("bstats", true)) {
                try {
                    new org.bstats.bukkit.Metrics(this, BSTATS_SERVICE_ID);
                } catch (Throwable t) {
                    getLogger().fine("bStats not started: " + t);
                }
            }

            guardedStep("startup summary", this::logStartupSummary);

        } catch (Throwable t) {
            // Catch Throwable (not just Exception) so Errors like NoSuchMethodError / NoClassDefFoundError
            // are logged with a full stack trace instead of a cryptic server message.
            getLogger().log(Level.SEVERE, "Failed to enable HexedAlpha!", t);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        getLogger().info("HexedAlpha is shutting down...");

        // Tear every hex down through the registry. Each hex's onDisable() runs the same cleanup
        // that used to be inlined here: Incendium clears its meteors + Cinder labels, Sculk
        // restores its dome blocks, and the rest are no-ops.
        if (hexRegistry != null) {
            hexRegistry.disableAll();
            getLogger().info("Ran per-hex disable cleanup");
        }

        var totems = me.Beheld.hexedAlpha.StrengthHex.TotemHoldListener.getInstance();
        if (totems != null) totems.shutdown(); // stop the Unbowed backstop sweep

        if (cooldownDisplay != null) {
            cooldownDisplay.shutdown();
            getLogger().info("Cooldown display system shut down");
        }

        if (hexRecipesMenu != null) {
            hexRecipesMenu.closeAll();   // no plugin menu may outlive the plugin
        }

        if (hexRecipes != null) {
            hexRecipes.unregister();
            getLogger().info("Hex crafting recipes removed");
        }

        if (mythicAnvilManager != null) {
            mythicAnvilManager.shutdown();
            getLogger().info("Mythic Anvil state saved and rituals cleaned up");
        }

        if (mythicAnvilRecipe != null) {
            mythicAnvilRecipe.unregister();
            getLogger().info("Mythic Anvil recipe removed");
        }

        if (passiveAuraTask != null) {
            passiveAuraTask.stop();
        }

        if (trust != null) {
            trust.saveNow();
        }

        if (uniqueHexRegistry != null) {
            uniqueHexRegistry.saveNow();
        }

        // Tear down every in-flight port ability: cancel tick sequences and restore any caster left
        // hidden/stunned/invulnerable (a disable mid-ability must never strand a player). Runs before
        // the VFX sweep so nothing re-spawns after the displays are cleared.
        if (packetHider != null) packetHider.cleanup();

        // Stop every timed effect first, running each clip's cleanup, so a clip cannot re-spawn a
        // display after the sweep below has run.
        me.Beheld.hexedAlpha.core.vfx.VfxAnimator.stop();
        me.Beheld.hexedAlpha.core.SpeedSampler.stop();
        // The in-memory bond mirror goes; the PDC records stay, so pacts survive the restart.
        me.Beheld.hexedAlpha.core.PactStore.clearAll();

        // Remove every live VFX display so none are left orphaned across a reload.
        VfxSession.disableAll(getServer());
        getLogger().info("VFX displays cleaned up");

        getLogger().info("HexedAlpha disabled");
    }

    /** One clean multi-line enable summary: version, enabled hexes, hooks found, scarcity mode. */
    private void logStartupSummary() {
        int enabled = 0;
        for (var hex : hexRegistry.all()) {
            if (hexConfig.isEnabled(hex.id())) enabled++;
        }
        boolean protocolLib = getServer().getPluginManager().getPlugin("ProtocolLib") != null;
        boolean worldGuard = getServer().getPluginManager().getPlugin("WorldGuard") != null;
        boolean uniqueMode = hexConfig.general("unique-hexes", false);

        getLogger().info("========================================");
        getLogger().info("HexedAlpha v" + getPluginMeta().getVersion() + " enabled");
        getLogger().info("  Hexes enabled : " + enabled + " / " + hexRegistry.all().size());
        getLogger().info("  ProtocolLib   : " + (protocolLib ? "yes" : "no"));
        getLogger().info("  WorldGuard    : " + (worldGuard ? "yes" : "no"));
        getLogger().info("  Unique hexes  : " + (uniqueMode ? "on" : "off"));
        getLogger().info("========================================");
    }

    /**
     * Runs one enable step in isolation: if it throws, the failure is logged (with the step name and
     * full trace) but the plugin keeps enabling, so one broken subsystem can never take everything
     * down. Core systems (config, hex registry) are intentionally NOT wrapped — if those fail the
     * plugin genuinely can't run.
     */
    private void guardedStep(String name, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "[HexedAlpha] enable step failed: " + name + " (continuing without it)", t);
        }
    }

    /**
     * Warns about any command declared in {@code plugin.yml} that ended up with no executor, and
     * about any whose permission node was never declared.
     *
     * <p>{@link #registerCommand} already warns when the Java side asks for a command the manifest
     * does not declare. This is the other half: a command the manifest DOES declare but which nothing
     * ever wired up, which otherwise presents to a player as a command that exists, is tab-completed,
     * and then does nothing at all.
     *
     * <p>It also flags an undeclared permission node. Such a node still works for an operator,
     * because Bukkit falls back to "op" for an unknown permission, so the server owner sees the
     * command working while anyone granted permissions individually does not. That asymmetry is
     * exactly how a newly added command looks broken for everyone except whoever added it.
     */
    private void auditCommands() {
        var desc = getDescription();
        int noExecutor = 0;
        int undeclaredPerm = 0;

        for (String name : desc.getCommands().keySet()) {
            org.bukkit.command.PluginCommand cmd = getCommand(name);
            if (cmd == null) continue;

            if (cmd.getExecutor() == null || cmd.getExecutor() == this) {
                getLogger().warning("[command audit] /" + name
                        + " is declared in plugin.yml but has no executor. It will do nothing.");
                noExecutor++;
            }

            String perm = cmd.getPermission();
            if (perm != null && !perm.isBlank()
                    && getServer().getPluginManager().getPermission(perm) == null) {
                getLogger().warning("[command audit] /" + name + " uses permission '" + perm
                        + "' which is not declared in plugin.yml. Only operators will be able to"
                        + " run it, even if the node is granted.");
                undeclaredPerm++;
            }
        }

        if (noExecutor == 0 && undeclaredPerm == 0) {
            getLogger().fine("[command audit] all " + desc.getCommands().size()
                    + " declared commands are wired and have declared permissions");
        }
    }

    /**
     * {@code /pm} and {@code /pmhome}, which need the live Speculum listener to reach the mirror.
     *
     * <p><b>{@code /home} is only an alias.</b> EssentialsX owns that command on most servers and
     * wins it when both are present, so the canonical name is {@code pmhome} and a warning says so
     * rather than leaving an owner to discover that half their players' homes go elsewhere.
     */
    private void registerPocketMirror() {
        me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener speculum =
                me.Beheld.hexedAlpha.SpeculumHex.SpeculumHexListener.getInstance();
        if (speculum == null) {
            getLogger().warning("Pocket Mirror not registered: Speculum is not loaded.");
            return;
        }
        me.Beheld.hexedAlpha.Commands.PocketMirrorCommand command =
                new me.Beheld.hexedAlpha.Commands.PocketMirrorCommand(this,
                        speculum.pocketMirror());
        registerCommand("pm", command);
        registerCommand("pmhome", command);

        org.bukkit.plugin.Plugin owner = getServer().getPluginManager().getPlugin("Essentials");
        if (owner != null) {
            getLogger().info("Essentials is present, so /home stays theirs. "
                    + "Pocket Mirror's own home is /pmhome set|delete.");
        }
    }

    private void registerCommand(String name, Object executor) {
        if (getCommand(name) != null) {
            getCommand(name).setExecutor((org.bukkit.command.CommandExecutor) executor);
            // Auto-wire tab completion for any executor that also implements TabCompleter.
            if (executor instanceof org.bukkit.command.TabCompleter tc) {
                getCommand(name).setTabCompleter(tc);
            }
            getLogger().fine("Registered command: " + name);
        } else {
            getLogger().warning("Failed to register command: " + name + " (command not found in plugin.yml)");
        }
    }

    /**
     * Gets the plugin instance
     * @return The plugin instance
     */
    public static HexedAlpha getInstance() {
        return instance;
    }

    /**
     * Gets the global cooldown display instance
     * @return The cooldown display manager
     */
    public HexCooldownDisplay getCooldownDisplay() {
        return cooldownDisplay;
    }

    /**
     * Gets the single plugin-wide cooldown store that every ability records and queries.
     * @return The cooldown manager
     */
    public CooldownManager getCooldownManager() {
        return cooldownManager;
    }

    /**
     * Gets the registry of all hexes (used for the always-on cooldown bar and disable cleanup).
     * @return The hex registry
     */
    public HexRegistry getHexRegistry() {
        return hexRegistry;
    }

    /**
     * The shared packet-based player hider (generalized from the old Sculk invisibility manager). Used
     * by Sculk invisibility and the port toolkit's vanish helper. No-op if ProtocolLib is absent; may
     * be {@code null} very early in enable before it is created.
     */
    public me.Beheld.hexedAlpha.core.port.PacketHider getPacketHider() {
        return packetHider;
    }

    /** Typed accessor over config.yml (tunables + toggles). */
    public HexConfig getHexConfig() {
        return hexConfig;
    }

    /** MiniMessage-backed player-facing message reader. */
    public Messages getMessages() {
        return messages;
    }

    /** Per-player trust lists (friendly-fire opt-out for hex abilities). */
    public Trust getTrust() {
        return trust;
    }

    /** Soft WorldGuard hook for region-based terrain/ability restrictions. */
    public RegionGuard getRegionGuard() {
        return regionGuard;
    }
}