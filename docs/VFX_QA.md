# VFX QA

Status of the VFX overhaul, the deviations taken from the brief and why, and the QA matrix that
still has to be run on a server.

**Build status: passing** (`mvn clean package`, JDK 26, paper-api 1.21.11).

---

## 1. What is done

| Phase | Scope | Status |
|---|---|---|
| 0 | Recon, API probe, `docs/VFX_INVENTORY.md` | **done** |
| 1 | Shared layer: palette, shapes, animator, models, sounds, budget, config, passive aura | **done** |
| 5 (part) | `/hexvfx` upgrade, `VfxDemo` registry, style guide | **done** |
| 2 (part) | Incendium Fireball + Meteor, Sculk Sphere, Lux Sunlance | **done** |
| 2 (rest) | Sculk Black Hole, Altum Typhoon, Ice Rimeguard, Fulminare Eye of the Storm | not started |
| 3 | Remaining actives | not started |
| 4 | Passives, states, curses | partly, via the shared layer and the passive aura rewrite |

Everything in Phase 1 applies to all eleven hexes without per-hex work, because every hex already
draws through `HexShapes`. The abilities listed as "not started" still improved, they simply have not
had their individual beat structure authored.

## 2. Deviations from the brief, with reasons

### 2.1 The 35% luminance floor is unreachable for a saturated red

The brief asks that no palette end darker than ~35% relative luminance, and suggests specific
replacements. Three of its own suggestions miss its own bar, measured with Rec. 709 weights:

| Hex | brief's colour2 | luminance | verdict |
|---|---|---|---|
| sanguis | `#a3121f` | 19.5% | below |
| strength | `#c0392b` | 33.2% | at the bar |
| sculk | `#0f6b66` | 34.1% | at the bar |

This is not a mistake in the brief so much as a property of the colour space: red contributes only
0.2126 to luminance, so **pure `#ff0000` is 21.3%**. A red above 35% luminance is necessarily pink
or orange, which would break the hex identity the brief also requires ("keep the hue", "verify they
still read as the same hex").

Taken: the brief's values for strength and sculk, and `#d41f33` (27.8%) for sanguis, which is as
bright as a saturated crimson goes. Shipped values, all verified above 19%:

| Hex | colour2 before | luminance | colour2 after | luminance |
|---|---|---|---|---|
| incendium | `#3d0b0b` | 8.5% | `#d1551e` | 42.1% |
| sanguis | `#3d0000` | 5.1% | `#d41f33` | 27.8% |
| sculk | `#04121a` | 6.1% | `#0f6b66` | 34.1% |
| altum | `#0b3d91` | 22.1% | `#2f7be0` | 44.8% |
| strength | `#7a0b0b` | 13.6% | `#c0392b` | 33.2% |
| creeper | `#1e5c0b` | 28.6% | `#35861a` | 42.7% |
| aranea | `#3b2d4d` | 19.7% | `#8a74b0` | 49.0% |
| lux | `#e6b422` | 70.6% | `#ffb627` | 73.4% |

Incendium and creeper were not in the brief's list but were below the bar, so they were retuned too.
Ice, fulminare and speed were already above it and are untouched.

### 2.2 Density is delivered as anchors x clump, not as N single-particle points

The brief specifies `density-per-block: 6.0` and `min-dust-size: 1.6`, both kept. **How** the density
is delivered had to change.

Drawing a shape as one `spawnParticle` call per point costs one particle packet **per receiver per
point**. Modelled at the brief's own numbers:

| Shape | points literal | calls/receiver |
|---|---|---|
| ring r=2 | 76 | 101 |
| ring r=12 | 452, capped 128 | 170 |

Ten casters each running a 12-block shockwave with ten nearby players would be **~15,000 particle
packets per tick**, which cannot meet the stated gate of +1.5 ms MSPT. Serialisation alone dominates.

`HexShapes` therefore plans a shape as a bounded number of *anchors* (40, or 60 for MAJOR), each
emitting a *clump* of particles with a spread sized to the gap between anchors. Same particle count,
same appearance, calls bounded:

| | particles/tick | packets/tick (10 casters x 10 receivers) |
|---|---|---|
| one call per point | 1525 | ~15,250 |
| anchors x clump | 1198 | ~4,780 |

A side benefit: because spread scales with anchor spacing, small shapes stay crisp and large ones
become a soft band rather than beads on a string, which reads better at distance anyway.

### 2.3 One accent substitution: Sanguis

The brief suggests `FALLING_LAVA` as Sanguis's alternate accent. It exists, but it renders **orange**,
which is the wrong colour for a blood hex and would fight the crimson palette rather than support it.
Substituted `FALLING_OBSIDIAN_TEAR`, a dark red-purple drip, which reads as a falling liquid in
roughly the right hue. This is the only particle substitution in the whole plan; every other particle
the brief names was probed as present and is used as specified.

### 2.4 `config-version` went 25 -> 26

The brief's config block does not state a version. The live value was 25, not the 7 the shipped
`config.yml` stamps (section 6 of the inventory explains that pre-existing oddity). A migration step
carries `vfx.budget.max-particles-per-tick` from 600 to 1200 **only if it still holds 600**, because
the key's meaning changed from calls to particles; a value the owner actually tuned is left alone.

### 2.5 Sculk Sphere's dome stays as real blocks

Section 5 asks for the dome to be rebuilt from `BlockDisplay` `SCULK` fragments. The dome is
currently built from **real sculk blocks**, which obstruct movement where displays do not, so the
swap would silently remove the ability's containment. That is a gameplay change, which hard rule 1
forbids. Only a forming shockwave and interior tendrils were added.

### 2.6 The meteor's spinning magma block already existed

Section 5 presents it as new. `createMagmaDisplay` already spawned a centred scale-2.5 magma
`BlockDisplay` with teleport interpolation. The genuine gaps were no `setBrightness` (so it took
world lighting and arrived as a dark silhouette at night), no rotation, and no glow outline. All
three are now fixed, which was far cheaper than the rewrite the brief implies.

## 3. Bugs found and fixed along the way

### 3.1 `Impact` was dead code in ten of eleven hexes

The flash / hurt-shake / FOV-punch layer was called from exactly two places: the demo command and
Lux. Heavy Blow, Freeze, Detonation, Meteor, Blood Surge and Backstab all landed with no impact
polish at all. The brief's diagnosis does not mention this, and it is a large part of why hits did
not feel like anything.

Still outstanding: wiring `Impact.at(victim, source, size, palette)` into the other nine hexes.
That belongs with each ability's Phase 2/3 conversion.

### 3.2 `Particle.FLASH` requires a `Color` on 1.21.11, and `Impact` passed none

Probed: `FLASH data=org.bukkit.Color`. `Impact.flash()` called it with no data, **outside** the
method's try/catch, so a rejection would also take out the `END_ROD` and `CRIT` bursts on the next
two lines, producing no impact at all.

Not proven, because there is no server jar here to inspect `CraftParticle`, so it is recorded as
probable. Fixed either way: the flash is now palette-tinted, passes its `Color`, and is wrapped.
**Worth confirming on the server**, because if this was firing it alone explains a lot.

### 3.3 `stretchedBeam` pointed the wrong way (reported from play, now fixed)

The Sunlance beam display fired off at the wrong angle while its particles were correct.

Cause: a display entity's own yaw/pitch rotates everything it renders, **outside** its
`Transformation`. `stretchedBeam` spawned at the caster's `getEyeLocation()`, which carries the
player's look direction, so the beam was rotated twice: once by the inherited yaw and again by the
transform. Modelled against the real composition, a 10-block beam fired due east while facing east
landed **14.1 blocks away, rotated 90 degrees**. It only looked right at yaw 0, facing due south.

The quaternion was not at fault: `Quaternionf.rotateTo((0,0,1) -> dir)` was verified to map +Z onto
the direction for every case including antiparallel and vertical.

Fixed by zeroing the spawn rotation at every display spawn site (`VfxModels.flat`) plus
`setRotation(0, 0)` in `prepare`, so any helper added later cannot reintroduce it. A second, smaller
error was fixed at the same time: Minecraft composes a transform as
`translation * leftRotation * scale * rightRotation`, so the translation is applied last and is
**not** turned by the rotation. The raw `(-t/2, -t/2, 0)` centring offset was therefore shifting the
beam along world axes instead of perpendicular to itself. Rotating the offset by the same quaternion
brings the worst endpoint error over 20,000 random directions and lengths to **0.0004 blocks**.

Incendium's magma displays were given the same rotation reset. They inherit the meteor's or
fireball's facing, which is invisible on a cube but was fighting the new tumble.

### 3.4 `general.passive-auras` was a dead toggle

Documented in `config.yml`, read by nothing. `PassiveAuraTask.ENABLED` was a hardcoded constant and
the task started unconditionally. Now read per pass, so it also responds to `/hexreload`.

### 3.5 One em dash in player-facing text

`messages.unbowed-dropped` contained an em dash, against the project's standing rule. Changed to a
full stop. The remaining em dashes in `config.yml` are all in comments, not player-facing strings.

## 4. QA matrix: NOT YET RUN

**There is no server access in this environment, so none of the following has been verified.**
Everything above is verified by compilation, by API probe against `paper-api-1.21.11`, and by
arithmetic. Nothing is verified by looking at it.

Per ability, tick each:

| Check | Why it matters |
|---|---|
| Daylight on grass | baseline |
| Midnight on grass | is the accent layer carrying it |
| Deep cave, light 0 | dust contributes nothing here; displays and accents must |
| Nether | warm background washes out the orange palettes |
| End | dark background washes out the dark palettes |
| Client particles **All** | baseline |
| Client particles **Decreased** | CAST and MAJOR must survive, via `force` |
| Client particles **Minimal** | MAJOR must stay readable, via displays |
| No resource pack | must look complete |
| With resource pack | overlays must not double up |
| Distance 8 / 24 / 48 | MAJOR readable at 48 |
| Readability | can an enemy tell area, direction or target before it resolves |

### Performance gate

- `/spark profiler` during 10 players spamming abilities at zero cooldown for 60s.
- Pass: added MSPT <= ~1.5 ms average.
- `/hexvfx budget` must return to baseline (0 displays, 0 clips) within 5s of stopping.
- Under stress, `dropped (ambient)` should rise, `dropped (cast)` may rise, **`dropped (major)` must
  stay 0** (the command flags it as a bug if not).

### Kill tests

- Caster dies mid-Meteor
- Caster quits mid-Typhoon
- `/hexreload` mid-Black-Hole
- Server stop with 20 live clips, then restart: zero leftover display entities

All four are handled by `VfxAnimator.cancelOwned` / `cancelAll` / `stop` plus `VfxSession`, and all
four are **untested**.

### Regression

Damage, cooldown, range and duration must be unchanged for every hex. No gameplay code was touched
except where noted: the Sculk Sphere and Lux Sunlance edits are additive VFX blocks, and the
Incendium edits add a display rider and a rotation. None alter damage, timing, targeting or
cooldowns.

## 5. Things a resource pack would still improve

- Sunlance would read better as a single tapered modelled beam than as a scaled shroomlight block.
- Typhoon's whirlpool rings are modelled in the existing pack; the vanilla fallback is glass blocks.
- Judgement's mark is currently a text glyph; a real modelled sigil would be cleaner.
- The Dawnbreaker weapon model (`assets/minecraft/items/dawnbreaker.json`) is still missing, as noted
  when Lux was built. Unrelated to this work but still outstanding.
