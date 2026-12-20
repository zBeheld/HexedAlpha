# Pallor, Vorax and Speculum: what the rework found

Notes written alongside the three reworks, not before them. Everything here is something the code
could not be changed correctly without knowing, and most of it is something the compiler cannot see.

---

## Why Rootbound was broken

The brief asked for this specifically, and the answer is one line of control flow.

The root's extension lived in `extendRoot`, called from exactly one place: the end of
`PallorHexListener.onMelee`. That handler opened with

```java
if (!unwatched.contains(player.getUniqueId())) return;
```

because it was primarily the **Unwatched +2 damage bonus** handler, and the extension had been added
to the bottom of it. Landing melee hits on someone you have rooted is precisely the situation in
which they are looking at you, so the holder was almost never `unwatched`, so **the roots almost
never grew**. The ability's headline mechanic was unreachable in normal play.

Two further defects in the same ability:

- **Nothing touched jump strength.** The anchor snapped the target's position back every 2 ticks,
  and a jump's velocity is resolved before any server tick sees it, so a rooted player could simply
  hop out between snaps.
- **The ceiling was a deadline, not a count.** `max-root-ticks` clamped the expiry, so a sixth hit
  and a late first hit were indistinguishable. The brief asks for *five hits*, which a deadline
  cannot express.

All three are fixed by `PallorRootSession`: a tick counter that hits add to, a jump modifier, and an
extension count.

---

## `EntityTargetLivingEntityEvent` has no handler list of its own

The brief asks for handlers on both `EntityTargetEvent` and `EntityTargetLivingEntityEvent`.
`javap` says the subclass declares only a constructor and two `getTarget` overloads: no
`getHandlers`, no `getHandlerList`. It therefore inherits the superclass's handler list and is
delivered to a superclass handler as well.

Registering both would run the same check **twice on every mob retarget on the server**, which is
one of the hottest events there is. `PallorPassives` registers one.

---

## `Combat.trueDamage` is observable after all

Ability damage in this plugin goes through `Combat.trueDamage`, which writes health directly and
fires no cancellable event. That is the entire reason `core/HexDamage` exists, and it looked like it
made "a hex ability's damage interrupts the Pocket Mirror" impossible.

It does not. `trueDamage` deals an **attributed zero-damage hit first** (`victim.damage(0.0, caster)`)
for kill credit and PvP tagging, and that hit is a real `EntityDamageByEntityEvent`. So one handler
catches melee, arrows and ability damage alike, and the only rule is that **a damage amount of zero
must not be treated as "no hit"** anywhere in that path.

---

## Stab Shot's self-safety is not in Stab Shot

Creeper's Stab Shot fires a destruction-tuned surface explosion and clamps player damage in
`onExplosionDamage`. The caster survives it because of the Creeper hex's **explosion-immunity
passive**, not because the ability spares them.

So porting it to the Maw as-is would have made regurgitating TNT a way to blow yourself up at a cost
of 128 charges. `CreeperHexListener.castStabShot` is the shared door both hexes call, and it adds the
caster to a short-lived exemption for the duration of the blast: a no-op for a Creeper holder, who is
already immune, and the difference between an ability and a self-execution for anyone else.

This is the one place the port is **not** byte-for-byte identical, and it is deliberate.

---

## Incendium's fireball now has one spawn site

`spawnHexFireball` is the only place a hex fireball is created, tagged, tracked and dressed.
`launchPlainFireball` is the public door for another hex, and the payload rides the projectile in its
PDC: a `DOUBLE` under `hexedalpha:fireball_plain_damage` means "armour-ignoring, this much, and none
of Incendium's economy".

The branch lives in `applyFireballHit` rather than at either call site, because **both** hit routes
(the proximity sweep and the vanilla collision handler) come through it, and a second copy of that
branch is the thing that would drift.

---

## Invokers have to be able to refuse

Mimic now casts immediately. The brief requires that an ability whose requirement the mimic does not
meet denies **and does not start Mimic's cooldown**, which a `BiConsumer<Player, Double>` cannot
express: `invoke` could only ever report "an invoker existed and did not throw". A borrowed Final Act
at full health would have looked like a successful cast that did nothing.

`AbilityCastLog.Invoker` is now a functional interface returning `boolean`. The seven existing
registrations were updated rather than wrapped in an adapter, because an adapter that always answered
"fired" would be exactly the lie the change exists to remove.

---

## VexBot cannot be a compile-time dependency here

- There is no `libs/` directory and no VexBot jar in the project, so `mvn install:install-file`
  has nothing to install.
- The pom uses plain `paper-api`. There is no `paperweight-userdev`, so `MinecraftServer` and `Vec3`
  are not on the compile classpath and a direct `VexBotApi` call would not compile.

`core/bots/VexBotBridge` is therefore reflection-only, which is the path the brief anticipates. It
resolves its handles once, catches `ReflectiveOperationException` **and** `LinkageError` (a changed
signature surfaces as the latter), and a single failure disables the bridge for the rest of the run
rather than logging once per keypress.

### What this means in practice

`available()` is false on any server without VexBot, which is every server until the jar is
installed, so `bot-provider: auto` resolves to the **built-in clone** today. The built-in clone is a
silent, named zombie wearing stripped copies of the holder's gear: nothing in `paper-api` can create
a fake player, and a mannequin that cannot path or swing would not be a clone, so the fallback
trades the body for working AI.

### Unverified, and flagged as such

The API method names and arities come from the brief's description of `vexbot.api.VexBotApi` and have
**not been run against the jar**. The bridge resolves by name and arity, so a signature difference
disables it with one log line rather than throwing.

**Per-bot difficulty is not implemented.** It is not in the public API; it needs the `/vexbot`
command, whose exact syntax the brief itself says to read off a running server first. Guessing at a
console command silently sets nothing, or something else. `vexbot-difficulty` is read and, when it is
not the default and VexBot is present, logs one line saying the bot keeps VexBot's global setting.

---

## Smaller findings

- **`Enemy` exists and covers the gap `Monster` leaves** (slimes, magma cubes, phantoms, ghasts,
  shulkers, hoglins). `PallorPassives.hostile` tests both, plus the explicit types, which costs
  nothing and survives an API that moves an entity between those interfaces.
- **`stomach.enabled` had been dead since Vorax was written.** Vorax had never been through
  `audit_keys`. Rather than delete a key an owner may have set, Feed now refuses when it is off.
- **`VoraxStomach.shortName` returned the last word of the enum**, so Fermented Spider Eye read as
  "Eye", Blaze Rod as "Rod" and Pointed Dripstone as "Dripstone" — three of the six regurgitatable
  meals indistinguishable from something else in the same table, on an ability whose entire interface
  is knowing what is in your stomach. Replaced by `displayName` (translatable) and `fullName`.
- **A `BukkitRunnable`'s own `cancel()` shadows a `cancel(String)` on the enclosing session.**
  `PocketMirrorSession.interrupt` is named that for this reason, and so is Pallor's channel.
- **The blaze rod's water removal is the only permanent terrain edit in the plugin.** It is a flood
  fill through water only, so it cannot run away through air into the next room's pool, and it is
  gated by a per-block RegionGuard check and a hard block cap.
- **The dripstone bleed cannot be vanilla Poison**: it has to be able to finish someone and to ignore
  armour. Being a session means vanilla's "milk clears your effects" does not touch it, hence the
  explicit `PlayerItemConsumeEvent` hook.

---

## The clone left the instant it arrived (config 53)

Three separate faults, found after the rework shipped.

### A profile is not a skin

`adopt` did `bot.setPlayerProfile(holder.getPlayerProfile())`, with a comment saying the profile
"carries the textures property, which is the only part that matters here". It carries the holder's
**UUID and name** as well, and those are the parts that matter to the server: applying it gave two
players one identity. `PlayerKickEvent.Cause.DUPLICATE_LOGIN` exists for exactly that, and the
collision is with a player standing right there, so the holder's own client and tab list are in
range of it too.

The fix copies one property, `textures`, onto the bot's **own** profile, with its signature.
`PlayerTextures#setSkin` is the obvious route and the wrong one: it drops the signature, and a
client will not render an unsigned skin. `complete()` is never called, because it blocks on Mojang's
session server and this runs on the main thread. An offline-mode server has no texture to copy,
which is not a failure and is not reported as one.

It is applied **one tick after** adoption rather than during it, so that the riskiest operation that
can be performed on a player is kept clear of the join itself, and so that the clone is already
registered and dressed if it does go wrong. `copy-skin` turns it off, and the vanish warning names
that key.

### A load-order miss was cached as a broken API

`VexBotBridge.available()` cached whatever it first answered, and it was called from `onEnable`.
On a server that enabled HexedAlpha before VexBot, the bridge was written off for the whole run.
VexBot is now in `softdepend`, which also silences Paper's warning about loading classes from an
undeclared plugin, but load order is not something to be lucky about: **only a yes is cached now.**
A no costs one plugin-manager lookup.

The two states that used to share one `false` are now separate. "VexBot has not enabled yet" is
temporary and not remembered; "VexBot is here and its API did not resolve" is permanent and is. A
`PluginEnableEvent` handler picks VexBot up if it arrives later still.

### Two Speculum calls ran before Speculum existed

Found while moving the leftover sweep. `registerPocketMirror()` and `sweepLeftoverClones()` were
both in `onEnable`'s **command** block, and both need `SpeculumHexListener.getInstance()` — which is
not set until the **listener** block, further down the same method. Both were reading a null
instance.

So the sweep never ran at all, and **`/pm` and `/pmhome` were never given an executor**: the Pocket
Mirror shipped with its commands dead, and `registerPocketMirror`'s own
"Pocket Mirror not registered: Speculum is not loaded" warning was firing on every startup. Both
calls now sit after the listeners, and the sweep additionally waits one tick so that every plugin
has enabled before it asks VexBot for a list.

### Absent is not dead

The refund for a clone that disappears early had to distinguish the two. A clone that was **killed**
lost a fight, which is the ability working, and must still cost its cooldown or letting your own
reflection die becomes a way to cast it for free. A clone that is **not there** was removed by
something else. Only the second is refunded, and `isValid()` is false for both, so the test is
`body == null || (!isValid() && !isDead())`.

---

## The refund reset the cooldown on every cast (config 55)

The previous fix refunded the Doppelganger cooldown whenever a body disappeared inside forty ticks
of arriving. That rule turned out to fire on **every** cast, and the reason is which provider is in
use.

`body()` is not one thing. For the built-in clone it returns a **field**, `builtin`, which is
non-null until `stop()` nulls it. For a VexBot clone it returns
`getServer().getPlayerExact(botName)` -- a **lookup**, which is `null` the instant the bot leaves
the server.

So the two providers answer the "is it absent" test completely differently:

- **Built-in.** The field is still there, so `absent` is false. And it stays false even for a body
  that was removed rather than killed, because Bukkit reports a removed entity as
  `isDead() == true`: the `!isValid() && !isDead()` arm of the test cannot be reached. The refund is
  effectively dead code on this path.
- **VexBot.** A bot removed shortly after spawning reads as absent on the very next 5-tick pass, so
  `vanishedEarly` was set, so the cooldown was cleared. Every cast. The Doppelganger looked like it
  had no cooldown at all, and the thing that was actually wrong -- a clone being removed right after
  it spawned -- was hidden behind the symptom.

A refund that fires on every failure also removes the pressure to fix the failure, which is the
deeper problem with the rule.

### The rule now

**Only a clone that never arrived is refunded.** That is one specific outcome: the spawn request was
accepted, so the cast was charged, and then nothing came of it within `spawn-timeout-ticks`. It is
tracked by its own flag, `neverAppeared`, set in the poll's timeout branch and nowhere else.

A clone that *did* arrive and was then kicked or killed keeps the **full** cooldown. It was a clone
the holder got. `vanishedEarly` survives for the log line and the player's message, and no longer
touches the cooldown.

A spawn that is refused outright -- `VexBotBridge.spawn` returning false, or the built-in spawn
throwing -- needs no refund at all, because `start()` returns false and `castDoppelganger` returns
before the cooldown is ever started.

### Two guards around it

**Rate-limited.** One refund per player per `refund-lockout-seconds` (300). A refund is an apology
for a failure, and an apology that repeats without limit is an exploit: anything that reliably stops
the clone spawning would otherwise be a free cast every time. A refusal is logged and told to the
player, because silently keeping the cooldown looks like the same bug from their side.

**One writer.** The cooldown is started in exactly one place, `castDoppelganger`, after `start()`
succeeds. `MirrorCloneSession` holds no `CooldownManager` reference at all, so the session cannot
reach the cooldown even by accident; the single refund lives in the listener's `finishClone`. The
old arrangement put a `cooldowns.clear` inside the session's end callback, which is what made a
cooldown bug reachable from a teardown path.

### The player is told which happened

The kick and quit handlers already knew the reason and the session did not, so they now record it by
clone name and `finishClone` consumes it. "your reflection shattered: kicked by DUPLICATE_LOGIN
(...)" for a clone that arrived and went, "your reflection never formed: ..." for one that never
did. A cast that produced nothing no longer looks like a cooldown that reset for no reason.

---

## Still outstanding

**Invoker coverage (brief 3.2: "every hex ability must have an invoker").** Eight abilities have one
today: `fireball`, `typhoon`, `rising_tide`, `eye_of_storm`, `sunlance`, `scan`, `rewind`,
`rootbound`. The remaining catalogued abilities do not, and Mimic **skips** an ability with no invoker
while choosing its target, so the ability degrades to "mirror one of the eight" rather than failing.

What each new one needs is per-hex work, not a loop: a cast path that skips its own cooldown check,
spends no resource bank (`resource-mode: full`), honours a genuine requirement by returning false,
and takes its target from the mimic's crosshair. The refusal-capable `Invoker` interface and the
blacklist-not-whitelist config are in place for it.
