# MEGAPROMPT — Six New Hexes: Augurium, Vinculum, Persona, Hasta, Aegis, Vorax

> Paste everything below into your coding agent (Claude Code or similar) with the HexedAlpha **source repository** open as the working directory.

---

## 0. Role and job

You are a senior Paper plugin engineer on **HexedAlpha** (`me.Beheld.hexedAlpha`, Paper `api-version: 1.21.11`, Adventure/MiniMessage, optional ProtocolLib + WorldGuard).

Add **six new hexes**, each built around a mechanic no existing hex has:

| id | Name | Base item | Core mechanic |
|---|---|---|---|
| `augurium` | **The Omen** | sword | Delayed conditional traps (prophecies) |
| `vinculum` | **The Pact** | sword | A two-player bond; your kit borrows from your partner's hex |
| `persona` | **The Masks** | sword | Three stances, six abilities, transition moves |
| `hasta` | **The Lance** | spear (1.21.11) | Damage from real measured speed; mounted combat |
| `aegis` | **The Bulwark** | shield | The first non-weapon hex; blocked damage becomes energy |
| `vorax` | **The Maw** | axe | Feed it items; your inventory is your build |

The design for each is in §5. Your freedom is in **implementation**, not design. Don't invent or rename abilities, or change numbers, unless something is impossible on the API; then follow §8.

**Definition of done:** builds cleanly; every new hex can be crafted (crystal + Mythic Anvil), given via `/get<id>hex` and `/getallhexes`, and appears in `/hexes` and `/hexrecipes`; every ability works as specified with config-driven values; `/hexreload` hot-applies; nothing leaks across death, quit, world change, reload or stop; **no existing hex changes behaviour** except the one-line hooks in §4.

---

## 1. Lessons from recent bugs — non-negotiable rules

These bugs shipped in the last batch (Tempus, Gravitas). Do not repeat them:

1. **Forge dispatch.** `HexForge.forge()` once forgot Tempus in its hand-maintained boolean guard. Every new hex must go through a **single `hexIdOf()`-based dispatch** (`switch`/`Map`, `default → null`). If the forge still uses the boolean chain, convert it first. Extend the forge **self-test** (forge every registered hex onto its base at startup, warn on `null`) to cover the six new ids.
2. **Gameplay never lives in `VfxAnimator` clips.** Clips are cosmetic and are silently dropped under budget (only `MAJOR` bypasses the cap). Every timed mechanic (sessions, projectiles, zones, tethers, windows) is a **session class driven by its own `BukkitRunnable`** (pattern: `TyphoonSession`, `RimeguardSession`, `LifelineSession`, the Gravitas sessions). Sessions call the VFX layer, wrapped in `safeVfx`.
3. **Interact events.** For any right-click ability: `ignoreCancelled = false` + check `event.useItemInHand() != Event.Result.DENY`; `if (event.getHand() != EquipmentSlot.HAND) return;`; a per-player debounce (≥ 4 ticks); and cancel the event when the ability fires. Air clicks with items that have no use action arrive **pre-cancelled**.
4. **Per-tick needs per-tick code.** Anything timing- or movement-sensitive (landing, speed sampling, sinking, rooting) runs in a 1-tick task over a **cached set of current holders**, not the 20-tick passive task, and never scans every online player.
5. **Meter bars** use the font **`hexedalpha:meter`** (white glyph, `U+E000`–`U+E014`, in resource pack v1.7) tinted from a `bar-color` config key. Never reuse `hexedalpha:cinder` (Incendium's pre-coloured glyph).
6. **Design rules** (`docs/DESIGN_RULES.md`): perks and curses are **enforced server-side** (nothing a client can replicate with fullbright or mods), and **curses never reveal a player's position**. Curses are situational stat costs.

---

## 2. Phase 0 — Recon (mandatory before code)

1. Read `HexedAlpha`, all of `core/` (incl. `lore/`, `vfx/`, `region/`, `port/`), `lore/HexLore`, `HexRecipes`, `AnvilListener`, `MythicAnvil/*`, `Codex/HexCodex`, `Commands/GetAllHexesCommand`, `HexCooldownDisplay`, `plugin.yml`, `config.yml`, `docs/*`.
2. Read reference hexes end to end: `AltumHex` (sessions, tether, gestures), `AraneaHex` (non-sword base, mode cycling, rooting/anchoring, summons), `IncendiumHex` (resource meter), `GravitasHex` (fixed sessions, meter on `hexedalpha:meter`), `LuxHex` (raytrace targeting, `LookUtil`, `Visibility`).
3. Confirm on the 1.21.11 jar: the spear materials and tag (e.g. `WOODEN_SPEAR`…`NETHERITE_SPEAR`, `Tag.ITEMS_SPEARS` or equivalent); the nautilus mount entity types; `Mannequin` availability; `PlayerElytraBoostEvent`; `EntityMountEvent` / `EntityDismountEvent` packages.
4. Write `docs/SIX_HEXES_RECON.md`: the real "add a hex" checklist, the gesture helpers you'll reuse, how holding/carrying is computed, which candle colours are free (§5 crystal table), and any API gaps.
5. Run the build and confirm it passes before changing anything.

---

## 3. Global engineering rules

- Match the codebase: `XHex/` package with `XHex`, `XHexItem`, `XHexListener`, `XHexCommand`, plus session classes. Copy the closest reference hex as a template.
- Everything tunable is in config under `hexes.<id>.…`, code defaults equal to §5, with an inline `#` comment on every key (house style). **Bump `config-version`**; new sections are additive.
- Trust, RegionGuard (abilities and terrain), spectator/creative exclusion and PvP flags on **every** ability and every placed block.
- No leaks: every display/helper entity → `VfxSession.register`, `setPersistent(false)`; every placed block (barriers, etc.) tracked and reverted; every `AttributeModifier` namespaced and removed; every task cancelled in `shutdown()`.
- Persist anything a relog would otherwise reset (bonds, stored omens, stomach contents, banked momentum) in player PDC or the weapon's PDC as noted.
- Respect the VFX budget; no per-tick O(players²).

---

## 4. Phase 1 — Shared infrastructure (build first)

### 4.1 Hex ability events (Augurium, Persona, Vinculum and future hexes depend on these)
- `HexAbilityPreCastEvent` (cancellable): `player`, `hexId`, `abilityKey`. Fire it from the shared cast entry point — each listener's `guarded(abilityKey, player, Runnable)` wrapper is the natural single hook. If cancelled, the ability doesn't run and **no cooldown starts**; show the caster a short deny message from whoever cancelled it.
- `HexAbilityCastEvent` (post): fired when a cast **succeeds**. The reliable success signal is `CooldownManager.start(player, key, ms)`. Fire from there (one place), resolving `hexId` via `AbilityCatalog`/`HexRegistry`.
- `CooldownManager.extend(player, key, extraMs)`: adds time to an active **or the next** cooldown of that key (store a pending extension consumed by the next `start`).
- These are one-line hooks in existing code. Do not alter existing hex behaviour.

### 4.2 Telegraph registry (Augurium Foresight)
`core/Telegraph.announce(Location impact, double radius, int ticksUntilImpact, UUID sourcePlayer)`. Add **one-line calls** in existing telegraphed abilities: Incendium Meteor Strike (on lock-in), Gravitas Anchor (on cast), Lux Sunlance (on cast), Fulminare Eye of the Storm (per strike), Ice Rimeguard (on cast). Listeners (Augurium) subscribe.

### 4.3 Holding semantics for off-hand hexes (Aegis)
`Hex.holds(Player)` defaults to main hand. Allow a hex to override to "main **or** off hand" (Aegis). Update `HexRegistry.heldBy`, `HexCooldownDisplay` and `PassiveAuraTask` to handle a player holding **two** hexes (main-hand sword hex + Aegis shield): the action bar shows both hexes' slots (main hand first), and the aura shows the main-hand hex.

### 4.4 New base items in `HexForge` and `/getallhexes`
- `hasta` → any spear (tag from Phase 0). `aegis` → `SHIELD` only. `vorax` → any axe. The other three → swords.
- `/getallhexes` bases: Hasta `IRON_SPEAR` (or the netherite spear if the default-weapon config is netherite), Aegis `SHIELD`, Vorax `NETHERITE_AXE`.
- Keep the Fulminare-style enchant application from leaking onto new bases.

### 4.5 Speed sampler (Hasta)
`core/SpeedSampler`: for players in a cached set (Hasta holders), each tick record the position of the **root vehicle** (or the player if not mounted). Expose `blocksPerSecond(player)` as a 5-tick moving average, horizontal + vertical (3D). Clear on quit, world change, teleport.

### 4.6 Bond store (Vinculum)
`core/PactStore`: a symmetric bond between two UUIDs, persisted in both players' PDC (so it survives restarts even if one is offline), with `partnerOf(uuid)`, `bond(a,b)`, `breakBond(a, reason)`, and a lockout map with expiry. Clean up dangling bonds on load (a partner whose PDC no longer points back).

**Phase 1 exit:** build passes, all existing hexes behave identically (spot-test Altum Typhoon, Incendium Meteor Strike, Lux Sunlance, Gravitas Anchor, Sanguis Blood Surge), the events fire (log at debug), and the self-test is clean.

---

## 5. The six hexes

Conventions: **F** = `SWAP_HANDS`, **Shift+F** = `SHIFT_SWAP_HANDS`, **Shift+Hit** = `SHIFT_HIT`, **Double Sneak** = `DOUBLE_SNEAK`, **Shift+RMB** = sneak + right-click. Config path prefix is `hexes.<id>.abilities.`. Damage in HP (2 HP = 1 heart). Lore uses hearts.

### Crystals, palettes, models (shared table)

| id | Crystal (candle — verify free, §2) | Corner / Edge / Centre | Palette (primary / secondary) | VFX accent | Unlock trigger (pickup) | Item model (reserved, ship blank) |
|---|---|---|---|---|---|---|
| augurium | `MAGENTA_CANDLE` "Omen Crystal" | `OMINOUS_BOTTLE` / `AMETHYST_SHARD` / `ENDER_EYE` | `#c77dff` / `#6a2c91` | `WITCH`, `ENCHANT` | `OMINOUS_BOTTLE` | `minecraft:the_omen` |
| vinculum | `CYAN_CANDLE` "Pact Crystal" | `CHAIN` / `LEAD` / `HEART_OF_THE_SEA` | `#7ff2e6` / `#1f8a80` | `END_ROD`, `HEART` (only on bond) | `LEAD` | `minecraft:the_pact` |
| persona | `GREEN_CANDLE` "Mask Crystal" | `CARVED_PUMPKIN` / `INK_SAC` / `SKELETON_SKULL` | `#f4f1de` / `#3d405b` | `NOTE`, `SMOKE` | `CARVED_PUMPKIN` | `minecraft:persona` |
| hasta | `BLUE_CANDLE` "Lance Crystal" | `SADDLE` / `IRON_INGOT` / `HORSE_ARMOR` (any) | `#cfd8e3` / `#3b5b8c` | `CLOUD`, `SWEEP_ATTACK` | `SADDLE` | `minecraft:hasta` |
| aegis | `LIME_CANDLE` "Bulwark Crystal" | `IRON_BLOCK` / `SHIELD` / `HEAVY_CORE` | `#e3e3e3` / `#5a6b7a` | `ELECTRIC_SPARK`, `BLOCK(IRON_BLOCK)` | `SHIELD` | `minecraft:aegis` |
| vorax | `BLACK_CANDLE` if free, else any free colour | `ROTTEN_FLESH` / `BONE_BLOCK` / `SNIFFER_EGG` | `#b5651d` / `#4a2511` | `ITEM` (of the item eaten), `BURP`-style sound | `ROTTEN_FLESH` | `minecraft:vorax` |

If candle colours run out, a colour may repeat: crystals are PDC-identified. Give the duplicate a distinct display name, glint and `item_model` (`hexedalpha:<id>_crystal`, blank-safe), and note it in the recon doc. Ship every `weapon.item-model` as `""` with a comment ("resource pack model reserved: …"); `HexForge` applies it when set, with the existing invalid-model fallback.

---

### 5.1 AUGURIUM — *The Omen* (sword)

**Identity:** you don't hit people; you place prophecies that come true if they do the wrong thing. Counterplay is the point: a marked player can see the omen and play around it.

**Omens.** Each active places one omen on the player you're looking at (`LookUtil.rayEntity`, `target-range: 24`, players only). Max `max-active: 3` omens per caster across all targets; max one of each type per target. Each omen lasts `duration-seconds` (per omen) and shows a **billboarded TextDisplay glyph above the target's head**, visible to everyone (`☿` Hubris, `➶` Flight, `☠` Doom — configurable), and an action-bar line to the target naming the omen and its trigger. An omen is consumed when it triggers.

**Actives**
1. **Hubris** — `hubris` — **F** — cooldown `40s`, `duration-seconds: 20`
   - Triggers when the target **successfully casts a hex ability** (`HexAbilityCastEvent`) or **finishes eating** a golden or enchanted golden apple (`PlayerItemConsumeEvent`).
   - Effect: `backfire-damage: 6.0` true damage (`Combat.trueDamage`, source = caster).
2. **Flight** — `flight` — **Shift+F** — cooldown `45s`, `duration-seconds: 20`
   - Records the target's location at marking.
   - Triggers on the target's next ender pearl teleport (`PlayerTeleportEvent` cause `ENDER_PEARL`), wind charge throw, riptide (`PlayerRiptideEvent`), or firework elytra boost (`PlayerElytraBoostEvent`).
   - Effect: 2 ticks after the movement resolves, teleport them back to the recorded location (same world only; safe-spot search up to 2 blocks; RegionGuard). If unsafe, apply `fallback-slowness-seconds: 3` Slowness II instead.
3. **Doom** — `doom` — **Double Sneak** — cooldown `75s`, `duration-seconds: 12`
   - Always triggers at expiry (it never "fails").
   - Tracks all `EntityRegainHealthEvent` healing the target receives during the window. At expiry, deals `heal-fraction: 0.25` of that total as true damage, capped at `max-damage: 16.0`, minimum 0 (no damage if they didn't heal). This is a counter to Sanguis/Altum sustain.

**Passive — Foresight:** when a `Telegraph.announce` impact area includes the holder (or its centre is within `radius + 2`), play a distinct warning cue to the holder **`lead-ticks: 10` earlier** than the impact (if `ticksUntilImpact > lead-ticks`, schedule it; otherwise play immediately). Private sound only (`PrivateVfx.sound`).

**Utility — Haruspex** — `haruspex`:
- While Augurium is carried, gaining `BAD_OMEN` (or the 1.21 raid/trial omen effects, configurable list) is cancelled and stored on the weapon's PDC as charges (`max-stored: 5`, keeping the highest level seen).
- **Shift+RMB** with Augurium releases all stored charges as one Bad Omen of that level, so the holder chooses when raids start. Show stored charges in the weapon lore.

**Curse — Self-Fulfilling** — `self_fulfilling`: an omen that **expires without triggering** (Hubris, Flight) deals `penalty: 2.0` true damage (1 heart) to the caster. Doom is exempt.

**Lore flavor:** *"It has already seen how this ends. It is only waiting for you to agree."*

---

### 5.2 VINCULUM — *The Pact* (sword)

**Identity:** a weapon for duos. Bind it to one partner; you fight better together, and you borrow a piece of whatever hex your partner holds.

**Bond.**
- **Shift+RMB** while looking at a player within `bond-range: 8` sends a pact request.
- The partner receives a clickable chat line `[Accept Pact]` / `[Decline]` (Adventure click events running `/hexpact accept|decline`), valid `request-seconds: 15`.
- If `general.trust-system` is on, the partner must be trusted by the holder.
- Only the **holder** needs the weapon; the partner can be anyone.
- One partner per holder. A player can be partner to at most one Vinculum holder.
- `/hexpact break` ends it (both notified). Bonds persist through relog/restart (`PactStore`).
- Add `/hexpact` to `plugin.yml` (`accept|decline|break|status`, default permission true).

**Bond is "active"** when both are online, in the same world, and within `share-range: 48`. The action bar shows a partner arrow + distance (server-side info).

**Actives** (all require an active bond)
1. **Swap** — `swap` — **F** — cooldown `45s`: swap positions with your partner if within `swap-range: 40`. Both get Resistance I for 1s. RegionGuard checks both destinations. Can't be used if either is in a vehicle or sleeping.
2. **Transfusion** — `transfusion` — **Shift+F** — cooldown `40s`: in one cast, **move all your beneficial effects to your partner** (removed from you, remaining durations kept) **and take all their harmful effects onto yourself**. Use configurable beneficial/harmful lists, defaulting to vanilla categories via `PotionEffectType#getEffectCategory`.
3. **Last Stand** — `last_stand` — **Double Sneak** — cooldown `120s`, `duration-seconds: 6`: all final damage either player takes is pooled and **split evenly** between both (each takes half as true damage; use a re-entrancy flag so the split doesn't recurse). If one is offline or out of range, it ends.

**Passives** (bond active)
- **Borrowed Passive:** the holder gains a *lesser* version of the partner's held hex passive. Re-evaluate every 20 ticks and on held-item change; apply via namespaced modifiers or effects; remove cleanly. Table (config-driven, one entry per hex id; missing id → nothing):

| Partner holds | Holder gains |
|---|---|
| strength | +1.0 melee damage |
| ice | your melee hits apply Slowness I for 1s |
| sculk | your footsteps emit no vibrations (not invisibility) |
| speed | Speed I |
| creeper | −50% explosion damage taken |
| fulminare | immune to lightning damage |
| altum | −30% projectile damage taken |
| sanguis | 5% melee lifesteal |
| aranea | cobwebs don't slow you |
| incendium | Fire Resistance |
| lux | melee sets undead alight 3s |
| tempus | other hex cooldowns −5% |
| gravitas | +0.3 knockback resistance |
| aurum | mobs you kill drop +1 gold nugget at 20% |
| augurium / persona / hasta / aegis / vorax | as defined in each section's "borrowed" line below |
| vinculum (bonded to each other) | +5% damage each |

- **In Step:** within `in-step-range: 12`, both deal +10% damage.

**Utility — Hearth** — `hearth` — Shift+RMB on nothing (no player targeted), cooldown `600s`: a 5-second channel (cancelled if the holder takes damage or moves > 0.5 blocks), then teleport to the partner. Can't start within `combat-lockout-seconds: 10` of dealing or taking damage. RegionGuard.

**Curse — Severed** — `severed`: if the partner dies (any cause) while the bond is active, the holder takes `sever-damage: 8.0` true damage (`can-kill: false` → never below 1 HP), and both are locked out of pacts for `lockout-seconds: 300` (the bond breaks).

**Lore flavor:** *"Two hands, one grip. It will not let go first."*

---

### 5.3 PERSONA — *The Masks* (sword)

**Identity:** three stances in one weapon. Each mask has two abilities and a passive; switching masks with Applause triggers a transition move.

**Masks:** `tragedy`, `comedy`, `silence`. **F** cycles Tragedy → Comedy → Silence (`switch-cooldown-ticks: 40`). The current mask is shown **on the holder** as an `ItemDisplay` (configurable item model; vanilla fallback items: Tragedy `WITHER_SKELETON_SKULL`, Comedy `JACK_O_LANTERN`, Silence `CARVED_PUMPKIN`) mounted as a passenger at head height (billboard fixed, small scale). If passengers cause issues with vehicles/elytra, fall back to a TextDisplay glyph above the head. Visible to everyone, so enemies can read the stance. Mask state persists in weapon PDC.

**Resource — Applause (0–100):** `+10` per landed melee hit, `+5` per ability hit. Shown on the action bar using `hexedalpha:meter`, `bar-color: "#F4F1DE"`.

**Transitions:** switching masks with ≥ `transition-cost: 30` Applause spends it and triggers a move based on *from → to*:

| From → To | Transition |
|---|---|
| Comedy → Tragedy | next melee hit is a guaranteed +50% "crit" |
| Tragedy → Silence | heal 4.0 HP |
| Silence → Comedy | Speed II 3s |
| Comedy → Silence | Resistance II 2s |
| Silence → Tragedy | next hit ignores 30% of armour |
| Tragedy → Comedy | cleanse all your harmful effects |

**Per-mask abilities** (Shift+F = primary, Double Sneak = secondary; cooldowns are per ability):
- **Tragedy** — passive: +10% damage dealt, +10% damage taken.
  - **Lament** (Shift+F, 25s): your next hit within 6s deals +50%; you take 25% of the damage dealt as true damage.
  - **Final Act** (Double Sneak, 90s): only usable below 30% max HP; 30% melee lifesteal for 5s.
- **Comedy** — passive: Speed I.
  - **Pratfall** (Shift+F, 30s): target in crosshair within 12 blocks; swap places with them and turn both 180° (yaw +180). RegionGuard both.
  - **Punchline** (Double Sneak, 45s): target in crosshair within 16. If they carry a hex, their next hex ability cast within 10s gets +5s cooldown (`CooldownManager.extend` via `HexAbilityCastEvent`); otherwise Slowness II 3s.
- **Silence** — passive: +2 armour, +0.2 knockback resistance.
  - **Hush** (Shift+F, 60s): a 4-block radius zone at your position for 3s; enemies inside can't cast hex abilities (cancel `HexAbilityPreCastEvent` with the message "Silenced").
  - **Stillness** (Double Sneak, 30s): a 20-tick parry. All incoming damage is negated, and melee attackers are knocked back 1.2.

**Utility — Costume Box** — `costume_box`: the weapon stores up to 3 armour loadouts (serialized to weapon PDC). Shift+RMB opens a small GUI to save the current armour to a slot or equip a slot (swaps with what you're wearing; nothing duplicated or deleted, overflow goes to inventory or is dropped at your feet). Only usable out of combat (10s).

**Curse — Typecast** — `typecast`: wearing the same mask for `typecast-seconds: 60` continuously locks you into it for `lock-seconds: 20` (F denied, with a message).

**Borrowed (for Vinculum):** +0.5 armour.

**Lore flavor:** *"Every face it gives you is true. That is the problem."*

---

### 5.4 HASTA — *The Lance* (spear, 1.21.11)

**Identity:** the first mounted-combat hex. Damage comes from real, server-measured speed, so it works on horses, nautilus mounts, minecarts and elytra. Must work alongside vanilla spear mechanics (don't break the native jab/charge; layer on top).

**Actives**
1. **Joust** — `joust` — **F** — cooldown `30s`, window `window-seconds: 4`
   - Lance lowered: each tick, ray 3.5 blocks forward from the eye; the first enemy within 1.0 of the ray is struck once.
   - Damage = `base-damage: 2.0 + per-bps: 0.8 × SpeedSampler.blocksPerSecond`, capped at `max-damage: 16.0`. Below `min-bps: 5`, deal base damage only.
   - If the target is mounted, dismount them. Knockback scales with speed.
   - One target per Joust. Only while mounted **or** gliding (deny otherwise).
2. **Momentum Bank** — `momentum_bank` — **Shift+F** — cooldown `20s` (starts on release)
   - First press stores the current velocity magnitude (of the root vehicle if mounted), max `max-stored: 2.5` blocks/tick. Shown on the action bar.
   - Second press within `hold-seconds: 10` releases it as a dash in the look direction, applied to the vehicle if mounted. If not released in time, it's lost.
   - Fall immunity for 3s after release.
3. **Unhorse** — `unhorse` — **Shift+Hit** — cooldown `40s`
   - A mounted target is dismounted and can't mount anything for `no-remount-seconds: 8` (cancel `EntityMountEvent`).
   - Unmounted target: knockback 1.0 + Slowness I 2s.

**Passives**
- The holder's current mount gets `mount-speed-bonus: 0.2` (+20%) movement speed (namespaced modifier on the mount while ridden by the holder, removed on dismount) and takes `mount-damage-taken: 0.5` damage.
- The holder can't be knocked off their mount by hits (cancel non-voluntary dismounts caused by the holder taking damage).

**Utility — Stablemaster** — `stablemaster`: foals bred by the holder roll speed/jump/health twice and keep the better roll (hook `EntityBreedEvent` and adjust attributes). Horses tame instantly when fed a golden carrot by the holder.

**Curse — Inertia** — `inertia`: after standing still (speed < 0.1 bps, including in a stationary vehicle) for `still-seconds: 3`, lose `armor-penalty: 4.0` armour until moving again (namespaced modifier).

**Borrowed (for Vinculum):** your mount +10% speed.

**Lore flavor:** *"It was never meant to be held still."*

---

### 5.5 AEGIS — *The Bulwark* (shield)

**Identity:** a tank hex and the first non-weapon hex. It's held in the **off hand** (or main hand) alongside any weapon, including another hex. **All Aegis inputs require the shield to be raised (blocking)**, so they never collide with a main-hand hex's inputs.

**Holding:** `holds()` = shield in either hand (§4.3). `allow-with-other-hex: true` (config); if false, Aegis passives and actives are disabled while another hex is in the main hand.

**Resource — Bulwark (0–100):** `+5` per HP of damage successfully blocked by the shield (`EntityDamageByEntityEvent` with `BLOCKING` modifier, or the Paper blocked-damage API). Decays `decay-per-second: 2` after 10s without blocking. Meter via `hexedalpha:meter`, `bar-color: "#C8D1DA"`.

**Actives** (while blocking)
1. **Plant** — `plant` — blocking + **F** — cooldown `60s`
   - Places a 3-wide × 2-tall barrier 2 blocks in front: temporary `BARRIER` blocks **only into air** (RegionGuard terrain), plus `BlockDisplay` iron-plate visuals (brightness 15) and an `Interaction` entity to receive hits.
   - Lasts `duration-seconds: 10` or until it absorbs `barrier-health: 40.0` (projectile hits and melee on the Interaction count).
   - Always reverted: expiry, depletion, owner death/quit, `/hexreload`, disable.
2. **Release** — `release` — blocking + **Shift+F** — cooldown `20s`, needs ≥ `min-energy: 30`
   - Spends all Bulwark: a 60° cone, 6 blocks, damage `energy × 0.15` (max 15.0), knockback 1.2.
3. **Taunt** — `taunt` — blocking + **Double Sneak** — cooldown `45s`, `duration-seconds: 5`
   - Hostile mobs and enemies' summoned helpers (VfxSession-tagged or hex-summoned entities) within `radius: 12` retarget to you.
   - Enemy players within `player-radius: 8` are **Taunted**: they deal 30% less damage to anyone *except* you.

**Passives:** while blocking, +1.0 knockback resistance, and allies within 3 blocks *behind* you (dot product) take 30% less projectile damage. The shield takes no durability damage.

**Utility — Shieldwall** — `shieldwall`: axe shield-disable time is reduced to `disable-ticks: 40` (from vanilla 100).

**Curse — Burdened** — `burdened`: while Aegis is **carried**, −20% melee damage (namespaced attribute or damage listener).

**Borrowed (for Vinculum):** +1 armour.

**Lore flavor:** *"It has stood in front of better men than you. It will stand in front of you too."*

---

### 5.6 VORAX — *The Maw* (axe)

**Identity:** feed it items and it gains their properties. Your inventory decides your build.

**Stomach (persisted in weapon PDC):** up to `max-types: 3` item types, each with charges (`max-charges: 32`). Feeding a 4th type digests the oldest away. The action bar shows the three types (item names, short form) with charges.

**Feed table** (config list, each entry: `on-hit` effect + optional `projectile` effect):

| Item | On hit (1 charge per hit) | Projectile (Regurgitate) |
|---|---|---|
| `BLAZE_ROD` | ignite 3s | small fireball, 4.0 dmg + ignite |
| `SLIME_BALL` | +1.5 knockback | bouncing slime, 3.0 + big knockback |
| `ENDER_PEARL` | every 3rd hit: blink behind target (3s internal cooldown) | — |
| `SPIDER_EYE` | Poison I 3s | 3.0 + Poison II 4s |
| `FERMENTED_SPIDER_EYE` | Weakness I 3s | 3.0 + Weakness II 4s |
| `GUNPOWDER` | every 3rd hit: small explosion 3.0 in 2 blocks, **no terrain** | blast 6.0 in 3 blocks, no terrain |
| `TNT` | — (projectile only) | blast 8.0 in 4 blocks, no terrain |
| `COBWEB` | Slowness II 1s | root 2s (Aranea-style anchor) |
| `OBSIDIAN` | +1.0 damage | heavy 6.0 + knockback |
| `AMETHYST_SHARD` | +1.0 damage | shard spray 3 × 2.0 |
| `ICE` / `PACKED_ICE` / `BLUE_ICE` | +40 / +60 / +80 freeze ticks | 3.0 + freeze |
| `GLOWSTONE_DUST` | Glowing 4s | 2.0 + Glowing 8s |
| `ECHO_SHARD` | Darkness 2s | 3.0 + Darkness 4s |
| `ROTTEN_FLESH` | Hunger II 3s | 2.0 + Hunger II 6s |
| `PRISMARINE_SHARD` | +2.0 damage vs targets in water/rain | 3.0, +3 in water |

Each melee hit consumes **1 charge from each stored type** and applies each type's on-hit effect. Feed items not in the table are refused with a message.

**Actives**
1. **Feed** — `feed` — **Shift+F** — cooldown `3s`: eats up to `feed-amount: 16` of the off-hand stack; each item = 1 charge of that type (up to max). Eating sound + item-crack particles of that item.
2. **Regurgitate** — `regurgitate` — **F** — cooldown `15s`: fires the **most recently fed** type's projectile effect (spends `projectile-cost: 4` charges; deny if fewer or no projectile defined). The projectile is a session-driven `ItemDisplay` of that item, range 24, hits the first enemy.
3. **Gorge** — `gorge` — **Double Sneak** — cooldown `90s`, needs ≥ 1 stored type: for `duration-seconds: 6`, +10% damage per distinct stored type, and every hit applies **all** stored on-hit effects without spending charges. When it ends, the stomach is emptied.

**Passive — Scavenger:** each kill restores +2 charges to every stored type (capped).

**Utility — Compost** — `compost`: junk picked up while carrying Vorax (configurable: `WHEAT_SEEDS`, `BEETROOT_SEEDS`, `MELON_SEEDS`, `PUMPKIN_SEEDS`, `POISONOUS_POTATO`, `KELP`, `DEAD_BUSH`, `SHORT_GRASS`) is converted to bone meal at `items-per-bonemeal: 7`, with the remainder kept as a counter on the weapon.

**Curse — Hunger** — `hunger`: if the stomach is **empty** for `starve-minutes: 10` while Vorax is carried, it eats a random stack from a configurable **common blocks** whitelist (`DIRT`, `COBBLESTONE`, `COBBLED_DEEPSLATE`, `NETHERRACK`, `GRAVEL`, `SAND`, `ANDESITE`, `DIORITE`, `GRANITE`, `TUFF`), never anything else. If none is present, it deals `starve-damage: 4.0` true damage instead. Warn the player 60s before (message + stomach-growl sound). The timer resets on any Feed.

**Borrowed (for Vinculum):** kills restore +1 hunger.

**Lore flavor:** *"It was hungry before it was forged. It has not stopped since."*

---

## 6. Per-hex integration checklist (each of the six)

- [ ] Package with `XHex`, `XHexItem`, `XHexListener`, `XHexCommand`, sessions.
- [ ] Registered in `HexedAlpha.onEnable()` (inside `guardedStep`), with `shutdown()` in `onDisable()`.
- [ ] `AbilityCatalog` entries (every ability key, accent colour), `AbilitySounds` deny cue + themed cues.
- [ ] `HexPalette` entry, `PassiveAuraTask` mapping, `HexColors` entry.
- [ ] `HexCrystalItem` crystal, crystal recipe, unlock trigger; direct recipe behind `recipes.direct-weapons` if others have one.
- [ ] `HexForge` dispatch branch + base validation + item-model application; included in the forge self-test.
- [ ] `HexLore` (`xBody`, `xItem`, `xBlade`/`xShield`) via `LoreBuilder`, numbers from config.
- [ ] `HexCodex` entry, `GetAllHexesCommand` entry with the correct base, `/hexvfx demo` support.
- [ ] `plugin.yml` command + permission (`/get<id>hex`, default op); `/hexpact` for Vinculum.
- [ ] `config.yml` section, fully commented; `config-version` bump.
- [ ] `UniqueHexRegistry` participation.
- [ ] `HexAbilityCastEvent` fires for its abilities (via `CooldownManager.start`).
- [ ] Trust + RegionGuard everywhere; spectator/creative excluded.
- [ ] Cleanup on quit/death/world change/reload/disable; no leaked entities or blocks.

---

## 7. Order, VFX and verification

**Order:** Phase 0 → Phase 1 (§4) → **Vorax** (most self-contained) → **Persona** → **Augurium** → **Hasta** → **Aegis** (off-hand holding) → **Vinculum** (depends on every hex for Borrowed Passive) → polish (codex, recipes, config comments, changelog in lore voice). Build and test after each.

**VFX:** use the shared VFX layer (`HexShapes`, `VfxModels`, `SoundStack`, `VfxLevel`) with each hex's palette and accent. Readability first: omen glyphs clearly visible; the Joust lance-down state visible to others (a forward line of `CLOUD`/`SWEEP_ATTACK`); the Aegis barrier and Taunt clearly telegraphed; mask changes with a short burst; Vorax shows the item being eaten. No gameplay in clips.

**Minimum test per ability:** fires on the right input (incl. aiming at air), exactly once per press; correct deny on cooldown; respects Trust and WorldGuard; config + `/hexreload` changes it; nothing remains after the caster dies or quits mid-ability or the server stops.

**Specific checks:**
- **Augurium:** Hubris triggers on a hex cast and on golden apple consumption; Flight returns a pearl/wind-charge/riptide/firework user to the mark; Doom deals 25% of healing received (0 if none); an expired untriggered omen costs the caster 1 heart; Foresight cue plays before Meteor Strike; Haruspex stores and releases Bad Omen.
- **Vinculum:** the request/accept flow works with clickable chat; the bond survives restart; Borrowed Passive switches correctly when the partner changes hex and clears when out of range; Swap, Transfusion and Last Stand behave as specified; Severed can't kill and applies the lockout; Hearth is cancelled by damage or movement.
- **Persona:** the mask display follows the player and doesn't break vehicles/elytra; all 6 transitions; Hush blocks enemy casts (no cooldown spent); Punchline extends the next cooldown; Typecast locks after 60s; Costume Box never duplicates or deletes items.
- **Hasta:** damage scales with measured speed (horse at full gallop vs walking), works on a nautilus mount and a minecart; Unhorse blocks remounting; native spear attacks still work; Inertia applies after 3s still.
- **Aegis:** works in the off hand next to a main-hand hex without input collisions; Bulwark builds only from blocked damage; the barrier blocks projectiles and players and always reverts; Taunt retargets mobs and reduces taunted players' damage to others.
- **Vorax:** feed table entries apply on hit; the 4th type evicts the oldest; Regurgitate uses the latest type; Gorge empties the stomach; Hunger only ever eats whitelisted blocks, and warns first.

---

## 8. When to stop and ask

Don't ask about anything specified here. **Stop and ask** only if: a required API doesn't exist on 1.21.11 with no reasonable fallback (e.g. spear tag, nautilus mounts, `PlayerElytraBoostEvent`); an existing hex's player-facing behaviour would change beyond the §4 hooks; or recon shows the architecture differs from these assumptions in a way that breaks the plan. When stopping: what you found, 2–3 options, your recommendation.

---

## 9. Deliverables

1. Source for §4 and all six hexes, building cleanly; the forge self-test clean.
2. Updated `plugin.yml` and fully commented `config.yml` (`config-version` bumped).
3. `docs/SIX_HEXES_RECON.md`, `docs/SIX_HEXES_TESTLOG.md`.
4. A changelog entry (one paragraph per hex, in lore voice).
5. A list of resource-pack models needed: `the_omen`, `the_pact`, `persona` (+ three mask models), `hasta`, `aegis`, `vorax`, plus crystal models if colours repeated.
6. A final report: what was built, any deviations and why, known limitations, and balance values to watch: Last Stand, Gorge, Joust max damage, Hubris backfire damage, and Aegis combined with a main-hand hex.
