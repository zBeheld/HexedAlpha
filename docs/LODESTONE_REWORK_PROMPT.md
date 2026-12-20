# PROMPT — Rework: The Lodestone (Gravitas)

> Paste into a coding agent with the HexedAlpha source open. This reworks `GravitasHex` into the
> anti-mobility mace hex: Weight pins enemies down, Mass and the mace smash crush them.

## 0. Non-negotiable rules

These are the project's standing rules. They are not suggestions and they are not negotiable.

- **No server access.** Nothing here can be play-tested. Verify by compiling, by `javap` against
  `paper-api`, or by simulation. Never assert that something works because it looks right.
- **Do not invent APIs.** Every method must be confirmed to exist in the imported Paper 1.21.11.
  Where a capability may be absent, code the fallback.
- **Every feature gets its own `enabled` flag**, defaulting true.
- **Every number lives in `config.yml` and is read at play time**, never cached at construction, so
  `/hexreload` applies mid-session.
- **Wrap each feature's body in try/catch**, log at WARNING naming the feature and the player, and
  never let an exception escape an event handler.
- **Every `AttributeModifier` is namespaced and removed** on unhold, quit, death, world change,
  `/hexreload` and disable.
- **Every spawned entity goes through `VfxSession.register`** and is non-persistent. Every placed or
  removed block is tracked and reverted.
- **Trust, RegionGuard (abilities *and* terrain), and spectator/creative exclusion on everything.**
- **No gameplay inside `VfxAnimator` clips.**
- **Interact handling** needs `ignoreCancelled = false`, `useItemInHand() != DENY`,
  `getHand() == HAND`, a debounce, and cancel on fire.
- **Movement and look checks** go on a 1-tick (or 2–5 tick) task over cached holder sets. Never over
  every online player, and never on the 20-tick passive task.
- **No em dashes anywhere in lore text.**
- **Every new config key gets an inline `#` comment** in house style, obsolete keys are removed, and
  **`config-version` is bumped** with a migration that deletes the dead blocks.
- **Update `HexLore`, `HexCodex` and `AbilityCatalog`.** All lore numbers come from config.
- Do not use `EntityDamageEvent.DamageModifier` on synthesised events. Never append to a
  font-carrying component. Do not touch `PacketHider`'s invisibility path. GUIs use a null
  `InventoryHolder`.

## 1. Read this before writing anything: most of this kit already exists

A survey of `GravitasHex` was done before this prompt was written. **Do not rebuild these.**

| The design calls it | It already exists as | State |
| --- | --- | --- |
| Mass (0–100), +1/block fallen, +5/hit taken, no decay 15s then drains | `gravitas.abilities.mass` | **Exactly as specified.** Only "+10 per mace smash" is new. |
| "Mace smashes count your Mass as extra fall height" | `passives.mass-as-height` + `onMaceSmash` | **Built.** Keep it. |
| **Grounded**: no jump, sprint, glide, pearls, wind charges, riptide | **`downforce`** | **Built, with teardown.** `JUMP_STRENGTH` modifier under `hexedalpha:gravitas_downforce`, plus `PlayerToggleSprintEvent`, `PlayerRiptideEvent`, `EntityToggleGlideEvent` and interact cancels. |
| Meteor's "no fall damage" | `anchor.nofall-ticks` | **Built.** Reuse. |
| Knockback resistance +0.6 | `passives.knockback-resistance` | **Built.** |

**So Grounded is not new work.** It is Downforce's effect with a new trigger and a new duration.
Rename the state to Grounded, keep the mechanism and its cleanup exactly as it is, and change only
what applies it (5 Weight, not shift+hit) and how long it lasts (4s, not 6s).

Genuinely new: **Weight**, **Meteor**, **Gravity Well**, **Crush**, **Gravity's Pull**,
**Heavy Hands**. **Burdened** is a three-line change (see 7).

## 2. Verify this first, before any other work

**`DamageType.MACE_SMASH` exists** in 1.21.11, and `EntityDamageEvent#getDamageSource()` exists, so
a smash can be detected exactly:

```java
event.getDamageSource().getDamageType() == DamageType.MACE_SMASH
```

The current `onMaceSmash` does **not** do this. It infers a smash from
`getCause() == ENTITY_ATTACK && player.getFallDistance() >= 1.5f`.

**Confirm which `DamageCause` a real mace smash arrives with.** If vanilla reports a smash as
anything other than `ENTITY_ATTACK`, the existing Momentum Smash passive has never fired, and
"+10 Mass per mace smash that connects" built on the same inference would not fire either. This is
the same shape of bug as Pallor's Rootbound, which sat behind an early return and never ran.

Write the answer into `docs/LODESTONE_NOTES.md` either way, then use the exact `MACE_SMASH` check as
the single definition of "a smash" everywhere in this hex.

## 3. Weight (new resource, 0–5 stacks, on enemies)

- Any hit from the holder adds 1 stack. Gravity Well adds 1 per second. Crush adds 3. Meteor adds 2.
- **Stacks decay.** A stack is lost `weight.decay-seconds` after it was applied, individually, so a
  target you hit once and walked away from does not sit permanently one hit from being Grounded.
  Without this, Weight is a permanent brand and the whole kit becomes a one-hit lockdown.
- At `weight.grounded-at` (5) stacks the target becomes **Grounded** for `grounded-seconds` (4) and
  **its stacks reset to 0.** Grounded cannot be re-applied while it is already running.
- Weight lives in an **in-memory map keyed by UUID**, not PDC: it is short-lived, it applies to mobs
  as well as players, and a player's PDC is read-only while they are offline.
- Works on any `LivingEntity`. Excluded: the holder, anyone they trust, creative and spectator
  players, and anything `RegionGuard` protects.
- Show it: stack count over the target's head or on the holder's action bar through the existing
  `marks` channel. **`HexCooldownDisplay` is the only action-bar writer** — compose into it, do not
  send separately.

**Grounded's bonus:** the holder's next mace smash against a Grounded target deals
`+grounded-smash-bonus` (6.0 = 3 hearts) and **is consumed by that one smash**, not granted for
every smash within the 4 seconds.

## 4. Meteor (Shift+F, 35s) — replaces Anchor

Launch about 8 blocks up, hang briefly, then slam where aimed, up to 12 blocks away. No fall damage.
Damage scales with fall height and Mass. Everything hit gains 2 Weight.

- **It must work from the ground.** Delete `anchor.min-height` entirely; that key is the complaint
  this rework exists to fix.
- **Use `Attribute.GRAVITY` for the hang, not repeated `setVelocity`.** `Attribute.GRAVITY` exists in
  1.21.11. Set it to 0 for the hang and restore it on the slam. The project has already learned that
  a single `setVelocity` is eaten by drag (see the Hasta rework), and a task that re-applies velocity
  every tick to hold someone still fights the client the whole way. A namespaced GRAVITY modifier,
  removed on every exit path, is the clean answer.
- Reuse Anchor's damage shape: `base-damage + per-block * blocksFallen + per-mass * Mass`, capped at
  `max-damage`. Reuse `nofall-ticks` for the fall immunity, granted on cast.
- The aim point is a raytrace, capped at `max-range` (12). `world.rayTrace(...)` with an explicit
  `FluidCollisionMode` is the pattern already used in `VoraxRegurgitate`.
- **State explicitly in the javadoc whether Meteor's impact counts as a mace smash.** If it does, it
  feeds Momentum Smash and its own +10 Mass, which compounds. The recommendation is **no**: Meteor
  does its own damage calculation, so treating it as a smash would apply two curves to one hit.
- Every exit path ends it: landing, `timeout-ticks`, death, quit, world change, `/hexreload`,
  disable. No GRAVITY modifier and no fall immunity may survive any of them.

## 5. Gravity Well (F, 30s) — replaces Orbit

Throw a lodestone that becomes a 4-block field for 5s.

- Enemy projectiles entering the field drop to the ground: set their velocity downward. Check
  `isValid()` first; an arrow that has already landed is still an entity.
- Enemies inside are slowed, cannot jump (the `JUMP_STRENGTH` modifier, same mechanism as Grounded),
  and gain 1 Weight per second.
- The thrown lodestone and the field's visuals are entities: **`VfxSession.register`**,
  non-persistent, removed on every exit path.
- The field never affects the holder, anyone they trust, or creative and spectator players, and it
  does nothing where `RegionGuard` forbids abilities.
- **Delete `GravitasOrbitSession` and `GravitasStoneProjectile`** and the whole `orbit` config block.

## 6. Crush (Shift+Hit, 25s) — replaces Downforce's trigger

The target instantly gains 3 Weight and is dragged downward. If airborne, slammed into the ground for
2 hearts.

- Keep `castDownforce`'s guards and its cooldown plumbing; it is the same input and the same shape.
- What changes: it no longer applies the lockdown directly. It applies **3 Weight** and the downward
  drag. The lockdown now only ever comes from reaching 5 Weight.
- The airborne slam damage goes through `Combat`/`core/HexDamage` like every other ability's damage,
  not `victim.damage(...)` directly.

## 7. Passives, curse, utility

- **Knockback resistance +0.6** — unchanged.
- **Momentum Smash** — unchanged, except it now uses the exact `MACE_SMASH` check from section 2.
- **Gravity's Pull** (new): landing a mace smash spends 25 Mass and pulls every enemy within 4 blocks
  one block toward the impact. Spends nothing and pulls nothing if Mass is below the cost. Respects
  Trust, RegionGuard and gamemode exclusion.
- **Burdened** (replaces Leaden): this is a **three-line change**. `onGlide`, the swim handler and
  the sink task currently test `carriesHex(player)`. Change all three to `holdsHex(player)`. Rename
  the config block `leaden` to `burdened`, keep `sink-velocity`, and migrate the old key.
- **Heavy Hands** (replaces Plumbline): a namespaced `Attribute.BLOCK_BREAK_SPEED` modifier
  (`MULTIPLY_SCALAR_1`, +0.2) applied while holding and removed on unhold and on every teardown
  path. **An attribute cannot be restricted to stone** — this will speed up breaking *everything* by
  20%. That is the recommendation; if stone-only is required, say so, because it needs a different
  mechanism and is not worth it. **Delete `GravitasHexListener`'s Plumbline section and the whole
  `plumbline` config block, including its `targets` list.**

## 8. Invokers

**No Gravitas ability has an invoker today**, so Speculum's Mimic cannot mirror this hex at all.
A rework is the point at which to fix that. Register one for **Meteor**, **Gravity Well** and
**Crush** through `AbilityCastLog.registerInvoker`. The interface returns `boolean`: return false on
an unmet requirement so Mimic denies and does not start its own cooldown. Each invoker must skip its
own cooldown check, spend no Mass, and take its target from the mimic's crosshair.

## 9. Config

Replace the `orbit`, `anchor`, `downforce`, `plumbline` and `leaden` blocks. Bump `config-version`
and migrate: delete every removed block and key rather than leaving it switched off.

```yaml
      mass:                      # unchanged, except for the new smash gain
        per-smash: 10.0          # a mace smash that CONNECTS; a miss banks nothing
      weight:                    # the enemy-side resource: your hits set a target up
        # DECAY IS NOT OPTIONAL. Without it every enemy you have ever hit five times stays one hit
        # away from being Grounded for ever, and the whole kit collapses into a permanent brand.
        enabled: true
        max-stacks: 5
        grounded-at: 5           # stacks needed to ground a target
        decay-seconds: 8         # each stack expires this long after IT was applied
        per-hit: 1
        grounded-seconds: 4
        grounded-smash-bonus: 6.0 # 3 hearts, on the next smash only, consumed by it
      meteor:                    # shift + F - works from the ground, unlike Anchor
        enabled: true
        cooldown-seconds: 35
        launch-height: 8.0
        hang-ticks: 10           # held with an Attribute.GRAVITY modifier, not re-applied velocity
        max-range: 12.0          # horizontal, raytraced from where you aim
        radius: 4.0
        base-damage: 4.0
        per-block: 0.25
        per-mass: 0.08
        max-damage: 18.0
        weight-on-hit: 2
        timeout-ticks: 100
        nofall-ticks: 200
      gravity_well:              # F - a thrown field that shuts down archers and pins runners
        enabled: true
        cooldown-seconds: 30
        radius: 4.0
        duration-seconds: 5
        slowness-amplifier: 1
        weight-per-second: 1
        throw-speed: 1.2
      crush:                     # shift + hit - sets a target up rather than locking it down
        enabled: true
        cooldown-seconds: 25
        weight-applied: 3
        airborne-damage: 4.0     # 2 hearts, only if they were off the ground
      passives:
        enabled: true
        knockback-resistance: 0.6
        mass-as-height: 0.05
        # Gravity's Pull
        pull-cost: 25.0          # Mass spent per smash; below this it does not fire and costs nothing
        pull-radius: 4.0
        pull-blocks: 1.0
      heavy_hands:               # utility: replaces Plumbline
        # An attribute cannot be limited to one material, so this speeds up breaking EVERYTHING.
        enabled: true
        break-speed-bonus: 0.2
      burdened:                  # curse: heavy only while you HOLD it, not while you carry it
        enabled: true
        sink-velocity: -0.08
```

## 10. Verify

- Meteor works standing on flat ground. `min-height` is gone from the config and the code.
- Meteor's hang is steady, and no GRAVITY or fall-immunity modifier survives death, quit, world
  change, `/hexreload` or disable.
- Five hits ground a target for 4s: no jump, sprint, glide, pearl, wind charge or riptide. Stacks
  reset to 0 and cannot immediately re-ground.
- Hit a target four times, wait `decay-seconds`, hit again: it is **not** Grounded.
- Gravity Well drops arrows out of the air and reaches 5 Weight on a target standing in it.
- Crush applies 3 Weight and does **not** itself lock the target down.
- A mace smash on a Grounded target deals +3 hearts **once**.
- Carrying the Lodestone in your inventory no longer stops you gliding. Holding it does.
- Orbit, Anchor, Downforce and Plumbline are gone from config, code, lore, codex and catalogue, and
  an old config.yml is migrated rather than left with dead keys.
- Mimic can mirror Meteor, Gravity Well and Crush.
- Full clean package rebuild, and every audit clean.

## 11. Open balance question, answer before building

The three cooldowns all come down: 40→35, 60→30, 45→25. And the full lockdown gets **cheaper and
repeatable**: Downforce costs 45s for 6s of lockdown today, whereas Gravity Well alone reaches 5
Weight in 5 seconds on a 30s cooldown, and Crush plus two hits reaches it on a 25s cooldown.

That is roughly a 4s hard lockdown every 25–30s from two independent routes, against 6s every 45s
now. On an SMP that is a large shift in favour of the Lodestone. Confirm it is intended, or raise
`grounded-at`, lengthen the cooldowns, or add a per-target Grounded immunity window after it expires.
