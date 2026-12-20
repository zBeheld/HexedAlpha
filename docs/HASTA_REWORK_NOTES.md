# Hasta Rework — vanilla spear findings

Written for: whoever next touches Hasta or any hex that wants to read a vanilla weapon move.

> **Status.** Hasta was simplified after this was written: it is now **Bank, Harpoon, Skewer** and
> the Inertia curse. The Momentum meter, all three passives (Reach, Spearmaster, Cavalry),
> Stablemaster, Impale and Javelin/Vault were all removed.
>
> **The API findings below are still accurate and still worth keeping** — `DamageType.SPEAR` is the
> right way to recognise a vanilla spear charge, and the next hex that needs it should start here.
> But nothing in the plugin reads it today, because Spearmaster was its only caller. Likewise the
> Vault section documents `core/TetherPull`, which is kept for reference with no live caller.

## The question

Spearmaster has to notice two vanilla events: a **Lunge enchantment dash** and a **spear charge
hit**. The brief anticipated that neither would be exposed and asked for a documented heuristic,
suggesting "damage cause + attacker velocity".

## What the 1.21.11 API actually offers

Probed against `paper-api-1.21.11-R0.1-SNAPSHOT`.

| Thing | Exists? | Notes |
|---|---|---|
| `Enchantment.LUNGE` | **yes** | A real registry entry. `ItemStack#containsEnchantment` works on it. |
| `DamageType.SPEAR` | **yes** | Alongside `MACE_SMASH`, `TRIDENT`, `PLAYER_ATTACK`. Reached via `EntityDamageEvent#getDamageSource().getDamageType()`. |
| `Tag.ITEMS_SPEARS` | **yes** | Already used for the forge base check. |
| A spear event | **no** | Nothing in `paper-api` matches spear, lunge, dash or charge. |
| A `SPEAR_CHARGE` damage **cause** | **no** | A charge hit arrives as `ENTITY_ATTACK`, same as a plain swing. The *cause* cannot tell them apart. |

## What that changes

**The charge hit needs no heuristic at all.** `DamageType.SPEAR` is carried by the charge and not by
an ordinary swing, so Spearmaster reads the damage **type** rather than guessing. This matters more
than it sounds: the suggested velocity heuristic would have false-fired on knockback, a piston, an
elytra dive and Hasta's own Vault — all of which look like a forward lunge from inside a damage
handler, and all of which would have granted Momentum and applied a stagger.

Implemented in `HastaHexListener.isVanillaSpearHit`.

### Telling a charge from a throw

`DamageType.SPEAR` may also be dealt by a *thrown* spear. I could not establish from the API alone
whether it is, and it does not matter: `DamageSource#getDirectEntity()` separates them.

- direct entity **is the player** → a contact move (charge or a connecting Lunge dash)
- direct entity **is a projectile** → a thrown spear

Only the contact move counts for Spearmaster. Correct under either answer, so nothing here depends
on resolving it.

### The dash is the one thing still guessed

A Lunge dash that **connects** is just a charge hit and is detected exactly. A dash that **whiffs**
leaves no damage event behind, so there is no `DamageType` to read and no event to hook. That one
case is inferred in `detectLungeDash` from a sudden jump in horizontal speed, hedged four ways:

1. the held spear must actually carry `Enchantment.LUNGE`;
2. the holder must not have been hurt in the last 500 ms, which rules out knockback;
3. the award shares a window (`spear-move-window-ticks: 20`) with the charge-hit award, so a dash
   that connects pays **once**, not twice;
4. `detect-lunge-dash: false` switches the heuristic off entirely, leaving only exact detection.

Failure is cheap in both directions: a false positive grants 10 Momentum, a false negative grants
none. Nothing about damage, cooldowns or crowd control hangs off it.

**To confirm on a server:** that a charge hit reports `DamageType.SPEAR`, and whether a thrown spear
does too. Both are one `/hexdebug`-style log line away and neither can be checked offline.

## Other API notes from this pass

- **`Attribute.ENTITY_INTERACTION_RANGE`** is the current name (it was
  `PLAYER_ENTITY_INTERACTION_RANGE` before the 1.21.3 attribute rename). Used for Reach.
- **`Player#isOnGround()` is deprecated** since 1.16.1 because the client reports it and can lie.
  The landing award instead watches `getFallDistance()` collapse from several blocks to zero, which
  is a server-side fact and means the same thing.
- **`Interaction` is not `Damageable`**, so it has no damage event — relevant if anything else ever
  wants a punchable hitbox. `Interaction#getLastAttack()` with its timestamp is the supported route,
  which is what Aegis's barrier polls.

## Patterns reused rather than reinvented

- **The pin** is Aranea Snare's anchor verbatim in shape: `Slowness 255` to stop them walking, plus
  a repeating task writing X/Y/Z back onto them because Slowness does nothing about being *moved*.
  Yaw and pitch are left alone, so a pinned player keeps their camera and can still fight back. It
  is a pin, not a stun.
- **The projectiles** follow `VoraxProjectileSession`: a session with its own 1-tick task, an
  `ItemDisplay` for the visual, and gameplay that never touches `VfxAnimator` (a clip is dropped
  when the budget fills, and a hook that silently never arrived would have spent its cooldown).
- **`CooldownManager.reduce`** already existed, added for Vinculum's borrowed Tempus passive, and
  is exactly what Harpoon's `miss-refund` needed. No new plumbing.

## Vault: one impulse is not enough (fixed after playtest)

The first version launched the holder with a single `setVelocity` from a textbook ballistic solve,
capped at 2.5. Playtest feedback was that the pull was "way too light", and it was right. Simulating
Minecraft's airborne physics (`vy = (vy - 0.08) * 0.98`, horizontal `*= 0.91` per tick) against that
code gives:

| Target | Old single impulse reached | Share |
|---|---|---|
| 5 blocks | 3.6 | 72% |
| 10 blocks | 6.5 | 65% |
| 20 blocks | 8.0 | 40% |
| 30 blocks | 8.6 | 29% |
| 40 blocks | 8.8 | **22%** |

It never arrived, at any range, and a 40-block vault landed under nine blocks away. The textbook
formula assumes a vacuum; Minecraft removes 9% of horizontal speed every airborne tick, so an
impulse keeps 39% of its speed after ten ticks and 15% after twenty. No cap tuning fixes that,
because the problem is the shape of the decay rather than the magnitude.

**Aranea's bow Grappler already solved this**, and its own comments say why: the ballistic solve
gets the *shape* of the flight right and a per-tick reel pays for the distance. That algorithm is
now extracted to **`core/TetherPull`** and Vault uses it. Same simulation, new code: arrives at
every range tested, within 2 blocks, between tick 5 and tick 30.

Three details in it are load-bearing and were all measured, not guessed:

- **`accel` must exceed what drag removes**, or the reel stalls instead of pulling.
- **`gravityHold`** exists because the speed cap limits *total* velocity: as horizontal speed
  builds, the cap squeezes the vertical component out and gravity wins. Without it a 60-block pull
  touched down at 63% of the way, with the ground as the obstruction.
- **`gravityHoldRange`** scales that hold down at short range. At full strength a 5-block pull
  sailed past its target to 155% of the distance.

**Aranea is deliberately not migrated onto `TetherPull`.** It is a working hex and the rework brief
said to change no other hex. The algorithm now has one documented home, so moving Aranea there later
is a small testable change rather than an archaeology exercise.

The simulation lives at `scratchpad/vault_physics.py` and is worth re-running against any future
change to those constants.

## Harpoon reach, and the two things a longer throw broke

The range went from 14 to **24 blocks**. The number itself was a one-line change; neither of the
two problems it exposed was.

### The reel could never cover the range, even at 14

A pull drags its victim at most `pull-speed` blocks a tick, for at most `pull-ticks` ticks. Those
two multiplied are the furthest anyone can physically be dragged, and that product has to beat
`range` minus `stop-distance` or the hook catches people it cannot bring in. When the timeout
expires the code calls `arrive()` regardless, so the damage lands and the victim is left standing
wherever the pull ran out.

The old numbers were 8 ticks at a **hardcoded** 1.2 blocks, so 9.6 blocks of drag against a 14
block throw that needs 12.5. The old Harpoon therefore already failed to close the last 2.9 blocks
of its own range, quietly, for anyone who used it at distance. Lengthening the throw without
touching the reel would have left 12.9 blocks uncovered.

`pull-speed` is now a config key rather than a buried literal, at 1.6, and `pull-ticks` is 20. That
covers 32 blocks against the 22.5 needed, and the headroom is free: `pull-ticks` is a timeout, not
a duration, because the reel ends the moment the victim arrives.

### The throw sampled less often than it could catch

`fly()` advanced the hook one full `hook-speed` step per tick and checked a single block plus one
`CATCH_RADIUS` cube at the new position. That leaves two different blind gaps, and they are worth
separating because only one of them was already a live bug:

| Gap | Width at 2.2 | Width at 2.6 | What fits in it |
|---|---|---|---|
| terrain (`speed - 1`) | 1.2 | 1.6 | a one-block wall, at both speeds |
| entities (`speed - 2`) | 0.2 | 0.6 | nothing at 2.2; a player, silverfish or rabbit at 2.6 |

So the **terrain** gap was real all along: the old hook could pass clean through a single-block wall
and catch someone behind it, which is precisely the thing the `isPassable` check exists to prevent.
The **entity** gap was not, at 0.2 blocks, which is why the throw felt accurate. Raising the speed
to 2.6 would have opened it to 0.6, exactly a player's width.

`fly()` now walks the tick's travel in sub-steps of at most `CATCH_RADIUS`, which drives both gaps
negative so consecutive samples overlap. It costs 3 entity lookups a tick instead of 1, about 30
over a full-range throw. That is what makes the speed safe to raise, and the speed had to rise so
that 24 blocks did not take half again as long to cross as 14 did.

### Numbers

| | old | new |
|---|---|---|
| `range` | 14.0 | 24.0 |
| `hook-speed` | 2.2 | 2.6 |
| `pull-ticks` | 8 | 20 |
| `pull-speed` | 1.2, hardcoded | 1.6, configurable |
| flight to max range | 6.4 ticks (0.32s) | 9.2 ticks (0.46s) |
| drag budget vs needed | 9.6 vs 12.5 (**short**) | 32.0 vs 22.5 |

`config-version` is **45**; the migration retunes `range`, `hook-speed` and `pull-ticks` together,
because moving the range on its own is what creates the stranded-victim bug.

`scratchpad/harpoon_sim.py` computes the drag budget and both sampling gaps. Re-run it before
changing `range`, `hook-speed`, `pull-ticks` or `pull-speed`: the relationship between those four
is the whole correctness story here, and three of them are individually harmless to edit.

### Still unverified

Nothing here has been on a server. The reel now hands players a 1.6 blocks-per-tick velocity, up
from 1.2, and I still do not know which anti-cheat the server runs, so the drag is the most likely
thing to be clamped or flagged. If victims visibly rubber-band mid-pull, lower `pull-speed` and
raise `pull-ticks` to keep their product above 22.5.
