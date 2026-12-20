# Vinculum Borrowed Passives: the sharing table

Phase 0 of the Vinculum rework. Vinculum's Borrowed Passive hands the holder **every passive of the
hex their partner is currently holding**, in full. This file is the inventory that change works
from: for each hex, every passive, where its holder check lives, and whether it can be shared.

**"Passive" means what the hex's own item lore lists under its `Passives` header**, which is the
brief's definition and also the only definition that is checkable. The list below was extracted
mechanically from `lore/HexLore.java` rather than retyped, so it cannot drift from what players
read: see `scratchpad/passive_extract.py`.

Actives, curses, resource meters and utility commands are **not** shared. That exclusion is not a
balance preference, it is what keeps the change tractable: the holder checks that gate passives sit
in the same files, and often the same methods, as the ones that gate casts.

## Two hexes have no passives at all

| Hex | Why |
|---|---|
| **Aranea** | Its always-on kit is the **Hollow Bones curse** and nothing else. `AraneaPassives` says so in its own class doc: "Aranea has no passives; this class is the curse alone." Curses are not shared, so a partner holding Aranea grants nothing. |
| **Hasta** | Its passives (Reach, Spearmaster, Cavalry) were **removed** in the simplify pass. It has no `.passives(` section left. The old borrowed entry gave a mount-speed modifier for a Cavalry passive that no longer exists. |

Both are correct outcomes, not gaps. The old lesser-passive table had entries for both
(`aranea-web-speed-seconds`, `hasta-mount-speed`); those keys describe behaviour the hexes no longer
have, and the migration removes them.

## Why a passive can fail to transfer

Three kinds of passive cannot simply be switched on for a borrower, and the brief's own rules
decide each one:

- **Item-dependent**. The passive reads or enchants a specific item (a pickaxe, boots, gold armour,
  a shield being raised, a trident). The brief: *"only work if the holder meets the same condition.
  Don't fake the condition."* So these are shared, but do nothing until the borrower holds the item.
- **Weapon-state-dependent**. The passive's state lives in the *partner's hexed weapon* PDC (Vorax's
  eaten list, Augurium's stored omens, Persona's current mask). A borrower has no such weapon, so
  there is no state to read. These are **no-ops for a borrower**, and faking them would mean reading
  the partner's weapon, which is exactly the "never share the partner's meter" rule.
- **Resource-dependent**. The passive scales off a per-player meter (Heat, Blood, Mass, Coin, reach
  stacks). The brief: *"use the holder's own value... If the holder has no such value, that passive
  does nothing."* A borrower's meter is zero and is never fed, because resource-**gain** hooks are
  not passives and stay gated on really holding the hex. So these are live but inert.

A no-op entry is still worth wiring, because a borrower who later picks up the matching item or hex
gets the passive without a second code path.

## The table

Legend for **Shared**: **yes** = applies to a borrower; **cond** = applies only when the borrower
meets an item condition; **inert** = wired but does nothing for a borrower, for one of the reasons
above; **no** = deliberately not shared.

### Strength

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Permanent Strength II while held | `StrengthHexListener:168` `startPassiveStrength` | yes | Effect refresh in the passive task; borrowers join the loop. |
| Every 3rd hit deals +2 damage | `StrengthHexListener:257` `onDealDamage`, keys `streak-interval`/`streak-bonus` | yes | The streak counter is per player, so a borrower keeps their own. |
| Any pickaxe you hold gains Efficiency X | `startPassiveStrength` (carried passives, `TitanPassives`) | cond | Needs a pickaxe in hand. Not faked. |
| You survive one-shots at 7+ hearts | Titan passives | yes | |

### Ice

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Chill nearby foes with a slowness aura | `IceHexListener:590` `startPassiveAura` | yes | Radius comes from `passive-radius`. |

### Sculk

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Permanent invisibility while held | `SculkHexListener:187` `startPassiveBlindness` task, via `SculkInvisibilityManager` | yes | Goes through `SculkInvisibilityManager.makeInvisible/removeInvisibility`, which is per player. **`PacketHider`'s own invisibility path is not touched.** The strongest thing in this table; the first candidate for `borrow-blacklist`. |
| Mobs cannot target you; you bypass totems | `SculkHexListener:435` `onEntityResurrect` | yes | |
| Every 60s blind foes within 3 blocks | `startPassiveBlindness` | yes | Pulse gate is a per-player cooldown key. |

### Speed

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Permanent Speed I while held | `SpeedHexListener:178` `startPassiveTask` | yes | Must keep the existing Ghost Mode exclusion, which skips the refresh while Ghost Mode owns the effect. |
| Dodge every 5th hit taken | `SpeedHexListener:275` area | yes | Per-player counter. |
| Whatever you ride moves faster | `ScoutPassives` wayfarer | cond | Needs a vehicle. Modifier goes on the mount and must be stripped when the borrower dismounts, same sweep as the holder's. |
| Worn boots gain Depth Strider III and Soul Speed III | `ScoutPassives` | cond | Needs boots. |

### Creeper

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Sculk and Wardens cannot hear your steps | `CreeperHexListener:102` `onGameEvent` | yes | |
| Explosions cannot harm or knock you back | `CreeperHexListener:115` `onExplosionDamage` | yes | |

### Fulminare

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Conductor: chain hits to stack reach, +4 reach at 5 stacks | `FulminareHexListener` conductor stacks | yes | Stacks are per player; a borrower builds their own from zero. |
| A thrown trident calls down real lightning | `FulminareHexListener:350` `onInteract` region | cond | Needs a trident. |
| Lightning heals you and mends the staff | lightning damage handler | cond | The healing half is shareable; **mending the staff is not**, there being no staff. |

### Altum

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Projectiles cannot harm you | `AltumHexListener:368` `onProjectileDamage`, key `projectile-reduction` | yes | Defaults to full immunity. Second candidate for the blacklist. |
| Regenerate while standing in water | `AltumHexListener:454` `applyAquaRegen` | yes | |
| Allies near you slowly mend | `AltumHexListener:470` `applyTidalMending` | yes | |
| Breathe underwater; beasts near you thrive | `AltumHexListener:463` `applyDrownedLung` + `onDrowningDamage:397` | yes | |

All four hang off one shared `startPassiveTask` (`:416`) gated on `holdsAltumHex`, which makes Altum
the cleanest hex to wire: one gate, one loop.

### Sanguis

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Melee strikes return a sixth of their damage | `SanguisHexListener:276` `onMeleeDealt`, key `lifesteal-ratio` | yes | The lifesteal fraction is a flat passive, not a Blood spend. |
| Past 40 blood you glow, brighter as it fills | `SanguisHexListener:570` `tickMark` | inert | Reads **Blood**. A borrower's Blood is zero and is never fed, because `blood-per-hit` gain is not a passive. |
| Wither, poison and magic cannot take your last half heart | `SanguisHexListener:387` `onClotting` | yes | |
| Rot and raw flesh sit well with you | `startPassiveTask:663` | yes | |
| `/bottle` costs 2.5 hearts for a Healing II splash | command | no | A utility command, not a passive. |

### Lux

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Hostile creatures cannot rise within 24 blocks | `LuxHexListener:1207` `startPassiveTask`, flag `dawnward` | yes | A spawn-suppression radius around the borrower too. |
| Melee sets the undead alight | `LuxHexListener:804` `onMeleeUndead` | yes | |
| A shot at you traces back to the shooter | `LuxHexListener:824` `onShot` | yes | |

### Vorax

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| What it has eaten is written on the axe, so it travels with the weapon | `VoraxHexListener:805` `startPassiveTask` | **inert** | The eaten list lives in the **axe's** PDC. A borrower has no axe, so there is nothing to read. This passive is *about* the weapon carrying its own state, which is precisely what cannot be borrowed. |

### Persona

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Tragedy: +10% damage dealt and +10% taken | `PersonaHexListener:904` `onDamageDealt`, flag `tragedy` | **inert** | The mask is stored in the **weapon's** PDC (`PersonaMask`, `mask_since`, `mask_lock`). A borrower wears no mask, so no mask passive resolves. |
| Comedy: Speed I | `PersonaHexListener:1116` `applyMaskPassives` | inert | Same reason. |
| Silence: +2 armour and footing | `applyMaskPassives` | inert | Same reason. |

Persona is the clearest case for the weapon-state rule. Reading the partner's mask to pick which
passive to grant would be sharing the partner's state, which the brief forbids.

### Augurium

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| **Ill Omen**: foes you have slowed, blinded or marked take 10% more damage from every source | `AuguriumHexListener` `onDamaged`, key `damage-taken-bonus` | yes, **no effect in practice** | Wired, and genuinely shared. It does nothing for a borrower all the same, and the reason is worth stating: the bonus only applies to targets *that holder* has afflicted, and the three ways to afflict one (Shadow Daggers, Hubris, Doom) are all **actives**, which a borrower does not have. So a borrower carries a real passive with nothing to apply it to. |

This replaced Augurium's old "Passives" section, which documented the rules of its own active
rather than granting anything, and so shared nothing at all. The outcome for a borrower is the
same; what changed is that it is now shared-and-inert rather than absent.

The old lesser-echo entry for Augurium, an invented omen immunity derived from Haruspex, is gone
with Haruspex itself.

### Aegis

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Held in either hand, so it rides beside another hex | `Hex.offHandEligible()` | **no** | A property of the weapon slot, not a player passive. Nothing to apply. |
| While blocking: nothing moves you | `AegisHexListener:798` `applyBlockingPassive`, flag `bracing` | cond | Needs a raised shield. |
| While blocking: allies behind you take 30% less from arrows | `AegisHexListener:699` `onProjectileDamage`, flag `cover` | cond | Needs a raised shield. |

### Vinculum

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Within 12 blocks, you both strike 10% harder (In Step) | `VinculumHexListener:1030` `onDamageDealt` | **no** | **No recursion.** When both partners hold Vinculum the existing +5% each applies instead. |
| A bearing and a distance to them on your bar | `buildPactIndicator` | **no** | Vinculum's own UI. |

### Speculum

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Every fourth arrow that hits you is answered with one of its own | `SpeculumHexListener:434` `echoShard`, key `projectile-reflect-every` | yes | Counter is per player. |

### Pallor

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| While no foe is watching: Speed II and +1 heart on every hit | `PallorHexListener:279` `tickWatched` and `:348` `onMelee` | yes | "Watched" is computed from who is looking at *this* player, so it resolves correctly for a borrower with no extra work. |

### Aurum

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Each piece of gold armour adds toughness | `AurumHexListener:1513` `startPassiveTask` | cond | Needs gold armour worn. |
| ...and 25% more Coin from every source | same | inert | **Coin** is a resource and Coin *gain* is not a passive, so a borrower's multiplier applies to an income they never earn. |
| Piglins leave you be | `AurumHexListener:1296` `onPiglinAnger` | yes | Gated on `carriesHex`, so the borrower equivalent is "borrows Aurum", not "holds it". |

### Tempus

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Every other hex ability you use comes back 10% sooner | `TempusHexListener:781` `installCooldownScaler`, key `cooldown-reduction` | yes | **The single scaler slot turned out not to be a problem, and the Phase 0 note that it would be was wrong.** The slot holds one *global lambda*, installed once and asked per cast, not a per-player installation: `setScaler((player, abilityKey) -> ...)`. Widening the holder check inside that lambda shares the passive with no second install, nothing to release, and no way to compound. It is also why Vinculum's old entry had to use `CooldownManager.reduce()`, and why it no longer does. |

### Gravitas

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Knockback resistance while held | `GravitasHexListener:914` `tickKnockbackResistance`, key `knockback-resistance` | yes | Attribute modifier; must be stripped for borrowers on every exit path. |
| Mass makes a mace smash land heavier | `GravitasHexListener:948` `onMaceSmash`, key `mass-as-height` | inert + cond | Reads **Mass** (a resource) *and* needs a mace. |

### Incendium

| Passive (lore) | Gate | Shared | Notes |
|---|---|---|---|
| Swim through lava instead of sinking | `IncendiumHexListener:447` `applyLavaSwim` | yes | |
| Immune to fire and lava while held | `IncendiumHexListener:550` `onFireDamage` | yes | Gated on `carriesHex`. |
| Fire hits build Heat and stack Cinder; at max Heat, Wildfire halves cooldowns | `:567` `onMeleeDealt`, `:1670` `startCinderTask` | inert | **Heat/Cinder are resources.** Heat *gain* is not a passive, so a borrower never reaches Wildfire. |
| Ore you break drops smelted | `startPassiveTask:384` | yes | |
| Nearby furnaces burn without fuel | `startPassiveTask:384` | yes | |

## Totals

| Verdict | Count |
|---|---|
| yes (applies to a borrower) | 24 |
| cond (needs the same item) | 9 |
| inert (resource or weapon state a borrower has none of) | 9 |
| no (not a passive, or no recursion) | 6 |

So **24 passives genuinely transfer**, 9 more transfer the moment the borrower picks up the right
item, and 18 entries are wired but silent or deliberately excluded.

## What this means for Change 4

The implementation surface, measured rather than estimated (`scratchpad/passive_scope.py`):

- **190 holder checks** across the 22 hexes, each needing a judgment call: passive (rewire to
  `PassiveShare.isActive`), or active/curse/resource-gain (leave alone). They are not separated by
  file or by naming, and in several hexes a single method gates both kinds.
- **65 passive-task references.** Each task that loops "current holders" needs borrowers folded in
  via `PassiveShare.borrowersOf(hexId)`.
- **20 removal paths** to audit, because every shared attribute modifier or persistent effect has to
  come off a borrower when the borrow ends. This is the part that bites: a leaked `MAX_HEALTH` or
  `KNOCKBACK_RESISTANCE` modifier is written into player data and survives relogs and restarts, on a
  player nobody would connect back to this plugin. `AraneaPassives`' own class doc flags exactly this
  hazard for its curse.

One hex needed per-hex care that no shared hook can express: **Speed**'s wayfarer modifier, which
lives on the vehicle rather than the player. It is handled by passing the widened boolean into
`ScoutPassives.tick`, which treats a false value as "strip", so a borrower's mount is given back by
the same path a holder's is.

**Tempus was expected to need the same and did not**, which is recorded in its row above: the
Phase 0 reading of the scaler slot was wrong, and the implementation is a one-line change.

### A balance note worth putting in front of the owner

Three shared passives are materially stronger than the rest of the table, because they are binary
immunities rather than bonuses:

| Passive | Effect of sharing |
|---|---|
| **Sculk** permanent invisibility | A second permanently invisible player per bond. |
| **Altum** projectile immunity | Defaults to a full 1.0 reduction, so the pair is immune to bows. |
| **Creeper** explosion immunity | Both partners ignore TNT and creepers. |

`borrow-blacklist` exists for these and takes `hexId.passiveKey` entries, but its default is empty,
so out of the box a bond doubles all three. That is the brief's stated intent and is left as it
asks; it is flagged here because it is the one part of this rework that cannot be judged from the
code alone.

## What is wired, as built

`core/PassiveShare` is the hook. A hex asks `PassiveShare.or(itsOwnCheck, player, "<id>")`, which
is shaped that way on purpose: "holding" is not one thing across the plugin, so each hex keeps its
own answer and this only widens it. Strong passives use
`orUnlessBlacklisted(..., "<id>", "<passiveKey>")` instead.

**17 of 22 hexes are wired** (16 plus Vinculum, which drives the table). The other five have
nothing to share, and the table above says why for each. `scratchpad/audit_forge.py` prints the list
and fails if any hex is missing a section in this file, or if `PassiveShare` is ever consulted on a
cast path.

| Hex | Wired | What travels |
|---|---|---|
| Altum | yes | projectile immunity (blacklistable), aqua regen, tidal mending, drowned lung |
| Strength | yes | Strength II, the hit streak, the carried Titan passives |
| Speed | yes | Speed I, boot enchants, wayfarer, the 5th-hit dodge |
| Sculk | yes | invisibility (blacklistable), the blindness pulse, totem bypass |
| Creeper | yes | silent steps, explosion immunity (blacklistable) |
| Ice | yes | the slowness aura |
| Gravitas | yes | knockback resistance |
| Lux | yes | dawnward, undead ignite, shot trace |
| Sanguis | yes | lifesteal, the clotting floor |
| Speculum | yes | echo shards |
| Incendium | yes | fire and lava immunity, lava strider, forge heat |
| Aurum | yes | gilded armour, piglin neutrality |
| Aegis | yes | bracing, cover (both still need a raised shield) |
| Tempus | yes | Clockwise cooldown reduction |
| Pallor | yes | Unwatched speed and the unwatched melee bonus |
| Fulminare | yes | Conductor reach stacks, Thunder Absorption's negate and heal |
| Aranea | n/a | has no passives, only the Hollow Bones curse |
| Hasta | n/a | has no passives since the simplify pass |
| Augurium | n/a | its "Passives" section states rules, it grants nothing |
| Persona | no, inert | mask state lives in the partner's weapon |
| Vorax | no, inert | the eaten list lives in the partner's axe |

### Three deliberate decisions worth knowing

**Inert passives are left unwired rather than wired-and-silent.** Persona, Vorax, and the
resource halves of Sanguis, Aurum, Gravitas and Incendium can only ever produce zero for a borrower,
because the state they read is either in the partner's weapon or in a meter that only resource-gain
hooks fill, and those hooks are not passives. Widening such a gate adds a code path that can only
return the same answer, so the gates stay strict and the reasoning lives here. The behaviour is
identical either way; the risk is not.

**Curses ride the same booleans as passives in five hexes, and are never widened.** Sculk's
Lightbound, Speed's nine hearts, Altum's Parched, Lux's Unveiled and Sunbound, Gravitas' Leaden and
Aurum's Weight all sit in the same passive pass as the passives they pay for. Each of those passes
now computes two booleans where it computed one. A borrower gets Sculk's invisibility without its
light sensitivity, which is the brief's intent made concrete: the partner carries the cost.

**Resource gain stays strict even inside a shared handler.** Sanguis' `onMeleeDealt` grants lifesteal
and banks Blood from one gate; it now grants the first to borrowers and the second only to holders.
Incendium's melee Cinder and Heat are untouched for the same reason.

### Pallor and Fulminare, and two more Phase 0 readings that were wrong

Both were deferred on inspection and both turned out to be smaller than the inspection said. The
pattern is worth noting, because it is the same one that produced the Tempus mistake above: reading
a call site and reasoning about what *could* flow through it, instead of checking what does.

- **Pallor needed the split, and it was clean.** `tickWatched` really did resolve the Unwatched
  passive and the Observed curse in one block behind one gate, so sharing it unsplit would have
  handed a borrower the slowness along with the speed. The two halves are independent though: they
  share only the player id and the cone width. It is now `tickWatched(player, applyCurse)`, called
  with the strict holder answer, and a borrower returns before the curse half. The `holders` set
  stays strict, because it drives the stare task and the abilities.
- **Fulminare needed nothing but a widened gate, and the stated reason for deferring it was
  false.** `resolveAttacker` has exactly **one** caller, `onDealDamage`, which is the Conductor
  passive. No active goes through it, so there was never an active to leak. The trident branch
  inside it is excluded by the item rather than the gate, which is the correct outcome for a
  passive that needs a staff to throw.

Fulminare's second passive, Thunder Absorption, is the one place in the table where a single lore
line genuinely splits: a borrower has the bolt negated and takes the heal, and the staff mend does
nothing because there is no staff in their hand to mend. The halves are gated separately rather than
the whole passive being withheld.

**Conductor's reach modifier needs no removal path**, which is worth recording because every other
shared attribute modifier did. It is granted with a `runTaskLater` that strips it unconditionally
after three seconds, so a borrower whose pact ends keeps at most the remainder of that window. A
bounded tail, not a leak.

### What is not in PassiveShare, and why

An earlier draft exposed `borrowersOf(hexId)` and `onlineBorrowersOf(hexId)`, for passive tasks that
iterate a cached set of holders rather than every online player. **No hex needed them.** The three
that keep cached sets, Gravitas, Lux and Pallor, all rebuild those sets from a full scan of online
players, so widening the gate inside the scan reaches borrowers without a second code path. The
accessors and the reverse index behind them were removed rather than left waiting for a caller,
which is the mistake `core/TetherPull` is currently making elsewhere in this codebase.
