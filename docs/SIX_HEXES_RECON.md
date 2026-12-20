# Phase 0 Recon — Six New Hexes

Augurium, Vinculum, Persona, Hasta, Aegis, Vorax. Written before any code, as the brief requires.
Everything below was checked against `paper-api-1.21.11-R0.1-SNAPSHOT` by compile probe or by
reading the source, not by assumption.

**Baseline build passes** (`mvn clean package`, JDK 26) before any change.

---

## 1. The blockers in section 8, all cleared

The brief named four things that could stop the plan. None of them do.

| Thing | Verdict |
|---|---|
| Spear materials | **Present.** `WOODEN_SPEAR`, `STONE_SPEAR`, `COPPER_SPEAR`, `GOLDEN_SPEAR`, `IRON_SPEAR`, `DIAMOND_SPEAR`, `NETHERITE_SPEAR` |
| Spear tag | **Present.** `Tag.ITEMS_SPEARS` |
| Nautilus mounts | **Present.** `EntityType.NAUTILUS`, plus `ZOMBIE_NAUTILUS` and `HAPPY_GHAST` |
| `PlayerElytraBoostEvent` | **Present**, but in `com.destroystokyo.paper.event.player`, **not** `org.bukkit` |
| `EntityMountEvent` / `EntityDismountEvent` | **Present** in `org.bukkit.event.entity` (not the old spigot package) |
| `Mannequin` | Present (confirmed in a previous session; Persona does not need it) |

So **no stop-and-ask is triggered.** Hasta gets a real spear base and Aegis a real shield base.

## 2. Every other API the six hexes need

All verified present:

- **Events:** `PlayerItemConsumeEvent`, `PlayerTeleportEvent` (with `TeleportCause.ENDER_PEARL`),
  `PlayerRiptideEvent`, `EntityRegainHealthEvent`, `EntityBreedEvent`, `EntityToggleGlideEvent`,
  `EntityPickupItemEvent`, `EntityDeathEvent`, `PiglinBarterEvent`, `FurnaceExtractEvent`.
- **Entities:** `Interaction` with `setInteractionWidth`, `setInteractionHeight`, `setResponsive` —
  Aegis's barrier hit-box. `ItemDisplay`, `BlockDisplay`, `TextDisplay` all as used elsewhere.
- **Potion categories:** `PotionEffectType#getEffectCategory()` returning `PotionEffectType.Category`.
  Note there are **two** similar accessors: `getCategory()` returns `PotionEffectTypeCategory`, and
  `getEffectCategory()` returns the nested `PotionEffectType.Category`. The brief specifies the
  latter, which is the one Vinculum's Transfusion will use.
- **Materials:** every item in Vorax's 15-row feed table, every Vorax whitelist block, every crystal
  ingredient, and `BARRIER` for Aegis.

### One material correction

`Material.CHAIN` **does not exist** on 1.21.11. It is **`IRON_CHAIN`**, the plain chain having been
renamed when the copper variants arrived. The crystal table in the brief lists `CHAIN` for
Vinculum's corner ingredient; it will be `IRON_CHAIN`. This already bit the Aurum rework once.

## 3. Candle colours: one repeat is unavoidable

Thirteen crystals already exist. Twelve use a candle; Altum uses a `PRISMARINE_SHARD`.

| Taken | Hex |
|---|---|
| `BLACK_CANDLE` | strength |
| `BROWN_CANDLE` | tempus |
| `CANDLE` (plain) | lux |
| `GRAY_CANDLE` | gravitas |
| `LIGHT_BLUE_CANDLE` | ice |
| `LIGHT_GRAY_CANDLE` | pallor |
| `ORANGE_CANDLE` | incendium |
| `PINK_CANDLE` | aurum |
| `PURPLE_CANDLE` | speculum |
| `RED_CANDLE` | sanguis |
| `WHITE_CANDLE` | aranea |
| `YELLOW_CANDLE` | speed |

**Free: exactly five** — `MAGENTA`, `LIME`, `CYAN`, `BLUE`, `GREEN`. Six hexes need a crystal, so
**one colour must repeat**, which the brief anticipates.

The five requested colours that are free are assigned as specified: augurium `MAGENTA`, vinculum
`CYAN`, persona `GREEN`, hasta `BLUE`, aegis `LIME`.

**Vorax takes the repeat.** The brief asks for `BLACK_CANDLE` "if free, else any free colour"; it is
not free (strength has it) and no colour is left, so Vorax reuses `BLACK_CANDLE` with, per the
brief's own fallback: a distinct display name ("Maw Crystal"), an enchantment glint, and a reserved
`hexedalpha:vorax_crystal` item model shipped blank.

**This is safe for recipes.** Crystals are identified by PDC, not by material, and the shaped recipes
differ by ingredient: strength is `GOLD_INGOT` / `BLAZE_POWDER` /
`NETHERITE_UPGRADE_SMITHING_TEMPLATE`, Vorax is `ROTTEN_FLESH` / `BONE_BLOCK` / `SNIFFER_EGG`. A
collision check across all 19 crystals (candle material and ingredient triple) is part of the
verification for this work.

## 4. Architecture: three of the brief's assumptions are already satisfied

The brief's section 1 lists rules learned from the Tempus/Gravitas bugs. Three are already done, so
there is no conversion work:

1. **Forge dispatch.** `HexForge.forge()` already dispatches on `hexIdOf()` through a `switch` with
   `default -> null` (11 sword cases, plus four non-sword branches handled up front: TRIDENT for
   Fulminare, BOW for Aranea, MACE for Gravitas, axe for Pallor, and Ice's own factory). The boolean
   chain is gone. Adding a hex means adding a `case`.
2. **Forge self-test.** `GetAllHexesCommand.selfTest(Logger)` already forges every registered hex
   onto its base at startup and warns on `null`. The six new ids are covered automatically by being
   in the `HEXES` table; no extension needed.
3. **Meter font.** `core/text/MeterBar.DEFAULT_FONT` is already `hexedalpha:meter` with a
   `bar-color` config key per meter. Persona's Applause, Aegis's Bulwark and any other new meter use
   `MeterBar.build(...)` and get the right behaviour for free. Incendium and Sanguis stay on
   `hexedalpha:cinder` deliberately.

## 5. The cast-event hook: where it can actually go

The brief wants `HexAbilityPreCastEvent` fired from "the shared cast entry point — each listener's
`guarded(abilityKey, player, Runnable)` wrapper".

**Nine listeners have that wrapper**, with the signature `guarded(String, Player, Runnable)`. But it
is not only used for ability casts: Gravitas calls it with `"anchor-impact"`, Aurum with
`"midas-stack"`, Speculum with `"jackpot-payout"`. Firing a **cancellable** pre-cast event for those
would let Persona's Hush cancel an impact that has already been paid for, which is a gameplay bug
rather than a feature.

**The fix is a filter, not more edits.** A shared `core/AbilityGate.allowed(player, abilityKey)`
fires the event only when `AbilityCatalog.get(abilityKey) != null`. Internal names like
`anchor-impact` are not in the catalog, so they are never gated, and every real ability key is. One
helper, one line in each of the nine `guarded()` methods, no behaviour change anywhere else.

For the **post** event, `CooldownManager.start(Player, String, long)` remains the single reliable
success signal, exactly as `AbilityCastLog.record` already uses. `HexAbilityCastEvent` fires there.

Known consequence, carried forward from the cast log: an ability with **no cooldown** never fires the
post event. The only ones are Aranea's mode cycle and a few utilities, none of which Augurium's
Hubris or Persona's Punchline need to observe.

## 6. Holding semantics for Aegis

`Hex.holds(Player)` is a plain overridable method defaulting to the main hand, so Aegis can override
it to "either hand" without touching the base class. The work is in the three consumers:

- `HexRegistry.heldBy(Player)` returns **one** hex (first match wins). It needs a second accessor
  that can return both a main-hand hex and Aegis.
- `HexCooldownDisplay` builds one slot line from `heldHex(player)`. It needs to compose two.
- `PassiveAuraTask` uses `registry.heldBy` for the palette; the brief says the aura follows the
  **main-hand** hex, so it keeps using the single-hex accessor.

This is the only part of this work that changes shared display code, so it is the part most likely
to affect an existing hex's appearance. It goes in with Aegis, not in Phase 1, and the other five
hexes do not depend on it.

## 7. Patterns to copy

| Need | Copy from |
|---|---|
| Hex package skeleton | `GravitasHex` (most recent, has sessions) |
| Session with its own task | `GravitasOrbitSession`, `AurumPelletSession`, `RimeguardSession` |
| Projectile session | `GravitasStoneProjectile`, `AurumPelletSession` |
| Resource meter | `AurumHexListener.buildCoinBar` + `MeterBar` |
| Non-sword base | `AraneaHex` (bow), `GravitasHex` (mace), `PallorHex` (axe) |
| Rooting / anchoring | `AraneaHexListener` snare, `PallorHexListener.root` |
| Raytrace targeting | `LuxHexListener` + `core/LookUtil` |
| Weapon-PDC state | `StrengthHexItem.stalkerChargesKey` (charges in weapon PDC) |
| Player-PDC state | `AurumHexListener` Coin, `TempusHexListener` Borrowed Time |
| Clickable chat | nothing yet; Vinculum's `[Accept Pact]` is the first |
| Interact handler | `AurumHexListener.onRepossessedUse` (hand check, DENY check, debounce) |

## 8. Risks and open questions

1. **Persona's mask as a passenger.** Mounting an `ItemDisplay` on the player as a passenger
   interacts badly with vehicles and elytra in practice. The brief already names the fallback (a
   `TextDisplay` glyph above the head) and I expect to need it; it will be decided by testing, and
   the fallback is what ships if passengers misbehave.
2. **Vinculum's Borrowed Passive is 20 rows across 16 hexes.** It is the largest single table in the
   plugin and the most likely place for a silent gap. It will be a config-driven map with an explicit
   "missing id does nothing" rule, and the recon table above is the checklist.
3. **Aegis next to a main-hand hex** is the one genuinely new interaction in the batch: two hexes
   held at once, two action-bar lines, and `allow-with-other-hex` gating. Balance-wise this is the
   item to watch, as the brief notes.
4. **Hasta's speed sampler** must read the **root vehicle**, not the player: a player in a minecart
   has near-zero personal velocity. `Entity#getVehicle()` walked to the root is the approach.
5. **Vorax's stomach in weapon PDC** means a dropped or traded weapon carries its contents. That is
   intended ("your inventory is your build") but worth confirming it is not an exploit vector for
   stacking three weapons.
6. **Anti-cheat** remains unverified for every movement ability in the plugin. Hasta's Momentum Bank
   (a vehicle dash) and Vinculum's Swap (a teleport) add two more. This has been an open question
   since the Aranea grapple and is still unanswered.

## 9. Phase 0 exit

- [x] Spear materials and tag confirmed
- [x] Nautilus mount confirmed
- [x] `PlayerElytraBoostEvent` and mount/dismount event packages confirmed
- [x] Every material, event and entity in sections 4 and 5 confirmed present
- [x] Candle audit done; one repeat required and assigned
- [x] Forge dispatch, self-test and meter font already satisfy section 1
- [x] Cast-hook strategy decided (catalog-filtered gate)
- [x] Baseline build passes
- [x] No stop-and-ask triggered
