# The Lodestone rework: what it found

Written alongside the rework at config 56, not before it. Nothing here has been run on a server.

---

## Most of the design already existed

A survey before any code was written found that over half the proposed kit was already built. This
is worth recording because the design document presented all of it as new work.

| The design called it | It already was | What actually changed |
| --- | --- | --- |
| Mass, +1/block, +5/hit, no decay 15s | `mass` | One new gain: `per-smash`. |
| "Smashes count Mass as extra fall height" | `passives.mass-as-height` | Nothing. |
| **Grounded** | **`downforce`** | Its trigger and duration only. |
| Meteor's "no fall damage" | `anchor.nofall-ticks` | Nothing. |
| Knockback resistance +0.6 | `passives` | Nothing. |

**Grounded was the big one.** The whole state, no jump, sprint, glide, pearl, wind charge or
riptide, was Downforce, complete with its `JUMP_STRENGTH` modifier and its teardown on quit, death,
world change and disable. The rework kept the mechanism untouched and changed only what applies it:
five Weight instead of one button.

---

## The jump-lock key is deliberately misnamed now

`JUMP_KEY` is still `hexedalpha:gravitas_downforce` although the ability is called Grounded.

That must stay. The key names a modifier sitting in the player data of everyone who was ever
Downforced. Renaming it to match the new ability would leave every one of those stranded, with
nothing left running that knows how to remove it, which is how Speed's removed passives left
permanent speed boosts behind. The name is a storage identifier, not a label.

---

## Mace smash detection: exact, with the guess kept behind it

`DamageType.MACE_SMASH` exists in 1.21.11, and `EntityDamageEvent#getDamageSource()` reaches it, so
a smash can be identified exactly. The previous code **inferred** one from
`ENTITY_ATTACK` plus `getFallDistance() >= 1.5f`.

**This could not be verified without a server**, so both tests are in the path: exact first, and the
inference whenever it says no. The two failure modes are not symmetrical, which is what decided it:

- A **false positive** counts an ordinary attack made while falling as a smash. That is exactly what
  the old code already did, so it is no worse than the status quo.
- A **false negative** silently kills Momentum Smash, the `per-smash` Mass gain and Gravity's Pull.
  Correct-looking, unreachable, reported by nothing: that is Rootbound.

So the inference stays, and the hex **logs once per run which test answered**. The first smash
anyone lands prints the answer, and the fallback can be deleted the moment the console confirms the
damage type arrives.

`DamageType` is registry-backed and throws `IllegalStateException: No RegistryAccess implementation
found` if touched before the server's registries exist. That is why the comparison is on the key
string and there is no static field holding `DamageType.MACE_SMASH`; a probe that printed the
constant failed on exactly that.

---

## Meteor's hang is an attribute, not a velocity fight

`Attribute.GRAVITY` exists, and it is the right tool. The project already learned from Hasta that a
single `setVelocity` is eaten by drag, and the Anchor this replaces answered that by re-applying
velocity every tick. That works for a fall, which is going somewhere, but holding a player *still*
by writing zero velocity sixty times a second fights the client's own prediction.

A namespaced GRAVITY modifier switches the fall off outright. It is removed by `end()`, which is
idempotent and is reached from impact, timeout, death, quit, world change, reload and disable; and
`stripMeteorGravity` sweeps every online player on shutdown as well, because a disable cancels the
session's task out from under it. A gravity modifier that escapes is written into player data and
survives a restart, so it has two independent removal paths rather than one.

The descent kept all of Anchor's hard-won parts: velocity driven every tick, the vertical component
taken as a `min` so a faster faller is never slowed by their own ability, and the five-way landing
test, because `isOnGround()` alone misses water, lava, cobweb, powder snow, scaffolding and ladders.

---

## Weight decays per stack, not per target

Each stack carries its own expiry in a queue ordered oldest-first. A single shared timer refreshed by
the newest hit would make five hits spread over a minute ground a target as surely as five in a
second, and every enemy the holder had ever fought would sit permanently one hit from a lockdown.
The design document did not specify decay at all; without it the kit collapses into a brand.

Reaching the threshold **spends** the stacks, so a Grounded target starts again from nothing and
cannot be re-pinned by one more hit the moment it wears off.

---

## Two orderings that would have been bugs

**Weight is added at `HIGHEST`, after `onMaceSmash` at `HIGH`.** The Grounded bonus is armed when a
target is grounded and consumed by the next smash. If Weight were added first, the very hit that
pushed a target to the threshold would arm the bonus and then be able to consume it, paying one hit
both for the stack and for the reward.

**Crush and the per-hit stack are one handler.** Crush applies its own 3 Weight, and a separate
"every hit adds 1" handler would have quietly made that 4. The sneak branch returns, so a Crush is
worth exactly what the config says. A sneak hit while Crush is on cooldown falls through and is worth
the ordinary 1.

---

## One owner for the jump modifier

Two things suppress a jump now, Grounded and standing in a Gravity Well, so `refreshJumpLocks` is the
only writer and it asks, per target, whether *either* is still true. The well holds a **lease**,
refreshed every second a target stays inside and allowed to lapse on its own, so walking out of a
field cannot strand the modifier.

Two writers racing to remove each other's modifier is how one gets left behind permanently, and
these are written into player data.

---

## Heavy Hands speeds up everything

`Attribute.BLOCK_BREAK_SPEED` exists, but **an attribute cannot be restricted to a material**, so
"break stone 20% faster" is "break everything 20% faster". The alternative, intercepting every block
break to adjust its progress, is far more machinery than a mining bonus is worth. The config comment
says so plainly rather than leaving an owner to discover it.

---

## Burdened was three lines

Leaden tested `carriesHex(player)`, so carrying the Lodestone anywhere in the inventory banned the
elytra and the weapon could not be transported on an SMP. `onGlide`, `onSwim` and the sink task now
test `holdsHex(player)`. The weight is still real; it is a choice made in the moment.

---

## Invokers

**No Gravitas ability had one**, so Mimic could not mirror this hex at all: it skipped it while
choosing a target and the hex was invisible to the ability. Meteor, Gravity Well and Crush now have
one. Each skips this hex's cooldown check, never starts it, and returns false on an unmet
requirement. Crush's requirement is a real one, since a borrower has no melee target: it takes the
crosshair, and "nothing in front of you" is a refusal rather than a cast that did nothing.

---

## Damage goes through `damage(amount, caster)`, not `trueDamage`

`HexDamage` is a reflector registry, not a damage entry point; the hex damage helpers are
`Combat.trueDamage`, which **ignores armour**. Nothing in the design asks for that, and a mace slam
that ignored armour would be a different ability, so Meteor and Crush use
`setNoDamageTicks(0)` then `damage(amount, caster)`: armour applies, and the hit is attributed for
kill credit. That is the idiom Fulminare and the old thrown stone already used.

---

## Still open

**The balance question from the design review is unanswered**, by agreement: the three cooldowns all
came down (40 to 35, 60 to 30, 45 to 25) and the lockdown became cheaper and repeatable. Gravity Well
alone reaches five Weight in five seconds on a 30 second cooldown, and Crush plus two hits reaches it
on 25, against Downforce's 6 seconds every 45. Roughly a 4 second hard pin every 25 to 30 seconds
from two independent routes.

**Weight has no action-bar readout.** The feedback is a particle burst over the target that grows
with the stack count, plus a message on Crush and on Grounded. A proper counter belongs in
`HexCooldownDisplay`'s `marks` channel, which is the only action-bar writer.

---

# Shorter lore, and Dawnbreaker-level VFX (same config version)

## Lore: 32 lines to 20

`gravitasBody` was 32 `line(...)` calls; it is now 20, each one idea, plain words, every number still
read from config through `n()`, `d()` and `hearts()`.

**Measured rather than estimated.** A scratch harness renders the real lore and prints each line's
plain-text width, which is the only way to check a rule like "40 characters" when the text is built
from nested components. Result: **every body line is within 40.** Two lines in the item variant are
not, and both are deliberate:

- the **flavor line** (56), which the brief says to leave unchanged;
- the **Meteor ability header** (41), which `LoreBuilder.ability(...)` generates and whose characters
  are mostly resource-pack glyph codepoints that render as icons rather than letters.

One line of the brief's own copy, "Foes are slowed, can't jump, and gain 1 Weight/s.", is 48
characters and so breaks the brief's own 40 limit. Tightened to "Foes slow, can't jump, +1 Weight/s."
(35) rather than splitting it, which keeps Gravity Well at the three lines the brief asked for.

Grounded also blocks wind charges and riptide. The tooltip says "pearls"; the full list stays in
`/hexes`, as instructed.

## The palette was already above the floor

The brief asks for "stone grey to deep violet-black" **and** for colour 2 to be retuned if it ends
below ~35% luminance. Those pull against each other, and the measurement settles it:
`#6a6a80` was already at **42.2%**.

A `DUST_COLOR_TRANSITION` spends most of its life *at* colour 2, which is why the project lifted
Sculk (6%) and Sanguis (5%) in the first place. Darkening Gravitas toward violet-black would
reintroduce exactly that bug. So colour 2 went **more violet without getting darker**: `#6a5a90`, at
**38.2%**, still clear of the floor.

**The accent is now `REVERSE_PORTAL`.** The brief offered `DUST_PILLAR` as an alternative, and it
cannot work here: the accent layer in `HexShapes.anchor` passes `null` as the particle data, so any
particle needing a `BlockData` renders as a default. The old palette comment already recorded that,
which is why Gravitas had fallen back to a grey plume that disappeared at night. `REVERSE_PORTAL` is
self-lit, violet, and needs no data.

## The VFX live in their own class, and that is the budget guarantee

`GravitasVfx` holds every visual and sound. The point is not tidiness: `VfxAnimator` drops clips when
the budget is full and cancels them on a world change, so anything load-bearing inside a clip stops
happening under precisely the conditions where a fight is busiest. Anchor was originally written that
way and resolved nothing in a crowd.

Two facts make `vfx.budget.max-clips: 1` provably safe rather than probably safe:

- **Every clip-producing call** (`shockwave`, `spiralIn`, `spiralOut`) appears in `GravitasVfx` and
  nowhere else in the package.
- **`GravitasVfx` contains no gameplay at all**: zero matches for `damage(`, `setVelocity`,
  `addPotionEffect`, `addModifier`, `cooldowns` or `weight.`.

Each method swallows its own failure, so a caller cannot forget to wrap a visual.

## Beats, and one that is MAJOR for the enemy's sake

Each ability now has a cast, a travel or hold, and an impact, with two or three layered sounds at
each end rather than one note. That layering is most of what made Dawnbreaker's abilities feel
finished.

**Meteor's landing ring is MAJOR, not CAST.** It is the one visual in the hex that an enemy needs
more than the caster does: it is the warning that lets them move. CAST-level effects can be dropped
under budget, and a telegraph that sometimes fails to draw is worse than none, because players learn
to trust it.

The telegraph also re-resolves the aim **every tick of the hang** rather than once at the start,
because the caster is still aiming. A ring drawn where they were looking when the hang began would
be a lie.

**The Grounded ring runs on its own lazily-started 10-tick task.** The passive pass is 20 ticks and a
lock reminder at that rate reads as a stutter; the task starts only when somebody is pinned and
cancels itself when nobody is, so a server where nobody holds the mace pays nothing for it.

## No gameplay changed

Damage, ranges, timings, Weight, Mass and cooldowns are untouched. The only non-visual edits were
removing four orphaned imports and threading the impact radius into the Meteor session so the
telegraph ring is drawn at the real hit size.
