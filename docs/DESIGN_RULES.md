# Design Rules

Rules that bind every hex, existing and future. Derived from playtesting, not from taste. Apply them
when building Tempus, Gravitas, Speculum, Pallor and Aurum.

---

## 1. Perks and curses must be enforced server-side

**Nothing whose value a client can replicate for free.** If a player running fullbright, a vanilla
video setting, or a common client mod already has what the perk grants, the perk is not a perk.

This rule exists because Lux shipped with two features that failed it:

- **Night Vision as a permanent passive.** Most players run fullbright. The effect gave them
  nothing. It was pure lore text.
- **Lanternbearer's light, framed as "see better".** The light blocks are real and do real work, but
  the *stated* benefit was visibility, which fullbright already provides. The mechanic was fine; the
  framing made it worthless.

The fix in both cases was to lean on what light actually controls that a client cannot touch:

- Night Vision became **Dawnward**: hostile mobs cannot naturally spawn within 24 blocks.
- Lanternbearer was reframed as **spawn-proofing plus Radiance recharge**, with a visible route
  marker so allies can follow the trail. The light is now a tool, not a view.

Checklist for a new perk:

1. Could a player get this from a video setting, a resource pack, or a widely used client mod?
2. If the client were vanilla with every setting maxed, would this still be worth a slot?
3. Does the server enforce it, or does it only *look* enforced?

Anything failing 1 or 2 is cut or reworked before it ships.

## 2. Curses are situational stat costs, never persistent position reveals

A curse should be something a player can **play around**: it bites in a known situation, and
competent play reduces how often that situation happens.

The shipped curses all have this shape:

| Hex | Curse | Cost | How you play around it |
|---|---|---|---|
| Sculk | Lightbound | -1.5 hearts melee in light | fight in the dark, break the torches |
| Lux | Sunbound | -1.5 hearts melee in darkness | carry a light, fight by day |
| Altum | Parched | weakness away from water | stay near water |
| Incendium | Doused | damage in water | stay out of water |
| Aranea | Hollow Bones | 1.6x knockback taken | position away from edges, keep distance |

**Lux's original "Unveiled" broke this.** It applied vanilla `GLOWING` for the whole night, so every
player in render distance saw the carrier's outline **through terrain** for half of every in-game
day, purely for carrying the weapon. There was nothing to play around: no positioning, no timing and
no counterplay reduced it. It was also categorically larger than every other curse, because
revealing position in a PvP server is not a stat cost, it is a permanent tactical handicap.

Note the deliberate symmetry that replaced it: Sculk is punished in **light**, Lux is punished in
**darkness**. The two hexes that care most about light now have mirrored curses, which makes both
easier to learn.

Rules for a new curse:

- It must be **situational**. Name the situation in one clause.
- It must be **readable**: an action-bar marker while active, and a sound on each transition (on and
  off), not a drone while it holds.
- It must be measured on **server-side state**, for the same reason as rule 1.
- It must **never** reveal the carrier's position persistently. A timed reveal as the payload of an
  enemy ability (Sunlance) is fine, because an opponent had to spend something to cause it.
- It must apply to a **specific damage path**, not to everything. Melee-only curses use a
  `DamageCause` allowlist so the hex's own abilities and projectiles are unaffected.

## 3. Numbers live in config and are read at play time

Every tunable goes in `config.yml` and is read on each use, never cached in a field at construction,
so `/hexreload` applies mid-session. Every feature gets its own `enabled` flag defaulting to true.

When a shipped default changes, add a `HexConfig.migrate()` step. `retune` only writes when the key
still holds the **old** default, so a value an owner deliberately tuned is never clobbered. When a
feature is removed, **delete** its key rather than leaving it: a key that no longer does anything is
worse than no key, because it reads as a working switch.

## 4. Action-bar markers

- Config-driven symbol. A codepoint that renders as a box under the server's pack looks exactly like
  a bug, and the owner must be able to change it without a rebuild.
- **Never** carry a font. Font is an inherited style in Adventure, and `HexCooldownDisplay` pins the
  whole line to the default font after appending. A marker with its own font breaks the fixed-width
  arithmetic and renders as boxes.
- Return `Component.empty()` when inactive, so the caller decides whether to reserve space.
- Re-check the held item inside the builder. The state cache is up to a second stale, and someone who
  just sheathed the weapon should not still carry the marker.

## 5. Hot-path event handlers

Some events fire constantly: `CreatureSpawnEvent`, `EntityDamageEvent`, movement. A handler on one of
these returns as early and as cheaply as possible.

Dawnward is the worked example: it checks an empty-set lookup first, then the entity type, then the
config flags, and only then does any distance maths. It never walks the online player list, because a
cached holder set (almost always empty) is the thing being iterated instead.

## 6. Never break what a player deliberately built

A passive that suppresses something must suppress only what the **world** decided, not what a player
caused. Dawnward blocks `NATURAL` and `REINFORCEMENTS` spawns and leaves spawners, spawn eggs,
`/summon`, raids and trial spawners alone. Silently breaking a mob farm reads as the plugin being
broken, not as a perk working.

## 7. Lore

- No em dashes in player-facing text. Use a full stop or a comma.
- State real numbers, and keep them in step with the config defaults. Lore is read from the Java
  constants, so a retune that misses the lore makes the item lie.
- Name the drawback plainly in the curse block. A curse a player discovers by dying to it is a bug
  report.

## 8. VFX

See `docs/VFX_STYLE_GUIDE.md`. The short version: everything through the shared layer, pick a
`VfxLevel` by what the effect is *for*, and it must look complete with no resource pack and be
visible at light level 0.
