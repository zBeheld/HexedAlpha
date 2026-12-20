# Six Hexes — Test Log

Written for: whoever is testing these on the server. Nothing below has been run on a live server;
every box is unchecked for that reason. The checks are ordered so a failure early on explains the
failures after it.

Tick a box only after seeing it happen. Where a check has a number in it, the number is the shipped
default from `config.yml`; retune there and re-test rather than editing code.

## How to get the hexes

```
/getallhexes            # one fully forged weapon of all 22 hexes, exactly as the anvil makes them
/getpersonahex          # the loose hex item, to test the anvil ritual itself
/getauguriumhex
/gethastahex
/getaegishex
/getvinculumhex
/hexes                  # the codex: every hex, its base weapon and its forge requirement
/hexrecipes             # the crystal recipes
```

`config-version` is **40**. A server upgrading from an older config will have the new sections
written in on first start.

---

## 0. Before anything else

- [ ] Server starts with no warnings from HexedAlpha in the console.
- [ ] The line `forge self-test: N hex(es) cannot be forged` does **not** appear. This runs at boot
      and forges all 22 hexes onto their base items; if it is silent, every hex is obtainable.
- [ ] The boot-time command audit reports no undeclared permissions.
- [ ] `/hexreload` returns without error, and a number changed in `config.yml` takes effect on the
      next cast without a restart.
- [ ] **Restart the server once** after installing. `plugin.yml` gained six commands, and command
      registration is read at startup only, so `/reload` will not pick them up.

## 1. Regression on the existing hexes

Phase 1 added hooks inside shared code. These five casts are the ones that would show it if a hook
misfired.

- [ ] Altum Typhoon still fires and still ends.
- [ ] Incendium Meteor Strike still locks in and lands.
- [ ] Lux Sunlance still fires.
- [ ] Gravitas Anchor still lands and still damages.
- [ ] Sanguis Blood Surge still spends the bank.
- [ ] Every existing hex's cooldown bar looks exactly as it did before.

---

## 2. Vorax — The Maw (axe)

- [ ] Shift+F with a `BLAZE_ROD` in the off hand eats up to 16 of them; the action bar shows the type
      and count.
- [ ] Shift+F with a `DIAMOND` is refused with a message, and **no cooldown starts**.
- [ ] Feeding a fourth type digests the **oldest** away, and says which.
- [ ] Re-feeding a type you already hold tops it up and does **not** move it to newest. Feed A, B, C,
      then more A, then a fourth type D: **A** should be the one digested, not B.
- [ ] Each melee hit spends one charge of **every** stored type and applies all their effects.
- [ ] F fires the **most recently fed** type as a projectile, for 4 charges.
- [ ] F with only `ENDER_PEARL` stored is refused: it has no projectile form.
- [ ] Double sneak Gorges: 6s of every stored effect on every hit at no charge cost, and the stomach
      is **empty** afterwards.
- [ ] A kill restores 2 charges to every stored type.
- [ ] Picking up wheat seeds while carrying it yields bone meal every 7th item.
- [ ] Leaving the Maw empty for 10 minutes warns at 9, then eats one stack of **whitelisted blocks
      only**. With none of those carried, it deals 4.0 damage instead.
- [ ] Handing the axe to another player hands over the stomach contents with it.
- [ ] Gunpowder's blast damages players and mobs but **leaves the terrain untouched**.

## 3. Persona — The Masks (sword)

- [ ] F cycles Tragedy, Comedy, Silence and round again, no faster than once every 2 seconds.
- [ ] A mask display floats at the holder's head, visible to **other players**, and follows them.
- [ ] **The mask does not break an elytra.** Equip Persona, take off with an elytra, glide. This is
      the one that justified not mounting the mask as a passenger, so it is the one worth checking.
- [ ] The mask does not interfere with riding a horse or a boat.
- [ ] Landing melee hits fills Applause by 10; ability hits by 5. The meter and the count both move.
- [ ] Switching mask with 30+ Applause spends it and announces a transition; with less, it does not.
- [ ] All six transitions: Comedy→Tragedy (next hit crits), Tragedy→Silence (heal 4), Silence→Comedy
      (Speed II), Comedy→Silence (Resistance II), Silence→Tragedy (next hit pierces),
      Tragedy→Comedy (harmful effects cleansed).
- [ ] Tragedy: you deal and take 10% more.
- [ ] Comedy: Speed I, which **lapses** about two seconds after you stow the sword rather than being
      stripped (so it does not cancel a beacon's or a potion's Speed).
- [ ] Silence: +2 armour and you are harder to move.
- [ ] Lament: next hit within 6s hits 50% harder and takes a quarter of that out of you.
- [ ] Final Act is **refused above 3 hearts**, with no cooldown spent.
- [ ] Pratfall swaps you with the target and turns you both around; refused if either is riding.
- [ ] Punchline on a hex carrier adds 5s to their next cast. On a player with no hex, Slowness II.
- [ ] Hush: an enemy inside the zone cannot cast, is told "Silenced", and **spends no cooldown**.
- [ ] Hush does **not** silence the caster, and does not silence a trusted ally.
- [ ] Stillness: 1 second where nothing touches you, and melee attackers are thrown back.
- [ ] Costume Box opens on shift+right-click out of combat, and is refused for 10s after a fight.
- [ ] Clicking a set **swaps** your worn armour with the set. Count your items before and after:
      nothing duplicated, nothing deleted.
- [ ] Clicking an empty set stores what you are wearing and leaves you unarmoured.
- [ ] Typecast: wear one mask for 60s, get warned at 55s, then F is refused for 20s.
- [ ] **Relogging does not reset the Typecast clock**, because the timestamp is on the weapon.

## 4. Augurium — The Omen (sword)

- [ ] F marks a player within 24 with Hubris; they see a glyph over their head and are **told in
      words** what sets it off.
- [ ] The glyph is visible to everyone and readable through a wall.
- [ ] Hubris triggers when the marked player **casts any hex ability**, for 6.0 true damage.
- [ ] Hubris triggers when they finish eating a golden or enchanted golden apple, not on the first bite.
- [ ] Flight returns them to the mark after a pearl, a riptide, a wind charge and a firework boost.
      All four.
- [ ] Flight falls back to Slowness II 3s when there is nowhere safe within 2 blocks of the mark.
- [ ] Flight does **not** drag anyone across a dimension.
- [ ] Doom collects a quarter of the healing the target received, capped at 16.0, **0 if they never
      healed**, and resolves at expiry either way.
- [ ] A fourth omen is refused: three per caster.
- [ ] A second Hubris on the same target is refused.
- [ ] **Self-Fulfilling:** a Hubris or Flight that lapses unused costs the caster 1 heart. A Doom
      that lapses costs nothing.
- [ ] Foresight plays a **private** cue before an Incendium Meteor Strike lands near you, and
      roughly half a second earlier than the impact.
- [ ] Foresight does not warn you about your own telegraphed ability.
- [ ] Haruspex swallows a Bad Omen instead of letting it land, shows the count in the weapon lore,
      and shift+right-click gives them all back at once.
- [ ] Haruspex does **not** swallow the omen it just released.
- [ ] With 5 stored, a sixth omen lands on you normally rather than vanishing.

## 5. Hasta — The Lance (spear)

Simplified to three abilities and a curse. Momentum, all passives, Stablemaster, Impale and
Javelin/Vault are gone. See `docs/HASTA_REWORK_NOTES.md`.

- [ ] The vanilla spear still jabs, still charges and still throws. Nothing here cancels any of it.
- [ ] After one start, `hexes.hasta.abilities` lists exactly: bank, harpoon, skewer, inertia.
- [ ] The action bar shows **three** cooldown slots, and no meter.

**Bank** (F, then F again, 20s)

- [ ] Pressing F while standing still is refused, with no cooldown spent.
- [ ] Pressing F while sprinting banks a figure, shown on the action bar with a countdown.
- [ ] Storing costs nothing: the cooldown only starts when you spend it.
- [ ] A store left unspent lapses after 10s, says so, and charges nothing.
- [ ] **It releases all at once.** One throw, not a glide: you should be flung on the frame you
      press it, not accelerate over a second.
- [ ] **The dash actually moves you.** Bank a sprint and release: expect roughly 9 blocks. The old
      version moved a sprinting player 0.7 blocks, which is the bug this replaced, so if it feels
      like a nudge then something is wrong.
- [ ] **Faster banking goes further.** Compare a banked sprint (~9b) against a banked horse gallop
      (~12b) and a banked elytra dive (~20b). If all three go the same distance the impulse scaling
      is broken.
- [ ] **A flat release still travels.** Look dead level and release: you should get airborne and
      cover the full distance. If you skid a few blocks and stop, `lift` is too low, because ground
      friction is far harsher than air drag.
- [ ] It dashes where you are **looking**, including upward.
- [ ] No fall damage for 3s after release.
- [ ] Banking on a galloping horse stores the **horse's** speed, not nearly zero.

**Harpoon** (Shift+F, 25s)

- [ ] Fires at air and at targets, exactly once per press.
- [ ] Hooks the first enemy within 24 blocks and drags them to about 1.5 blocks in front of you.
- [ ] Deals a flat **2.5 hearts**, the same at 2 blocks as at 24.
- [ ] **The pull arrives from maximum range.** This is the check that matters most for the longer
      hook. Stand a measured 22 to 24 blocks out, hook, and confirm they end up *in front of you*,
      not stranded partway with the damage already dealt. If they stop short, `pull-ticks` times
      `pull-speed` has fallen below `range` minus `stop-distance`.
- [ ] **It does not pass through a one-block wall.** Stand behind a single pane of blocks and throw
      it at someone on the other side: it must stop at the wall and refund, every time. The throw
      is sub-stepped for this; before, it sampled once a tick and could skip a thin wall entirely.
- [ ] **It catches small mobs at full speed.** Hook a silverfish or a rabbit at long range, several
      times. Anything that slips through means the sub-step is not running.
- [ ] **A miss refunds half the cooldown.** Throw it at open sky and watch the bar.
- [ ] **Never drags anyone through a wall.** Hook someone around a corner: they stop at the
      obstruction and take the damage there.
- [ ] A hooked rider is dismounted before the drag.
- [ ] It does **not** hook your own mount.

**Skewer** (Double Sneak, 18s)

- [ ] Hits every enemy in a 6 block line ahead, up to 4 of them, for 3 hearts each.
- [ ] Each target is hit **once**, not once per half-step along the line.
- [ ] **A wall stops it.** Put a block between you and the target and confirm nothing lands.
- [ ] Casting into empty air still spends the cooldown and says so.
- [ ] It does not hit trusted allies or your own mount.

**Inertia** (curse)

- [ ] Stand still 3s, lose 4 armour with a message; move and it returns.
- [ ] Fires while sitting still in a stationary vehicle.
- [ ] The modifier is gone after quitting, dying and `/hexreload`.

## 6. Aegis — The Bulwark (shield)

- [ ] It forges onto a shield and onto nothing else.
- [ ] Held in the **off hand**, with a sword hex in the main hand, the action bar shows **both
      hexes' slots**, main hand first.
- [ ] The passive aura shows the **main-hand** hex's colour, not the shield's.
- [ ] Bulwark fills only from damage the shield actually **stopped**. Standing in lava does not fill it.
- [ ] Bulwark decays after 10s of not blocking.
- [ ] **The input overlap.** Hold Aegis and a sword hex, raise the shield and press F. Both abilities
      fire. This is a known limitation, not a bug, and `allow-with-other-hex: false` removes it
      entirely at the cost of the combination. Decide which you want and record it here.
- [ ] Plant sets a 3x2 wall two blocks ahead, visible as iron plates.
- [ ] The wall **only fills air**. Face a stone wall and cast: nothing is overwritten.
- [ ] The wall blocks arrows and players.
- [ ] The wall is gone after 10s, and the original blocks are back.
- [ ] The wall is gone after it absorbs 40 damage.
- [ ] The wall is gone after the owner dies, quits, changes world, and after `/hexreload`.
- [ ] Casting Plant with no air in front is refused and **costs no cooldown**.
- [ ] Release is refused below 30 charge, with no cooldown spent.
- [ ] Release hits in a forward arc only, not behind you.
- [ ] Taunt pulls hostile mobs within 12 onto you.
- [ ] A taunted player's hits on **anyone but you** are 30% weaker, and their hits on you are not.
- [ ] While blocking, nothing moves you.
- [ ] An ally standing **behind** you takes less from arrows; one standing in front does not.
- [ ] The Aegis shield never loses durability.
- [ ] Shieldwall: an axe hit puts the shield down for 2s, not 5.
- [ ] **Burdened:** your melee is 20% weaker while the shield is anywhere on you, raised or not.

## 7. Vinculum — The Pact (sword)

- [ ] Shift+right-click a player within 8 offers a pact; they get a clickable
      `[Accept Pact]` / `[Decline]` line.
- [ ] `/hexpact accept` works typed as well as clicked.
- [ ] **A partner with no hex at all can accept.** This is why `/hexpact` has a default permission of
      true, so test it as a non-op.
- [ ] A request lapses after 15s.
- [ ] `/hexpact status` reports who you are bound to and how far away they are.
- [ ] `/hexpact break` ends it and tells both players.
- [ ] A second pact is refused while bound.
- [ ] **The bond survives a full server restart**, including when one partner was offline for it.
- [ ] With `general.trust-system` on, a pact requires the partner to be trusted first.
- [ ] The action bar shows an arrow toward your partner and the distance, and goes grey when the
      bond is inactive (different world, or further than 48).
- [ ] Swap trades places within 40; refused if either is riding or asleep; both land with Resistance.
- [ ] Transfusion moves **all** your beneficial effects over and takes **all** their harmful ones,
      with the remaining durations intact.
- [ ] Transfusion with nothing to move is refused and costs no cooldown.
- [ ] Last Stand splits damage evenly for 6s. Both health bars should drop by half the blow.
- [ ] Last Stand does **not** recurse: one hit should produce one split, not a cascade.
- [ ] Last Stand ends if the partner goes offline or out of range.
- [ ] Hearth channels for 5s and teleports you to your partner.
- [ ] Hearth is cancelled by **any** damage, and by moving more than half a block.
- [ ] Hearth is refused within 10s of a fight.
- [ ] **In Step:** both of you deal 10% more within 12 blocks of each other.
- [ ] **Borrowed Passive** switches when the partner changes weapon, within about a second.
- [ ] Borrowed clears when you go out of range, and when the bond breaks.
- [ ] Spot-check at least five entries against the table in `config.yml`: a partner holding Strength
      (+1 melee), Incendium (Fire Resistance), Fulminare (lightning does nothing), Sculk (sculk
      sensors ignore your footsteps), Aegis (+1 armour).
- [ ] **Severed:** your partner dying costs you 4 hearts, **never your last one**, breaks the bond
      and locks you both out of pacts for 5 minutes.

---

## Things known not to be right yet

1. **Aegis shares its gestures with a main-hand hex.** See the box in section 6. The flag exists;
   the default is to allow the combination.
2. **Aranea's borrowed passive is an approximation.** Vanilla's cobweb slowdown is movement code
   with no API switch, so the borrowed form is a short Speed effect inside a web rather than true
   immunity.
3. **Augurium, Pallor and Speculum had no borrowed entry in the design.** All three were filled in;
   the reasoning is in `VinculumBorrowed`'s class comment, and the numbers are in `config.yml`.
4. **Nothing here has been server-tested.** That is the whole reason this document exists.

## Balance values most likely to need a second look

| Value | Where | Why it is the suspect |
|---|---|---|
| Last Stand | `vinculum.abilities.last_stand` | Two players halving every blow for six seconds is the strongest defensive window in the plugin. |
| Gorge | `vorax.abilities.gorge` | Three stored types at once, free, for six seconds. |
| Skewer `max-targets` | `hasta.abilities.skewer` | 3 hearts to four targets on an 18s cooldown is the hex's whole damage output; watch it in group fights. |
| Bank `per-bps` | `hasta.abilities.bank` | An elytra dive banks a 22 block dash, which is a long way to cross for free. |
| Hubris `backfire-damage` | `augurium.abilities.hubris` | Punishes using your kit at all, which is most of what a hex player does. |
| Aegis plus a main-hand hex | `aegis.abilities.holding` | Two hexes of passives on one player is new, and nothing else in the plugin does it. |
| Release `per-energy` | `aegis.abilities.release` | Scales off a resource the holder controls how fast they fill. |

---

# Vinculum rework

Nothing below has been on a server. Needs two accounts for everything except Severed's persistence.

## The bond has no range

- [ ] Bond, then walk 5,000 blocks apart. The bar still shows a bearing and a distance, in
      Vinculum's colour rather than grey, and Last Stand still works.
- [ ] Walk into the Nether. The bar shows **Nether** instead of a bearing, and the bond is still
      active with `cross-world: true`.
- [ ] Set `cross-world: false`, go back to the Nether: the bar greys out and the kit stops.
- [ ] **`/hexpact invite <player>` works at any distance**, with the same clickable Accept and
      Decline. Tab completion offers player names after `invite`.
- [ ] Shift-clicking a player within 8 blocks still offers a pact.
- [ ] **In Step keeps its 12 blocks.** Confirm the 10% bonus appears inside it and not outside.
- [ ] **`/hexpact status` does not error while your partner is in another dimension.** This is the
      specific crash the rework could have introduced: `Location#distance` throws across worlds, and
      the bond now spans them. The same applies to the bar and to In Step.

## Swap

- [ ] Works at any distance in the same world, including into terrain nobody has loaded. No server
      freeze when it lands: that is `teleportAsync` doing its job.
- [ ] Both players get Resistance for a second, **after** the teleport, not before.
- [ ] Cross-world is **refused** by default, and allowed with `cross-world: true`.
- [ ] Refused while either is riding or asleep; RegionGuard is checked at **both** ends.
- [ ] Pressing F twice quickly starts **one** swap, not two.
- [ ] With `combat-lockout-seconds: 5`, have your partner take a hit from another player: the swap
      is refused for 5 seconds. Fall damage and cactus do **not** trigger it.

## Transfusion: take and enhance

- [ ] Both of you have Strength II: you get **Strength III** for 30s, they lose theirs.
- [ ] Only they have Speed I: you get **Speed II**.
- [ ] You have nothing, they have Strength II: you get **Strength III**.
- [ ] **Fire Resistance moves across unchanged**, not at level II.
- [ ] **Resistance caps at IV** even when the maths says V.
- [ ] An infinite effect (beacon) is **skipped**, with `skip-infinite: true`.
- [ ] Harmful effects are **never** touched, on either player.
- [ ] Partner with no beneficial effects: denied with "your partner has nothing to give", and
      **the cooldown does not start**. Check the bar.
- [ ] Both summaries read as levels, "Strength III", not amplifiers.

## Borrowed passives

- [ ] Partner holds Speed: you get Speed I, and the 5th-hit dodge.
- [ ] Partner switches to Altum: **Speed's passives stop in the same tick** the new ones start. This
      is driven by `PlayerItemHeldEvent` a tick later, not by the sweep, so it should feel instant.
- [ ] Partner logs out: every borrowed passive comes off at once.
- [ ] **Item-dependent ones need the item.** Borrowing Speed with no boots: no Depth Strider.
      Borrowing Aegis without raising a shield: no bracing.
- [ ] **No actives, ever.** Borrow Sculk and press F: nothing. Borrow Altum: no Rising Tide.
- [ ] **No curses.** Borrow Sculk and stand in torchlight: no Lightbound penalty. Borrow Speed: you
      keep your full hearts.
- [ ] `borrow-blacklist: ["sculk.invisibility"]` stops that one passive and leaves the rest.
- [ ] **Borrow Pallor: you get the Unwatched speed, and you are NEVER slowed when watched.** The
      passive and the curse came out of one method, so this is the check that the split holds.
- [ ] Borrow Fulminare: landed hits build Conductor stacks and a bolt heals you instead of hurting
      you. Your weapon is not repaired, because it is not a staff.
- [ ] Both partners hold Vinculum: the bar says "mirrored", the +5% applies, and **no passives are
      borrowed** in either direction.
- [ ] **No leaked modifiers.** Borrow Gravitas, end the bond, then `/hexreload` and relog: your
      knockback resistance is back to normal. Same for Strength's Titan passives and Speed's mount.

## Severed

- [ ] Partner dies: you lose **1 max heart**, the bar shows a broken chain with `1` and `30m`.
- [ ] Your current health is clamped down, and you are **never killed** by it.
- [ ] A second death stacks: `2` on the bar, 2 hearts gone.
- [ ] **The pact survives.** You are still bonded, and can still Swap.
- [ ] **Log out for 20 minutes and back in with `count-offline: false`: the time left is unchanged.**
      This is the check the whole storage design exists for, and the one most likely to be wrong.
- [ ] With `count-offline: true`, the same test burns 20 minutes.
- [ ] Survives a full server restart.
- [ ] The stack expires on its own and the heart comes back.
- [ ] Five deaths cap at 5 stacks; a sixth **refreshes the oldest** rather than adding.
- [ ] A death while the survivor is **offline** applies nothing. Deliberate, and the one hole in it:
      an offline player's PDC cannot be written through the API.

## Unchanged, so worth confirming

- [ ] Last Stand, Hearth and In Step behave exactly as before.
- [ ] No other hex's abilities or curses changed. Spot-check Sculk's Lightbound and Speed's nine
      hearts, since both now sit beside a shared passive in the same pass.

---

# Augurium rework

Nothing below has been on a server. Doom needs two accounts; the rest does not.

## The removals

- [ ] Flight, Foresight, Haruspex and Self-Fulfilling are gone from the item lore, the codex and
      the action bar. `/hexes` shows three abilities: Shadow Daggers, Hubris, Doom.
- [ ] After one start, `hexes.augurium.abilities` lists exactly: shadow_daggers, hubris, doom,
      ill_omen, windless_fate.
- [ ] **An Omen forged before the rework shows no stored-omen count.** Carry an old blade for one
      second and check its lore: the Haruspex counters are scrubbed off the item, not handed back.
- [ ] **Meteor Strike, Anchor, Sunlance, Eye of the Storm and Rimeguard are unchanged.** Telegraph
      went with Foresight, which was its only consumer, and each of those five lost exactly the one
      announce call. Cast all five and confirm nothing else moved.

## Shadow Daggers (F, 30s)

Reworked: the blades home, and the damage is one armour-ignoring payoff for landing **all three** on
one target. A blade on its own does no damage at all now, so the checks below are mostly about
whether the condition is reachable.

- [ ] Fires **three** daggers in a level fan, **exactly once per press**, aiming at air and at a
      block alike.
- [ ] **They visibly curve.** Throw a little wide of a standing player and watch them bank in. The
      item display turns with the blade, so a straight-looking dagger means homing is off.
- [ ] **All three in one player: 2.5 hearts, through armour.** Put the target in full netherite with
      Protection IV and check the figure does not shrink. That is the whole point of the rework; as
      ordinary damage this hit used to be divided by about five.
- [ ] **One or two blades landing deals no damage at all**, only Slowness II for 3s and Blindness for
      2s. Block one of the three with a pillar and confirm the target takes no damage.
- [ ] The payoff happens **once**. A 3/3 volley is 2.5 hearts, not 7.5.
- [ ] **Aim still matters.** Throw 60 degrees wide of a player at 8 blocks: some blades should miss
      entirely and no damage should land. Homing is not a lock-on.
- [ ] A one-block wall stops them. The throw is sub-stepped for this; at 1.8 blocks a tick a single
      sample per tick would leave a 1.0 block gap, which is wider than the wall. **Terrain is the
      counterplay homing does not remove**, so check a corner too.
- [ ] **Armour stands are not chased.** Stand a few near a target and throw: the blades should pass
      them by and go for the player. One a blade flies directly into still stops it, which is
      intended.
- [ ] **Livestock is not chased either.** Throw across a pen at a player: a cow in the way should not
      collect the volley.
- [ ] **Two players standing on each other** take a full volley between them rather than a blade
      each. It may land on either of the two bodies; what must not happen is 2/3 on one and 1/3 on
      the other, which pays nothing.
- [ ] They do not hit you, your trusted allies or anything in a protected region, and nothing homes
      onto a trusted ally either.
- [ ] No `ItemDisplay` is left in the world after a volley, after `/hexreload`, or after a stop.
- [ ] `homing.enabled: false` then `/hexreload`: the old straight fan returns and the payoff
      effectively stops being paid, which is expected rather than a bug.
- [ ] `full-volley.true-damage: 2.5` then `/hexreload`: the payoff halves to 1.25 hearts. This is
      the one key to change if "2.5" was meant as raw damage rather than hearts.
- [ ] `damage: 2.0` then `/hexreload`: every blade deals damage again **and** the full volley still
      pays, which is how an owner re-arms partial volleys.

## Hubris (Shift+F, 40s)

- [ ] Marks the player you are looking at within 24 blocks. A second cast **moves** the mark.
- [ ] **The target knows, four ways:** a purple HUBRIS title with the subtitle, an ominous
      layered sound, a `☿` glyph over their head visible to everyone, and a countdown on their
      action bar.
- [ ] **The countdown appends to their own hex bar** rather than replacing it. Test with a target
      who is holding another hex, and again with one holding nothing: the second case is the only
      time the plugin sends a bar to a non-holder.
- [ ] Casting any hex ability, or **finishing** a golden or enchanted golden apple, deals 3 hearts
      of true damage and consumes the mark. A first bite that is interrupted does not.
- [ ] It expires quietly after 20s with "The omen fades" to both, and **no penalty to the caster**.
- [ ] The glyph is removed on trigger, on expiry, on death and on quit.

## Doom (sneak + double left click, 300s)

- [ ] **The gesture:** sneaking, two left clicks within 350ms. Works clicking air, a block, and an
      entity. A single click does nothing; a third does not re-trigger.
- [ ] **Sneak and mine a block while looking at a valid target: Doom must NOT fire.** Breaking a
      block sends a swing every tick, so this is the false positive the mining filter exists for,
      and the one most likely to waste a five minute cooldown.
- [ ] Marks players and mobs. The dragon, the Wither and the Warden cannot be marked.
- [ ] Both sides get alerts: DOOMED title and a deep toll for the target, a countdown for both, a
      `☠` glyph, and a dark tether when within 32 blocks.
- [ ] **Caster killed by a player, a mob or the void: the target dies**, at any distance and across
      worlds. A totem saves them, unless `ignore-totems: true`.
- [ ] **`/kill` on the caster does nothing.** Same for the world border and `SUICIDE`.
- [ ] The kill is credited to the caster, and everyone within 64 blocks of either party sees
      "<target> was dragged down with <caster>."
- [ ] Target dies first, or the caster logs out: the bond ends with no kill, cooldown still spent.
- [ ] **The anti-dodge.** Mark someone, have them log out, then die yourself. They die on their next
      join. Then try it with the caster offline at that point too: it should still collect, because
      the caster's half is read from their offline data.
- [ ] A pending doom older than `pending-expiry-hours` is released instead of collected.
- [ ] A pending doom **survives a restart**. It is deliberately not cleared on shutdown.

## Ill Omen (passive)

- [ ] Hit a target with your daggers, then have an **ally** hit them: the ally's damage is +10%
      until your Slowness and Blindness wear off.
- [ ] **Fall damage** on that target is also +10%, which is what "from all sources" means.
- [ ] The same for a target carrying your Hubris or your Doom.
- [ ] **Never more than +10%.** Daggers plus Doom on one target is still +10%, and two Omen holders
      marking the same player is still +10%.
- [ ] Swap off the Omen: the bonus goes. Swap back while they are still afflicted: it returns.
- [ ] No bonus on a trusted player.
- [ ] A dark purple drip shows over anyone afflicted, visible to everyone, so allies can see who to
      focus.
- [ ] **A slowness from somewhere else does not count.** Have a witch or an ally's potion slow
      someone you have never touched: no bonus. The affliction is tracked by who applied it, not by
      reading potion effects.

## Windless Fate (curse)

- [ ] Carrying the Omen **anywhere in the inventory** blocks using a wind charge, from **either**
      hand, on both air and block clicks, with the message and a dull thud.
- [ ] The message is debounced to once per 2s.
- [ ] Holding and picking up wind charges still works. Only using one is blocked.
- [ ] **Other people's wind charges still shove you**, and a dispenser's still works.
- [ ] **The mace's Wind Burst still works.** It is an enchantment, not a charge.

## Vinculum interaction

- [ ] Bond to an Augurium holder: Ill Omen is shared and has **no effect**, because a borrower has
      no Augurium actives to afflict anyone with.

---

# Tooltip frames and inline icons (pack v1.8)

No gameplay changes here, so the whole checklist is visual. Needs the pack installed for the first
half and **removed** for the second, which is the half most likely to be skipped and most likely to
be broken.

## With the pack

- [ ] Forge each hex: the tooltip carries **that hex's** coloured frame, not a shared one.
- [ ] The seven animated borders animate: sculk, fulminare, sanguis, incendium, lux, aurum,
      augurium.
- [ ] A hex **crystal** (the candle) wears the same frame as the hex it forges.
- [ ] Ability headers read `<icon> ꜱᴡᴀᴘ ʜᴀɴᴅꜱ (ꜰ)` and `<clock> 45s`, with the icon sitting on the
      text baseline rather than floating.
- [ ] **No boxes anywhere in the lore.** A box means a glyph rendered in the wrong font, which is
      the one failure this feature can have. `scratchpad/TipAudit.java` checks the component tree
      for exactly this and should stay at 0 problems.
- [ ] **The attribute-modifier block and the "Unbreakable" line are gone** from hex weapons. The
      tooltip should be visibly shorter.
- [ ] **Enchantments are still listed.** They are deliberately not hidden.

## Without the pack (do not skip)

- [ ] Hex tooltips are the **ordinary vanilla** tooltip. Nothing errors, nothing logs, no purple
      "missing texture" frame.
- [ ] Ability headers show one box followed by **readable** text: the icon prefixes the words rather
      than replacing them, which is the whole reason it was done that way.
- [ ] `style.trigger-icons: false` then `/hexreload`, pick the weapon up again: the boxes are gone
      and the text is unchanged.
- [ ] Hidden vanilla lines are **still hidden**: `tooltip_display` is vanilla and needs no pack.

## Existing items

- [ ] A hex weapon forged **before** this update picks up its frame after a relog.
- [ ] One in the hotbar picks it up on a hotbar switch.
- [ ] One sitting in a **chest** picks it up when the chest is opened.
- [ ] A renamed vanilla diamond sword is **never** touched. Identification is by the weapon's PDC
      through `HexRegistry.hexFor`, not by name or material.

## Configuration

- [ ] Set one hex's `tooltip-style` to `""`, `/hexreload`, re-pick-up: that hex alone goes vanilla.
- [ ] Set `style.hide-vanilla-lines: []`: every vanilla line comes back.
- [ ] Add `enchantments` to that list: the enchantment lines disappear.
- [ ] A malformed style (`tooltip-style: "not a key"`) logs one warning and leaves the vanilla
      tooltip rather than breaking the item.
- [ ] `style.font` set to a custom font still applies to the trigger and cooldown text, which pin
      the configured font rather than a hard `minecraft:default`.

---

# Pallor, Vorax and Speculum rework (config 52)

Nothing here has been run on a server. Findings behind the design are in
`docs/REWORK_PSV_NOTES.md`.

## Pallor: Observed

- [ ] Watched by an enemy within 32 blocks: **Slowness I, and you can still sprint.** The sprint
      lock is gone; if sprinting is refused, the old `PlayerToggleSprintEvent` handler is back.
- [ ] Unseen: **Speed II**. Switches within 5 ticks of stepping in and out of view.
- [ ] **Invisible beats being looked at.** Drink invisibility and stand in front of someone staring
      at you: you should be on Speed II, not Slowness.
- [ ] A trusted ally looking at you does not count as watching.
- [ ] The eye glyph on the action bar matches the state, and the old `+2 damage while unwatched` is
      gone.
- [ ] Unheld: both effects fall off by themselves within half a second.

## Pallor: the two new passives

- [ ] **Zombies walk past.** Stand in front of one holding the axe: it never targets you.
- [ ] **Equipping the axe makes what is already chasing you lose interest** within 5 ticks. This is
      the half that does not come from the event.
- [ ] Hit a zombie with `retaliate: false`: it still cannot target you. Set `retaliate: true`,
      `/hexreload`, hit one: it may hunt you for 10s.
- [ ] The Warden, the Wither, the dragon and an elder guardian all still see you.
- [ ] **No potion particles at all** while held. Drink invisibility: no swirls. Stand in a beacon's
      range: the beacon effect arrives with no particles either.
- [ ] Your own effect list still shows everything, with icons.
- [ ] `restore-particles-on-unhold: true`, `/hexreload`, put the axe away: the swirls come back.

## Pallor: Rootbound (F, 45s)

- [ ] 3s base. **Each of your own hits adds 1s, up to five**, so 8s maximum. This is the check that
      matters: it was unreachable before, because the extension sat behind an "only while unwatched"
      early return.
- [ ] Hits from **anyone else** do not extend it.
- [ ] A rooted player **cannot jump out.** The old version let them.
- [ ] They can still look, swing and use items. With `block-actions: true` they cannot swing.
- [ ] The rooted player and the holder both see a countdown on the action bar, and the holder's shows
      extensions used (`3/5`).
- [ ] It always releases: timer end, target death, holder quit, `/hexreload`, server stop. No pale
      roots left in the world, and nobody left pinned.

## Pallor: Resin Heart (Shift+F, 5m)

- [ ] A **25s channel** with a boss bar, roots crawling up and a heartbeat that quickens.
- [ ] Interrupted by: taking damage, dealing damage, casting any hex ability, walking more than 1.5
      blocks, putting the axe away, death, quit. Each gives a reason and a **30s** lockout.
- [ ] Pressing Shift+F again during the channel cancels it with no penalty.
- [ ] **It cannot be planted mid-fight at low health**, which is the whole point of the rework.
- [ ] On completion: the heart is placed, the heart lasts **2 minutes**, and the **5 minute cooldown
      starts then**, not when the channel began.
- [ ] The revive still works, still beats a totem, and no Creakings spawn from the heart.

## Pallor: Stare-down (Double Sneak, 90s)

- [ ] Targets the **enemy player** in your crosshair within 24 blocks; `allow-mobs: true` lets it
      take a hostile mob instead.
- [ ] **Both of you are frozen** for up to 10s, and **both take half damage from everything.**
- [ ] The victim gets the `STARED DOWN` title, a countdown, and orange eyes over their head that
      **everyone** can see.
- [ ] Ends on: looking away past 20 degrees, breaking line of sight, sneaking again, either death or
      quit. Both ends are freed and can jump again.

## Vorax: the stomach

- [ ] **128 charges per type, 64 per feed.** Four stacks fills one slot from empty.
- [ ] **Full item names everywhere**: "Fermented Spider Eye", not "Eye". Check Feed's message, the
      curse's "it ate your ..." line, `/maw` and `/maw stomach`.
- [ ] `stomach.enabled: false`, `/hexreload`: Feed refuses. This key did nothing at all before.

## Vorax: Regurgitate (F, 30s)

- [ ] **Only the six can come up.** With rotten flesh as the newest meal and a blaze rod behind it,
      the blaze rod fires: it walks the stomach newest-first for one that *can*.
- [ ] Nothing to bring up: denied, and **no cooldown is spent**.
- [ ] Each of the six looks clearly different from the others. They are beams except the fireball.
- [ ] **Fermented Spider Eye** (16): Poison 25s.
- [ ] **Blaze Rod** (32): every water block within 6 of the hit is **gone permanently**, waterlogged
      blocks dry out, kelp stays unless `remove-water-plants: true`. Check it stops at a WorldGuard
      border and never exceeds `max-blocks`. Check it does **not** leak through air into a pool in
      the next room.
- [ ] **Fire Charge** (8): an Incendium fireball with a dark red rock, **1.5 hearts through armour,
      no burning, no Heat, no Cinder.** Confirm the holder's Incendium Heat meter is untouched.
- [ ] **Prismarine Shard** (16): a guardian laser, Mining Fatigue III for 15s, the curse face and
      sound for a player target, and **no guardian left behind** after 20 ticks.
- [ ] **TNT** (128): Creeper's Stab Shot exactly, **and the caster is not hurt by it** (a Creeper
      holder never was; a Maw holder would have been). Then "The Maw has cracked" and **Feed,
      Regurgitate and Gorge are all locked for 15 minutes.**
- [ ] **Pointed Dripstone** (48): 1.5 hearts, then 1 heart through armour every 2.5s for 25s.
      Milk ends it. A second application **refreshes rather than stacks.**
- [ ] **Creeper's own Stab Shot and Incendium's own Fireball are unchanged.** Cast both directly and
      confirm the trench, the clamp, the Heat gain and the Cinder stacks are as before.

## Vorax: the rest

- [ ] Fire Charge on hit ignites for 2s; Pointed Dripstone on hit adds half a heart.
- [ ] `/maw` lists every feedable item with its on-hit effect, and the six with their cost and
      regurgitation. `/maw stomach` shows charges out of 128, newest first, and whether each is paid
      for. Nothing in either screen can be taken out.
- [ ] The lore mentions `/maw`.

## Speculum: inputs

- [ ] **Shift+F is Doppelganger. Double sneak is Mimic. Shift+hit does nothing.**

## Speculum: Mimic (Double Sneak, 90s)

- [ ] Casts the nearest hex-carrying enemy's last ability **at once and at full power**, within 32
      blocks and same world only.
- [ ] Nobody to mirror: denied, **no cooldown**.
- [ ] An ability with no invoker is **skipped while choosing**, so "no one to mirror" is honest.
      Today that is everything except fireball, typhoon, rising_tide, eye_of_storm, sunlance, scan,
      rewind and rootbound.
- [ ] A mirrored cast **never** starts the original ability's cooldown for anyone.
- [ ] The action bar says `Mirrored: <name>` in the original hex's colour for 6s.
- [ ] `blacklist: [fireball]`, `/hexreload`: fireball is no longer taken.

## Speculum: Doppelganger (Shift+F, 75s)

**Without VexBot** (which is the state of this machine):

- [ ] The server starts normally, with one info line about VexBot being unusable.
- [ ] Shift+F spawns the built-in clone: a silent, named zombie in copies of your armour and weapon.
- [ ] It hunts enemies for 30s, **deals 0.6x damage**, and **never** hurts you, a trusted player or
      another of your clones.
- [ ] Its gear copies carry **no hex data and no lore**, and it drops nothing on death.
- [ ] It is despawned on expiry, on its death, on your death, on your quit, on `/hexreload` and on
      stop. No zombie is ever left behind.
- [ ] You fade for 3s, and mobs that were chasing you switch to it.
- [ ] `max-clones: 1`, `/hexreload`: a second player cannot cast it while one is out.

**With VexBot installed** (untested; the jar is not in this project):

- [ ] A `Mirror_` bot appears within 40 ticks, wearing your skin, named "<you>'s Reflection".
- [ ] Its join and quit are **not announced**.
- [ ] It is not offered hex passives, not counted as a bond partner, and gets no action bar.
- [ ] A kill it makes reads "was slain by <you>'s reflection" and counts on your statistics.
- [ ] Leftover `Mirror_` bots from a crash are despawned at startup.
- [ ] `bot-provider: vexbot` with VexBot absent: one warning, no clone, no cooldown spent.
- [ ] `vexbot-difficulty` other than HARD logs one line saying it is not applied. This is a known
      gap, not a bug.

## Speculum: Pocket Mirror (`/pm`)

- [ ] `/pmhome set` saves where you stand; `/pmhome` reports it; `/pmhome delete` forgets it.
      If Essentials is installed, `/home` stays theirs and the startup log says so.
- [ ] `/pm` with no home, a home in another world, or a home over 3000 blocks away: each denied with
      its own reason.
- [ ] A **60s cast** with a boss bar and Glowing, Slowness II, Blindness and Mining Fatigue III.
      You can still walk.
- [ ] **A mob's hit does not interrupt. A player's does**, and leaves all four effects on for **3
      minutes** plus a 2 minute lockout.
- [ ] **A hex ability's damage interrupts it too.** This is the subtle one: ability damage fires no
      normal damage event, and is caught through the attributed zero-damage hit inside
      `Combat.trueDamage`. Test with a Fireball or a Sunlance.
- [ ] Dropping the Mirrorglass mid-cast ends it, within a second.
- [ ] On completion you arrive home, and **trusted players standing within 1 block arrive too**, each
      in their own safe spot. A 10 minute cooldown follows.
- [ ] Duplicate is gone: holding a map and a blank does nothing.

## Speculum: the clone-vanish fix (config 53)

- [ ] **THE HOLDER STAYS CONNECTED AND NORMAL.** This is the whole fix: casting Doppelganger must
      not touch the holder's own session, client or tab-list entry.
- [ ] The clone wears the holder's skin, is named "<holder>'s Reflection", and keeps its own
      `Mirror_xx` name and UUID. It stays for the full 30s.
- [ ] On an **offline-mode** server the clone spawns with a default skin, stays, and the console
      says once that there was no texture to copy.
- [ ] `copy-skin: false`, `/hexreload`: the clone keeps its own skin and nothing else changes.
- [ ] **`/pm` and `/pmhome` answer at all.** They were registered before Speculum's listener
      existed and had no executor, so this is a check that they run, not that they work.
- [ ] The startup log no longer says "Pocket Mirror not registered: Speculum is not loaded".
- [ ] With VexBot installed, the bridge is available **whichever order the two plugins enable in**,
      and Paper logs no "not a dependency" warning.
- [ ] If VexBot is enabled by a plugin manager after startup, the console says so once and the
      leftover sweep runs then.
- [ ] A clone kicked by another plugin logs one line naming the cause and the message. Force one
      with a kick-on-join rule matching `Mirror_`.
- [ ] A clone that disappears in under 2s logs that it vanished **and refunds the cooldown**.
- [ ] A clone **killed** in a fight does **not** refund the cooldown. This is the pair to the check
      above and the one that would be an exploit if it were wrong.

## Speculum: the Doppelganger refund (config 55)

- [ ] **Normal cast: the cooldown shows 75s and counts down**, and a second Shift+F is denied with
      the remaining time. This is the symptom that was reported, so it is the first check.
- [ ] A clone **kicked or killed just after appearing**: the cooldown **stays at the full 75s**, the
      player is told "your reflection shattered: <reason>", and the console names the cause.
- [ ] A clone that **never appears** (VexBot accepts the spawn and produces nothing within
      `spawn-timeout-ticks`): the cooldown is refunded **once**.
- [ ] A **second** failure of that kind within 5 minutes **keeps** the cooldown, tells the player so,
      and logs it. Test by lowering `refund-lockout-seconds` rather than waiting.
- [ ] A spawn refused outright still costs nothing and starts no cooldown ("the mirror is clouded").
- [ ] A clone that lives its full 30s and expires normally does not refund and does not message.
- [ ] No other ability's cooldown changed: cast Reflect and Mimic and confirm 20s and 90s as before.

---

# The Lodestone rework (config 56)

Nothing here has been run on a server. Findings behind the design are in `docs/LODESTONE_NOTES.md`.

## The first check, before anything else

- [ ] Land one mace smash and **read the console**. It prints one line naming which detection is
      live: "the mace_smash damage type" or "the fall-distance fallback". If it says the fallback,
      the exact damage type is not arriving and the notes explain what to do about it.

## Meteor (Shift+F, 35s)

- [ ] **It fires standing on flat ground.** This is the complaint the rework exists to fix.
- [ ] Rise, a visible hang, then a slam onto where you are looking, up to 12 blocks away.
- [ ] **Aim changes during the hang.** Look elsewhere while held and it lands there.
- [ ] No fall damage on the landing.
- [ ] Everything within 4 blocks is hit, harder for fall height and Mass, and gains 2 Weight.
- [ ] **You are not left floating.** Die, quit, change world and `/hexreload` mid-hang, and in each
      case gravity returns. Restart the server mid-Meteor and confirm you still fall.
- [ ] Slam into water, lava, a cobweb, powder snow, scaffolding and a ladder: each ends it rather
      than hanging to the timeout.

## Gravity Well (F, 30s)

- [ ] The thrown stone stops on terrain and the field opens there.
- [ ] Arrows crossing the field **drop out of the air** and can still be picked up.
- [ ] **Your own arrows pass through.**
- [ ] Enemies inside are slowed, cannot jump, and gain 1 Weight a second: 5 seconds inside grounds
      them.
- [ ] Walk out of the field and your jump comes back within a second.
- [ ] No stone display is left behind on expiry, death, quit, world change, `/hexreload` or stop.

## Crush (Shift+Hit, 25s)

- [ ] Applies 3 Weight and drags the target down. The holder sees the stack count.
- [ ] **It does not pin the target by itself.** 3 of 5 is not Grounded.
- [ ] Airborne target: slammed down for 2 hearts. Grounded target: no bonus damage.
- [ ] Sneak-hit while Crush is on cooldown: the hit still applies the ordinary **1** Weight, not 3.

## Weight and Grounded

- [ ] Five hits ground a target for 4s: no jump, sprint, glide, pearl, wind charge or riptide.
- [ ] **Stacks reset on grounding.** One more hit as it wears off does not immediately re-pin.
- [ ] Hit a target four times, wait 8 seconds, hit again: **not** Grounded. Stacks decay one at a
      time, so this is the check that Weight is not a permanent brand.
- [ ] A mace smash on a Grounded target deals **+3 hearts once**, not on every smash in the window.
- [ ] Weight works on mobs as well as players, and never on the holder, a trusted player, or anyone
      in creative or spectator.

## Passives, curse, utility

- [ ] Gravity's Pull: a landed smash with 25+ Mass drags nearby foes a block inward and spends 25.
      Below 25 Mass it **does nothing and spends nothing**.
- [ ] Momentum Smash still adds damage from Mass.
- [ ] Mass now also rises by 10 per connecting smash.
- [ ] **Carrying the Lodestone in your inventory no longer stops you gliding. Holding it does.**
      Switch item mid-air and the elytra works.
- [ ] Heavy Hands: blocks break faster while held, and **everything** breaks faster, not just stone.
      The modifier comes off when you sheathe it.

## Removal and migration

- [ ] Orbit, Anchor, Downforce and Plumbline are gone from the codex, the lore and `/hexes`.
- [ ] An old config.yml is migrated: the five dead blocks are deleted, not left switched off.
- [ ] Mimic can mirror Meteor, Gravity Well and Crush. Crush with nothing in the crosshair is
      refused and costs Mimic no cooldown.

## The Lodestone: lore and VFX pass

- [ ] The weapon and crystal tooltips are **20 body lines**, each under 40 characters, and every
      number still follows config after `/hexreload`.
- [ ] **Meteor's landing ring is visible to an enemy before the slam**, and it tightens and quickens
      as the hang runs out. Have someone else watch it and confirm they can step out.
- [ ] Re-aim during the hang: the ring follows your look, and the slam lands where the ring was.
- [ ] The Gravity Well's edge ring is clear **in daylight, at night and underground**. This is what
      the palette change is for.
- [ ] Each ability has a cast, a travel and an impact with layered sounds: Meteor's charge then
      smash-plus-anvil-plus-explode, the well's deep hum then implode, Crush's anvil-plus-thud.
- [ ] Meteor's impact scales visibly with fall height and Mass.
- [ ] Weight pips appear over a target's head and change **only when the count changes**.
- [ ] A Grounded target has a ring at their feet for the whole pin.
- [ ] `vfx.budget.max-clips: 1`, `/hexreload`: **every ability still works.** Only visuals thin out.
      Meteor still damages, the well still drops arrows, Crush still applies Weight.
- [ ] No display entity is left after death, quit, world change, `/hexreload` or stop. Check with
      `/hexvfx budget`.
- [ ] Spark shows no meaningful MSPT change with one holder fighting.
