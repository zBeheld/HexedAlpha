# VFX Inventory (before the overhaul)

Phase 0 deliverable. Every VFX call site in the plugin, grouped hex to ability to phase, plus the
API facts the rest of the work depends on. Produced by walking the source, not by reading the jar,
so it reflects what will actually be rebuilt.

Counts: **225 call sites** across 24 files (particles, shape helpers, display spawns, sound cues).

---

## 1. Diagnosis: confirmed, with three additions

Every claim in section 1 of the brief checks out against the source. Verified line by line:

| Claim | Verdict | Evidence |
|---|---|---|
| `HexShapes` emits only `DUST_COLOR_TRANSITION`, count 1, offset 0, speed 0 | **Confirmed** | All four `spawnParticle` calls in `HexShapes.java` are `(..., p, 1, 0, 0, 0, 0, dust)` |
| Dust size usually 1.0f or lower | **Confirmed, worse than stated** | `expandingRings` and `collapsingRings` hardcode `0.9f`; `PassiveAuraTask` uses `0.7f` |
| 12-16 points for a ~2-block radius | **Confirmed** | `expandingRings` caps at `6 + 14t` = 20 points, and only at full extension |
| colour2 values are near-black | **Confirmed** | Sculk `#04121a`, Sanguis `#3d0000`, Strength `#7a0b0b`, Aranea `#3b2d4d`, Altum `#0b3d91` |
| Dust is not self-lit | **Confirmed** | No accent or self-lit particle anywhere in `HexShapes` |
| Mostly single-frame | **Confirmed** | No shared animator exists; each hex rolls its own `runTaskTimer` where it animates at all |
| `VfxBudget` works correctly | **Confirmed** | Tick roll via `Server#getCurrentTick()` is sound |
| `vfx.enabled` gates only the model layer | **Confirmed** | Never read by `HexShapes`, `Impact` or `PrivateVfx` |

### Addition 1: `Impact` is effectively dead code

The "hit felt good" layer (flash frame, directional hurt-shake, FOV punch) has **two** call sites in
the entire plugin:

- `Commands/HexVfxCommand.java:76` (the demo)
- `LuxHex/LuxHexListener.java:411` (Lux, added last session)

The other **ten hexes never call it**. Heavy Blow, Freeze, Detonation, Meteor Strike, Blood Surge,
Backstab and every other damaging ability land with no flash and no hurt-shake. This is a large part
of why hits do not feel like anything, and the diagnosis in the brief does not mention it.

### Addition 2: `Particle.FLASH` requires a `Color` on 1.21.11, and `Impact` does not pass one

Probed against `paper-api-1.21.11-R0.1-SNAPSHOT`:

```
OK   FLASH  data=org.bukkit.Color
```

`Impact.flash()` calls `w.spawnParticle(Particle.FLASH, loc, size.flashes, 0, 0, 0, 0)` with no data
argument. That call is **not** inside the method's `try`/`catch` (only `playHurtAnimation` is), so if
CraftBukkit rejects the null data the exception escapes `Impact.at`, and the `END_ROD` and `CRIT`
bursts on the following two lines never run either.

This could not be confirmed without a server (no server jar is present to inspect `CraftParticle`),
so it is recorded as **probable, not proven**. The fix costs nothing either way: always pass a
`Color`, and wrap the burst. Done in Phase 1.

### Addition 3: `general.passive-auras` is a dead toggle

`config.yml:485` documents `passive-auras: true`, but nothing reads it. `PassiveAuraTask.ENABLED` is
a hardcoded `public static final boolean = true`, and `HexedAlpha.java:146` starts the task
unconditionally. Turning the config key off has no effect. Wired up in Phase 1.

---

## 2. Particle availability on 1.21.11 (probed, not assumed)

115 particles exist. Every particle named in the accent table of the brief is present. **No
substitutions were needed** anywhere in the plan. Data types that matter:

| Particle | Data type | Note |
|---|---|---|
| `DUST` | `Particle.DustOptions` | |
| `DUST_COLOR_TRANSITION` | `Particle.DustTransition` | |
| `BLOCK`, `DUST_PILLAR`, `BLOCK_CRUMBLE`, `FALLING_DUST` | `BlockData` | |
| `TRAIL` | `Particle.Trail` | `new Trail(Location target, Color, int duration)`, travels to a point |
| `FLASH`, `TINTED_LEAVES`, `ENTITY_EFFECT` | `Color` | `FLASH` needing data is the trap in Addition 2 |
| `SCULK_CHARGE` | `Float` | roll angle |
| `SHRIEK` | `Integer` | delay ticks |
| `ITEM` | `ItemStack` | |

Only miss across the whole probe: `ITEM_COCOA_BEANS`, which the plan does not use.

`Particle.TRAIL` is the single most useful find: a real self-lit particle that animates from its
spawn point to a target `Location` over a duration, in a chosen colour. Every beam in the plan is
one `TRAIL` emit instead of dozens of static dust points.

## 3. APIs confirmed by compile probe

A throwaway class exercising all of the following compiled clean against paper-api 1.21.11, so none
of the Phase 1 primitives rest on an invented method:

- `World#spawnParticle(Particle, List<Player> receivers, Player source, x, y, z, count, ox, oy, oz, extra, data, force)`
  - the `force` flag is documented as "allows the particle to be seen further away from the player
    and shows to players using any vanilla client particle settings", exactly what section 4.2 needs
- `com.destroystokyo.paper.ParticleBuilder` with `.location .count .offset .extra .force(boolean) .receivers(int) .spawn()`
- `Display.Brightness(15, 15)`, `setViewRange`, `setGlowing`, `setGlowColorOverride(Color)`
- `setInterpolationDelay`, `setInterpolationDuration`, `setTeleportDuration`, `setBillboard`,
  `setShadowRadius`, `setShadowStrength`
- `Transformation` with **both** `AxisAngle4f` and `Quaternionf` (joml is on the compile classpath)
- `BlockDisplay#setBlock(BlockData)`, `ItemDisplay#setItemStack`, `TextDisplay#text(Component)`,
  `TextDisplay#setSeeThrough`, `setBackgroundColor(Color.fromARGB(...))`

## 4. Call-site inventory

Phase column: W=windup, C=cast, T=travel, I=impact, L=linger, P=passive.

### Altum (7)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Rising Tide | C | `castRisingTide:690` | `HexShapes.helix` |
| Rising Tide | C | `castRisingTide:718` | `expandingRings` |
| Lifeline | L | `tickLifeline:1076` | `HexShapes.line`, a static dust tether |
| Lifeline | I | `onTetheredDamage:1134` | `HexShapes.line` |
| Typhoon | L | `TyphoonSession.drawFunnel:481-493` | `DUST` x2, `FALLING_WATER`, `SPLASH` |
| Typhoon | I | `TyphoonSession.spikeAll:409-410` | `SPLASH`, `BUBBLE` |
| Quickening | P | `fireQuickening:1231` | `HAPPY_VILLAGER` |
| (projectile) | I | `onProjectileDamage:382-383` | `SPLASH`, `DRIPPING_WATER` |

### Aranea (9)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Grappler | T | `run:898` | `HexShapes.line`, the thread |
| Grappler | I | `impact:957` | `ITEM` |
| Charge / armed | P | `tickArmedTarget:1259,1295` | `DUST` |
| Silk Step | C | `blink:1431-1432` | `ring` x2 |
| Infestation | C | `summonSpiders:1611-1612` | `expandingRings`, `ITEM` |
| Infestation | L | `despawnSpider:1792` | `DUST` |

### Creeper (5)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Stab Shot | C/T | `stabShot:266,285` | `ELECTRIC_SPARK` x2 |
| Detonation | I | `detonate:336-348` | `EXPLOSION_EMITTER`, `SMOKE`, `FLAME` |

No windup VFX at all on Detonation. The creeper swell in the plan is wholly new.

### Fulminare (13)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Eye of the Storm | C | `eyeOfTheStorm:467-468` | `DUST`, `CAMPFIRE_COSY_SMOKE`, the cloud |
| Eye of the Storm | I | `eyeOfTheStorm:477-478` | `GLOW`, `ELECTRIC_SPARK` |
| Thundering Ascent | C | `thunderingAscent:652` | `EXPLOSION_EMITTER` |
| (shared) | - | `arcDust:694-700` | `DUST` x3 plus `ELECTRIC_SPARK`, the existing jagged-arc helper |
| (shared) | - | `arcCore:705` | `DUST_COLOR_TRANSITION` |
| (shared) | - | `flashBurst:741` | `END_ROD` |
| Lightning heal | I | `onLightningDamage:333` | `END_ROD` |

`arcDust` is the one place the current code already draws a jagged segmented beam. Phase 2 should
keep its geometry and re-emit through the new layer rather than replace it.

### Ice (16)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Freeze | I | `freezeEntity:743-747` | `DUST` x2, `BLOCK` |
| Freeze | L | `removeIceCube:879` | var particle |
| Ward | I | `wardImpact:430,433` | `BLOCK`, `ring` |
| Slowness aura | P | `startPassiveAura:607,624` | `BLOCK`, guarded `SNOWFLAKE` |
| Rimeguard | C | `RimeguardSession.formVfx:247` | `expandingRings` |
| Rimeguard | L | `aura:212,224` | `ring`, snowflake |
| Rimeguard | I | `damage:150` | `ring`, one per absorbed hit |
| Rimeguard | I | `shatterVfx:267,275` | `BLOCK`, `collapsingRings` |

`SNOWFLAKE_PARTICLE` at `:624` is a guarded static field, not a missing enum constant. Correct
defensive code, left alone.

### Incendium (32, the heaviest hex)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Fireball | I | `applyFireballHit:782-783` | `FLAME`, `LARGE_SMOKE` |
| Detonate | C/I | `detonate:898-900` | `EXPLOSION_EMITTER`, `FLAME`, `LAVA` |
| Meteor | T | `drawMeteorTrail:1188-1196` | `CAMPFIRE_COSY_SMOKE`, `FLAME` x2, `LAVA` x2, `DUST` x2 |
| Meteor | W | `drawMeteorRing:1314-1328` | `DUST` x2, `FLAME`, `LAVA`, the telegraph ring |
| Meteor | I | `meteorExplode:1365-1369` | `EXPLOSION_EMITTER`, `FLAME`, `LAVA`, `LARGE_SMOKE`, `DUST` |
| Meteor | I | `carveCrater:1402` | `BLOCK` |
| Mini meteors | I | `miniMeteorExplode:1494-1497` | `EXPLOSION`, `FLAME`, `LAVA`, `DUST` |
| Heat / Wildfire | P | `tickHeat:517-518`, `enterWildfire:1711-1712` | `FLAME`, `SOUL_FIRE_FLAME` |
| Lava swim | P | `applyLavaSwim:487` | `LAVA` |
| Smelter | P | `IncendiumWorkshop.onBlockBreak:135` | `FLAME` |

**Correction to my own first pass, and to the brief.** I recorded here that the meteor had no
travelling display entity, and section 5 of the brief likewise treats the spinning magma block as
new. Both are wrong: `createMagmaDisplay` at `:1136` already spawns a centred `MAGMA_BLOCK`
`BlockDisplay` at scale 2.5 with teleport interpolation, and `advanceRender` even compensates the
trail for the client-side interpolation lag. The real gaps were narrower and cheaper to close:
**no `setBrightness`** (so the rock took world lighting and arrived as a dark silhouette at night),
no rotation, and no glow outline.

### Lux (12)
Already on the shared layer throughout (built last session). Needs the section 5 upgrade, not
restructuring: `castSunlance:411-417`, `castHalo:474-489`, `castJudgement:558-572`,
`resolveJudgement:606`, `onMeleeUndead:654`, `onShot:686` (private trace), `tickLanternbearer:745`.

The only hex that already calls `Impact.at`.

### Sanguis (11)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Blood Surge | C | `drawSurge:857-895` | `ring`, `DUST`, `expandingRings` x2, `sphere` |
| Blood Surge | I | `drawSpray:910-915`, `drawVictimHit:926-929` | `DUST`, `BLOCK`, `helix` |
| Heal Channel | L | `tickChannel:1029` | `helix` |
| Bank mark | P | `tickMark:590` | `DUST` |
| Coagulate | C | `BottleCommand.feedback:203` | `DUST` |

### Sculk (10)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Scan | C | `castScan:554,573` | `expandingRings`, `SCULK_SOUL` |
| Black Hole | C | `SculkBlackHoleListener.cast:79-80` | `SONIC_BOOM`, `REVERSE_PORTAL` |
| Black Hole | L | `SculkBlackHoleTask.renderVFX:98-114` | `SMOKE`, `PORTAL`, `SOUL_FIRE_FLAME`, `ENCHANT` |
| Black Hole | L | `spawnCore:217` | `ITEM_DISPLAY`, one of only three display spawns in the plugin |
| Sculk Sphere | C/L | none | no particle VFX, but see the correction below |

**Second correction to my own first pass.** I wrote here that Sculk Sphere had no VFX and that the
dome was invisible. That is wrong, and in the most important possible way: `createSculkSphere` at
`:911` calls `buildSphereShellLayered`, which builds the dome out of **real sculk blocks**, saving
every original `BlockData` so the terrain is restored exactly when the dome ends. The dome is the
most physically visible effect in the plugin.

This also means section 5 of the brief must not be followed literally here. It asks for the dome to
be rebuilt "from `BlockDisplay` `SCULK` fragments", but real blocks obstruct movement and displays
do not, so swapping them would silently delete the ability's containment. That is a gameplay change,
which hard rule 1 forbids. The dome stays as blocks; only a cast flourish and interior ambience are
added on top.

The lesson from both corrections: the diagnosis in the brief was produced by disassembling the
built jar, and a jar does not show which of several visible effects a method actually produces. Two
of its premises about the two most spectacular abilities in the plugin were wrong in the same
direction, both claiming absent visuals that are in fact present.

### Speed (38, the most call sites)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Speed Dash | C | `onInteract:368-379` | `cone`, `ring`, `helix`, `GUST_EMITTER_SMALL`, `SWEEP_ATTACK`, `CLOUD` |
| Speed Dash | T | `startDashTrail:502-506`, `dashStreak:524-525` | `END_ROD`, `CLOUD`, `DUST`, `DUST_COLOR_TRANSITION`, `SMALL_GUST` |
| Backstab | C | `castBackstab:583-600` | `CLOUD`, `PORTAL`, `collapsingRings`, `line`, `ring`, `sphere`, gusts |
| Backstab | I | `onBackstabHit:311-315` | `CRIT`, `ENCHANTED_HIT`, `SWEEP_ATTACK`, `SMALL_GUST`, `DUST` |
| Ghost Mode | C | `onSpeedSwap:677-685`, `endGhost:800-802` | `CLOUD`, `sphere`, `collapsingRings`, `expandingRings` |
| Dodge | I | `onTakeHit:283-285` | `GUST`, `SWEEP_ATTACK`, `CLOUD` |
| Wayfarer | P | `startPassiveTask:199` | `END_ROD` |
| Fall | I | `onFallDamage:463-464` | `GUST`, `CLOUD` |

Speed is already the densest hex visually. It is the control case: if Speed still reads as weak
after Phase 1, the problem is not call volume.

### Strength (20)
| Ability | Phase | Site | Current |
|---|---|---|---|
| Heavy Blow | C | `onSwapHands:239-241` | `CRIT`, `ENCHANT`, arming |
| Heavy Blow | I | `onDealDamage:276-349` | `EXPLOSION`, `SOUL`, `SWEEP_ATTACK`, `CRIT` x2, `ring` |
| Bloodied | C | `castBloodied:547-549` | `expandingRings`, `sphere`, `DUST` |
| Stalker | P | `drawStalkerTrail:807` | `PrivateVfx.line`, owner-only pointer |
| Totem survive | I | `onTakeDamage:495-496`, `TotemHoldListener:315` | `TOTEM_OF_UNDYING`, `SOUL` |
| Passive | P | `startPassiveStrength:185-187` | `DUST`, `ENCHANT` |

### Mythic Anvil and rituals (28)
`MythicRitual` (22) and `LoadedAnvil` (2) are already the most animated code in the plugin: a real
multi-tick ritual with milestones, two `ITEM_DISPLAY` spawns and heavy sound layering. Out of scope
for section 5, but it is the in-house proof that multi-tick VFX reads well. The animator in Phase 1
should be able to express what `MythicRitual.run` does by hand.

### Sound-only sites (30)
`AbilitySounds` (11), `MythicAnvilManager` (4), `MythicRitual` (12), plus single cues in
`GetAllHexesCommand`, `HexRecipesCommand`, `HexCrystalListener`, `IceHexListener`.

---

## 5. What the sound layer already does

Section 4.5 asks for layered sounds. `AbilitySounds` **already implements this well** and should be
extended, not replaced:

- `Cue` is a list of `Layer(sound, volume, pitch, delayTicks)` with delayed layers scheduled
- Per-hex `FAMILIES` of 2-3 thematic layers
- Universal accents: `WHOOSH` (`entity.wither.shoot` at 1.8 pitch), `SWEEP`, `WEAK`
- Unknown sound ids play nothing rather than throwing

Genuinely missing, and all `SoundStack` needs to add: **per-play pitch jitter** and **volume
attenuation by `VfxLevel`**.

---

## 6. Pre-existing oddity, noted not fixed

Shipped `config.yml` stamps `config-version: 7` while `HexConfig.CONFIG_VERSION` is 25. A fresh
install therefore runs migrations 8 through 25 immediately against defaults that are already
current. It is harmless, because `retune` only writes when a key still holds the *old* default, so
every step no-ops, but it logs a misleading "migrated v7 to v25" line on first boot.

Called out here rather than changed, because it is not a VFX concern and the rule in the brief is to
never mix gameplay or infrastructure edits into VFX commits.
