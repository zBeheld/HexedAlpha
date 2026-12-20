# HexedAlpha Resource Pack Fix - What Changed

## **Problem Identified**
Your resource pack was using the **OLD pre-1.21.4 format** while Minecraft 1.21.4+ requires the **NEW item component system**.

## **What Was Wrong:**

### ❌ OLD System (What We Had)
```
pack_format: 34 (for 1.20.x)

assets/minecraft/
├── models/item/
│   ├── diamond_sword.json (with old "overrides" array)
│   └── frost_blade.json
└── textures/item/
    └── frost_blade.png
```

**Old diamond_sword.json:**
```json
{
  "parent": "item/handheld",
  "overrides": [
    {
      "predicate": {"custom_model_data": 1},
      "model": "item/frost_blade"
    }
  ]
}
```

### ✅ NEW System (What AltarSMP Uses)
```
pack_format: 47 (for 1.21.4+)

assets/minecraft/
├── items/                    ← NEW FOLDER!
│   └── diamond_sword.json   ← Uses range_dispatch
├── models/item/
│   └── frost_blade.json
└── textures/item/
    └── frost_blade.png
```

**New items/diamond_sword.json:**
```json
{
    "model": {
        "type": "minecraft:range_dispatch",
        "property": "minecraft:custom_model_data",
        "entries": [
            {
                "threshold": 1,
                "model": {
                    "type": "model",
                    "model": "item/frost_blade"
                }
            }
        ],
        "fallback": {
            "type": "model",
            "model": "minecraft:item/diamond_sword"
        }
    }
}
```

## **Changes Made:**

1. ✅ Updated `pack_format` from 34 → **47**
2. ✅ Created new `assets/minecraft/items/` folder
3. ✅ Created `items/diamond_sword.json` with `range_dispatch` system
4. ✅ Updated `frost_blade.json` format_version from "1.21.11" → **"1.9.0"**
5. ✅ Removed old `models/item/diamond_sword.json`
6. ✅ Repackaged resource pack

## **How the NEW System Works:**

The `minecraft:range_dispatch` system checks the `custom_model_data` value:
- If `custom_model_data` = 1 → Use `item/frost_blade` model
- If `custom_model_data` = 0 or missing → Use vanilla `minecraft:item/diamond_sword`

This is much more flexible than the old predicate system and supports:
- Multiple thresholds (different models for different values)
- Conditional models (different models based on item state)
- Nested conditions

## **Installation:**

1. Copy `HexedAlphaResourcePack.zip` to your Minecraft resource packs folder
2. Enable it in Minecraft (Options → Resource Packs)
3. Make sure it's at the **TOP** of the priority list
4. Test with `/getfrosthex` command

## **Why This Fixes the Issue:**

Minecraft 1.21.4+ **ignores the old override system** in `models/item/` for custom model data. It ONLY looks in the new `items/` folder with the `range_dispatch` system. That's why your textures weren't loading - Minecraft was looking in the wrong place!
