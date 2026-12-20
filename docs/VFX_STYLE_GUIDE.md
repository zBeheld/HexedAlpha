# VFX Style Guide

How to build ability VFX in HexedAlpha after the overhaul. Written for whoever builds the five
unbuilt hexes (Tempus, Gravitas, Speculum, Pallor, Aurum) so they land on the shared layer from day
one, and for anyone converting one of the older hexes.

---

## 1. The rule that matters most

**Never call `world.spawnParticle` from hex code.** Everything goes through
`core.vfx.HexShapes`, `HexShapes`-backed helpers, or `VfxModels`. That layer is what applies the
density, the size floor, the self-lit accent, the force flag, the receiver culling and the budget.
A raw call gets none of it and will be the one effect on the server that is invisible in a cave.

If the layer genuinely cannot express something, add a primitive to it rather than reaching around
it, and say in the primitive's javadoc why it exists.

## 2. Why effects used to read as weak

Worth understanding before adding more, because the mistakes are easy to repeat:

1. **One particle per point.** Shapes emitted `count 1, offset 0, speed 0`. A ring of 16 such points
   at radius 2 is dots nearly a block apart. Fixed by deriving density from arc length.
2. **Grain too fine.** Dust at size 0.9 is roughly a tenth of a block. Fixed by a floor of 1.6, and
   2.2 for impacts.
3. **Dust takes world lighting.** It is dim at night and nearly gone at light level 0. Fixed by the
   per-hex self-lit accent particle, which ignores lighting.
4. **Single frame.** An effect drawn once on the cast tick never animates, and motion is most of what
   the eye registers. Fixed by `VfxAnimator`.
5. **The 32-block cutoff and client particle settings.** Unforced particles are not sent past 32
   blocks and are thinned on a client set to "decreased". Fixed by `force` on CAST and MAJOR.

## 3. Levels

Every emit takes a `VfxLevel`. Pick it by what the effect is *for*, not by how big it looks.

| Level | Use for | Forced | Range | Budget |
|---|---|---|---|---|
| `AMBIENT` | identity auras, resource tells, curse hints, idle decoration | no | 24 | capped to a 25% share, dropped first |
| `CAST` | someone did something: a windup, a dash, a projectile trail | yes | 48 | dropped second |
| `MAJOR` | the moment an ability resolves: impacts, big AoE, reveals | yes | 96 | **never dropped** |

Do not label everything MAJOR. The never-drop guarantee is only worth anything while MAJOR is rare.

## 4. The beat structure

Every ability gets: **Windup** (optional) -> **Cast** -> **Travel** (optional) -> **Impact** ->
**Linger** (optional).

If the ability resolves instantly, the windup is a flourish of at most 4 ticks layered onto the cast.
**It is never a delay.** VFX must not change gameplay timing; if an effect seems to need a delay the
ability does not have, the effect is wrong, not the ability.

## 5. Readability before spectacle

An enemy has to be able to read what is happening and react to it. In practice:

- **Big AoE** gets a clear ground ring at its real radius. Use `shockwave`, not a sphere: players
  read the ground, and a ring at the true radius tells them where to stand.
- **Targeted** gets a clear line to the target. Use `beam`.
- **A buff** gets a visible aura on the recipient, not on the caster. Use `aura`.
- **A telegraph must stay legible.** Meteor Strike has a deliberate dodge window; anything that
  obscures its ground ring removes that window and is a gameplay change by the back door.

## 6. Picking primitives

```java
// Area, animated, eased. The default for any AoE.
HexShapes.shockwave(loc, radius, 12, palette, VfxLevel.MAJOR, casterUuid);

// A beam. Uses Particle.TRAIL, which genuinely travels to its target.
HexShapes.beam(from, to, palette, VfxLevel.MAJOR);

// A spray. Use this rather than placing points by hand.
HexShapes.burst(loc, palette, 20, 0.4, 0.1, VfxLevel.CAST);

// Terrain debris, so an effect reads as having touched the world.
HexShapes.groundCrack(loc, 2.0, palette, VfxLevel.MAJOR);

// Charge up / release.
HexShapes.spiralIn(loc, 2.5, 2.5, 14, palette, VfxLevel.CAST, casterUuid);
HexShapes.spiralOut(loc, 3.0, 2.0, 12, palette, VfxLevel.CAST, casterUuid);

// Follows a projectile or a dashing player; ends itself if the entity dies.
HexShapes.trail(entity, palette, 40, VfxLevel.CAST);

// The readable buff tell. Few motes, slow orbit.
HexShapes.aura(ally, palette, durationTicks, 0.6, VfxLevel.AMBIENT);

// Impact frame. FLASH needs a Color on 1.21.11 -- this passes it for you.
HexShapes.flash(loc, palette, 1, VfxLevel.MAJOR);
```

## 7. The display layer

`VfxModels` builds effects from ordinary blocks and items, so **no resource pack is required**. This
is where the biggest perceived gains are: a solid, full-bright, rotating piece of geometry reads as
far more impressive than any number of particles, and costs less.

```java
VfxModels.spinningBlock(loc, palette.edgeBlock(), 0.7, 9, 30, "hexid", owner, VfxLevel.MAJOR);
VfxModels.stretchedBeam(from, to, palette.edgeBlock(), 0.16, 8, "hexid", owner, VfxLevel.MAJOR);
VfxModels.shardBurst(loc, palette, 8, 1.6, 22, owner, VfxLevel.CAST);
VfxModels.ringOfBlocks(loc, 1.2, block, 6, 0.35, 4, ticks, "hexid", owner, VfxLevel.CAST);
VfxModels.glyph(loc, Component.text("✦"), ticks, "hexid", owner, VfxLevel.MAJOR);
```

Every helper there already sets `Brightness(15, 15)`, clears the shadow, sets a view range from the
level, marks the entity non-persistent and registers it with `VfxSession`. **Do not hand-roll a
display entity**; if you do, you own all five of those and the cleanup, and the cleanup is what gets
forgotten.

A pack model may be layered on top when `vfx.enabled` is true, but the vanilla version must stand on
its own.

## 8. Animating

```java
VfxAnimator.play(durationTicks, ownerUuid, VfxLevel.CAST,
        (tick, progress) -> { /* one frame */ },
        () -> { /* cleanup, runs exactly once however the clip ends */ });
```

- One shared tick loop drives every clip. **Do not add a `runTaskTimer` for an effect.**
- Pass the **owner**: the clip then cancels itself on quit, death and world change, and
  `/hexreload` and `onDisable` cancel everything.
- `onEnd` runs on every exit path, including cancellation and a thrown frame, so it is the right
  place to remove displays.
- Easing: `VfxAnimator.easeOutCubic` (expansion), `easeInQuad` (collapse, charge), `pulse` (swell).

## 9. Cost

Two numbers behave completely differently, and conflating them is the easiest way to tank MSPT:

- **Particles** are the budget unit. Cheap, bounded at `max-particles-per-tick`.
- **Spawn calls** are the real server cost, because each becomes one packet **per receiver**. Calls
  multiply by the audience; particles do not.

This is why `HexShapes` plans a shape as *anchors x clump* rather than as N single-particle points:
40 calls of 3 particles look like 120 points and cost 40 packets, not 120. Respect that when adding
a primitive. A ring at radius 12 costs 40 calls, not 450.

Modelled worst case, 10 casters each running a 12-block shockwave on the same tick with 10 nearby
players each: ~1200 particles/tick (right at budget) and ~4800 particle packets/tick. The same shape
drawn one particle per call would be ~15000 packets/tick.

## 10. Sound

Use `SoundStack`, which wraps the existing `AbilitySounds` cues and adds per-play pitch jitter and
volume scaled by level. Three layers per cast: **body** (hex identity), **transient** (contact),
**tail** (decay, delayed a few ticks).

```java
SoundStack.stack(loc, VfxLevel.MAJOR, body, transient_, tail, 3);
```

Do not add a new sound table. Extend `AbilitySounds.FAMILIES`.

## 11. Accessibility and the hard limits

- No full-screen flashes. `Particle.FLASH` in small counts is fine; a wall of them is not.
- No strobing above 3 flashes per second.
- Camera shake and FOV punch stay behind `vfx.impact.fov-punch`.
- Never obscure a telegraph the victim is meant to react to.

## 12. Suggested identities for the unbuilt hexes

Add these to `HexPalette` when the hex is built. Keep colour2 out of near-black: it is what the
player looks at for most of a transition particle's life. Every particle below was probed as present
in 1.21.11.

| Hex | accent | accent alt | edge block | notes |
|---|---|---|---|---|
| Tempus | `WAX_OFF` | `DUST_PLUME` | `SAND` / `COPPER_BLOCK` | sand and un-waxing read as time passing |
| Gravitas | `BLOCK_CRUMBLE` | `DUST_PILLAR` | `DEEPSLATE` | both take `BlockData`; weight reads through terrain debris |
| Speculum | `END_ROD` | `GLASS` via `BLOCK` | `GLASS` | shards for a broken reflection |
| Pallor | `PALE_OAK_LEAVES` | `TRIAL_SPAWNER_DETECTION` | `PALE_OAK_PLANKS` | the second is the orange watching eyes |
| Aurum | `WAX_ON` | `ITEM` with a gold nugget | `GOLD_BLOCK` | `ITEM` takes an `ItemStack` |

## 13. Checklist before calling an ability's VFX done

1. No raw `spawnParticle` anywhere in the ability.
2. Every level is justified; MAJOR only on resolution.
3. Readable: area, direction or target is clear before it resolves.
4. Looks complete with **no resource pack**.
5. Visible at light level 0 (the accent layer or a display is carrying it).
6. Every display goes through `VfxModels`, or registers with `VfxSession` and has a cleanup path.
7. Every clip passes an owner.
8. Gameplay untouched: damage, range, timing, targeting, cooldown all identical.
9. Registered with `VfxDemo` so `/hexvfx demo <hex> <ability>` previews it.
10. New numbers are in `config.yml` under `vfx:` and read at play time.
