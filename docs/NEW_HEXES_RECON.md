# Phase 0 Recon — Six New Hexes

Verified against source on 2026-10-14, Paper API `1.21.11-R0.1-SNAPSHOT`, built with JDK 26.

**Baseline build command:** `mvn -q clean package` (with `JAVA_HOME` set to `C:\Program Files\Java\jdk-26`).
**Baseline status: PASSES** before any changes.

---

## 1. Corrections to §2 of the megaprompt

§2 was reverse-engineered from a compiled jar. Most of it is right. These are wrong and matter.

### 1.1 `config-version` is 24, not 7 — bumping to 8 would be a regression

| Where | Value |
|---|---|
| `HexConfig.CONFIG_VERSION` (code) | **24** |
| `config.yml` shipped `config-version:` | **7** |

The megaprompt says "currently 7 → 8". Setting 8 would make `migrate()` re-run every step from 9 to 24
on every server, and would then sit *below* the real version forever. **The bump is 24 → 25.**

The 7-in-the-file / 24-in-code split is pre-existing and harmless: a fresh install writes the shipped
file at 7, `migrate()` runs steps 8–24 (every `retune` finds an already-current value and no-ops), then
stamps 24. The only symptom is one "migrated v7 -> v24 (0 value(s) updated)" line at first start.

### 1.2 Altum's crystal is no longer a candle

§5 says "existing ones observed: ORANGE, RED, WHITE, YELLOW, BLACK, LIGHT_BLUE, plus Altum's". Altum's
crystal is now **`PRISMARINE_SHARD`**, changed deliberately so it cannot be placed as a block.

**All six requested crystal materials are free.** No clash, no substitution needed:

| Hex | Crystal | Free? |
|---|---|---|
| Lux | `CANDLE` (undyed) | yes |
| Tempus | `BROWN_CANDLE` | yes |
| Gravitas | `GRAY_CANDLE` | yes |
| Speculum | `PURPLE_CANDLE` | yes |
| Pallor | `LIGHT_GRAY_CANDLE` | yes |
| Aurum | `PINK_CANDLE` | yes — the `LIME_CANDLE` fallback in §5.6 is not needed |

Taken today: ORANGE (Incendium), RED (Sanguis), WHITE (Aranea), YELLOW (Speed), BLACK (Strength),
LIGHT_BLUE (Ice), PRISMARINE_SHARD (Altum).

### 1.3 `HexCrystalItem.Crystal`'s first material field is named `candle`

The record is `Crystal(hexId, candle, displayName, colour, corner, edge, centre)`. Since Altum moved to
a shard the name is already a slight lie; adding six candles does not make it worse, but a rename to
`material` would be tidier if touched.

### 1.4 Speed's passives have shrunk

§2.3 and §5 assume the scout kit. **Sure Footing, Slipstream and Step Assist have all been removed.**
`ScoutPassives` now contains Wayfarer only, plus two retained `LEGACY_*` keys whose sole job is to strip
attribute modifiers the removed features left in player data.

**This is the pattern to copy for every new attribute modifier** (Gravitas knockback-resistance and
`JUMP_STRENGTH`, Tempus `MAX_HEALTH`): a modifier is written into player data and survives restarts, so
the key must outlive the feature.

### 1.5 `/hexes` is aliased to `/hexweapons`; its bottom row is Mythic Anvil only

Everything else in §2.2 verified present and correctly described.

---

## 2. Verified-present core services

All of these exist at the paths §2.2 implies:

`HexRegistry` · `HexConfig` · `CooldownManager` · `AbilityCatalog` · `AbilityFeedback` ·
`AbilitySounds` · `Messages` · `Trust` · `Concealment` · `Combat` · `UniqueHexRegistry` ·
`HexCrystalItem` · `lore/LoreBuilder` · `lore/Trigger` · `lore/HexColors` · `vfx/HexPalette` ·
`vfx/HexShapes` · `vfx/PrivateVfx` · `vfx/Impact` · `vfx/VfxSession` · `vfx/VfxBudget` ·
`vfx/PassiveAuraTask` · `region/RegionGuard` · `port/PacketHider` · `SculkHex/SculkInvisibilityManager`

**Config path confirmed:** `HexConfig.path()` builds `hexes.<hexId>.abilities.<ability>.<key>`.
Top-level blocks (`crystals:`, `recipes:`, `mythic-anvil:`, and each hex's `weapon:`) are **not**
reachable through the typed accessors and must be read via `cfg.section("<absolute.path>")`. This has
already bitten twice in this codebase.

---

## 3. API verification for the new specs

Everything compiles against the imported Paper. **No stop-and-ask triggered.**

### 3.1 The one that could have blocked us: `Mannequin` exists

`org.bukkit.entity.Mannequin` is present, so Speculum's Doppelgänger needs no ArmorStand or ProtocolLib
fallback.

One correction to §5.4: `setProfile` takes a **`ResolvableProfile`**, not a `PlayerProfile`. The bridge:

```java
mannequin.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
```

Useful members: `setImmovable(boolean)`, `setDescription(Component)`, `getEquipment()`,
`setSkinParts(SkinParts)`, `validPoses()`.

### 3.2 Materials — all present

Crystals: `CANDLE`, `BROWN_CANDLE`, `GRAY_CANDLE`, `PURPLE_CANDLE`, `LIGHT_GRAY_CANDLE`, `PINK_CANDLE`.

Ingredients: `GLOWSTONE`, `SHROOMLIGHT`, `BEACON`, `GLOWSTONE_DUST`, `CLOCK`, `SAND`,
`RECOVERY_COMPASS`, `OBSIDIAN`, `BREEZE_ROD`, `LODESTONE`, `HEAVY_CORE`, `TINTED_GLASS`,
`AMETHYST_SHARD`, `END_CRYSTAL`, `PALE_OAK_LOG`, `RESIN_CLUMP`, `CREAKING_HEART`, `GOLD_BLOCK`,
`GILDED_BLACKSTONE`, `PIGLIN_HEAD`.

Gameplay: `MACE`, `LIGHT`, `PALE_HANGING_MOSS`, `PALE_MOSS_BLOCK`, `PALE_MOSS_CARPET`,
`PALE_OAK_SAPLING`, `COBBLESTONE`, `CAVE_AIR`, the three ingots.

Tags: `Tag.ITEMS_AXES`, `Tag.ITEMS_SWORDS`, `Tag.ENTITY_TYPES_UNDEAD`.

### 3.3 Attributes, effects, events — all present

`Attribute.JUMP_STRENGTH` / `MAX_HEALTH` / `KNOCKBACK_RESISTANCE` / `MOVEMENT_SPEED`.

`PotionEffectType.ABSORPTION` / `GLOWING` / `NIGHT_VISION` / `HASTE` / `MINING_FATIGUE` / `SLOWNESS` /
`INVISIBILITY` / `SPEED`.

`EntityToggleGlideEvent` · `PiglinBarterEvent` · `GenericGameEvent` · `BlockReceiveGameEvent` ·
`EntityPotionEffectEvent` · `PlayerToggleSprintEvent`.

### 3.4 Mechanics confirmed

- **Light blocks:** `Material.LIGHT.createBlockData()` casts to `org.bukkit.block.data.type.Light`,
  `setLevel(int)` works. Place with `setBlockData(data, false)` to suppress physics.
- **Raytracing:** `World#rayTraceEntities(Location, Vector, double range, double raySize, Predicate)`.
- **Line of sight:** `Player#hasLineOfSight(Entity)`.
- **Input (if ever needed):** `Player#getCurrentInput()` returns `org.bukkit.Input` — note the package
  is `org.bukkit`, **not** `org.bukkit.input`.

---

## 4. The real "add a hex" checklist

Derived from what adding Aranea actually touched. **Fifteen** places, and missing one produces a
half-registered hex that fails subtly rather than loudly.

1. `XHex/XHex.java` — `id()`, `isHexedWeapon()`, `abilityKeys()`, `onDisable()`
2. `XHex/XHexItem.java` — key, `createXHex()`, `isXHex()`, `buildHexedWeaponLore()`
3. `XHex/XHexListener.java` — abilities, passives, curse, cleanup, `getInstance()`
4. `XHex/XHexCommand.java`
5. `HexedAlpha.java` — `hexRegistry.register(new XHex())`
6. `HexedAlpha.java` — `guardedStep("X listener", () -> pm.registerEvents(...))`
7. `HexedAlpha.java` — `registerCommand("getxhex", new XHexCommand())`
8. `plugin.yml` — command block **and** permission
9. `core/lore/HexColors.java` — accent constant
10. `core/vfx/HexPalette.java` — enum entry (drives `PassiveAuraTask` via `fromId`)
11. `lore/HexLore.java` — `xBody` / `xItem` / `xBlade`
12. `Codex/HexCodex.java` — `HexEntry` (with the right base `Material` and weapon label)
13. `Commands/GetAllHexesCommand.java` — `HexDef` (base `Material`, null = configured sword)
14. `core/AbilityCatalog.java` — one `put()` per ability key, **including non-ability keys** that use
    `denyCooldown` (precedent: `coagulate`, `icecutter`)
15. `MythicAnvil/HexForge.java` — **four** sites: `hexIdOf`, `isHexItem`, `isAlreadyHexed`, and the
    `forge` branch. Non-sword bases also need `isForgeableWeapon`.

Plus, for crystals: `HexCrystalItem.CRYSTALS` static block, and `HexRecipes.registerCrystals()` reads
that table (no material literals live in `HexRecipes`). Unlock triggers go in
`HexRecipes.registerUnlockTriggers()`.

**`HexForge` has four lists and all four must be updated.** Sanguis was missing from two of them for
several releases: the anvil silently refused the hex item, and a forged Bloodletter read as un-hexed so
it could be re-forged with a second hex. Both now fixed — do not repeat it.

---

## 5. Gestures as they actually work

| Gesture | Where | Reuse |
|---|---|---|
| `SWAP_HANDS` / `SHIFT_SWAP_HANDS` | `PlayerSwapHandItemsEvent`, **always `setCancelled(true)`** for holders so the offhand never swaps | Altum, Aranea, Sanguis |
| Double right-click | `lastDetonateClick` map + `DETONATE_DOUBLE_CLICK_MS` window | `IncendiumHexListener` |
| Double left-click | `lastLeftClick` map + `DOUBLE_CLICK_MS` (400ms) | `AltumHexListener.onInteract` (Typhoon) |
| `SHIFT_HIT` | `EntityDamageByEntityEvent` + `player.isSneaking()` | Ice Freeze |
| Repeated sneak | `PlayerToggleSneakEvent` counter | Altum Quickening |

**There is no shared double-click helper.** Each hex keeps its own `Map<UUID, Long>` and window
constant. Six new hexes using `DOUBLE_SNEAK` is the moment to extract one — recommend
`core/Gestures.java` with `doubleTap(UUID, String key, long windowMs)`.

**Trigger enum:** there is no `SHIFT_DOUBLE_LEFT_CLICK`; the constant is `DOUBLE_SHIFT_LEFT_CLICK`.
There is no `DOUBLE_SNEAK`-with-shift variant beyond `DOUBLE_SNEAK` and `REPEATED_SNEAK`.

---

## 6. Resource meters on the action bar

`HexCooldownDisplay` is the **single action-bar writer**; no listener sends the bar itself.

- At most one 182px meter, through a fixed-width path (`resourceBar`). Incendium's Heat and Sanguis's
  Blood both use it and are mutually exclusive because `heldHex()` returns one hex.
- Smaller indicators (Ice Preserved, Altum Parched, Incendium Doused, Sculk Lightbound, Aranea mode)
  ride the **slot line**, appended before `display.font(DEFAULT_FONT)`.
- **Font is an inherited style in Adventure.** Never append to a font-carrying component — this has
  shipped broken twice. Build indicator parts as siblings under `Component.empty()`.
- `Glyphs.join(List.of())` returns `Component.empty()`, so an empty `abilityKeys()` is safe (Aranea
  relies on this).

**Three new meters (Lux Radiance, Gravitas Mass, Aurum Coin) cannot all share the 182px path** — but
they never need to, since a player holds one hex at a time. Tempus's hourglass is a slot-line indicator.

---

## 7. Invisibility today — what `core/Visibility` must hook

| Source | Mechanism |
|---|---|
| Sculk | `SculkInvisibilityManager` + `PacketHider`, re-applied from the Sculk passive task every tick while held |
| Speed Ghost Mode | timed window in `SpeedHexListener`, `ghostUntil` map |
| Vanilla | `PotionEffectType.INVISIBILITY` |
| Sculk Scan glow | `PacketHider.restrictGlow` **strips** the glow bit per viewer rather than injecting |

`PacketHider` is a shared singleton and the Sculk invisibility path must not be restructured. A
`Visibility.isSuspended` guard is one line at each re-application site — that is within the §8 budget
for touching existing hexes.

---

## 8. `HexConfig.migrate()` / `CONFIG_VERSION`

- `migrate()` runs `if (version < N)` blocks in order, then stamps `CONFIG_VERSION` and saves.
- `retune(path, oldDefault, newDefault)` writes **only** if the key still holds the old default, so a
  hand-tuned value is never clobbered. Whole numbers are written as ints.
- `rename(oldPath, newPath)` moves a value and deletes the old key.
- A **new section needs no migration step** — absent keys fall back to the code defaults.

**So the six new hexes need only the version bump (24 → 25) plus the config sections.** A migration step
is required only if a *default changes later*.

---

## 9. Risks and open questions for Phase 1+

1. **`AbilityCastLog` touches ~26 cast sites across ten hexes.** Mechanical, but it is the single
   largest edit to existing code and the only one that could regress a shipped hex. Recommend it as its
   own commit, with a grep-verified count before and after.
2. **`MimicContext` power scaling is the hardest item in the whole spec.** §4.4 asks for a multiplier
   applied inside `Combat.trueDamage` *and* an ability-damage listener, scoped to 200 ticks of
   caster-attributed tasks. There is currently **no tagging that distinguishes ability damage from
   melee** — Sculk's Lightbound had to invent an `abilityDamageDepth` counter for exactly this problem.
   That counter is the nearest precedent and should probably be generalised rather than duplicated.
3. **Speculum is specified to mimic `tithe` and `rootbound`**, which belong to Aurum and Pallor. Build
   order in §7 puts Speculum last, which is correct.
4. **Gravitas's mace-smash bonus** has no clean API; it will be an approximation of the vanilla formula
   and must say so in a comment, as §5.3 allows.
5. **Pallor's Resin Heart cancels death before totems.** That interacts with Strength's Unbowed curse
   (totems cannot enter the inventory) and Sanguis's Clotting floor. Needs explicit ordering.
6. **Anti-cheat is still untested** on the Aranea grapple (`max-speed: 1.9`) and the Incendium lava
   swim. Gravitas's `slam-velocity: -3.5` adds a third unverified movement interaction.

---

## 10. Phase 0 exit

- [x] Core services verified present
- [x] Every material, attribute, effect and event in §5 verified to exist
- [x] `Mannequin` confirmed — no fallback needed, no stop-and-ask
- [x] Real 15-point integration checklist recorded
- [x] Gesture, meter, invisibility and migration mechanics confirmed
- [x] Baseline build passes
