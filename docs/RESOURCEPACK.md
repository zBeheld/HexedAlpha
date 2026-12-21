# HexedAlpha — client resource pack

HexedAlpha's abilities render with **vanilla particles, sounds and text displays only**. No model
plugin is required, and none is supported: there is no model bridge in the codebase.

The client pack is therefore small and entirely optional for gameplay. It supplies:

- **The impact-flipbook font** — the pack's `assets/minecraft/font/default.json` maps the glyphs
  `U+1780..U+1786` to the `vfx_dusk_impact_1..7` impact-frame textures. Nothing plays them at the
  moment (the abilities that did were removed), but the mapping is kept for any future ability that
  wants a `TextDisplay` glyph flipbook.
- **Custom weapon item textures**, if you use them (e.g. the Frost Sword models under
  `HexedAlphaResourcePack/`).

## Where the assets live in this repo

```
server-assets/resourcepack-merge/   fonts, impact textures and sound events to merge into your pack
HexedAlphaResourcePack/             the item-model/texture pack (also zipped as HexedAlphaResourcePack.zip)
```

`server-assets/resourcepack-merge/README.md` lists exactly which files each ability needs and how to
merge them. A vanilla client can only apply **one** server pack at a time, so merge everything you want
into a single pack rather than trying to ship two.

## Distributing it (pick ONE)

**A. Serve it via server.properties.** Zip the merged pack, host the zip at any static URL, then:
```
resource-pack=<url-to-pack.zip>
resource-pack-sha1=<sha1 of that zip>
resource-pack-required=false
```
Re-upload and update the sha1 whenever the pack changes.

**B. Manual install.** Send friends the zip; they drop it in `%APPDATA%\.minecraft\resourcepacks\` and
enable it under Options → Resource Packs.

## Degradation

Without the pack: impact flipbooks show raw glyphs, custom sounds fall back to their vanilla
equivalents, and custom item textures show as their base item. All server-side gameplay — damage,
cooldowns, CC, Trust/RegionGuard — is unaffected, and every particle effect still plays.

## Third-party assets

The sound and texture files staged under `server-assets/resourcepack-merge/` come from purchased
packs. Keep any pack you build from them restricted to your own server.

---

## Models the six new hexes expect (v1.8 wishlist)

Augurium, Hasta and Vorax have models as of pack v1.9 and are set by default. The rest still ship as
`""` in `config.yml` and **fall back to the vanilla base item**, so the
pack is optional and the hexes are fully playable without it. Set the key when the model exists;
`HexForge.applyItemModel` keeps the vanilla model on a blank or unparseable value.

### Weapons

| Hex | Base item | Config key | Model wanted |
|---|---|---|---|
| Augurium | sword | `hexes.augurium.weapon.item-model` | `minecraft:the_omen` |
| Vinculum | sword | `hexes.vinculum.weapon.item-model` | `minecraft:the_pact` |
| Persona | sword | `hexes.persona.weapon.item-model` | `minecraft:persona` |
| Hasta | spear | `hexes.hasta.weapon.item-model` | `minecraft:hasta` |
| Aegis | shield | `hexes.aegis.weapon.item-model` | `minecraft:aegis` |
| Vorax | axe | `hexes.vorax.weapon.item-model` | `minecraft:vorax` |

A shield model is the awkward one: a shield uses a blocking and a non-blocking model, so Aegis needs
both or neither.

### Persona's three masks

These are shown on an `ItemDisplay` floating at the holder's head, so they want to read as a worn
mask from a few blocks away rather than as an item in a hand.

| Mask | Config key | Vanilla stand-in used today |
|---|---|---|
| Tragedy | `hexes.persona.abilities.mask.model-tragedy` | `WITHER_SKELETON_SKULL` |
| Comedy | `hexes.persona.abilities.mask.model-comedy` | `JACK_O_LANTERN` |
| Silence | `hexes.persona.abilities.mask.model-silence` | `CARVED_PUMPKIN` |

The display uses `ItemDisplay.ItemDisplayTransform.HEAD`, so model them to the same conventions a
player head uses.

### Crystals

Only one crystal needs a model, and only because its colour repeats.

| Crystal | Candle | Why |
|---|---|---|
| Maw Crystal (Vorax) | `BLACK_CANDLE` | Shares its candle with Strength's Titan Crystal. Exactly five candle colours were free for six hexes. A model keyed `hexedalpha:vorax_crystal` would tell them apart at a glance; today only the name, the lore and the glint do. |

The other five use free colours and need nothing: Augurium `MAGENTA_CANDLE`, Vinculum `CYAN_CANDLE`,
Persona `GREEN_CANDLE`, Hasta `BLUE_CANDLE`, Aegis `LIME_CANDLE`.

### Fonts

Nothing new. Persona's Applause and Aegis's Bulwark both use the existing **`hexedalpha:meter`**
glyph from v1.7, tinted (`#F4F1DE` and `#C8D1DA`). Both are a single codepoint in the
`U+E000`–`U+E014` range, like every other meter.

---

## v1.8: tooltip frames and inline icons

### Server setup

```
resource-pack-sha1=0197c615938b959f19610a416d024b2aae359f46
```

Upload `HexedResourcePackV1_8.zip` and set that sha1. The pack still targets **format 75**
(1.21.11), so nothing else in `server.properties` changes.

### What the plugin now expects from the pack

**22 tooltip frames**, as nine-slice pairs at
`assets/hexedalpha/textures/gui/sprites/tooltip/<id>_background.png` and `<id>_frame.png`, one per
hex id. Seven animate: sculk, fulminare, sanguis, incendium, lux, aurum, augurium.

**One font**, `hexedalpha:icons`, with five glyphs the plugin actually renders:

| Codepoint | Icon | Where it appears |
|---|---|---|
| `U+E100` | left mouse button | ability headers for every left-click trigger |
| `U+E101` | right mouse button | ability headers for every right-click trigger |
| `U+E102` | F keycap | ability headers for swap-hands triggers |
| `U+E103` | down arrow | ability headers for sneak and double-sneak triggers |
| `U+E104` | clock | the cooldown segment of every ability header |

`U+E105` (heart) is in the pack and **not used by the plugin**. Damage figures in lore are written
as words ("2.5 hearts") inside hand-written lines, so using it would mean editing every one of them
rather than one renderer. It is available whenever that is wanted.

### Running without the pack

Everything degrades, and none of it is conditional on detecting the pack:

- An unknown `tooltip_style` is **ignored by the client**, so the tooltip is the ordinary vanilla
  one. This is what makes it safe to ship the plugin before the pack reaches everyone.
- Icons are drawn **before** the words they describe rather than instead of them, so a player
  without the pack sees one box and then a readable `ꜱᴡᴀᴘ ʜᴀɴᴅꜱ (ꜰ)`. Set
  `style.trigger-icons: false` to drop them entirely.
- `tooltip_display` is a vanilla component and needs no pack at all: hidden lines are hidden either
  way.

### Settings

| Key | Default | Effect |
|---|---|---|
| `hexes.<id>.weapon.tooltip-style` | `hexedalpha:<id>` | the frame; blank for the vanilla tooltip |
| `style.trigger-icons` | `true` | icons before trigger and cooldown text |
| `style.hide-vanilla-lines` | `[attribute_modifiers, unbreakable]` | vanilla blocks hidden on hex weapons |

`enchantments` is a supported value for the last one and is **deliberately not in the default**: the
lore does not re-list enchantments, so hiding them would remove information with nothing standing in
for it.
