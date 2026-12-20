# Building abilities in HexedAlpha

HexedAlpha's abilities are built from vanilla Bukkit plus a small shared toolkit. There is **no
dependency on any third-party content plugin** — no model plugin, no scripting plugin, no item
plugin — and none should be added. Everything renders with particles, sounds, text displays and the
bundled resource pack.

> **History:** five abilities (Death Bloom, Ice Shield, Permafrost Lance, Dragon's Roar, Dragon's
> Wrath) were once ports of third-party pack content and were removed along with the machinery built
> for them. If you find a stray reference to them, delete it.

## The shared toolkit — `me.Beheld.hexedAlpha.core.port`

| Class | What it does | Used by |
|---|---|---|
| `Projectile` | Flies an invisible point forward; fires an `onImpact(loc, entity)` on entity hit, block hit, or expiry. The callback does the AoE and draws the particles. | Altum's Maelstrom Hook |
| `PacketHider` | Shared ProtocolLib packet-level player hide. Guarded — every method is a safe no-op without ProtocolLib. | Sculk invisibility |

## Where the rest of an ability comes from

- **Timing** — plain `Bukkit.getScheduler().runTaskLater/runTaskTimer`. Cancel your tasks on
  `onDisable` via the hex's `Hex.onDisable()` hook.
- **Cooldowns** — the single `core.CooldownManager`, keyed by the ability's cooldown key. Never keep
  a private cooldown map.
- **Target selection** — `world.getNearbyEntities(...)`, filtered by your own rules plus the two
  cross-cutting ones below.
- **Particles** — `core.vfx.HexShapes` for rings, discs, helixes, cones and `randomAround` scatter,
  or a direct `world.spawnParticle`. Always account each spawn against `VfxBudget.tryGlobal()`.
- **Glyph flipbooks** — a `TextDisplay` cycling resource-pack font glyphs. There is no shared helper
  for this any more; the one that existed went with the ported abilities.
- **Sounds** — `core.AbilitySounds.note(loc, key, vol, pitch)` for vanilla keys, or declare a
  `core.CustomSound.Cue` to pair a resource-pack key with a vanilla fallback.
- **Presentation** — never format cooldown text by hand. See below.

## Cross-cutting rules every ability must honour

- **Trust** (`core.Trust`) and **RegionGuard** (`core.region.RegionGuard`) checks before harming any
  target.
- **VfxBudget** on every particle spawn; **VfxSession** registration for every display entity you
  spawn, so orphans are swept on crash/disable.
- **Cleanup on disable**, including mid-ability: cancel tasks and restore any player state from your
  hex's `onDisable()`.

## Adding an ability

1. Write the ability and give it a **cooldown key** — plain ASCII, e.g. `void_lash`. This is an
   identifier: it keys `CooldownManager`, config paths and permissions, and must never carry display
   styling.
2. Add the key to that hex's `abilityKeys()` list, in the position you want it on the action bar.
   **Slot order is this list**, and it is the only thing that determines position.
3. Optionally add a `core.AbilityCatalog` entry to give it a curated display name and hex accent.
   Skip this and it gets a humanized name (`void_lash` → `Void Lash`) automatically.
4. Add its `cooldown-seconds` (and any tunables) under `hexes.<hex>.abilities.<key>` in `config.yml`.
5. Add its lore block via `LoreBuilder.ability(...)`.

Cooldown presentation — the action-bar slot, the lore line, the deny/ready/disabled alerts — is
handled entirely by `core.text.Glyphs` and needs **no work at all**. See `docs/STYLING.md`.

## Assets

HexedAlpha needs only its own client resource pack — fonts, textures and sounds, staged in
`server-assets/resourcepack-merge/`. See `docs/RESOURCEPACK.md`.
